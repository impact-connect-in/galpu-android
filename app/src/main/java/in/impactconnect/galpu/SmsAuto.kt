package `in`.impactconnect.galpu

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Optional SMS reply helper. Off by default. It only answers a text that starts with the word GALPU,
 * sent by a normal phone number, once per number per day, up to a daily cap the owner sets.
 * Every decision is written to a visible log. Nothing is ever sent to a number that did not text first.
 */
object SmsAuto {
    const val KEYWORD = "galpu"
    const val MAX_PARTS = 2

    class Decision(val reply: String?, val why: String)

    private fun sp(c: Context) = c.getSharedPreferences("galpu_sms", Context.MODE_PRIVATE)
    private fun day() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun enabled(c: Context) = sp(c).getBoolean("on", false)
    fun setEnabled(c: Context, v: Boolean) = sp(c).edit().putBoolean("on", v).apply()
    fun cap(c: Context) = sp(c).getInt("cap", 50)
    fun setCap(c: Context, v: Int) = sp(c).edit().putInt("cap", v.coerceIn(10, 100)).apply()

    fun usedToday(c: Context) = if (sp(c).getString("day", "") == day()) sp(c).getInt("used", 0) else 0
    private fun repliedToday(c: Context): Set<String> {
        if (sp(c).getString("day", "") != day()) return emptySet()
        val a = JSONArray(sp(c).getString("nums", "[]"))
        return (0 until a.length()).map { a.getString(it) }.toSet()
    }

    private fun record(c: Context, number: String, parts: Int) {
        val nums = repliedToday(c) + number
        sp(c).edit().putString("day", day()).putInt("used", usedToday(c) + parts)
            .putString("nums", JSONArray(nums.toList()).toString()).apply()
    }

    fun log(c: Context): List<String> {
        val a = JSONArray(sp(c).getString("log", "[]"))
        return (0 until a.length()).map { a.getString(it) }
    }

    fun addLog(c: Context, number: String, status: String) {
        val t = SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(Date())
        val l = ArrayList(log(c)); l.add(0, "$t  $number  $status")
        sp(c).edit().putString("log", JSONArray(l.take(100)).toString()).apply()
    }

    fun clearLog(c: Context) = sp(c).edit().remove("log").apply()

    private fun validNumber(s: String) = Regex("^\\+?[0-9]{10,15}$").matches(s.replace(" ", ""))

    /** Pure text part: what we would answer for this message body. Null when it is not for Galpu. */
    fun compose(c: Context, body: String): String? {
        val b = body.trim()
        if (!b.lowercase().startsWith(KEYWORD)) return null
        val q = b.substring(KEYWORD.length).trim(' ', ':', ',', '-')
        val feed = Feed(c).also { it.load() }
        val query = Matcher.extract(q)
        if (!query.hasSignal())
            return "Galpu: text GALPU then what you need, e.g. GALPU education grants Odisha. Official links only."
        val top = Matcher.rank(query, feed.items).take(2)
        val sb = StringBuilder("Galpu: ")
        top.forEachIndexed { i, o ->
            if (i > 0) sb.append("\n")
            val dl = if (o.closes.isNotEmpty()) " closes " + o.closes else ""
            sb.append(i + 1).append(") ").append(o.title.take(48)).append(dl).append(" ").append(o.link)
        }
        return sb.toString().take(300)
    }

    /** Full safety decision. Records the result in the log; the receiver sends only when reply is not null. */
    fun decide(c: Context, sender: String, body: String): Decision {
        val num = sender.replace(" ", "")
        if (!enabled(c)) return Decision(null, "off")
        if (!body.trim().lowercase().startsWith(KEYWORD)) return Decision(null, "not for Galpu") // not logged
        if (!validNumber(num)) { addLog(c, sender, "skipped: not a normal phone number"); return Decision(null, "bad sender") }
        if (num in repliedToday(c)) { addLog(c, sender, "skipped: already replied today"); return Decision(null, "dup") }
        val reply = compose(c, body) ?: return Decision(null, "none")
        val ascii = reply.all { it.code < 128 }
        val parts = if (ascii) (if (reply.length <= 160) 1 else (reply.length + 152) / 153)
                    else (if (reply.length <= 70) 1 else (reply.length + 66) / 67)
        if (parts > 3) { addLog(c, sender, "skipped: reply too long"); return Decision(null, "long") }
        if (usedToday(c) + parts > cap(c)) { addLog(c, sender, "skipped: daily cap ${cap(c)} reached"); return Decision(null, "cap") }
        record(c, num, parts)
        addLog(c, sender, "replied ($parts SMS)")
        return Decision(reply, "ok")
    }
}
