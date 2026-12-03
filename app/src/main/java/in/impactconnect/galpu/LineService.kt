package `in`.impactconnect.galpu

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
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
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * TEST ONLY. Answers an incoming call on this phone, puts it on speaker, speaks job results with the phone's
 * own text to speech and listens with the phone's own microphone. Nothing is sent anywhere, no outgoing calls
 * or SMS. Everything it does is written to line.log so we can see what Android really allowed.
 */
class LineService : Service() {
    companion object {
        @Volatile var running = false
        fun logFile(c: Context) = File(c.filesDir, "line.log")
        fun log(c: Context, m: String) {
            try { logFile(c).appendText(SimpleDateFormat("HH:mm:ss", Locale.US).format(Date()) + "  " + m + "\n") } catch (_: Exception) {}
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var tm: TelephonyManager
    private lateinit var am: AudioManager
    private var cb: Any? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private lateinit var voice: Voice
    private lateinit var brain: JobBrain
    private var answeredByUs = false
    @Volatile private var inSession = false
    private var lang = "hi"

    private fun L(m: String) = log(this, m)

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val ch = "line"
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(ch, "Galpu Line", NotificationManager.IMPORTANCE_LOW))
        val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, ch) else Notification.Builder(this))
            .setContentTitle("Galpu Line test is on").setContentText("Answers calls to this phone on speaker")
            .setSmallIcon(R.mipmap.ic_launcher).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(7, n)
        running = true
        tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        voice = Voice(this); brain = JobBrain(this)
        Thread { try { voice.loadModel(); L("speech model ready: ${voice.modelName}") } catch (e: Throwable) { L("speech model FAILED: $e") } }.start()
        tts = TextToSpeech(this) { st -> ttsReady = st == TextToSpeech.SUCCESS; L("text to speech engine: ${if (ttsReady) "ok" else "FAILED $st"}") }
        L("Line mode ON. Android ${Build.VERSION.SDK_INT}, ${Build.MANUFACTURER} ${Build.MODEL}, ${brain.size} jobs")
        listen()
    }

    @Suppress("DEPRECATION")
    private fun listen() {
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                val c = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) = changed(state)
                }
                cb = c; tm.registerTelephonyCallback(mainExecutor, c)
            } else {
                val c = object : PhoneStateListener() { override fun onCallStateChanged(state: Int, n: String?) = changed(state) }
                cb = c; tm.listen(c, PhoneStateListener.LISTEN_CALL_STATE)
            }
            L("listening for calls")
        } catch (e: Throwable) { L("cannot listen for calls: $e") }
    }

    private fun changed(state: Int) {
        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                L("ringing")
                if (!inSession) main.postDelayed({ answer() }, 2500)
            }
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                L("call connected (offhook)")
                if (answeredByUs && !inSession) startSession()
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                L("call ended")
                answeredByUs = false; inSession = false
                try { am.isSpeakerphoneOn = false } catch (_: Exception) {}
                try { tts?.stop() } catch (_: Exception) {}
            }
        }
    }

    @Suppress("MissingPermission")
    private fun answer() {
        try {
            val t = getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            answeredByUs = true
            t.acceptRingingCall()
            L("acceptRingingCall called (no error)")
        } catch (e: Throwable) { answeredByUs = false; L("answer BLOCKED: $e") }
    }

    private fun speak(text: String, l: String) {
        if (!ttsReady) { L("cannot speak, text to speech not ready"); return }
        val loc = when (l) { "hi" -> Locale("hi", "IN"); "te" -> Locale("te", "IN"); else -> Locale("en", "IN") }
        val av = tts!!.isLanguageAvailable(loc)
        if (av < TextToSpeech.LANG_AVAILABLE) L("voice for $l not installed (code $av), speaking with default")
        else tts!!.language = loc
        val latch = CountDownLatch(1)
        tts!!.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { latch.countDown() }
            @Deprecated("x") override fun onError(id: String?) { latch.countDown() }
        })
        tts!!.speak(text, TextToSpeech.QUEUE_FLUSH, null, "u" + System.nanoTime())
        latch.await(40, TimeUnit.SECONDS)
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
                lang = Prefs(this).lang.let { if (it == "hi" || it == "te") it else "en" }
                try { am.isSpeakerphoneOn = true; L("speakerphone set, now ${am.isSpeakerphoneOn}, audio mode ${am.mode}") } catch (e: Throwable) { L("speakerphone BLOCKED: $e") }
                brain.reset()
                val t0 = System.currentTimeMillis()
                var silent = 0
                speak(brain.greeting(lang), lang)
                while (inSession && System.currentTimeMillis() - t0 < 120_000 && silent < 2) {
                    val (audio, peak) = hear()
                    L("heard turn: peak level ${"%.2f".format(peak)}, ${audio?.size?.div(16000f)?.let { "%.1f".format(it) } ?: "0"} s")
                    if (audio == null || peak < 0.05f) { silent++; L("nothing heard (mic silent or no speech)"); speak(brain.respond("", lang).say, lang); continue }
                    val text = if (voice.ready()) voice.transcribe(audio, lang) else ""
                    L("transcript: \"$text\"")
                    if (text.isBlank()) { silent++; speak(brain.respond("", lang).say, lang); continue }
                    silent = 0
                    val r = brain.respond(text, lang)
                    L("reply: ${r.say.take(160)}")
                    speak(r.say, lang)
                    if (r.end) break
                }
                L("session over, hanging up")
                if (inSession) endCall()
            } catch (e: Throwable) { L("session error: $e") }
            inSession = false
        }.start()
    }

    /** Record until about 1.5 s of quiet after speech, or give up after 8 s without speech. Returns audio and peak level. */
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

    override fun onStartCommand(i: Intent?, f: Int, id: Int) = START_STICKY

    @Suppress("DEPRECATION")
    override fun onDestroy() {
        running = false; inSession = false
        try {
            if (Build.VERSION.SDK_INT >= 31) (cb as? TelephonyCallback)?.let { tm.unregisterTelephonyCallback(it) }
            else (cb as? PhoneStateListener)?.let { tm.listen(it, PhoneStateListener.LISTEN_NONE) }
        } catch (_: Exception) {}
        try { tts?.shutdown() } catch (_: Exception) {}
        L("Line mode OFF")
        super.onDestroy()
    }
}
