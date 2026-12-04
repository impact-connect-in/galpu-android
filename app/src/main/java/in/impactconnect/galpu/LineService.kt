package `in`.impactconnect.galpu

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * TEST ONLY (0.8.0-test). Listens for calls on ONE chosen SIM only. Default is dry run: it only writes
 * "would answer" or "would ignore" and never picks up. Real answering is a separate switch.
 * Fails closed: no chosen SIM, SIM missing, or the phone cannot tell the SIMs apart means it does nothing.
 * Never starts by itself (no boot receiver, not sticky), switches off after 30 minutes, Stop is in the notification.
 */
class LineService : Service() {
    companion object {
        @Volatile var running = false
        const val ACTION_STOP = "in.impactconnect.galpu.LINE_STOP"
        const val AUTO_OFF_MS = 30 * 60 * 1000L
        fun logFile(c: Context) = File(c.filesDir, "line.log")
        fun log(c: Context, m: String) {
            try { logFile(c).appendText(SimpleDateFormat("HH:mm:ss", Locale.US).format(Date()) + "  " + m + "\n") } catch (_: Exception) {}
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var am: AudioManager
    private val tmList = ArrayList<Pair<TelephonyManager, PhoneStateListener>>()
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private lateinit var voice: Voice
    private lateinit var brain: ProductBrain
    private lateinit var calls: CallLog
    private lateinit var prefs: Prefs
    private var ourSub = -1
    private var real = false
    private var answeredByUs = false
    @Volatile private var inSession = false
    private var lang = "hi"

    // one incoming call: which SIM listeners saw it ring
    private val ringing = HashSet<Int>()
    private val seen = HashSet<Int>()
    private var decisionPending = false
    private var ringNumber: String? = null
    private var callStart = 0L
    private var sProduct = "-"
    private var sLabel = ""
    private val transcript = StringBuilder()

    private fun L(m: String) = log(this, m)

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this); calls = CallLog(this)
        real = prefs.lineReal; ourSub = prefs.lineSubId
        val ch = "line"
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(ch, "Galpu Line", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1, Intent(this, LineService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        @Suppress("DEPRECATION")
        val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, ch) else Notification.Builder(this))
            .setContentTitle(if (real) "Galpu Line is ON (answering)" else "Galpu Line is ON (dry run, answers nothing)")
            .setContentText("Chosen SIM only. Switches off after 30 minutes.")
            .setSmallIcon(R.mipmap.ic_launcher).addAction(android.R.drawable.ic_media_pause, "Stop", stop).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(7, n)
        running = true
        am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        calls.purge()
        L("Line ON, ${if (real) "REAL answering" else "DRY RUN"}. Android ${Build.VERSION.SDK_INT}, ${Build.MANUFACTURER} ${Build.MODEL}")
        main.postDelayed(autoOff, AUTO_OFF_MS)
        if (!listen()) { L("Nothing to do, switching off."); stopSelf(); return }
        if (real) {
            voice = Voice(this); brain = ProductBrain(this)
            Thread { try { voice.loadModel(); L("speech model ready: ${voice.modelName}") } catch (e: Throwable) { L("speech model FAILED: $e") } }.start()
            tts = TextToSpeech(this) { st -> ttsReady = st == TextToSpeech.SUCCESS; L("text to speech engine: ${if (ttsReady) "ok" else "FAILED $st"}") }
        }
    }

    private val autoOff = object : Runnable {
        override fun run() {
            if (inSession) { main.postDelayed(this, 30_000); return }
            L("auto-off after 30 minutes"); stopSelf()
        }
    }

    /** One listener per active SIM. Returns false (fail closed) when the chosen SIM cannot be found. */
    @Suppress("DEPRECATION", "MissingPermission")
    private fun listen(): Boolean {
        try {
            val subs = SubscriptionManager.from(this).activeSubscriptionInfoList
            if (ourSub < 0) { L("no SIM chosen. Choose the 91245 54306 SIM on the Line screen first."); return false }
            if (subs == null || subs.none { it.subscriptionId == ourSub }) { L("the chosen SIM is not in this phone right now"); return false }
            val base = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            for (s in subs) {
                val id = s.subscriptionId
                val tm = base.createForSubscriptionId(id)
                val l = object : PhoneStateListener() {
                    override fun onCallStateChanged(state: Int, number: String?) { onSub(id, state, number) }
                }
                tm.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
                tmList.add(tm to l)
            }
            L("listening on SIM id $ourSub (${prefs.lineSimLabel}); watching ${subs.size} SIM(s) to tell them apart")
            return true
        } catch (e: Throwable) { L("cannot listen for calls: $e"); return false }
    }

    private fun onSub(id: Int, state: Int, number: String?) {
        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                ringing.add(id); seen.add(id)
                if (id == ourSub && !number.isNullOrBlank()) ringNumber = number
                if (!decisionPending) { decisionPending = true; main.postDelayed({ decide() }, 1200) }
            }
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                if (id == ourSub && answeredByUs && !inSession) { L("call connected (offhook)"); startSession() }
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                ringing.remove(id)
                if (id == ourSub) callEnded()
                if (ringing.isEmpty() && !decisionPending) seen.clear()
            }
        }
    }

    private fun decide() {
        decisionPending = false
        val ours = ourSub in ringing
        val others = seen.any { it != ourSub }
        val num = ringNumber; ringNumber = null
        when {
            ours && !others -> {
                if (!real) { L("DRY RUN: would answer (call on the chosen SIM)"); calls.add("would answer (dry run)", "-", "chosen SIM only", num, 0, null); seen.clear(); return }
                L("call on the chosen SIM only, answering in a moment")
                ringNumberKept = num
                main.postDelayed({ if (ourSub in ringing) answer() else L("caller hung up before answer") }, 1300)
            }
            ours && others -> { L("IGNORED: this phone cannot tell the SIMs apart for this call, so it does nothing"); calls.add("ignored: cannot tell SIMs apart", "-", "safety: fail closed", null, 0, null); seen.clear() }
            else -> { L("IGNORED: call is not on the chosen SIM"); calls.add("ignored: other SIM or app", "-", "not the chosen SIM", null, 0, null); seen.clear() }
        }
    }
    private var ringNumberKept: String? = null

    @Suppress("MissingPermission")
    private fun answer() {
        try {
            val t = getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            answeredByUs = true; callStart = System.currentTimeMillis(); sProduct = "-"; sLabel = "no question"; transcript.setLength(0)
            t.acceptRingingCall()
            L("acceptRingingCall called (no error)")
        } catch (e: Throwable) {
            answeredByUs = false; L("answer BLOCKED: $e")
            calls.add("answer blocked by Android", "-", e.javaClass.simpleName, ringNumberKept, 0, null)
        }
    }

    private fun callEnded() {
        if (answeredByUs) {
            L("call ended")
            try { am.isSpeakerphoneOn = false } catch (_: Exception) {}
            try { tts?.stop() } catch (_: Exception) {}
            val secs = ((System.currentTimeMillis() - callStart) / 1000).toInt()
            val keep = if (sProduct == "safety") null else transcript.toString()
            calls.add("answered", sProduct, sLabel, ringNumberKept, secs, keep)
        }
        answeredByUs = false; inSession = false; transcript.setLength(0)
    }

    private fun speak(text: String, l: String) {
        if (!ttsReady) { L("cannot speak, text to speech not ready"); return }
        val loc = if (l == "hi") Locale("hi", "IN") else Locale("en", "IN")
        val av = tts!!.isLanguageAvailable(loc)
        if (av < TextToSpeech.LANG_AVAILABLE) L("voice for $l not installed (code $av), speaking with default") else tts!!.language = loc
        val latch = CountDownLatch(1)
        tts!!.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { latch.countDown() }
            @Deprecated("x") override fun onError(id: String?) { latch.countDown() }
        })
        tts!!.speak(text, TextToSpeech.QUEUE_FLUSH, null, "u" + System.nanoTime())
        latch.await(60, TimeUnit.SECONDS)
        Thread.sleep(400)
    }

    private fun endCall() {
        try {
            val t = getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            @Suppress("MissingPermission") val ok = if (Build.VERSION.SDK_INT >= 28) t.endCall() else false
            L("endCall -> $ok")
        } catch (e: Throwable) { L("endCall blocked: $e") }
    }

    private fun startSession() {
        inSession = true
        Thread {
            try {
                lang = prefs.lang.let { if (it == "hi") "hi" else "en" }
                // Speaker is touched only here, on a call this app answered itself.
                try { am.isSpeakerphoneOn = true; L("speakerphone set, now ${am.isSpeakerphoneOn}, audio mode ${am.mode}") } catch (e: Throwable) { L("speakerphone BLOCKED: $e") }
                brain.reset()
                val t0 = System.currentTimeMillis()
                var silent = 0
                speak(brain.greeting(lang), lang)
                while (inSession && System.currentTimeMillis() - t0 < 180_000 && silent < 2) {
                    val (audio, peak) = hear()
                    L("heard turn: peak level ${"%.2f".format(peak)}, ${audio?.size?.div(16000f)?.let { "%.1f".format(it) } ?: "0"} s")
                    if (audio == null || peak < 0.05f) { silent++; L("nothing heard (mic silent or no speech)"); speak(brain.respond("", lang).say, lang); continue }
                    val text = if (voice.ready()) voice.transcribe(audio, lang) else ""
                    L("transcript: \"${if (prefs.keepTranscript) text else "(hidden, keep-transcript is off)"}\"")
                    if (text.isBlank()) { silent++; speak(brain.respond("", lang).say, lang); continue }
                    silent = 0
                    val r = brain.respond(text, lang)
                    sProduct = r.product; sLabel = r.label
                    if (!r.safety && prefs.keepTranscript) transcript.append("Q: ").append(text).append(" | ")
                    L("reply for [${r.product}] ${r.label}")
                    speak(r.say, lang)
                    if (r.end) break
                }
                L("session over, hanging up")
                if (inSession) endCall()
            } catch (e: Throwable) { L("session error: $e") }
            inSession = false
        }.start()
    }

    /** Record until about 1.5 s of quiet after speech, or give up after 8 s without speech. */
    private fun hear(): Pair<FloatArray?, Float> {
        if (!voice.start()) { L("microphone could not start (Android blocked it during the call?)"); return null to 0f }
        var peak = 0f; var spoke = false; var quiet = 0; var waited = 0
        while (inSession && waited < 15_000) {
            Thread.sleep(100); waited += 100
            val v = voice.level; if (v > peak) peak = v
            if (v > 0.12f) { spoke = true; quiet = 0 } else if (spoke) quiet += 100
            if (spoke && quiet >= 1500) break
            if (!spoke && waited >= 8000) break
        }
        return voice.stop() to peak
    }

    // Not sticky: if Android kills this service it does NOT come back by itself.
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == ACTION_STOP) { L("Stop pressed"); stopSelf() }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    override fun onDestroy() {
        running = false; inSession = false
        main.removeCallbacksAndMessages(null)
        for ((tm, l) in tmList) try { tm.listen(l, PhoneStateListener.LISTEN_NONE) } catch (_: Exception) {}
        tmList.clear()
        try { tts?.shutdown() } catch (_: Exception) {}
        L("Line OFF")
        super.onDestroy()
    }
}
