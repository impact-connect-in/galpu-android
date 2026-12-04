package `in`.impactconnect.galpu

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telephony.SubscriptionManager
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** TEST ONLY screen for Galpu Line: SIM choice, dry run or real answering, privacy switches, call history. */
class LineActivity : Activity() {
    private val green = Color.parseColor("#0E6B45")
    private lateinit var logView: TextView
    private lateinit var histView: TextView
    private lateinit var countView: TextView
    private lateinit var toggle: Button
    private lateinit var simView: TextView
    private lateinit var modeView: TextView
    private lateinit var prefs: Prefs
    private lateinit var calls: CallLog
    private val h = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            val f = LineService.logFile(this@LineActivity)
            logView.text = if (f.exists()) f.readLines().takeLast(25).joinToString("\n") else "(no log yet)"
            histView.text = calls.lines().joinToString("\n").ifEmpty { "(no calls yet)" }
            countView.text = calls.counts()
            toggle.text = if (LineService.running) "Stop Line" else "Start Line"
            modeView.text = if (prefs.lineReal) "Mode: REAL answering" else "Mode: DRY RUN (answers nothing)"
            h.postDelayed(this, 1500)
        }
    }

    private fun perms() = arrayListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS)
        .also { if (Build.VERSION.SDK_INT >= 33) it.add(Manifest.permission.POST_NOTIFICATIONS) }
        .also { if (Build.VERSION.SDK_INT >= 26) it.add(Manifest.permission.READ_PHONE_NUMBERS) }

    private fun granted() = perms().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    @Suppress("MissingPermission", "DEPRECATION")
    private fun pickSim() {
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) { requestPermissions(perms().toTypedArray(), 1); return }
        val subs = try { SubscriptionManager.from(this).activeSubscriptionInfoList } catch (e: Throwable) { null }
        if (subs.isNullOrEmpty()) { simView.text = "No SIM found, or Android did not allow reading SIMs."; return }
        val sm = SubscriptionManager.from(this)
        val items = subs.map { s ->
            val num = try { if (Build.VERSION.SDK_INT >= 33) sm.getPhoneNumber(s.subscriptionId) else s.number } catch (_: Throwable) { "" } ?: ""
            val shown = if (num.isBlank()) "number not shown by this phone" else num
            Triple(s.subscriptionId, "Slot ${s.simSlotIndex + 1}: ${s.carrierName}, $shown", num)
        }
        val auto = items.filter { it.third.filter { c -> c.isDigit() }.endsWith("9124554306") }
        if (auto.size == 1) { save(auto[0].first, auto[0].second + " (matched 91245 54306)"); return }
        AlertDialog.Builder(this).setTitle("Which SIM is 91245 54306?")
            .setItems(items.map { it.second }.toTypedArray()) { _, i -> save(items[i].first, items[i].second + " (chosen by you)") }
            .setNegativeButton("Cancel", null).show()
    }

    private fun save(id: Int, label: String) { prefs.lineSubId = id; prefs.lineSimLabel = label; refreshSim() }
    private fun refreshSim() { simView.text = if (prefs.lineSubId < 0) "SIM: none chosen (Galpu will do nothing)" else "SIM: " + prefs.lineSimLabel }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = Prefs(this); calls = CallLog(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 48, 32, 24); setBackgroundColor(Color.WHITE) }
        fun tv(t: String, sz: Float, c: Int = Color.BLACK, bold: Boolean = false) = TextView(this).apply {
            text = t; textSize = sz; setTextColor(c); if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(0, 6, 0, 6)
        }
        fun sw(label: String, get: () -> Boolean, set: (Boolean) -> Unit, perm: String? = null) = Switch(this).apply {
            text = label; isChecked = get(); textSize = 14f
            setOnCheckedChangeListener { _, on ->
                if (on && perm != null && checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(perm), 2) }
                set(on)
            }
        }
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(tv("Galpu Line (test)", 24f, green, true))
        body.addView(tv("Answers calls to ONE chosen SIM only. Started by you, never by itself. Off by default, switches off after 30 minutes.", 13f, Color.DKGRAY))
        body.addView(Button(this).apply { text = "1. Allow permissions"; setOnClickListener { requestPermissions(perms().toTypedArray(), 1) } })
        simView = tv("", 14f); body.addView(simView); refreshSim()
        body.addView(Button(this).apply { text = "2. Choose the 91245 54306 SIM"; setOnClickListener { pickSim() } })
        modeView = tv("", 14f, green, true); body.addView(modeView)
        body.addView(sw("3. Real answering (OFF = dry run, log only)", { prefs.lineReal }, { prefs.lineReal = it }))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        for ((code, name) in listOf("hi" to "Hindi", "en" to "English")) {
            row.addView(Button(this).apply { text = name; setOnClickListener { prefs.lang = code; LineService.log(this@LineActivity, "language set to $name") } })
        }
        body.addView(row)
        toggle = Button(this).apply {
            setOnClickListener {
                if (!granted()) { requestPermissions(perms().toTypedArray(), 1); return@setOnClickListener }
                val i = Intent(this@LineActivity, LineService::class.java)
                if (LineService.running) stopService(i) else if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            }
        }
        body.addView(toggle)
        body.addView(tv("Privacy (all OFF until you turn them on)", 15f, green, true))
        body.addView(sw("Keep caller number (last 4 digits only; asks for call log access)", { prefs.logNumber }, { prefs.logNumber = it }, Manifest.permission.READ_CALL_LOG))
        body.addView(sw("First-time or repeat caller (needs the number switch)", { prefs.logRepeat }, { prefs.logRepeat = it }))
        body.addView(sw("Keep what the caller said (text)", { prefs.keepTranscript }, { prefs.keepTranscript = it }))
        body.addView(sw("Allow export of history", { prefs.allowExport }, { prefs.allowExport = it }))
        body.addView(tv("History stays on this phone. Rows older than ${CallLog.RETENTION_DAYS} days are deleted automatically.", 12f, Color.DKGRAY))
        body.addView(Button(this).apply {
            text = "Delete all history"
            setOnClickListener { AlertDialog.Builder(this@LineActivity).setMessage("Delete every call row and the log?")
                .setPositiveButton("Delete") { _, _ -> calls.clear(); LineService.logFile(this@LineActivity).delete() }.setNegativeButton("Cancel", null).show() }
        })
        body.addView(Button(this).apply {
            text = "Export history (share)"
            setOnClickListener {
                if (!prefs.allowExport) { LineService.log(this@LineActivity, "export is OFF, turn the switch on first"); return@setOnClickListener }
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, calls.csv()), "Export"))
            }
        })
        body.addView(tv("Call history (newest first)", 15f, green, true))
        countView = tv("", 13f); body.addView(countView)
        histView = TextView(this).apply { textSize = 12f; typeface = android.graphics.Typeface.MONOSPACE }; body.addView(histView)
        body.addView(tv("What the app did (newest at bottom)", 15f, green, true))
        logView = TextView(this).apply { textSize = 11f; typeface = android.graphics.Typeface.MONOSPACE }; body.addView(logView)
        body.addView(tv("Started by Santosh \u2022 Impact Connect", 11f, Color.GRAY))
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, -1))
        setContentView(root)
    }
    override fun onResume() { super.onResume(); h.post(tick) }
    override fun onPause() { super.onPause(); h.removeCallbacks(tick) }
}
