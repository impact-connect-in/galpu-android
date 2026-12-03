package `in`.impactconnect.galpu

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** TEST ONLY screen for the spare-phone call test. Started by the user, never by us. */
class LineActivity : Activity() {
    private val green = Color.parseColor("#0E6B45")
    private lateinit var logView: TextView
    private lateinit var toggle: Button
    private val h = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            val f = LineService.logFile(this@LineActivity)
            logView.text = if (f.exists()) f.readLines().takeLast(40).joinToString("\n") else "(no log yet)"
            toggle.text = if (LineService.running) "Stop Line mode" else "Start Line mode"
            h.postDelayed(this, 1500)
        }
    }

    private fun perms() = arrayListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS)
        .also { if (Build.VERSION.SDK_INT >= 33) it.add(Manifest.permission.POST_NOTIFICATIONS) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 48, 32, 24); setBackgroundColor(Color.WHITE) }
        fun tv(t: String, sz: Float, c: Int = Color.BLACK, bold: Boolean = false) = TextView(this).apply {
            text = t; textSize = sz; setTextColor(c); if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(0, 6, 0, 6)
        }
        root.addView(tv("Galpu Line (test)", 24f, green, true))
        root.addView(tv("Spare-phone call test. Started by Santosh, not by Impact Connect.", 13f, Color.DKGRAY))
        root.addView(tv("1. Allow the permissions. 2. Pick the language. 3. Start. 4. From ANOTHER phone call this phone's number. It answers after about 3 rings of delay, on speaker, and only answers, never calls out. Say for example: teaching jobs in Hyderabad.", 14f))
        val perm = Button(this).apply { text = "Allow permissions"; setOnClickListener { requestPermissions(perms().toTypedArray(), 1) } }
        root.addView(perm)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val p = Prefs(this)
        for ((code, name) in listOf("hi" to "Hindi", "te" to "Telugu", "en" to "English")) {
            row.addView(Button(this).apply { text = name; setOnClickListener { p.lang = code; LineService.log(this@LineActivity, "language set to $name"); } })
        }
        root.addView(row)
        toggle = Button(this).apply {
            setOnClickListener {
                val granted = perms().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
                if (!granted) { requestPermissions(perms().toTypedArray(), 1); return@setOnClickListener }
                val i = Intent(this@LineActivity, LineService::class.java)
                if (LineService.running) stopService(i) else if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            }
        }
        root.addView(toggle)
        root.addView(Button(this).apply { text = "Clear log"; setOnClickListener { LineService.logFile(this@LineActivity).delete() } })
        root.addView(tv("What happened (newest at bottom):", 13f, green, true))
        logView = TextView(this).apply { textSize = 12f; typeface = android.graphics.Typeface.MONOSPACE }
        root.addView(ScrollView(this).apply { addView(logView) }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(tv("Started by Santosh \u2022 Impact Connect", 11f, Color.GRAY))
        setContentView(root)
    }
    override fun onResume() { super.onResume(); h.post(tick) }
    override fun onPause() { super.onPause(); h.removeCallbacks(tick) }
}
