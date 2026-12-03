package `in`.impactconnect.galpu

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.NestedScrollView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var feed: Feed
    private lateinit var voice: Voice
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var lang = "en"
    private var busy = false

    private lateinit var toolbar: MaterialToolbar
    private lateinit var status: TextView
    private lateinit var tagline: TextView
    private lateinit var updated: TextView
    private lateinit var credit: TextView
    private lateinit var fab: ExtendedFloatingActionButton
    private lateinit var typed: TextInputEditText
    private lateinit var typedLayout: TextInputLayout
    private lateinit var cards: LinearLayout
    private lateinit var scroll: NestedScrollView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var chipEn: Chip
    private lateinit var chipHi: Chip

    private fun s(k: String) = Strings.t(lang, k)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContentView(R.layout.activity_main)
        feed = Feed(this); voice = Voice(this)

        toolbar = findViewById(R.id.toolbar)
        status = findViewById(R.id.status); tagline = findViewById(R.id.tagline)
        updated = findViewById(R.id.updated); credit = findViewById(R.id.credit)
        fab = findViewById(R.id.fab); typed = findViewById(R.id.typed)
        typedLayout = findViewById(R.id.typedLayout); cards = findViewById(R.id.cards)
        scroll = findViewById(R.id.scroll); progress = findViewById(R.id.progress)
        chipEn = findViewById(R.id.chipEn); chipHi = findViewById(R.id.chipHi)

        // toolbar icons white on the brand green bar
        for (i in 0 until toolbar.menu.size()) toolbar.menu.getItem(i).icon?.mutate()?.setTint(Color.WHITE)
        toolbar.setOnMenuItemClickListener {
            when (it.itemId) {
                R.id.action_refresh -> { autoRefresh(true); true }
                R.id.action_voice -> { offerBetter(); true }
                else -> false
            }
        }
        chipEn.setOnClickListener { setLang("en") }
        chipHi.setOnClickListener { setLang("hi") }
        fab.setOnClickListener { onMic() }
        typed.setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_SEARCH) { submitTyped(); true } else false }
        typedLayout.setEndIconOnClickListener { submitTyped() }

        refreshLabels()
        status.text = s("loading_model")
        tts = TextToSpeech(this, this)
        Thread {
            feed.load()
            ui.post { refreshLabels() }
            try { voice.loadModel() } catch (e: Throwable) { ui.post { status.text = "Voice engine error: ${e.message}" } }
            ui.post { refreshLabels() }
            if (feed.isStale()) autoRefresh(false)
        }.start()
    }

    private fun refreshLabels() {
        tagline.text = s("tagline")
        typedLayout.hint = s("type_hint")
        updated.text = s("updated") + ": " + feed.updatedLabel + " · " + feed.items.size
        credit.text = s("credit")
        val vn = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "?" }
        findViewById<TextView>(R.id.version).text = "v$vn (Material 3 UI)"
        toolbar.menu.findItem(R.id.action_refresh).title = s("refresh")
        toolbar.menu.findItem(R.id.action_voice).title = s("voice_better")
        if (voice.isRecording()) { fab.text = s("send"); fab.setIconResource(R.drawable.ic_stop) }
        else { fab.text = s("speak"); fab.setIconResource(R.drawable.ic_mic) }
        if (!busy && !voice.isRecording()) status.text = if (voice.ready()) s("hello") else s("loading_model")
    }

    private fun setLang(l: String) {
        lang = l
        applyTtsLocale()
        cards.removeAllViews()
        refreshLabels()
    }

    override fun onInit(code: Int) { ttsReady = code == TextToSpeech.SUCCESS; applyTtsLocale() }

    private fun applyTtsLocale() {
        val t = tts ?: return
        if (!ttsReady) return
        val loc = if (lang == "hi") Locale("hi", "IN") else Locale("en", "IN")
        val r = t.setLanguage(loc)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED)
            t.setLanguage(if (lang == "hi") Locale("hi") else Locale.ENGLISH)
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
            refreshLabels(); status.text = s("tap_stop")
            ui.postDelayed({ if (voice.isRecording()) finishRecording() }, (Voice.MAX_SECONDS * 1000L) + 500)
        } else status.text = s("nothing_heard")
    }

    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(rc, p, r)
        if (rc == 7) {
            if (r.isNotEmpty() && r[0] == PackageManager.PERMISSION_GRANTED) onMic()
            else status.text = s("mic_denied")
        }
    }

    private fun finishRecording() {
        val audio = voice.stop()
        if (audio == null) { refreshLabels(); status.text = s("nothing_heard"); return }
        busy = true
        refreshLabels()
        status.text = s("thinking")
        progress.visibility = View.VISIBLE
        val l = lang
        Thread {
            val text = try { voice.transcribe(audio, l).trim() } catch (e: Throwable) { "" }
            ui.post { busy = false; progress.visibility = View.GONE; refreshLabels(); answer(text) }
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
        val v = LayoutInflater.from(this).inflate(R.layout.item_card, cards, false)
        v.findViewById<TextView>(R.id.title).text = o.title
        v.findViewById<TextView>(R.id.org).text = o.org + " · " + o.type
        v.findViewById<TextView>(R.id.who).text = s("who") + ": " + o.who
        v.findViewById<TextView>(R.id.deadline).text = s("deadline") + ": " + o.deadline
        v.findViewById<MaterialButton>(R.id.open).apply {
            text = s("open")
            setOnClickListener {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(o.link))) } catch (e: Exception) { toast(o.link) }
            }
        }
        v.findViewById<MaterialButton>(R.id.listen).apply {
            text = s("listen")
            setOnClickListener { speak(o.title + ". " + o.org + ". " + s("who") + ": " + o.who + ". " + s("deadline") + ": " + o.deadline) }
        }
        v.findViewById<MaterialButton>(R.id.share).apply {
            text = s("share")
            setOnClickListener {
                val i = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, o.title + " (" + o.org + ")\n" + s("deadline") + ": " + o.deadline + "\n" + o.link + "\n\n" + s("share_intro"))
                }
                startActivity(Intent.createChooser(i, s("share")))
            }
        }
        return v
    }

    private fun autoRefresh(manual: Boolean) {
        if (manual) { status.text = s("refreshing"); progress.visibility = View.VISIBLE }
        Thread {
            val ok = feed.refresh()
            ui.post {
                progress.visibility = View.GONE
                refreshLabels()
                if (manual) status.text = if (ok) s("refreshed") else s("offline_kept")
            }
        }.start()
    }

    private fun offerBetter() {
        if (voice.betterVoiceInstalled()) { toast(s("dl_on")); return }
        MaterialAlertDialogBuilder(this)
            .setTitle(s("dl_title"))
            .setMessage(s("dl_body") + "\n\n" + s("voice_offline"))
            .setPositiveButton(s("dl_yes")) { _, _ -> startDownload() }
            .setNegativeButton(s("dl_no"), null)
            .show()
    }

    private fun startDownload() {
        busy = true
        status.text = s("dl_progress") + " 0%"
        progress.visibility = View.VISIBLE
        Thread {
            val ok = voice.downloadBetter { p -> ui.post { status.text = s("dl_progress") + " " + p + "%" } }
            ui.post {
                busy = false; progress.visibility = View.GONE
                refreshLabels()
                toast(if (ok) s("dl_done") else s("dl_fail"))
            }
        }.start()
    }

    override fun onDestroy() { tts?.shutdown(); super.onDestroy() }
}
