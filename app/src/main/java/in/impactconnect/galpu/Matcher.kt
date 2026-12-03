package `in`.impactconnect.galpu

/**
 * Plain keyword matcher, ported from the Galpu prototype (galpu-voice-finder app/matcher.py).
 * Explainable on purpose: no model, no network, nothing invented.
 */
object Matcher {
    private val STATES = linkedMapOf(
        "andhra" to "Andhra Pradesh", "arunachal" to "Arunachal Pradesh", "assam" to "Assam",
        "bihar" to "Bihar", "chhattisgarh" to "Chhattisgarh", "goa" to "Goa",
        "gujarat" to "Gujarat", "haryana" to "Haryana", "himachal" to "Himachal Pradesh",
        "jharkhand" to "Jharkhand", "karnataka" to "Karnataka", "kerala" to "Kerala",
        "madhya pradesh" to "Madhya Pradesh", "maharashtra" to "Maharashtra",
        "manipur" to "Manipur", "meghalaya" to "Meghalaya", "mizoram" to "Mizoram",
        "nagaland" to "Nagaland", "odisha" to "Odisha", "orissa" to "Odisha",
        "ओडिशा" to "Odisha", "ओडिसा" to "Odisha", "उड़ीसा" to "Odisha",
        "punjab" to "Punjab", "rajasthan" to "Rajasthan", "sikkim" to "Sikkim",
        "tamil nadu" to "Tamil Nadu", "tamilnadu" to "Tamil Nadu", "telangana" to "Telangana",
        "tripura" to "Tripura", "uttar pradesh" to "Uttar Pradesh", "uttarakhand" to "Uttarakhand",
        "west bengal" to "West Bengal", "bengal" to "West Bengal", "delhi" to "Delhi",
        "दिल्ली" to "Delhi", "महाराष्ट्र" to "Maharashtra", "कर्नाटक" to "Karnataka",
        "तमिलनाडु" to "Tamil Nadu", "बिहार" to "Bihar", "असम" to "Assam", "केरल" to "Kerala",
        "गुजरात" to "Gujarat", "राजस्थान" to "Rajasthan", "तेलंगाना" to "Telangana",
        "उत्तर प्रदेश" to "Uttar Pradesh", "मध्य प्रदेश" to "Madhya Pradesh", "झारखंड" to "Jharkhand",
        "छत्तीसगढ़" to "Chhattisgarh", "पंजाब" to "Punjab", "हरियाणा" to "Haryana", "बंगाल" to "West Bengal"
    )

    private val SECTORS = mapOf(
        "education" to listOf("education", "school", "student", "children", "child", "teacher", "learning", "scholarship", "shiksha", "padhai", "vidya", "शिक्षा", "एजुकेशन", "एजूकेशन", "एजू", "एजो", "स्कूल", "बच्चों", "पढ़ाई", "छात्र"),
        "health" to listOf("health", "hospital", "medical", "clinic", "swasthya", "doctor", "patient", "स्वास्थ्य", "हेल्थ", "अस्पताल", "सेहत"),
        "women" to listOf("women", "woman", "girl", "stree", "महिला", "महिलाओं", "लड़कियों"),
        "livelihood" to listOf("livelihood", "skill", "skills", "job", "employment", "rozgar", "income", "artisan", "farmer", "agriculture", "kisan", "self help", "shg", "रोज़गार", "रोजगार", "किसान", "कौशल"),
        "environment" to listOf("environment", "climate", "tree", "water", "forest", "clean", "पर्यावरण", "जल", "पानी"),
        "disability" to listOf("disability", "disabled", "divyang", "दिव्यांग"),
        "elderly" to listOf("elderly", "old age", "senior", "बुजुर्ग")
    )

    private val TYPES = mapOf(
        "grant" to listOf("grant", "grants", "funding", "fund", "anudan", "ग्रांट", "ग्रान", "अनुदान", "फंड", "फ़ंड", "आर्थिक सहायता"),
        "fellowship" to listOf("fellowship", "fellow", "फ़ेलोशिप", "फेलोशिप"),
        "award" to listOf("award", "prize", "puraskar", "recognition", "अवॉर्ड", "पुरस्कार"),
        "scholarship" to listOf("scholarship", "छात्रवृत्ति", "स्कॉलरशिप"),
        "csr" to listOf("csr", "सीएसआर")
    )

    private val ORG_WORDS = listOf(
        "nonprofit", "non-profit", "ngo", "not-for-profit", "एनजीओ", "नॉनप्रॉफ़िट", "नॉन-प्रॉफ़िट",
        "नॉनप्रॉफिट", "प्रोफिट", "प्रोफ़िट", "प्रॉफ़िट", "प्रफिट", "गैर-सरकारी", "ग़ैर-सरकारी", "संस्था"
    )

    class Query(val location: String?, val sectors: Set<String>, val types: Set<String>, val org: Boolean) {
        fun hasSignal() = location != null || sectors.isNotEmpty() || types.isNotEmpty() || org
    }

    private fun hits(text: String, groups: Map<String, List<String>>): Set<String> {
        val found = LinkedHashSet<String>()
        for ((name, words) in groups) if (words.any { text.contains(it) }) found.add(name)
        return found
    }

    private fun hasWord(t: String, key: String): Boolean {
        if (key.any { it.code > 127 }) return t.contains(key)
        return Regex("(?<![a-z])" + Regex.escape(key) + "(?![a-z])").containsMatchIn(t)
    }

    fun extract(text: String): Query {
        val t = " " + text.lowercase() + " "
        var loc: String? = null
        for ((k, v) in STATES) if (hasWord(t, k)) { loc = v; break }
        return Query(loc, hits(t, SECTORS), hits(t, TYPES), ORG_WORDS.any { t.contains(it) })
    }

    private fun score(o: Opp, q: Query): Int {
        var s = 0
        val blob = o.blob()
        if (q.location != null) {
            if (blob.contains(q.location.lowercase())) s += 3
            else if (blob.contains("india") || blob.contains("all states") || blob.contains("pan india")) s += 1
        }
        for (sec in q.sectors) if (blob.contains(sec)) s += 3
        for (ty in q.types) if (blob.contains(ty)) s += 2
        val who = o.who.lowercase()
        if (q.org && listOf("nonprofit", "not-for-profit", "ngo darpan", "ngo").any { who.contains(it) }) s += 3
        return if (s == 0) 1 else s // keep every real item reachable, weakest last
    }

    /** Returns the top matches. Empty when nothing in the question was recognised. */
    fun top(text: String, all: List<Opp>, n: Int = 3): Pair<Query, List<Opp>> {
        val q = extract(text)
        if (!q.hasSignal()) return q to emptyList()
        return q to all.sortedByDescending { score(it, q) }.take(n)
    }

    fun rank(q: Query, all: List<Opp>): List<Opp> = all.sortedByDescending { score(it, q) }

    /** Follow-up: keep what was asked before, let the new words add or replace. */
    fun merge(old: Query?, nw: Query): Query {
        if (old == null) return nw
        return Query(nw.location ?: old.location, old.sectors + nw.sectors, old.types + nw.types, old.org || nw.org)
    }
}
