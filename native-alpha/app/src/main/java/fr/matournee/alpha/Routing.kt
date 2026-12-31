package fr.matournee.alpha

import kotlinx.coroutines.*
import org.json.JSONObject
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.*

internal data class Maneuver(val atMeters: Double, val type: String, val modifier: String, val road: String, val exit: Int?)
internal data class RoadRoute(val points: List<GeoPoint>, val distance: Double, val seconds: Double, val maneuvers: List<Maneuver> = emptyList())
internal data class RouteMatrix(val minutes: Array<DoubleArray>, val meters: Array<DoubleArray>)
internal data class PlannedTour(val order: List<Long>, val route: RoadRoute, val schedule: Schedule, val originalMinutes: Double, val departure: GeoPoint, val end: GeoPoint?)
internal object Routing {
    // Same provider as V29.3. Public demo endpoint: prototype only, not a production SLA.
    private const val BASE = "https://router.project-osrm.org/"
    private fun coordinates(points: List<GeoPoint>): String {
        require(points.all { it.valid })
        return points.joinToString(";") { String.format(Locale.US,"%.6f,%.6f",it.longitude,it.latitude) }
    }
    private suspend fun get(path: String): JSONObject = withContext(Dispatchers.IO) {
        val c = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 7000; c.readTimeout = 14000; c.useCaches = false; c.instanceFollowRedirects = false
            c.setRequestProperty("Accept","application/json")
            if(c.responseCode !in 200..299) error("Serveur de trajets indisponible")
            val body = c.inputStream.bufferedReader().use { r ->
                val out = StringBuilder(); val buf = CharArray(8192)
                while(true) { val n = r.read(buf); if(n < 0) break; check(out.length+n <= 16_000_000); out.append(buf,0,n) }
                out.toString()
            }
            val value = JSONObject(body)
            check(value.optString("code") == "Ok") { "Circuit routier indisponible" }
            value
        } finally { c.disconnect() }
    }
    suspend fun matrix(points: List<GeoPoint>, progress: (String) -> Unit): RouteMatrix {
        require(points.size in 2..MAX_STOPS+2)
        val n = points.size; val blocks = points.indices.toList().chunked(42)
        val minutes = Array(n) { DoubleArray(n) { Double.POSITIVE_INFINITY } }
        val meters = Array(n) { DoubleArray(n) { Double.POSITIVE_INFINITY } }
        var done = 0
        for (sources in blocks) for (dest in blocks) {
            currentCoroutineContext().ensureActive()
            val union = (sources + dest).distinct()
            val s = sources.joinToString(";") { union.indexOf(it).toString() }
            val d = dest.joinToString(";") { union.indexOf(it).toString() }
            progress("Réseau routier · ${++done}/${blocks.size * blocks.size}")
            val result = get("table/v1/driving/${coordinates(union.map { points[it] })}?sources=$s&destinations=$d&annotations=duration,distance")
            val time = result.getJSONArray("durations"); val distance = result.getJSONArray("distances")
            for ((i, a) in sources.withIndex()) for ((j,b) in dest.withIndex()) {
                val dur = time.getJSONArray(i).optDouble(j); val dist = distance.getJSONArray(i).optDouble(j)
                if (dur.isFinite() && dur >= 0) minutes[a][b] = dur / 60.0
                if (dist.isFinite() && dist >= 0) meters[a][b] = dist
            }
        }
        return RouteMatrix(minutes,meters)
    }
    private fun decodePoints(array: JSONArray?): List<GeoPoint> {
        if(array == null) return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val xy = array.optJSONArray(i) ?: return@mapNotNull null
            GeoPoint(xy.optDouble(1),xy.optDouble(0)).takeIf { it.valid }
        }
    }
    private fun decodeRoute(data: JSONObject): RoadRoute {
        val length = data.optDouble("distance");val duration = data.optDouble("duration")
        val coords = decodePoints(data.optJSONObject("geometry")?.optJSONArray("coordinates"))
        require(length.isFinite() && duration.isFinite() && length >= 0 && duration >= 0 && coords.size >= 2)
        val steps = mutableListOf<Maneuver>()
        var at = 0.0
        val legs = data.optJSONArray("legs") ?: JSONArray()
        for(i in 0 until legs.length()) {
            val s = legs.optJSONObject(i)?.optJSONArray("steps") ?: continue
            for(j in 0 until s.length()) {
                val step = s.optJSONObject(j) ?: continue
                val m = step.optJSONObject("maneuver") ?: continue
                steps.add(Maneuver(at,m.optString("type"),m.optString("modifier"),step.optString("name"),m.optInt("exit",0).takeIf { it > 0 }))
                val geom = decodePoints(step.optJSONObject("geometry")?.optJSONArray("coordinates"))
                at += geom.zipWithNext().sumOf { (a,b) -> distanceMeters(a,b) }
            }
        }
        return RoadRoute(coords,length,duration,steps)
    }
    suspend fun leg(a: GeoPoint, b: GeoPoint): List<RoadRoute> {
        val result = get("route/v1/driving/${coordinates(listOf(a,b))}?overview=full&geometries=geojson&steps=true&alternatives=true")
        val arr = result.getJSONArray("routes")
        return (0 until minOf(arr.length(),3)).map { decodeRoute(arr.getJSONObject(it)) }.sortedBy { it.seconds }.also { require(it.isNotEmpty()) }
    }
    suspend fun tour(points: List<GeoPoint>, progress: (String) -> Unit): RoadRoute {
        require(points.size >= 2)
        val line = mutableListOf<GeoPoint>(); var km = 0.0; var sec = 0.0
        val batches = (0 until points.lastIndex step 55).toList()
        for((i, start) in batches.withIndex()) {
            currentCoroutineContext().ensureActive()
            progress("Tracé de la tournée · ${i+1}/${batches.size}")
            val coords = points.subList(start,minOf(start+56,points.size))
            val res = get("route/v1/driving/${coordinates(coords)}?overview=full&geometries=geojson&steps=false")
            val r = decodeRoute(res.getJSONArray("routes").getJSONObject(0))
            line.addAll(if(line.isEmpty()) r.points else r.points.drop(1)); km += r.distance; sec += r.seconds
        }
        return RoadRoute(line,km,sec)
    }
}
