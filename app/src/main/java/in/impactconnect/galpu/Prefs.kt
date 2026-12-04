package `in`.impactconnect.galpu

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Everything stays on the phone: language, text size, saved items, recent questions. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("galpu", Context.MODE_PRIVATE)

    var lang: String
        get() = sp.getString("lang", null) ?: if (Locale.getDefault().language == "hi") "hi" else "en"
        set(v) = sp.edit().putString("lang", v).apply()
    var large: Boolean
        get() = sp.getBoolean("large", false)
        set(v) = sp.edit().putBoolean("large", v).apply()
    // Galpu Line (0.8.0-test). Every privacy switch is OFF until the user turns it on.
    var lineSubId: Int
        get() = sp.getInt("line_sub", -1)
        set(v) = sp.edit().putInt("line_sub", v).apply()
    var lineSimLabel: String
        get() = sp.getString("line_sim_label", "") ?: ""
        set(v) = sp.edit().putString("line_sim_label", v).apply()
    var lineReal: Boolean
        get() = sp.getBoolean("line_real", false)
        set(v) = sp.edit().putBoolean("line_real", v).apply()
    var logNumber: Boolean
        get() = sp.getBoolean("log_number", false)
        set(v) = sp.edit().putBoolean("log_number", v).apply()
    var logRepeat: Boolean
        get() = sp.getBoolean("log_repeat", false)
        set(v) = sp.edit().putBoolean("log_repeat", v).apply()
    var keepTranscript: Boolean
        get() = sp.getBoolean("keep_transcript", false)
        set(v) = sp.edit().putBoolean("keep_transcript", v).apply()
    var allowExport: Boolean
        get() = sp.getBoolean("allow_export", false)
        set(v) = sp.edit().putBoolean("allow_export", v).apply()
    fun salt(): String {
        var x = sp.getString("line_salt", null)
        if (x == null) { x = java.util.UUID.randomUUID().toString(); sp.edit().putString("line_salt", x).apply() }
        return x
    }

    var onboarded: Boolean
        get() = sp.getBoolean("onboarded", false)
        set(v) = sp.edit().putBoolean("onboarded", v).apply()

    fun recent(): List<String> {
        val a = JSONArray(sp.getString("recent", "[]"))
        return (0 until a.length()).map { a.getString(it) }
    }

    fun addRecent(q: String) {
        val l = ArrayList(recent()); l.remove(q); l.add(0, q)
        sp.edit().putString("recent", JSONArray(l.take(8)).toString()).apply()
    }

    fun saved(): List<Opp> {
        val a = JSONArray(sp.getString("saved", "[]"))
        return (0 until a.length()).map { Opp.fromJson(a.getJSONObject(it)) }
    }

    fun isSaved(link: String) = saved().any { it.link == link }

    /** Returns true when the item is now saved. */
    fun toggleSaved(o: Opp): Boolean {
        val l = ArrayList(saved())
        val had = l.removeAll { it.link == o.link }
        if (!had) l.add(0, o)
        val a = JSONArray(); l.forEach { a.put(it.toJson()) }
        sp.edit().putString("saved", a.toString()).apply()
        return !had
    }

    fun clearData() { sp.edit().remove("recent").remove("saved").apply() }
}
