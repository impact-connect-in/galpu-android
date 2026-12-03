package `in`.impactconnect.galpu

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Bundled list plus an optional refresh from the free Impact Connect JSON feed. */
class Feed(private val ctx: Context) {
    companion object {
        const val FEED_URL = "https://opportunity-engine.sila-santosh-kumar.workers.dev/open.json"
        const val MIN_HOURS = 6L
    }

    private val cacheFile = File(ctx.filesDir, "feed-cache.json")
    private val stampFile = File(ctx.filesDir, "feed-cache.stamp")

    @Volatile var items: List<Opp> = emptyList()
        private set
    @Volatile var updatedLabel: String = ""
        private set

    private fun bundled(): List<Opp> =
        Opp.parseBundled(ctx.assets.open("opportunities.json").bufferedReader().use { it.readText() })

    /** Bundled items plus cached feed items (feed items first, then the bundled records). */
    fun load() {
        val fresh = try {
            if (cacheFile.exists()) Opp.parseFeed(cacheFile.readText()) else emptyList()
        } catch (e: Exception) { emptyList() }
        val seen = HashSet<String>()
        val merged = ArrayList<Opp>()
        for (o in fresh + bundled()) if (seen.add(o.link)) merged.add(o)
        items = merged
        updatedLabel = if (stampFile.exists()) {
            java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault())
                .format(java.util.Date(stampFile.lastModified()))
        } else "3 Dec 2026 (built in)"
    }

    fun isStale(): Boolean =
        !stampFile.exists() || System.currentTimeMillis() - stampFile.lastModified() > MIN_HOURS * 3600_000L

    /** One plain HTTPS GET. Returns true when the list was refreshed. Call off the main thread. */
    fun refresh(): Boolean {
        return try {
            val c = URL(FEED_URL).openConnection() as HttpURLConnection
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", "ImpactConnectGalpu/0.1 (Android)")
            if (c.responseCode != 200) return false
            val body = c.inputStream.bufferedReader().use { it.readText() }
            Opp.parseFeed(body) // throws if the JSON is wrong, nothing is saved then
            cacheFile.writeText(body)
            stampFile.writeText(System.currentTimeMillis().toString())
            stampFile.setLastModified(System.currentTimeMillis())
            load()
            true
        } catch (e: Exception) {
            false
        }
    }
}
