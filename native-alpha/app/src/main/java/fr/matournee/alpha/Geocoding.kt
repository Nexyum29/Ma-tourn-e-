package fr.matournee.alpha

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

internal object Geocoding {
    private const val BASE = "https://data.geopf.fr/geocodage/"
    private fun get(path: String): JSONObject {
        val connection = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 5000
            connection.readTimeout = 6500
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            if (connection.responseCode !in 200..299) error("Service indisponible")
            // Bound response size; never persist query, location or response in caches.
            return connection.inputStream.bufferedReader().use { reader ->
                val buf = CharArray(4096); val out = StringBuilder()
                while (true) {
                    val n = reader.read(buf); if (n < 0) break
                    check(out.length + n <= 1_000_000) { "Réponse trop grande" }
                    out.append(buf, 0, n)
                }
                JSONObject(out.toString())
            }
        } finally { connection.disconnect() }
    }
    private fun candidates(value: JSONObject, isPro: Boolean = false): List<Candidate> {
        val features = value.optJSONArray("features") ?: return emptyList()
        return (0 until minOf(features.length(), 25)).mapNotNull { i ->
            val feature = features.optJSONObject(i) ?: return@mapNotNull null
            val coord = feature.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
            val point = GeoPoint(coord.optDouble(1), coord.optDouble(0))
            val p = feature.optJSONObject("properties") ?: return@mapNotNull null
            val label = p.optString("label").ifBlank { p.optString("name") }
            if (!point.valid || label.isBlank()) null else Candidate(point, label, isPro)
        }
    }
    suspend fun search(query: String, index: String, center: GeoPoint?): List<Candidate> = withContext(Dispatchers.IO) {
        require(index in setOf("address", "poi"))
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val bias = center?.takeIf { it.valid }?.let {
            String.format(Locale.US, "&lat=%.5f&lon=%.5f", it.latitude, it.longitude)
        }.orEmpty()
        candidates(get("search?index=$index&autocomplete=1&limit=18&q=$q$bias"), index == "poi")
            .distinctBy { Triple(it.name.lowercase(Locale.ROOT), (it.point.latitude * 10000).toInt(), (it.point.longitude * 10000).toInt()) }
    }
    suspend fun reverse(point: GeoPoint): String? = withContext(Dispatchers.IO) {
        require(point.valid)
        candidates(get(String.format(Locale.US, "reverse?limit=1&lat=%.7f&lon=%.7f", point.latitude, point.longitude))).firstOrNull()?.name
    }
}
