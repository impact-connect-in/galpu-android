package `in`.impactconnect.galpu

import android.content.Context
import org.json.JSONObject

/** One job opening from an official employer or NGO career page. */
data class Job(val title: String, val org: String, val place: String, val link: String)

/** Result of one turn: what to say, the jobs to show, and optional actions. */
class JobReply(val say: String, val jobs: List<Job> = emptyList(), val open: String? = null, val end: Boolean = false)

/**
 * Job-by-voice dialog. Plain keywords, no model, no network. Works in Hindi, Telugu, Odia and English.
 * Port of the preview brain; same behaviour: field + place, next, apply (opens the official page), bye.
 */
class JobBrain(ctx: Context) {
    private val jobs: List<Job>
    private val fields = LinkedHashMap<String, Pair<List<String>, List<String>>>()
    private val places = LinkedHashMap<String, List<String>>()
    private val strs = HashMap<String, Map<String, String>>()
    private val fn = HashMap<String, Map<String, String>>()

    init {
        fun asset(n: String) = ctx.assets.open(n).bufferedReader().use { it.readText() }
        val ja = org.json.JSONArray(asset("jobs.json"))
        jobs = (0 until ja.length()).map { ja.getJSONObject(it) }.map {
            Job(it.getString("t"), it.getString("o"), it.optString("l", "India"), it.getString("u"))
        }.filter { it.link.startsWith("https://") }
        val t = JSONObject(asset("jobtables.json"))
        val f = t.getJSONObject("FIELDS")
        for (k in f.keys()) { val o = f.getJSONObject(k); fields[k] = list(o.getJSONArray("k")) to list(o.getJSONArray("m")) }
        val p = t.getJSONObject("PLACES")
        for (k in p.keys()) places[k] = list(p.getJSONArray(k))
        val s = JSONObject(asset("jobstrings.json"))
        val S = s.getJSONObject("S")
        for (l in S.keys()) { val o = S.getJSONObject(l); strs[l] = o.keys().asSequence().associateWith { o.getString(it) } }
        val FN = s.getJSONObject("FN")
        for (k in FN.keys()) { val o = FN.getJSONObject(k); fn[k] = o.keys().asSequence().associateWith { o.getString(it) } }
    }

    private fun list(a: org.json.JSONArray) = (0 until a.length()).map { a.getString(it) }
    val size get() = jobs.size

    // dialog memory
    private var lastF: List<String> = emptyList()
    private var lastP: List<String> = emptyList()
    private var ids: List<Int>? = null
    private var off = 0
    private var page: List<Job> = emptyList()
    fun reset() { lastF = emptyList(); lastP = emptyList(); ids = null; off = 0; page = emptyList() }

    private fun st(lang: String, key: String) = strs[lang]?.get(key) ?: strs["en"]!![key]!!
    private fun has(s: String, vararg w: String) = w.any { s.contains(it) }
    private fun found(lang: String, n: Int, f: String, p: String) = when (lang) {
        "hi" -> "${if (p.isNotEmpty()) "$p में " else ""}${if (f.isNotEmpty()) "$f के " else ""}$n खुले पद मिले।"
        "te" -> "${if (p.isNotEmpty()) "${p}లో " else ""}${if (f.isNotEmpty()) "$f " else ""}$n ఖాళీలు దొరికాయి."
        "or" -> "${if (p.isNotEmpty()) "${p}ରେ " else ""}${if (f.isNotEmpty()) "$f " else ""}${n}ଟି ଖାଲି ପଦ ମିଳିଲା।"
        else -> "I found $n openings${if (f.isNotEmpty()) " in $f" else ""}${if (p.isNotEmpty()) " near $p" else ""}."
    }
    private fun one(lang: String, i: Int, j: Job) = when (lang) {
        "hi" -> "नंबर $i: ${j.title}, ${j.org}, ${j.place}।"
        "te" -> "నంబర్ $i: ${j.title}, ${j.org}, ${j.place}."
        "or" -> "ନମ୍ବର $i: ${j.title}, ${j.org}, ${j.place}।"
        else -> "Number $i: ${j.title}, at ${j.org}, in ${j.place}."
    }

    fun greeting(lang: String) = st(lang, "hi")

    fun respond(text: String, lang: String): JobReply {
        val s = " " + text.lowercase().trim() + " "
        val f = fields.filter { (_, v) -> v.first.any { s.contains(it) } }.keys.toList()
        val p = places.filter { (_, v) -> v.any { s.contains(it) } }.keys.toList()
        val short = s.trim().split(Regex("\\s+")).size <= 5
        if (f.isEmpty() && p.isEmpty() && short) {
            if (has(s, " stop ", " bye ", "thank", "बस", "धन्यवाद", "ధన్యవాద", "ଧନ୍ୟବାଦ", "ଆଚ୍ଛା")) return JobReply(st(lang, "end"), end = true)
            if (has(s, "apply", "आवेदन", "అప్లై", "ଆବେଦନ")) {
                val j = page.firstOrNull() ?: return JobReply(st(lang, "nolast"))
                return JobReply(st(lang, "apply"), listOf(j), open = j.link)
            }
            if (has(s, "next", "more", "अगला", "और", "నెక్స్ట్", "ఇంకా", "ପରବର୍ତ୍ତୀ", "ଆଉ")) {
                val all = ids ?: return JobReply(st(lang, "nolast"))
                val nx = all.drop(off + 3).take(3)
                if (nx.isEmpty()) return JobReply(st(lang, "noMore"))
                off += 3
                return show(nx, lang, 0)
            }
            if (has(s, "hello", "hi ", "नमस्ते", "నమస్తే", "ନମସ୍କାର")) return JobReply(st(lang, "hi"))
        }
        if (f.isEmpty() && p.isEmpty()) return JobReply(st(lang, "ask"))
        val ff = if (f.isNotEmpty()) f else lastF
        val pp = if (p.isNotEmpty()) p else lastP
        lastF = ff; lastP = pp
        val res = ArrayList<Int>()
        jobs.forEachIndexed { i, j ->
            val t = (j.title + " " + j.org).lowercase(); val l = j.place.lowercase()
            val fm = ff.isEmpty() || ff.any { k -> fields[k]!!.second.any { t.contains(it) } }
            val pm = pp.isEmpty() || pp.any { k -> places[k]!!.any { w -> w.all { it.code < 128 } && l.contains(w) } }
            if (fm && pm) res.add(i)
        }
        if (res.isEmpty()) { ids = null; page = emptyList(); return JobReply(st(lang, "none")) }
        ids = res; off = 0
        return show(res.take(3), lang, res.size)
    }

    private fun show(idx: List<Int>, lang: String, total: Int): JobReply {
        val pg = idx.map { jobs[it] }; page = pg
        val fl = lastF.joinToString(", ") { fn[it]?.get(lang) ?: it }
        val head = if (total > 0) found(lang, total, fl, lastP.joinToString(", ")) + " " else ""
        val say = head + pg.mapIndexed { i, j -> one(lang, i + 1, j) }.joinToString(" ") + " " + st(lang, "more")
        return JobReply(say, pg)
    }
}
