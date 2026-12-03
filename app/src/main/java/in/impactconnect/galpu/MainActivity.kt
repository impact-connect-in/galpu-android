package `in`.impactconnect.galpu

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs
    private lateinit var feed: Feed
    private lateinit var voice: Voice
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var lang = "en"
    private var busy = false
    private var obPage = 0
    private var idleAnim: ObjectAnimator? = null
    private var birdAnim: ObjectAnimator? = null
    private val bookmarkButtons = ArrayList<Pair<String, MaterialButton>>()

    private lateinit var chatScroll: ScrollView
    private lateinit var chat: LinearLayout
    private lateinit var hero: View
    private lateinit var heroRing: View
    private lateinit var heroBird: View
    private lateinit var greeting: TextView
    private lateinit var tagline: TextView
    private lateinit var recentTitle: TextView
    private lateinit var recentChips: ChipGroup
    private lateinit var suggestions: ChipGroup
    private lateinit var listenStrip: View
    private lateinit var wave: WaveView
    private lateinit var listenLabel: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var typed: TextInputEditText
    private lateinit var typedLayout: TextInputLayout
    private lateinit var fab: FloatingActionButton
    private lateinit var heroMic: MaterialButton
    private lateinit var heroMicLabel: TextView
    private lateinit var typedRow: View
    private lateinit var btnKb: MaterialButton
    private lateinit var nav: BottomNavigationView
    private lateinit var paneAsk: View
    private lateinit var paneSaved: View
    private lateinit var paneSettings: View

    private fun s(k: String) = Strings.t(lang, k)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun <T : View> v(id: Int): T = findViewById(id)

    override fun attachBaseContext(base: Context) {
        val large = base.getSharedPreferences("galpu", MODE_PRIVATE).getBoolean("large", false)
        if (large) {
            val c = Configuration(base.resources.configuration)
            c.fontScale = c.fontScale * 1.2f
            super.attachBaseContext(base.createConfigurationContext(c))
        } else super.attachBaseContext(base)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this); lang = prefs.lang
        feed = Feed(this); voice = Voice(this)

        chatScroll = v(R.id.chatScroll); chat = v(R.id.chat); hero = v(R.id.hero)
        heroRing = v(R.id.heroRing); heroBird = v(R.id.heroBird)
        greeting = v(R.id.greeting); tagline = v(R.id.tagline)
        recentTitle = v(R.id.recentTitle); recentChips = v(R.id.recentChips); suggestions = v(R.id.suggestions)
        listenStrip = v(R.id.listenStrip); wave = v(R.id.wave); listenLabel = v(R.id.listenLabel)
        progress = v(R.id.progress); typed = v(R.id.typed); typedLayout = v(R.id.typedLayout)
        fab = v(R.id.fab); nav = v(R.id.nav)
        heroMic = v(R.id.heroMic); heroMicLabel = v(R.id.heroMicLabel); typedRow = v(R.id.typedRow); btnKb = v(R.id.btnKeyboard)
        paneAsk = v(R.id.paneAsk); paneSaved = v(R.id.paneSaved); paneSettings = v(R.id.paneSettings)

        heroMic.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); convoStart() }
        btnKb.setOnClickListener {
            val show = typedRow.visibility != View.VISIBLE
            typedRow.visibility = if (show) View.VISIBLE else View.GONE
            if (show) { typed.requestFocus(); (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(typed, 0) }
        }
        setHero(true)
        fab.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); onMic() }
        typed.setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_SEND) { submitTyped(); true } else false }
        typedLayout.setEndIconOnClickListener { submitTyped() }
        v<ImageButton>(R.id.btnRefresh).setOnClickListener { autoRefresh(true) }
        v<MaterialButton>(R.id.btnRefresh2).setOnClickListener { autoRefresh(true) }
        v<MaterialButton>(R.id.btnVoice).setOnClickListener { offerBetter() }
        v<MaterialButton>(R.id.btnClear).setOnClickListener {
            prefs.clearData(); refreshLabels(); snack(s("cleared"))
        }
        nav.setOnItemSelectedListener {
            showPane(when (it.itemId) { R.id.nav_saved -> 1; R.id.nav_settings -> 2; else -> 0 }); true
        }

        // settings toggles
        val setLang = v<MaterialButtonToggleGroup>(R.id.setLang)
        setLang.check(if (lang == "hi") R.id.sHi else R.id.sEn)
        setLang.addOnButtonCheckedListener { _, id, ok -> if (ok) changeLang(if (id == R.id.sHi) "hi" else "en") }
        val setSize = v<MaterialButtonToggleGroup>(R.id.setSize)
        setSize.check(if (prefs.large) R.id.szL else R.id.szN)
        setSize.addOnButtonCheckedListener { _, id, ok ->
            if (ok) { val l = id == R.id.szL; if (l != prefs.large) { prefs.large = l; recreate() } }
        }

        setupOnboarding()
        refreshLabels()
        tts = TextToSpeech(this, this)
        Thread {
            feed.load()
            ui.post { refreshLabels() }
            try { voice.loadModel() } catch (e: Throwable) { ui.post { snack("Voice engine error: ${e.message}") } }
            ui.post { refreshLabels() }
            if (feed.isStale()) autoRefresh(false)
        }.start()
    }

    override fun onResume() { super.onResume(); startIdle() }
    override fun onPause() { stopIdle(); convoStop(); super.onPause() }

    private fun snack(m: String) = Snackbar.make(v(R.id.nav), m, Snackbar.LENGTH_LONG).setAnchorView(v<View>(R.id.nav)).show()

    // ---------- labels ----------
    private fun refreshLabels() {
        val hi = lang == "hi"
        val hr = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        greeting.text = s(if (hr < 12) "g_m" else if (hr < 17) "g_a" else "g_e")
        listOf(Triple(R.id.tile1, "tile1", "tile1_q"), Triple(R.id.tile2, "tile2", "tile2_q"), Triple(R.id.tile3, "tile3", "tile3_q")).forEach { (id, k, q) ->
            v<MaterialButton>(id).apply { text = s(k); setOnClickListener { ask(s(q)) } }
        }
        tagline.text = s("tagline")
        val sp = if (hi) 1.25f else 1f
        tagline.setLineSpacing(0f, sp)
        typedLayout.hint = s("type_hint")
        typedLayout.setEndIconContentDescription(s("send_desc"))
        fab.contentDescription = if (voice.isRecording()) s("stop_desc") else s("mic_desc")
        heroMic.contentDescription = fab.contentDescription
        heroMicLabel.text = s(if (voice.isRecording()) "hero_label_on" else "hero_label")
        v<TextView>(R.id.tryT).text = s("try_t")
        btnKb.contentDescription = s("kb_desc")
        nav.menu.findItem(R.id.nav_ask).title = s("nav_ask")
        nav.menu.findItem(R.id.nav_saved).title = s("nav_saved")
        nav.menu.findItem(R.id.nav_settings).title = s("nav_settings")
        v<ImageButton>(R.id.btnRefresh).contentDescription = s("refresh_list")

        // hero chips
        val rec = prefs.recent()
        recentTitle.text = s("recent")
        recentTitle.visibility = if (rec.isEmpty()) View.GONE else View.VISIBLE
        recentChips.visibility = recentTitle.visibility
        recentChips.removeAllViews()
        rec.take(4).forEach { q -> recentChips.addView(askChip(q, R.drawable.ic_search)) }
        suggestions.removeAllViews()
        listOf("s1", "s2", "s3", "s4").forEach { k -> suggestions.addView(askChip(s(k), R.drawable.ic_mic)) }

        // saved pane
        v<TextView>(R.id.savedTitle).text = s("saved_title")
        v<TextView>(R.id.savedEmptyText).text = s("saved_empty")
        renderSaved()

        // settings pane
        v<TextView>(R.id.setLangT).text = s("set_lang")
        v<TextView>(R.id.setSizeT).text = s("set_text")
        v<MaterialButton>(R.id.szN).text = s("size_normal")
        v<MaterialButton>(R.id.szL).text = s("size_large")
        v<TextView>(R.id.setVoiceT).text = s("set_voice")
        v<TextView>(R.id.voiceState).text = if (voice.betterVoiceInstalled()) s("voice_base") else s("voice_small")
        v<MaterialButton>(R.id.btnVoice).text = s("voice_better")
        v<MaterialButton>(R.id.btnRefresh2).text = s("refresh_list")
        v<TextView>(R.id.updated).text = s("updated") + ": " + feed.updatedLabel + " · " + feed.items.size
        setupSms()
        v<TextView>(R.id.setDataT).text = s("set_data")
        v<MaterialButton>(R.id.btnClear).text = s("clear_hist")
        v<TextView>(R.id.aboutT).text = s("about")
        v<TextView>(R.id.aboutBody).text = s("about_body")
        v<TextView>(R.id.credit).text = s("credit")
        val vn = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "?" }
        v<TextView>(R.id.version).text = "v$vn"
        if (hi) {
            v<TextView>(R.id.aboutBody).setLineSpacing(0f, 1.25f)
        }
    }

    private fun askChip(label: String, icon: Int): Chip =
        Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
            text = label; setChipIconResource(icon); isChipIconVisible = true
            minHeight = dp(48)
            setOnClickListener { ask(label) }
        }

    private fun changeLang(l: String) {
        if (l == lang) return
        lang = l; prefs.lang = l
        applyTtsLocale()
        clearChat()
        refreshLabels()
    }

    // ---------- panes ----------
    private fun showPane(i: Int) {
        val panes = listOf(paneAsk, paneSaved, paneSettings)
        panes.forEachIndexed { idx, p ->
            if (idx == i) {
                if (p.visibility != View.VISIBLE) { p.alpha = 0f; p.visibility = View.VISIBLE; p.animate().alpha(1f).setDuration(180).start() }
            } else p.visibility = View.GONE
        }
        if (i == 1) renderSaved()
        if (i == 2) refreshLabels()
    }

    override fun onBackPressed() {
        if (v<View>(R.id.onboarding).visibility == View.VISIBLE) return
        if (nav.selectedItemId != R.id.nav_ask) nav.selectedItemId = R.id.nav_ask else super.onBackPressed()
    }

    // ---------- onboarding ----------
    private fun setupOnboarding() {
        val ob = v<View>(R.id.onboarding)
        if (prefs.onboarded) { ob.visibility = View.GONE; return }
        ob.visibility = View.VISIBLE
        val g = v<MaterialButtonToggleGroup>(R.id.obLang)
        g.check(if (lang == "hi") R.id.oHi else R.id.oEn)
        g.addOnButtonCheckedListener { _, id, ok ->
            if (ok) { lang = if (id == R.id.oHi) "hi" else "en"; prefs.lang = lang; applyTtsLocale(); renderOb(); refreshLabels() }
        }
        v<MaterialButton>(R.id.obNext).setOnClickListener {
            if (obPage < 2) { obPage++; renderOb(true) } else finishOnboarding()
        }
        v<MaterialButton>(R.id.obSkip).setOnClickListener { finishOnboarding() }
        renderOb()
    }

    private fun renderOb(animate: Boolean = false) {
        val k = "ob${obPage + 1}"
        val t = v<TextView>(R.id.obTitle); val b = v<TextView>(R.id.obBody)
        t.text = s(k + "_t"); b.text = s(k + "_b")
        b.setLineSpacing(0f, if (lang == "hi") 1.25f else 1f)
        v<MaterialButton>(R.id.obNext).text = if (obPage == 2) s("start") else s("next")
        v<MaterialButton>(R.id.obSkip).text = s("skip")
        val dots = v<LinearLayout>(R.id.obDots); dots.removeAllViews()
        for (i in 0 until 3) {
            val d = View(this)
            d.background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(if (i == obPage) themeColor(com.google.android.material.R.attr.colorPrimary) else themeColor(com.google.android.material.R.attr.colorOutlineVariant))
            }
            dots.addView(d, LinearLayout.LayoutParams(dp(if (i == obPage) 12 else 8), dp(if (i == obPage) 12 else 8)).apply { marginStart = dp(4); marginEnd = dp(4) })
        }
        if (animate) {
            val bird = v<View>(R.id.obBird)
            bird.translationY = dp(24).toFloat(); bird.alpha = 0f
            bird.animate().translationY(0f).alpha(1f).setDuration(280).start()
            t.alpha = 0f; b.alpha = 0f
            t.animate().alpha(1f).setDuration(280).start(); b.animate().alpha(1f).setDuration(280).start()
        }
    }

    private fun themeColor(attr: Int): Int {
        val tv = android.util.TypedValue(); theme.resolveAttribute(attr, tv, true); return tv.data
    }

    private fun finishOnboarding() {
        prefs.onboarded = true
        val ob = v<View>(R.id.onboarding)
        ob.animate().alpha(0f).setDuration(220).withEndAction { ob.visibility = View.GONE; ob.alpha = 1f }.start()
        v<MaterialButtonToggleGroup>(R.id.setLang).check(if (lang == "hi") R.id.sHi else R.id.sEn)
        refreshLabels()
    }

    // ---------- TTS ----------
    override fun onInit(code: Int) {
        ttsReady = code == TextToSpeech.SUCCESS; applyTtsLocale()
        tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { ui.post { if (convo && cState == 3) convoListen() } }
            @Deprecated("old") override fun onError(id: String?) { ui.post { if (convo && cState == 3) convoListen() } }
        })
    }

    private fun applyTtsLocale() {
        val t = tts ?: return
        if (!ttsReady) return
        val loc = if (lang == "hi") Locale("hi", "IN") else Locale("en", "IN")
        val r = t.setLanguage(loc)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED)
            t.setLanguage(if (lang == "hi") Locale("hi") else Locale.ENGLISH)
    }

    private fun speak(text: String): Boolean {
        val t = tts
        if (t == null || !ttsReady) { snack(s("no_tts")); return false }
        val avail = t.isLanguageAvailable(if (lang == "hi") Locale("hi", "IN") else Locale("en", "IN"))
        if (avail < TextToSpeech.LANG_AVAILABLE) { snack(s("no_tts")); return false }
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "galpu")
        return true
    }

    // ---------- hero + listening animation ----------
    private fun startIdle() {
        if (!motionOk() || idleAnim != null || hero.visibility != View.VISIBLE) return
        idleAnim = ObjectAnimator.ofFloat(heroRing, View.SCALE_X, 0.94f, 1.04f).apply {
            duration = 1800; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE
            addUpdateListener { heroRing.scaleY = heroRing.scaleX }
            start()
        }
    }

    private fun stopIdle() { idleAnim?.cancel(); idleAnim = null }

    private val levelTick = object : Runnable {
        override fun run() {
            if (!voice.isRecording()) return
            wave.push(voice.level)
            val sc = 1f + voice.level * 0.2f
            heroBird.scaleX = sc; heroBird.scaleY = sc
            ui.postDelayed(this, 80)
        }
    }

    private fun setListening(on: Boolean) {
        fab.setImageResource(if (on) R.drawable.ic_stop else R.drawable.ic_mic)
        heroMic.setIconResource(if (on) R.drawable.ic_stop else R.drawable.ic_mic)
        heroMic.contentDescription = if (on) s("stop_desc") else s("mic_desc")
        heroMicLabel.text = s(if (on) "hero_label_on" else "hero_label")
        fab.contentDescription = if (on) s("stop_desc") else s("mic_desc")
        if (on) {
            listenStrip.visibility = View.VISIBLE; wave.clear()
            listenLabel.text = "\uD83C\uDF99 " + s("tap_stop")
            listenLabel.announceForAccessibility(s("a_listening"))
            ui.post(levelTick)
        } else {
            listenStrip.visibility = View.GONE
            heroBird.scaleX = 1f; heroBird.scaleY = 1f
        }
    }

    // ---------- mic ----------
    private fun onMic() {
        if (busy) return
        if (!voice.ready()) { snack(s("loading_model")); return }
        if (voice.isRecording()) { finishRecording(); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7); return
        }
        tts?.stop()
        if (voice.start()) {
            setListening(true)
            ui.postDelayed({ if (voice.isRecording()) finishRecording() }, (Voice.MAX_SECONDS * 1000L) + 500)
        } else snack(s("nothing_heard"))
    }

    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(rc, p, r)
        if (rc == 9) {
            if (r.size >= 2 && r[0] == PackageManager.PERMISSION_GRANTED && r[1] == PackageManager.PERMISSION_GRANTED) confirmSms()
            else { snack(s("sms_denied")); setupSms() }
        }
        if (rc == 8) {
            if (r.isNotEmpty() && r[0] == PackageManager.PERMISSION_GRANTED) convoStart() else snack(s("mic_denied"))
        }
        if (rc == 7) {
            if (r.isNotEmpty() && r[0] == PackageManager.PERMISSION_GRANTED) onMic() else snack(s("mic_denied"))
        }
    }

    private fun finishRecording() {
        val audio = voice.stop()
        setListening(false)
        if (audio == null) { snack(s("nothing_heard")); return }
        busy = true
        val typing = addGalpu(null, typing = true)
        val l = lang
        Thread {
            val text = try { voice.transcribe(audio, l).trim() } catch (e: Throwable) { "" }
            ui.post {
                busy = false
                chat.removeView(typing)
                if (text.isBlank()) { snack(s("nothing_heard")); if (chat.childCount <= 1) setHero(true) }
                else ask(text, instant = true, voiceMsg = true)
            }
        }.start()
    }

    private fun submitTyped() {
        val q = typed.text.toString().trim()
        if (q.isEmpty()) return
        typed.setText("")
        ask(q)
    }

    // ---------- chat ----------
    private fun clearChat() {
        while (chat.childCount > 1) chat.removeViewAt(1)
        setHero(true)
        startIdle()
    }

    private fun setHero(on: Boolean) {
        hero.visibility = if (on) View.VISIBLE else View.GONE
        fab.visibility = if (on) View.GONE else View.VISIBLE
    }

    private fun motionOk() = android.provider.Settings.Global.getFloat(contentResolver,
        android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f

    private fun appear(view: View, delay: Long = 0) {
        if (!motionOk()) return
        view.alpha = 0f; view.translationY = dp(20).toFloat()
        view.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(260).start()
    }

    private fun addUser(text: String, voice: Boolean = false): View {
        val row = LayoutInflater.from(this).inflate(R.layout.bubble_user, chat, false)
        row.findViewById<TextView>(R.id.text).text = text
        if (voice) { row.findViewById<View>(R.id.voiceBars).visibility = View.VISIBLE; row.contentDescription = s("voice_msg") + ": " + text }
        if (lang == "hi") row.findViewById<TextView>(R.id.text).setLineSpacing(0f, 1.2f)
        chat.addView(row); appear(row)
        return row
    }

    private fun addGalpu(text: String?, typing: Boolean = false): View {
        stopIdle(); setHero(false)
        val row = LayoutInflater.from(this).inflate(R.layout.bubble_galpu, chat, false)
        val tv = row.findViewById<TextView>(R.id.text)
        if (typing) { tv.visibility = View.GONE; row.findViewById<View>(R.id.dots).visibility = View.VISIBLE }
        else { tv.text = text; if (lang == "hi") tv.setLineSpacing(0f, 1.2f) }
        chat.addView(row); appear(row)
        scrollToBottom()
        return row
    }

    private fun scrollToBottom() { chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) } }

    private fun ask(text: String, instant: Boolean = false, voiceMsg: Boolean = false) {
        stopIdle(); setHero(false)
        nav.selectedItemId = R.id.nav_ask
        tts?.stop()
        addUser(text, voiceMsg)
        prefs.addRecent(text)
        val typing = addGalpu(null, typing = true)
        scrollToBottom()
        ui.postDelayed({
            chat.removeView(typing)
            reply(text)
            refreshLabels()
        }, if (instant) 350L else 600L)
    }

    // ---------- dialog memory ----------
    private var lastQ: Matcher.Query? = null
    private var lastRanked: List<Opp> = emptyList()
    private var lastOffset = 0
    private var lastTop: Opp? = null
    private var lastSpoken = ""

    private fun has(t: String, vararg ws: String) = ws.any { t.contains(it) }

    private fun reply(text: String) { val sp = respond(text); speak(sp) }

    /** Builds the chat rows and returns the sentence to speak. Follow-ups use the last turns. */
    private fun respond(text: String): String {
        val t = " " + text.lowercase().trim() + " "
        val words = t.trim().split(Regex("\\s+")).size
        val q0 = Matcher.extract(text)
        val short = words <= 6
        fun say(msg: String): String { addGalpu(msg); lastSpoken = msg; return msg }
        if (short && has(t, " stop ", " bye ", "that's all", "thank", "बस", "धन्यवाद", "बंद")) {
            if (convo) ui.postDelayed({ convoStop() }, 2500)
            return say(s("c_bye"))
        }
        if (short && !q0.hasSignal()) {
            val o = lastTop
            if (has(t, "repeat", "again", "फिर से", "दोबारा", "दोहराओ")) {
                return if (lastSpoken.isEmpty()) say(s("c_again")) else { addGalpu(lastSpoken); lastSpoken }
            }
            if (has(t, "deadline", "last date", "close", "when", "कब", "आख़िरी", "आखिरी", "तारीख")) {
                if (o == null) return say(s("c_nolast"))
                return say(String.format(s("c_deadline"), o.title, o.deadline))
            }
            if (has(t, "who can", "eligib", "who is", "कौन", "पात्र")) {
                if (o == null) return say(s("c_nolast"))
                return say(String.format(s("c_who"), o.title, o.who.ifEmpty { s("see_page") }))
            }
            if (has(t, "open", "link", "apply", "खोल", "आवेदन")) {
                if (o == null) return say(s("c_nolast"))
                openLink(o); return say(s("c_opened"))
            }
            if (has(t, "save", "bookmark", "सेव")) {
                if (o == null) return say(s("c_nolast"))
                if (!prefs.isSaved(o.link)) toggleSave(o)
                return say(s("c_saved"))
            }
            if (has(t, "more", "next", "another", "और ", "अगला", "आगे")) {
                val q = lastQ ?: return say(s("c_nolast"))
                lastOffset += 3
                val page = lastRanked.drop(lastOffset).take(3)
                if (page.isEmpty()) { lastOffset -= 3; return say(s("c_nomore")) }
                return showResults(q, page, true)
            }
        }
        val q = if (short && lastQ != null && q0.hasSignal()) Matcher.merge(lastQ, q0) else q0
        if (!q.hasSignal()) {
            val row = addGalpu(s("no_match"))
            val holder = row.findViewById<ChipGroup>(R.id.chipsHolder)
            holder.visibility = View.VISIBLE
            listOf("s1", "s2", "s3", "s4").forEach { k -> holder.addView(askChip(s(k), R.drawable.ic_search)) }
            lastSpoken = s("no_match"); return lastSpoken
        }
        lastRanked = Matcher.rank(q, feed.items); lastOffset = 0; lastQ = q
        return showResults(q, lastRanked.take(3), false)
    }

    private fun showResults(q: Matcher.Query, top: List<Opp>, more: Boolean): String {
        val d = Strings.describe(lang, q)
        val line = if (d.isEmpty()) String.format(s("found_any"), top.size) else String.format(s("found"), top.size, d)
        val row = addGalpu(line)
        row.announceForAccessibility(String.format(s("a_found"), top.size))
        val holder = row.findViewById<LinearLayout>(R.id.cardsHolder)
        top.forEachIndexed { i, o ->
            val c = card(o, holder)
            holder.addView(c); appear(c, 120L * (i + 1))
        }
        val o = top[0]; lastTop = o
        val sp = line + " " + s("spoken_top") + ": " + o.title + ". " + o.org + ". " + s("deadline") + ": " + o.deadline + ". " + s("c_follow")
        lastSpoken = sp
        chatScroll.post { chatScroll.smoothScrollTo(0, row.top) }
        return sp
    }

    // ---------- SMS reply helper (optional, off by default) ----------
    private var smsWiring = false
    private fun setupSms() {
        v<TextView>(R.id.smsT).text = s("sms_t")
        val sw = v<com.google.android.material.materialswitch.MaterialSwitch>(R.id.smsSwitch)
        sw.text = s("sms_sw"); v<TextView>(R.id.smsInfo).text = s("sms_info")
        v<TextView>(R.id.smsCapT).text = s("sms_cap"); v<TextView>(R.id.smsLogT).text = s("sms_log")
        v<MaterialButton>(R.id.smsPrev).text = s("sms_prev"); v<MaterialButton>(R.id.smsClear).text = s("sms_clear")
        val on = SmsAuto.enabled(this)
        sw.setOnCheckedChangeListener(null); sw.isChecked = on
        v<View>(R.id.smsBox).visibility = if (on) View.VISIBLE else View.GONE
        v<TextView>(R.id.smsCap).text = SmsAuto.cap(this).toString()
        v<TextView>(R.id.smsToday).text = String.format(s("sms_today"), SmsAuto.usedToday(this), SmsAuto.cap(this))
        val lg = SmsAuto.log(this).take(12)
        v<TextView>(R.id.smsLog).text = if (lg.isEmpty()) s("sms_log_empty") else lg.joinToString("\n")
        sw.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                if (checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED &&
                    checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED) confirmSms()
                else requestPermissions(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS), 9)
            } else { SmsAuto.setEnabled(this, false); setupSms() }
        }
        if (!smsWiring) {
            smsWiring = true
            v<MaterialButton>(R.id.smsMinus).setOnClickListener { SmsAuto.setCap(this, SmsAuto.cap(this) - 10); setupSms() }
            v<MaterialButton>(R.id.smsPlus).setOnClickListener { SmsAuto.setCap(this, SmsAuto.cap(this) + 10); setupSms() }
            v<MaterialButton>(R.id.smsClear).setOnClickListener { SmsAuto.clearLog(this); setupSms() }
            v<MaterialButton>(R.id.smsPrev).setOnClickListener { previewSms() }
        }
    }

    private fun confirmSms() {
        MaterialAlertDialogBuilder(this).setTitle(s("sms_confirm_t")).setMessage(s("sms_confirm"))
            .setPositiveButton(s("sms_yes")) { _, _ -> SmsAuto.setEnabled(this, true); setupSms() }
            .setNegativeButton(s("sms_no")) { _, _ -> setupSms() }
            .setOnCancelListener { setupSms() }.show()
    }

    /** Shows what would be answered. Sends nothing. */
    private fun previewSms() {
        val input = android.widget.EditText(this).apply { hint = s("sms_prev_hint"); setPadding(dp(24), dp(16), dp(24), dp(16)) }
        MaterialAlertDialogBuilder(this).setTitle(s("sms_prev")).setView(input)
            .setPositiveButton("OK") { _, _ ->
                val r = SmsAuto.compose(this, input.text.toString())
                MaterialAlertDialogBuilder(this).setMessage(r ?: s("sms_none")).setPositiveButton("OK", null).show()
            }.setNegativeButton(s("sms_no"), null).show()
    }

    // ---------- conversation mode ----------
    private var convo = false
    private var cState = 0 // 0 idle, 1 listening, 2 thinking, 3 speaking
    private var cMisses = 0
    private var heard = false
    private var silentSince = 0L
    private var listenStart = 0L
    private var convoAnim: ObjectAnimator? = null

    private fun convoSetStatus(k: String) {
        v<TextView>(R.id.convoStatus).text = s(k)
        v<TextView>(R.id.convoHint).text = s("c_hint")
        v<View>(R.id.convoClose).contentDescription = s("c_close")
    }

    private fun convoStart() {
        if (!voice.ready()) { snack(s("loading_model")); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 8); return
        }
        convo = true; cMisses = 0
        v<View>(R.id.convoView).visibility = View.VISIBLE
        v<TextView>(R.id.convoUser).text = ""; v<TextView>(R.id.convoAnswer).text = ""
        v<View>(R.id.convoClose).setOnClickListener { convoStop() }
        v<View>(R.id.convoOrb).setOnClickListener {
            when (cState) {
                3 -> { tts?.stop(); convoListen() }
                1 -> convoFinish()
            }
        }
        if (motionOk()) {
            val ring = v<View>(R.id.convoRing)
            convoAnim = ObjectAnimator.ofFloat(ring, View.SCALE_X, 0.94f, 1.04f).apply {
                duration = 1500; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE
                addUpdateListener { ring.scaleY = ring.scaleX }; start()
            }
        }
        convoListen()
    }

    private fun convoStop() {
        if (!convo) return
        convo = false; cState = 0
        tts?.stop()
        if (voice.isRecording()) voice.stop()
        convoAnim?.cancel(); convoAnim = null
        v<View>(R.id.convoView).visibility = View.GONE
        refreshLabels(); scrollToBottom()
    }

    private fun convoListen() {
        if (!convo) return
        tts?.stop()
        if (!voice.start()) { convoStop(); snack(s("nothing_heard")); return }
        cState = 1; heard = false; silentSince = 0L; listenStart = System.currentTimeMillis()
        convoSetStatus("c_listening")
        v<WaveView>(R.id.convoWave).clear()
        ui.post(convoTick)
    }

    private val convoTick = object : Runnable {
        override fun run() {
            if (!convo || cState != 1) return
            val now = System.currentTimeMillis()
            val lv = voice.level
            v<WaveView>(R.id.convoWave).push(lv)
            val sc = 1f + lv * 0.25f
            v<View>(R.id.convoBird).apply { scaleX = sc; scaleY = sc }
            if (lv > 0.15f) { heard = true; silentSince = 0L }
            else if (heard) {
                if (silentSince == 0L) silentSince = now
                else if (now - silentSince > 1400) { convoFinish(); return }
            }
            if (!voice.isRecording()) { convoFinish(); return }
            if (!heard && now - listenStart > 9000) {
                voice.stop(); cMisses++
                if (cMisses >= 2) { convoStop(); snack(s("nothing_heard")) } else convoListen()
                return
            }
            ui.postDelayed(this, 80)
        }
    }

    private fun convoFinish() {
        if (cState != 1) return
        cState = 2; convoSetStatus("c_thinking")
        v<View>(R.id.convoBird).apply { scaleX = 1f; scaleY = 1f }
        val audio = voice.stop()
        if (audio == null) { cMisses++; if (cMisses >= 2) { convoStop(); snack(s("nothing_heard")) } else convoListen(); return }
        val l = lang
        Thread {
            val text = try { voice.transcribe(audio, l).trim() } catch (e: Throwable) { "" }
            ui.post {
                if (!convo) return@post
                if (text.isBlank()) {
                    cMisses++
                    if (cMisses >= 2) { convoStop(); snack(s("nothing_heard")) } else convoListen()
                    return@post
                }
                cMisses = 0
                v<TextView>(R.id.convoUser).text = text
                setHero(false); stopIdle()
                addUser(text, true); prefs.addRecent(text)
                val sp = respond(text)
                v<TextView>(R.id.convoAnswer).text = sp
                if (convo) {
                    cState = 3; convoSetStatus("c_speaking")
                    if (!speak(sp)) ui.postDelayed({ if (convo && cState == 3) convoListen() }, 900)
                }
            }
        }.start()
    }

    // ---------- cards ----------
    private fun shortDeadline(d: String): Pair<String, String> {
        if (d.startsWith("closes ")) return Pair(s("closes") + " " + d.removePrefix("closes "), "")
        if (d.startsWith("No closing")) return Pair(s("no_date"), d)
        if (d.length <= 24) return Pair(d, "")
        return Pair(s("see_page"), d)
    }

    private fun chip(text: String, icon: Int): Chip =
        Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
            this.text = text; setChipIconResource(icon); isChipIconVisible = true
            isClickable = false; isCheckable = false; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }

    private fun fillChips(g: ChipGroup, o: Opp) {
        val (dl, _) = shortDeadline(o.deadline)
        if (o.type.isNotEmpty()) g.addView(chip(o.type.take(28), R.drawable.ic_label))
        if (o.place.isNotEmpty()) g.addView(chip(o.place.take(24), R.drawable.ic_place))
        g.addView(chip(dl, R.drawable.ic_event))
    }

    private fun openLink(o: Opp) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(o.link))) } catch (e: Exception) { snack(o.link) }
    }

    private fun shareOpp(o: Opp) {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, o.title + " (" + o.org + ")\n" + s("deadline") + ": " + o.deadline + "\n" + o.link + "\n\n" + s("share_intro"))
        }
        startActivity(Intent.createChooser(i, s("share")))
    }

    private fun listenOpp(o: Opp) =
        speak(o.title + ". " + o.org + ". " + s("who") + ": " + o.who + ". " + s("deadline") + ": " + o.deadline)

    private fun bookmarkIcon(btn: MaterialButton, saved: Boolean) {
        btn.setIconResource(if (saved) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border)
        btn.contentDescription = if (saved) s("unsave") else s("save")
    }

    private fun refreshBookmarks() {
        bookmarkButtons.removeAll { !it.second.isAttachedToWindow }
        val saved = prefs.saved().map { it.link }.toSet()
        bookmarkButtons.forEach { bookmarkIcon(it.second, it.first in saved) }
    }

    private fun toggleSave(o: Opp) {
        val now = prefs.toggleSaved(o)
        snack(if (now) s("saved_added") else s("saved_removed"))
        refreshBookmarks()
        if (paneSaved.visibility == View.VISIBLE) renderSaved()
    }

    private fun daysLeft(o: Opp): Int? {
        if (o.closes.isEmpty()) return null
        return try {
            val f = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            val c = f.parse(o.closes)!!.time; val t = f.parse(f.format(java.util.Date()))!!.time
            ((c - t) / 86400000L).toInt().takeIf { it >= 0 }
        } catch (e: Exception) { null }
    }

    /** Honest badge: only when the feed gave a real closing date for an India-scope item. */
    private fun fitText(o: Opp): String? {
        if (o.closes.isEmpty() || o.place.isEmpty()) return null
        val d = daysLeft(o) ?: return null
        return when (d) { 0 -> s("badge_0"); 1 -> s("badge_1"); else -> String.format(s("badge_days"), d) }
    }

    private fun trustText() = String.format(s("trust"), feed.updatedLabel)

    private fun card(o: Opp, parent: ViewGroup): View {
        val c = LayoutInflater.from(this).inflate(R.layout.item_card, parent, false)
        c.findViewById<TextView>(R.id.org).text = o.org
        c.findViewById<TextView>(R.id.title).text = o.title
        fillChips(c.findViewById(R.id.chips), o)
        c.findViewById<TextView>(R.id.fit).apply { val t = fitText(o); if (t != null) { text = t; visibility = View.VISIBLE } }
        c.findViewById<TextView>(R.id.trust).text = trustText()
        c.findViewById<TextView>(R.id.who).text = o.who
        c.findViewById<MaterialButton>(R.id.open).apply { text = s("open"); setOnClickListener { openLink(o) } }
        c.findViewById<MaterialButton>(R.id.listen).apply { contentDescription = s("listen"); setOnClickListener { listenOpp(o) } }
        c.findViewById<MaterialButton>(R.id.share).apply { contentDescription = s("share"); setOnClickListener { shareOpp(o) } }
        c.findViewById<MaterialButton>(R.id.bookmark).apply {
            bookmarkIcon(this, prefs.isSaved(o.link)); bookmarkButtons.add(Pair(o.link, this))
            setOnClickListener { toggleSave(o) }
        }
        c.setOnClickListener { showSheet(o) }
        return c
    }

    private fun renderSaved() {
        val list = v<LinearLayout>(R.id.savedList)
        list.removeAllViews()
        val saved = prefs.saved()
        v<View>(R.id.savedEmpty).visibility = if (saved.isEmpty()) View.VISIBLE else View.GONE
        saved.forEach { list.addView(card(it, list)) }
    }

    // ---------- bottom sheet ----------
    private fun showSheet(o: Opp) {
        val dlg = BottomSheetDialog(this)
        val sh = LayoutInflater.from(this).inflate(R.layout.sheet_detail, null)
        sh.findViewById<TextView>(R.id.dOrg).text = o.org
        sh.findViewById<TextView>(R.id.dTitle).text = o.title
        fillChips(sh.findViewById(R.id.dChips), o)
        sh.findViewById<TextView>(R.id.dFit).apply { val t = fitText(o); if (t != null) { text = t; visibility = View.VISIBLE } }
        sh.findViewById<TextView>(R.id.sT1).text = s("st_type"); sh.findViewById<TextView>(R.id.sV1).text = o.type.ifEmpty { "-" }
        sh.findViewById<TextView>(R.id.sT2).text = s("st_close"); sh.findViewById<TextView>(R.id.sV2).text = shortDeadline(o.deadline).first.removePrefix(s("closes") + " ").ifEmpty { "-" }
        sh.findViewById<TextView>(R.id.sT3).text = s("st_where"); sh.findViewById<TextView>(R.id.sV3).text = o.place.ifEmpty { "-" }
        sh.findViewById<TextView>(R.id.dWhyT).text = s("why_title")
        val why = ArrayList<String>()
        if (o.place.isNotEmpty() && o.closes.isNotEmpty()) why.add(s("why_india"))
        why.add(s("why_official"))
        if (o.closes.isNotEmpty()) why.add(String.format(s("why_open"), o.closes))
        why.add(s("why_check"))
        sh.findViewById<TextView>(R.id.dWhy).text = why.joinToString("\n")
        sh.findViewById<TextView>(R.id.dTrust).text = trustText()
        sh.findViewById<TextView>(R.id.dWhoT).text = s("who")
        sh.findViewById<TextView>(R.id.dWho).text = o.who
        sh.findViewById<TextView>(R.id.dDlT).text = s("deadline")
        sh.findViewById<TextView>(R.id.dDl).text = o.deadline
        sh.findViewById<TextView>(R.id.dHowT).text = s("how_title")
        val steps = sh.findViewById<TextView>(R.id.dSteps)
        steps.text = "1. " + s("step1") + "\n2. " + s("step2") + "\n3. " + s("step3") + "\n4. " + s("step4")
        if (lang == "hi") steps.setLineSpacing(0f, 1.3f)
        sh.findViewById<MaterialButton>(R.id.dOpen).apply { text = s("open"); setOnClickListener { openLink(o) } }
        sh.findViewById<MaterialButton>(R.id.dListen).apply { text = s("listen"); setOnClickListener { listenOpp(o) } }
        sh.findViewById<MaterialButton>(R.id.dShare).apply { text = s("share"); setOnClickListener { shareOpp(o) } }
        val save = sh.findViewById<MaterialButton>(R.id.dSave)
        fun upd() {
            val sv = prefs.isSaved(o.link)
            save.text = if (sv) s("unsave") else s("save")
            save.setIconResource(if (sv) R.drawable.ic_bookmark else R.drawable.ic_bookmark_border)
        }
        upd()
        save.setOnClickListener { toggleSave(o); upd() }
        dlg.setContentView(sh)
        dlg.show()
    }

    // ---------- feed + voice model ----------
    private fun autoRefresh(manual: Boolean) {
        if (manual) progress.visibility = View.VISIBLE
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
        progress.visibility = View.VISIBLE
        snack(s("dl_progress"))
        Thread {
            val ok = voice.downloadBetter { }
            ui.post {
                busy = false; progress.visibility = View.GONE
                refreshLabels()
                snack(if (ok) s("dl_done") else s("dl_fail"))
            }
        }.start()
    }

    override fun onDestroy() { tts?.shutdown(); super.onDestroy() }
}
