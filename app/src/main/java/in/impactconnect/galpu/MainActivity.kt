package `in`.impactconnect.galpu

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.*
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private val GREEN = Color.parseColor("#0E6B45")
    private val MINT = Color.parseColor("#E8F5EE")
    private val INK = Color.parseColor("#12261C")
    private val MUTED = Color.parseColor("#4B6357")
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var feed: Feed
    private lateinit var voice: Voice
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var lang = "en"

    private lateinit var status: TextView
    private lateinit var mic: Button
    private lateinit var typed: EditText
    private lateinit var cards: LinearLayout
    private lateinit var tagline: TextView
    private lateinit var updated: TextView
    private lateinit var refreshBtn: Button
    private lateinit var betterBtn: Button
    private lateinit var credit: TextView
    private lateinit var chipEn: Button
    private lateinit var chipHi: Button
    private lateinit var scroll: ScrollView
    private var busy = false

    private fun s(k: String) = Strings.t(lang, k)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun pill(color: Int, r: Int = 24) = GradientDrawable().apply { setColor(color); cornerRadius = dp(r).toFloat() }

    private fun button(filled: Boolean): Button = Button(this).apply {
        isAllCaps = false
        textSize = 15f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(if (filled) Color.WHITE else GREEN)
        background = if (filled) pill(GREEN) else GradientDrawable().apply {
            setColor(Color.WHITE); cornerRadius = dp(24).toFloat(); setStroke(dp(2), GREEN)
        }
        setPadding(dp(16), dp(8), dp(16), dp(8))
        minHeight = dp(48)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        feed = Feed(this); voice = Voice(this)
        window.statusBarColor = GREEN
        buildUi()
        tts = TextToSpeech(this, this)
        Thread {
            feed.load()
            ui.post { refreshLabels() }
            try { voice.loadModel() } catch (e: Throwable) { ui.post { status.text = "Voice engine error: ${e.message}" } }
            ui.post { refreshLabels() }
            if (feed.isStale()) autoRefresh(false)
        }.start()
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE) }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(GREEN); setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.ic_logo)
            background = pill(Color.WHITE, 12); setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        }
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(12) }
        }
        titles.addView(TextView(this).apply {
            text = "Impact Connect"; setTextColor(Color.WHITE); textSize = 13f
        })
        titles.addView(TextView(this).apply {
            text = "Galpu"; setTextColor(Color.WHITE); textSize = 26f; typeface = Typeface.DEFAULT_BOLD
        })
        val bird = ImageView(this).apply {
            setImageResource(R.drawable.ic_galpu)
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
        }
        header.addView(logo); header.addView(titles); header.addView(bird)
        root.addView(header)

        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(16), dp(10), dp(16), 0) }
        chipEn = button(true).apply { text = "English"; setOnClickListener { setLang("en") } }
        chipHi = button(false).apply { text = "हिंदी"; setOnClickListener { setLang("hi") } }
        chips.addView(chipEn, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        chips.addView(chipHi, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(chips)

        scroll = ScrollView(this)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(16)) }
        tagline = TextView(this).apply { textSize = 17f; setTextColor(INK); typeface = Typeface.DEFAULT_BOLD }
        body.addView(tagline)

        mic = Button(this).apply {
            text = "🎤"; textSize = 40f; setTextColor(Color.WHITE)
            background = GradientDrawable().apply { setColor(GREEN); shape = GradientDrawable.OVAL }
            setOnClickListener { onMic() }
        }
        body.addView(mic, LinearLayout.LayoutParams(dp(112), dp(112)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(16); bottomMargin = dp(8) })

        status = TextView(this).apply { textSize = 15f; setTextColor(MUTED); gravity = Gravity.CENTER }
        body.addView(status, LinearLayout.LayoutParams(-1, -2))

        typed = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT; imeOptions = EditorInfo.IME_ACTION_SEARCH
            setSingleLine(true); setTextColor(INK); textSize = 16f
            background = GradientDrawable().apply { setColor(MINT); cornerRadius = dp(24).toFloat() }
            setPadding(dp(18), dp(10), dp(18), dp(10))
            setOnEditorActionListener { _, _, _ -> submitTyped(); true }
        }
        body.addView(typed, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        cards = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(cards, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        updated = TextView(this).apply { textSize = 13f; setTextColor(MUTED); gravity = Gravity.CENTER }
        body.addView(updated, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        refreshBtn = button(false).apply { setOnClickListener { autoRefresh(true) } }
        betterBtn = button(false).apply { setOnClickListener { offerBetter() } }
        row.addView(refreshBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        row.addView(betterBtn, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        credit = TextView(this).apply { textSize = 13f; setTextColor(GREEN); gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD }
        body.addView(credit, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })

        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        refreshLabels()
        status.text = s("loading_model")
    }

    private fun refreshLabels() {
        tagline.text = s("tagline")
        typed.hint = s("type_hint")
        updated.text = s("updated") + ": " + feed.updatedLabel + " · " + feed.items.size
        refreshBtn.text = s("refresh")
        betterBtn.text = s("voice_better")
        credit.text = s("credit")
        chipEn.background = if (lang == "en") pill(GREEN) else GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(24).toFloat(); setStroke(dp(2), GREEN) }
        chipEn.setTextColor(if (lang == "en") Color.WHITE else GREEN)
        chipHi.background = if (lang == "hi") pill(GREEN) else GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(24).toFloat(); setStroke(dp(2), GREEN) }
        chipHi.setTextColor(if (lang == "hi") Color.WHITE else GREEN)
        if (!busy && !voice.isRecording()) status.text = if (voice.ready()) s("hello") else s("loading_model")
    }

    private fun setLang(l: String) {
        lang = l
        applyTtsLocale()
        cards.removeAllViews()
        refreshLabels()
    }

    override fun onInit(code: Int) {
        ttsReady = code == TextToSpeech.SUCCESS
        applyTtsLocale()
    }

    private fun applyTtsLocale() {
        val t = tts ?: return
        if (!ttsReady) return
        val loc = if (lang == "hi") Locale("hi", "IN") else Locale("en", "IN")
        val r = t.setLanguage(loc)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) t.setLanguage(if (lang == "hi") Locale("hi") else Locale.ENGLISH)
    }

    private fun speak(text: String) {
        val t = tts
        if (t == null || !ttsReady) { toast(s("no_tts")); return }
        val avail = t.isLanguageAvailable(if (lang == "hi") Locale("hi", "IN") else Locale("en", "IN"))
        if (avail < TextToSpeech.LANG_AVAILABLE) { toast(s("no_tts")); return }
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "galpu")
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

    private fun onMic() {
        if (busy) return
        if (!voice.ready()) { status.text = s("loading_model"); return }
        if (voice.isRecording()) { finishRecording(); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7); return
        }
        tts?.stop()
        if (voice.start()) {
            status.text = s("tap_stop")
            mic.text = "⏹"
            // auto stop at the recorder's own limit
            ui.postDelayed({ if (voice.isRecording()) finishRecording() }, (Voice.MAX_SECONDS * 1000L) + 500)
        } else status.text = s("nothing_heard")
    }

    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        if (rc == 7) {
            if (r.isNotEmpty() && r[0] == PackageManager.PERMISSION_GRANTED) onMic()
            else status.text = s("mic_denied")
        }
    }

    private fun finishRecording() {
        val audio = voice.stop()
        mic.text = "🎤"
        if (audio == null) { status.text = s("nothing_heard"); return }
        busy = true
        status.text = s("thinking")
        val l = lang
        Thread {
            val text = try { voice.transcribe(audio, l).trim() } catch (e: Throwable) { "" }
            ui.post { busy = false; answer(text) }
        }.start()
    }

    private fun submitTyped() {
        val q = typed.text.toString().trim()
        if (q.isEmpty()) return
        answer(q)
    }

    private fun answer(text: String) {
        cards.removeAllViews()
        if (text.isBlank()) { status.text = s("nothing_heard"); return }
        val (_, top) = Matcher.top(text, feed.items)
        if (top.isEmpty()) {
            status.text = s("you_said") + ": \"" + text + "\"\n\n" + s("no_match")
            speak(s("no_match"))
            return
        }
        status.text = s("you_said") + ": \"" + text + "\"\n" + s("opener")
        top.forEach { cards.addView(card(it)) }
        val o = top[0]
        speak(s("opener") + " " + s("spoken_top") + ": " + o.title + ". " + o.org + ". " + s("deadline") + ": " + o.deadline + ". " + s("spoken_rest"))
        scroll.post { scroll.smoothScrollTo(0, cards.top) }
    }

    private fun card(o: Opp): View {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(MINT); cornerRadius = dp(20).toFloat() }
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
        }
        c.addView(TextView(this).apply { text = o.title; textSize = 17f; setTextColor(INK); typeface = Typeface.DEFAULT_BOLD })
        c.addView(TextView(this).apply { text = o.org + " · " + o.type; textSize = 14f; setTextColor(GREEN) })
        c.addView(TextView(this).apply { text = s("who") + ": " + o.who; textSize = 14f; setTextColor(INK); setPadding(0, dp(6), 0, 0) })
        c.addView(TextView(this).apply { text = s("deadline") + ": " + o.deadline; textSize = 14f; setTextColor(INK); setPadding(0, dp(2), 0, dp(8)) })
        val open = button(true).apply { text = s("open"); setOnClickListener {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(o.link))) } catch (e: Exception) { toast(o.link) } } }
        c.addView(open, LinearLayout.LayoutParams(-1, -2))
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        val listen = button(false).apply { text = "🔊 " + s("listen"); setOnClickListener {
            speak(o.title + ". " + o.org + ". " + s("who") + ": " + o.who + ". " + s("deadline") + ": " + o.deadline) } }
        val share = button(false).apply { text = s("share"); setOnClickListener {
            val i = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, o.title + " (" + o.org + ")\n" + s("deadline") + ": " + o.deadline + "\n" + o.link + "\n\n" + s("share_intro"))
            }
            startActivity(Intent.createChooser(i, s("share"))) } }
        r.addView(listen, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        r.addView(share, LinearLayout.LayoutParams(0, -2, 1f))
        c.addView(r, LinearLayout.LayoutParams(-1, -2))
        return c
    }

    private fun autoRefresh(manual: Boolean) {
        if (manual) status.text = s("refreshing")
        Thread {
            val ok = feed.refresh()
            ui.post {
                refreshLabels()
                if (manual) { status.text = if (ok) s("refreshed") else s("offline_kept") }
            }
        }.start()
    }

    private fun offerBetter() {
        if (voice.betterVoiceInstalled()) { toast(s("dl_on")); return }
        AlertDialog.Builder(this)
            .setTitle(s("dl_title"))
            .setMessage(s("dl_body") + "\n\n" + s("voice_offline"))
            .setPositiveButton(s("dl_yes")) { _, _ -> startDownload() }
            .setNegativeButton(s("dl_no"), null)
            .show()
    }

    private fun startDownload() {
        busy = true
        status.text = s("dl_progress") + " 0%"
        Thread {
            val ok = voice.downloadBetter { p -> ui.post { status.text = s("dl_progress") + " " + p + "%" } }
            ui.post {
                busy = false
                refreshLabels()
                toast(if (ok) s("dl_done") else s("dl_fail"))
            }
        }.start()
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }
}
