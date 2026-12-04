package `in`.impactconnect.galpu

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One row per call. Stays on the phone. Rows older than 30 days are deleted automatically. */
class CallLog(private val ctx: Context) {
    companion object {
        const val RETENTION_DAYS = 30
        private val lock = Any()
    }
    private fun file() = File(ctx.filesDir, "calls.jsonl")

    fun add(outcome: String, product: String, label: String, number: String?, seconds: Int, transcript: String?) {
        synchronized(lock) {
            val p = Prefs(ctx)
            val o = JSONObject().put("t", System.currentTimeMillis()).put("o", outcome).put("p", product).put("l", label)
            if (seconds > 0) o.put("d", seconds)
            // Number, repeat and transcript are stored only when their own switch is ON.
            if (p.logNumber && !number.isNullOrBlank()) {
                val digits = number.filter { it.isDigit() }
                o.put("n", "xxxxxx" + digits.takeLast(4))
                if (p.logRepeat) {
                    val h = hash(p, digits)
                    o.put("r", if (rows().any { it.optString("h") == h }) "repeat" else "first")
                    o.put("h", h)
                }
            }
            if (p.keepTranscript && !transcript.isNullOrBlank()) o.put("x", transcript)
            try { file().appendText(o.toString() + "\n") } catch (_: Exception) {}
            purgeLocked()
        }
    }

    private fun hash(p: Prefs, digits: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest((p.salt() + digits.takeLast(10)).toByteArray())
        return d.joinToString("") { "%02x".format(it) }.take(24)
    }

    fun rows(): List<JSONObject> = synchronized(lock) {
        val f = file(); if (!f.exists()) return emptyList()
        f.readLines().mapNotNull { try { JSONObject(it) } catch (_: Exception) { null } }
    }

    fun purge() = synchronized(lock) { purgeLocked() }
    private fun purgeLocked() {
        val f = file(); if (!f.exists()) return
        val cut = System.currentTimeMillis() - RETENTION_DAYS * 86_400_000L
        val keep = f.readLines().filter { try { JSONObject(it).optLong("t") >= cut } catch (_: Exception) { false } }
        f.writeText(keep.joinToString("") { it + "\n" })
    }

    fun clear() = synchronized(lock) { file().delete() }

    private fun fmt(t: Long) = SimpleDateFormat("dd MMM HH:mm", Locale.US).format(Date(t))

    fun lines(): List<String> = rows().asReversed().take(60).map {
        val extra = listOf(it.optString("n"), it.optString("r"), if (it.has("d")) it.optInt("d").toString() + "s" else "").filter { s -> s.isNotEmpty() }
        fmt(it.optLong("t")) + "  " + it.optString("o") + "  [" + it.optString("p") + "] " + it.optString("l") +
            (if (extra.isNotEmpty()) "  (" + extra.joinToString(", ") + ")" else "") +
            (if (it.has("x")) "\n    said: " + it.optString("x").take(160) else "")
    }

    fun counts(): String {
        val r = rows(); if (r.isEmpty()) return "No calls yet."
        val day = System.currentTimeMillis() - 86_400_000L
        val by = r.groupBy { it.optString("p") }.map { "${it.key}: ${it.value.size}" }.joinToString(", ")
        return "Today ${r.count { it.optLong("t") >= day }}, last 30 days ${r.size}. By product: $by"
    }

    /** Plain CSV text for the share sheet. Only usable when the Export switch is ON. */
    fun csv(): String {
        val sb = StringBuilder("time,outcome,product,label,number,repeat,seconds,transcript\n")
        fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        for (o in rows()) sb.append(listOf(fmt(o.optLong("t")), o.optString("o"), o.optString("p"), o.optString("l"), o.optString("n"), o.optString("r"), o.optString("d"), o.optString("x")).joinToString(",") { q(it) }).append("\n")
        return sb.toString()
    }
}
