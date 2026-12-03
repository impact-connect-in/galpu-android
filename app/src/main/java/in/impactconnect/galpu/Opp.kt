package `in`.impactconnect.galpu

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One opportunity. Everything shown comes from an official source link; nothing is invented. */
data class Opp(
    val title: String,
    val org: String,
    val type: String,
    val sector: String,
    val place: String,
    val who: String,
    val deadline: String,
    val link: String,
    val closes: String = "" // yyyy-MM-dd when the feed knows it
) {
    fun toJson(): JSONObject = JSONObject().put("title", title).put("org", org).put("type", type)
        .put("sector", sector).put("place", place).put("who", who).put("deadline", deadline)
        .put("link", link).put("closes", closes)

    fun blob(): String = listOf(title, org, sector, place, who, type).joinToString(" ").lowercase()

    fun isOpenToday(): Boolean {
        if (closes.isEmpty()) return true
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        return closes >= today
    }

    companion object {
        fun fromJson(o: JSONObject) = Opp(o.optString("title"), o.optString("org"), o.optString("type"),
            o.optString("sector"), o.optString("place"), o.optString("who"), o.optString("deadline"),
            o.optString("link"), o.optString("closes"))

        /** Bundled list: {"items":[{title,org,type,sector,place,who,deadline,link}]} */
        fun parseBundled(json: String): List<Opp> {
            val arr = JSONObject(json).getJSONArray("items")
            return (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Opp(
                    o.optString("title"), o.optString("org"), o.optString("type"),
                    o.optString("sector"), o.optString("place"), o.optString("who"),
                    o.optString("deadline"), o.optString("link")
                )
            }.filter { it.link.startsWith("https://") }
        }

        /** Impact Connect feed (open.json): India items only, official links only. */
        fun parseFeed(json: String): List<Opp> {
            val arr: JSONArray = JSONObject(json).getJSONArray("items")
            val out = ArrayList<Opp>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (o.optString("scope") != "India") continue
                val link = o.optString("official_link")
                if (!link.startsWith("https://")) continue
                val closes = o.optString("closes")
                val host = try { java.net.URI(link).host?.removePrefix("www.") ?: "" } catch (e: Exception) { "" }
                val place = o.optString("state_tag").ifEmpty { "India" }
                val opp = Opp(
                    title = o.optString("title"),
                    org = host,
                    type = o.optString("category"),
                    sector = o.optString("subcategory"),
                    place = place,
                    who = o.optString("eligibility"),
                    deadline = if (closes.isNotEmpty()) "closes $closes" else "No closing date stated",
                    link = link,
                    closes = closes
                )
                if (opp.isOpenToday()) out.add(opp)
            }
            return out
        }
    }
}
