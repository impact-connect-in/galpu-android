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
