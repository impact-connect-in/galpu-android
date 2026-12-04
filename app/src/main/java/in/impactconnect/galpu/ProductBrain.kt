package `in`.impactconnect.galpu

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Reply for one turn. product and label go to the call history. */
class ProductReply(val say: String, val product: String, val label: String, val end: Boolean = false, val safety: Boolean = false)

/**
 * Answers from short approved fact sheets (assets/products.json). Plain keywords, no network, no free chat.
 * Picks the product from the caller's words; if unclear it asks. Self-harm words end the call with a safety line.
 */
class ProductBrain(ctx: Context) {
    private val root = JSONObject(ctx.assets.open("products.json").bufferedReader().use { it.readText() })
    private val products = root.getJSONArray("products")
    private var cur = -1
    private var pos = 0

    private fun lang(l: String) = if (l == "hi") "hi" else "en"
    private fun t(key: String, l: String) = root.getJSONObject(key).getString(lang(l))
    private fun words(key: String): List<String> = root.getJSONArray(key).let { a -> (0 until a.length()).map { a.getString(it).lowercase() } }

    fun reset() { cur = -1; pos = 0 }
    fun greeting(l: String) = t("greet", l)

    private fun detect(s: String): Pair<Int, String>? {
        val flat = s.replace(" ", "").replace("-", "")
        var best = -1; var bestN = 0; var tie = false; var kwHit = ""
        for (i in 0 until products.length()) {
            val p = products.getJSONObject(i); val kw = p.getJSONArray("kw")
            var n = 0; var first = ""
            // brand names said aloud count double: "in meet", "inmeet", "in-learn"
            val id = p.getString("id").replace("-", "")
            if (flat.contains(id) || (id == "impactconnect" && flat.contains("impactconnect"))) { n += 2; first = id }
            for (j in 0 until kw.length()) { val k = kw.getString(j).lowercase(); if (s.contains(k)) { n++; if (first.isEmpty()) first = k } }
            if (n > bestN) { best = i; bestN = n; tie = false; kwHit = first } else if (n == bestN && n > 0) tie = true
        }
        return if (best >= 0 && !tie) best to kwHit else null
    }

    fun respond(text: String, l: String): ProductReply {
        val s = " " + text.lowercase().trim() + " "
        if (words("safetyWords").any { s.contains(it) }) return ProductReply(t("safety", l), "safety", "safety line", end = true, safety = true)
        val short = s.trim().split(Regex("\\s+")).size <= 6
        if (short && words("byeWords").any { s.contains(it) }) return ProductReply(t("end", l), "-", "goodbye", end = true)
        val hit = detect(s)
        if (hit == null && cur >= 0 && short && words("moreWords").any { s.contains(it) }) {
            val chunks = products.getJSONObject(cur).getJSONObject("say").getJSONArray(lang(l))
            pos++
            val id = products.getJSONObject(cur).getString("id")
            if (pos >= chunks.length()) { pos = chunks.length() - 1; return ProductReply(t("done", l), id, "asked for more") }
            return ProductReply(chunks.getString(pos) + (if (pos < chunks.length() - 1) " " + t("more", l) else " " + t("done", l)), id, "more")
        }
        if (hit == null) return ProductReply(t("ask", l), "unclear", if (text.isBlank()) "no speech" else "not matched")
        cur = hit.first; pos = 0
        val p = products.getJSONObject(cur); val chunks = p.getJSONObject("say").getJSONArray(lang(l))
        return ProductReply(chunks.getString(0) + " " + t("more", l), p.getString("id"), "asked: " + hit.second)
    }
}
