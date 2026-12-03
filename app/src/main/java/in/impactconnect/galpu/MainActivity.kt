package `in`.impactconnect.galpu

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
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
    private var pulseAnim: ObjectAnimator? = null

    private lateinit var status: TextView
    private lateinit var greeting: TextView
    private lateinit var tagline: TextView
    private lateinit var updated: TextView
    private lateinit var credit: TextView
    private lateinit var matchesTitle: TextView
    private lateinit var fab: ExtendedFloatingActionButton
    private lateinit var typed: TextInputEditText
    private lateinit var typedLayout: TextInputLayout
    private lateinit var cards: LinearLayout
    private lateinit var scroll: NestedScrollView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var suggestions: ChipGroup
    private lateinit var wave: WaveView
    private lateinit var pulse: View
    private lateinit var bird: View
    private lateinit var toggle: MaterialButtonToggleGroup

    private fun s(k: String) = Strings.t(lang, k)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContentView(R.layout.activity_main)
        feed = Feed(this); voice = Voice(this)

        status = findViewById(R.id.status); greeting = findViewById(R.id.greeting)
        tagline = findViewById(R.id.tagline); updated = findViewById(R.id.updated)
        credit = findViewById(R.id.credit); matchesTitle = findViewById(R.id.matchesTitle)
        fab = findViewById(R.id.fab); typed = findViewById(R.id.typed)
        typedLayout = findViewById(R.id.typedLayout); cards = findViewById(R.id.cards)
        scroll = findViewById(R.id.scroll); progress = findViewById(R.id.progress)
        suggestions = findViewById(R.id.suggestions); wave = findViewById(R.id.wave)
        pulse = findViewById(R.id.pulse); bird = findViewById(R.id.bird)
        toggle = findViewById(R.id.langToggle)

        toggle.check(R.id.btnEn)
        toggle.addOnButtonCheckedListener { _, id, checked ->
            if (checked) setLang(if (id == R.id.btnHi) "hi" else "en")
        }
        findViewById<ImageButton>(R.id.btnRefresh).setOnClickListener { autoRefresh(true) }
        findViewById<ImageButton>(R.id.btnVoice).setOnClickListener { offerBetter() }
        fab.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); onMic() }
        typed.setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_SEARCH) { submitTyped(); true } else false }
        typedLayout.setEndIconOnClickListener { submitTyped() }

        refreshLabels()
        status.text = s("loading_model")
        tts = TextToSpeech(this, this)
        Thread {
            feed.load()
            ui.post { refreshLabels() }
            try { voice.loadModel() } catch (e: Throwable) { ui.post { snack("Voice engine error: ${e.message}") } }
            ui.post { refreshLabels() }
            if (feed.isStale()) autoRefresh(false)
        }.start()
    }

    private fun snack(m: String) = Snackbar.make(findViewById(R.id.scroll), m, Snackbar.LENGTH_LONG).setAnchorView(fab).show()

    private fun refreshLabels() {
        val hi = lang == "hi"
        greeting.text = s("greeting")
        tagline.text = s("tagline")
        tagline.setLineSpacing(0f, if (hi) 1.2f else 1f)
        status.setLineSpacing(0f, if (hi) 1.25f else 1f)
        status.textSize = if (hi) 18f else 16f
        typedLayout.hint = s("type_hint")
        typedLayout.setEndIconContentDescription(s("search"))
        updated.text = s("updated") + ": " + feed.updatedLabel + " · " + feed.items.size
        credit.text = s("credit")
        val vn = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "?" }
        findViewById<TextView>(R.id.version).text = "v$vn (Material 3 UI)"
        findViewById<ImageButton>(R.id.btnRefresh).contentDescription = s("refresh")
        findViewById<ImageButton>(R.id.btnVoice).contentDescription = s("voice_better")
        matchesTitle.text = s("matches")
        if (voice.isRecording()) { fab.text = s("send"); fab.setIconResource(R.drawable.ic_stop) }
        else { fab.text = s("speak"); fab.setIconResource(R.drawable.ic_mic) }
        suggestions.removeAllViews()
        for (k in listOf("s1", "s2", "s3", "s4")) {
            val label = s(k)
            suggestions.addView(Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
                text = label
                setChipIconResource(R.drawable.ic_search)
                isChipIconVisible = true
                minHeight = (48 * resources.displayMetrics.density).toInt()
                setOnClickListener { typed.setText(label); answer(label) }
            })
        }
        if (!busy && !voice.isRecording() && cards.childCount == 0) status.text = if (voice.ready()) s("hello") else s("loading_model")
    }

    private fun setLang(l: String) {
        lang = l
        applyTtsLocale()
        cards.removeAllViews(); matchesTitle.visibility = View.GONE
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
        if (t == null || !ttsReady) { snack(s("no_tts")); return }
        val avail = t.isLanguageAvailable(if (lang == "hi") Locale("hi", "IN") else Locale("en", "IN"))
        if (avail < TextToSpeech.LANG_AVAILABLE) { snack(s("no_tts")); return }
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "galpu")
    }

    // ---- listening state: bird pulse + live waveform ----
    private val levelTick = object : Runnable {
        override fun run() {
            if (!voice.isRecording()) return
            wave.push(voice.level)
            pulse.scaleX = 1f + voice.level * 0.25f; pulse.scaleY = pulse.scaleX
            ui.postDelayed(this, 80)
        }
    }

    private fun setListening(on: Boolean) {
        if (on) {
            wave.visibility = View.VISIBLE; wave.clear()
            pulse.alpha = 1f
            pulseAnim = ObjectAnimator.ofFloat(bird, View.SCALE_X, 1f, 1.06f).apply {
                duration = 600; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener { bird.scaleY = bird.scaleX }
                start()
            }
            ui.post(levelTick)
        } else {
            pulseAnim?.cancel(); bird.scaleX = 1f; bird.scaleY = 1f
            pulse.alpha = 0f; pulse.scaleX = 1f; pulse.scaleY = 1f
            wave.visibility = View.GONE
        }
    }

    private fun onMic() {
        if (busy) return
        if (!voice.ready()) { status.text = s("loading_model"); return }
        if (voice.isRecording()) { finishRecording(); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7); return
        }
        tts?.stop()
        if (voice.start()) {
            refreshLabels(); status.text = s("tap_stop")
            setListening(true)
            ui.postDelayed({ if (voice.isRecording()) finishRecording() }, (Voice.MAX_SECONDS * 1000L) + 500)
        } else status.text = s("nothing_heard")
    }

    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(rc, p, r)
        if (rc == 7) {
            if (r.isNotEmpty() && r[0] == PackageManager.PERMISSION_GRANTED) onMic()
            else { status.text = s("mic_denied"); snack(s("mic_denied")) }
        }
    }

    private fun finishRecording() {
        val audio = voice.stop()
        setListening(false)
        if (audio == null) { refreshLabels(); status.text = s("nothing_heard"); snack(s("nothing_heard")); return }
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
        matchesTitle.visibility = View.GONE
        if (text.isBlank()) { status.text = s("nothing_heard"); snack(s("nothing_heard")); return }
        val (_, top) = Matcher.top(text, feed.items)
        if (top.isEmpty()) {
            status.text = s("you_said") + ": \"" + text + "\""
            cards.addView(emptyState())
            speak(s("no_match"))
            return
        }
        status.text = s("you_said") + ": \"" + text + "\""
        matchesTitle.visibility = View.VISIBLE
        top.forEach { cards.addView(card(it)) }
        val o = top[0]
        speak(s("opener") + " " + s("spoken_top") + ": " + o.title + ". " + o.org + ". " + s("deadline") + ": " + o.deadline + ". " + s("spoken_rest"))
        scroll.post { scroll.smoothScrollTo(0, matchesTitle.top - 16) }
    }

    private fun emptyState(): View {
        val v = LayoutInflater.from(this).inflate(R.layout.item_empty, cards, false)
        v.findViewById<TextView>(R.id.emptyTitle).text = s("empty_title")
        v.findViewById<TextView>(R.id.emptyBody).text = s("no_match")
        return v
    }

    private fun shortDeadline(d: String): Pair<String, String> {
        if (d.startsWith("closes ")) return Pair(s("closes") + " " + d.removePrefix("closes "), "")
        if (d.startsWith("No closing")) return Pair(s("no_date"), d)
        if (d.length <= 24) return Pair(d, "")
        return Pair(s("see_page"), d)
    }

    private fun chip(text: String, icon: Int): Chip =
        Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
            this.text = text; setChipIconResource(icon); isChipIconVisible = true
            isClickable = false; isCheckable = false; maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }

    private fun card(o: Opp): View {
        val v = LayoutInflater.from(this).inflate(R.layout.item_card, cards, false)
        v.findViewById<TextView>(R.id.org).text = o.org
        v.findViewById<TextView>(R.id.title).text = o.title
        val (dl, note) = shortDeadline(o.deadline)
        val chips = v.findViewById<ChipGroup>(R.id.chips)
        if (o.type.isNotEmpty()) chips.addView(chip(o.type.take(28), R.drawable.ic_label))
        if (o.place.isNotEmpty()) chips.addView(chip(o.place.take(24), R.drawable.ic_place))
        chips.addView(chip(dl, R.drawable.ic_event))
        v.findViewById<TextView>(R.id.who).text = o.who
        v.findViewById<TextView>(R.id.note).apply { if (note.isNotEmpty()) { text = note; visibility = View.VISIBLE } }
        v.findViewById<MaterialButton>(R.id.open).apply {
            text = s("open")
            setOnClickListener {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(o.link))) } catch (e: Exception) { snack(o.link) }
            }
        }
        v.findViewById<MaterialButton>(R.id.listen).apply {
            contentDescription = s("listen")
            setOnClickListener { speak(o.title + ". " + o.org + ". " + s("who") + ": " + o.who + ". " + s("deadline") + ": " + o.deadline) }
        }
        v.findViewById<MaterialButton>(R.id.share).apply {
            contentDescription = s("share")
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
        if (manual) { progress.visibility = View.VISIBLE }
        Thread {
            val ok = feed.refresh()
            ui.post {
                progress.visibility = View.GONE
                refreshLabels()
                if (manual) snack(if (ok) s("refreshed") else s("offline_kept"))
            }
        }.start()
    }

    private fun offerBetter() {
        if (voice.betterVoiceInstalled()) { snack(s("dl_on")); return }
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
                snack(if (ok) s("dl_done") else s("dl_fail"))
            }
        }.start()
    }

    override fun onDestroy() { tts?.shutdown(); super.onDestroy() }
}
