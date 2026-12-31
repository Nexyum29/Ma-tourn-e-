package fr.matournee.alpha

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.*

internal data class Maneuver(val atMeters: Double, val type: String, val modifier: String, val road: String, val exit: Int?)
internal data class RoadLeg(val distance:Double,val seconds:Double)
internal data class RoadRoute(val points: List<GeoPoint>, val distance: Double, val seconds: Double, val maneuvers: List<Maneuver> = emptyList(),val legs:List<RoadLeg> = emptyList())
internal data class RouteMatrix(val minutes: Array<DoubleArray>, val meters: Array<DoubleArray>)
internal data class PlannedTour(val order: List<Long>, val route: RoadRoute, val schedule: Schedule, val originalMinutes: Double, val departure: GeoPoint, val end: GeoPoint?,val estimatedOrder:Boolean=true)
internal class RoutingFailure(val messageSafe:String,val status:Int=0,val canSplit:Boolean=false,val legIndex:Int?=null):Exception(messageSafe)

/** All displayed paths, guidance instructions and times are from the IGN road
 * service, not straight-line estimates. Local distances are used ONLY for
 * proposing orders until a dedicated all-pairs routing server is available. */
internal object Routing {
    private const val BASE="https://data.geopf.fr/navigation/itineraire"
    private const val BATCH_LEGS=8
    private val requestLock=Mutex()
    private var lastRequestAt=0L
    private var rateUntil=0L
    private fun coordinate(p:GeoPoint):String{
        require(p.valid);return String.format(Locale.US,"%.6f,%.6f",p.longitude,p.latitude)
    }
    private fun encParam(v:String)=URLEncoder.encode(v,"UTF-8")
    private suspend fun call(points:List<GeoPoint>,steps:Boolean,optimization:String,resource:String):JSONObject=withContext(Dispatchers.IO){
        require(points.size in 2..12&&points.all{it.valid})
        val params=linkedMapOf("resource" to resource,"start" to coordinate(points.first()),"end" to coordinate(points.last()),"profile" to "car","optimization" to optimization,"geometryFormat" to "geojson","getSteps" to steps.toString(),"distanceUnit" to "meter","timeUnit" to "second","crs" to "EPSG:4326")
        // Bounded multi-waypoint requests, documented POST body. The IGN API
        // returns one portion per leg, which is checked before accepting it.
        val url=if(points.size==2)BASE+"?"+params.entries.joinToString("&"){encParam(it.key)+"="+encParam(it.value)}+(if(steps)"&waysAttributes=name"else "")else BASE
        val body=if(points.size>2)JSONObject().apply{params.forEach{(k,v)->put(k,if(k=="getSteps")steps else v)};put("intermediates",JSONArray(points.drop(1).dropLast(1).map(::coordinate)))}.toString()else null
        requestLock.withLock{
            val now=android.os.SystemClock.elapsedRealtime()
            if(rateUntil>now)throw RoutingFailure("Service routier temporairement limité. Réessaie dans quelques instants.",429)
            delay((lastRequestAt+300-now).coerceAtLeast(0));lastRequestAt=android.os.SystemClock.elapsedRealtime()
        }
        val c=URL(url).openConnection() as HttpURLConnection
        try{
            c.connectTimeout=6000;c.readTimeout=16000;c.useCaches=false;c.instanceFollowRedirects=false
            c.setRequestProperty("Accept","application/json");c.setRequestProperty("User-Agent","HentMat-Android/30.0-rc5")
            if(body!=null){c.requestMethod="POST";c.doOutput=true;c.setRequestProperty("Content-Type","application/json; charset=utf-8");c.outputStream.use{it.write(body.toByteArray(Charsets.UTF_8))}}
            val status=c.responseCode
            if(status==429){requestLock.withLock{rateUntil=android.os.SystemClock.elapsedRealtime()+(c.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(2,120)?:10)*1000};throw RoutingFailure("Service routier temporairement limité. Réessaie dans quelques instants.",status)}
            if(status !in 200..299)throw RoutingFailure(if(status in 400..499)"Aucun itinéraire routier disponible pour ces points (IGN $status)."else"Serveur routier IGN indisponible ($status).",status)
            val raw=c.inputStream.bufferedReader(Charsets.UTF_8).use{r->val out=StringBuilder();val buff=CharArray(8192);while(true){val n=r.read(buff);if(n<0)break;if(out.length+n>12_000_000)throw RoutingFailure("Itinéraire trop volumineux.",canSplit=points.size>2);out.append(buff,0,n)};out.toString()}
            JSONObject(raw)
        }catch(e:CancellationException){throw e}catch(e:RoutingFailure){throw e}catch(_:Exception){throw RoutingFailure("Connexion au serveur routier IGN indisponible. Vérifie Internet puis réessaie.")}
        finally{c.disconnect()}
    }
    private fun geometry(j:JSONObject?):List<GeoPoint>{
        val a=j?.optJSONArray("coordinates")?:return emptyList()
        if(a.length()>180_000||j.optString("type")!="LineString")return emptyList()
        return (0 until a.length()).map{i->val xy=a.getJSONArray(i);GeoPoint(xy.getDouble(1),xy.getDouble(0)).also{require(it.valid)}}
    }
    private fun scaleDistance(unit:String)=when(unit.lowercase(Locale.ROOT)){"meter","m"->1.0;"kilometer","km"->1000.0;else->error("Unité de distance inconnue")}
    private fun scaleTime(unit:String)=when(unit.lowercase(Locale.ROOT)){"second","s"->1.0;"minute","min"->60.0;"hour","h"->3600.0;else->error("Unité de durée inconnue")}
    private fun roadName(step:JSONObject):String{
        val attr=step.optJSONObject("attributes")?:return ""
        val name=attr.optJSONObject("name")
        return (if(name!=null)listOf("cpx_numero","nom_1_gauche","nom_1_droite","cpx_toponyme").map{name.optString(it)}.firstOrNull{it.isNotBlank()&&it!="null"}.orEmpty()else attr.optString("name")).takeIf{it!="null"}.orEmpty()
    }
    internal fun decodeIgn(data:JSONObject,expectedLegs:Int,steps:Boolean):RoadRoute{
        try{
            val ds=scaleDistance(data.getString("distanceUnit"));val ts=scaleTime(data.getString("timeUnit"))
            val distance=data.getDouble("distance")*ds;val duration=data.getDouble("duration")*ts
            val line=geometry(data.optJSONObject("geometry"))
            require(distance.isFinite()&&duration.isFinite()&&distance>=0&&duration>=0&&line.size>=2)
            val portions=data.getJSONArray("portions");require(portions.length()==expectedLegs)
            val legs=mutableListOf<RoadLeg>();val instructions=mutableListOf<Maneuver>();var at=0.0
            for(i in 0 until portions.length()){
                val leg=portions.getJSONObject(i);val d=leg.getDouble("distance")*ds;val t=leg.getDouble("duration")*ts
                require(d.isFinite()&&t.isFinite()&&d>=0&&t>=0);legs.add(RoadLeg(d,t))
                if(!steps)continue
                val ls=leg.optJSONArray("steps")?:throw RoutingFailure("Instructions de guidage IGN indisponibles.")
                for(k in 0 until ls.length()){
                    val st=ls.getJSONObject(k);val ins=st.optJSONObject("instruction")
                    val type=ins?.optString("type").orEmpty().lowercase(Locale.ROOT).replace('_',' ')
                    val modifier=ins?.optString("modifier").orEmpty().lowercase(Locale.ROOT).replace('_',' ')
                    val validTypes=setOf("depart","arrive","turn","continue","new name","merge","on ramp","off ramp","fork","end of road","roundabout","rotary","roundabout turn","exit roundabout","exit rotary","notification")
                    val recognized=type.takeIf{it in validTypes}?:"unknown"
                    instructions.add(Maneuver(at,recognized,modifier,roadName(st),ins?.optInt("exit",0)?.takeIf{it>0}))
                    val geom=geometry(st.optJSONObject("geometry"));val segment=geom.zipWithNext().sumOf{(a,b)->distanceMeters(a,b)}
                    at+=if(geom.size>=2)segment else st.optDouble("distance",0.0).coerceAtLeast(0.0)*ds
                }
            }
            require(abs(legs.sumOf{it.seconds}-duration)<=max(4.0,duration*.015)&&abs(legs.sumOf{it.distance}-distance)<=max(10.0,distance*.015))
            if(steps){
                val actual=line.zipWithNext().sumOf{(a,b)->distanceMeters(a,b)}
                // No fabricated turns. The final arrival is tied to the real end of the line.
                if(instructions.none{it.type=="arrive"})instructions.add(Maneuver(actual,"arrive","","",null))
                if(instructions.none{it.type !in listOf("depart","arrive","unknown")}&&actual>250)throw RoutingFailure("Instructions de guidage IGN non reconnues.")
            }
            return RoadRoute(line,distance,duration,instructions,legs)
        }catch(e:RoutingFailure){throw e}catch(_:Exception){throw RoutingFailure("Réponse routière IGN incomplète. Aucun itinéraire fictif affiché.",canSplit=expectedLegs>1)}
    }
    private data class CachedRoute(val route:RoadRoute,val at:Long)
    private val recentRoutes=object:LinkedHashMap<String,CachedRoute>(48,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,CachedRoute>?)=size>48
    }
    private suspend fun route(points:List<GeoPoint>,steps:Boolean,optimization:String="fastest"):RoadRoute{
        val key=points.joinToString(";"){String.format(Locale.US,"%.7f,%.7f",it.latitude,it.longitude)}+"|$steps|$optimization"
        synchronized(recentRoutes){recentRoutes[key]?.takeIf{android.os.SystemClock.elapsedRealtime()-it.at<300_000L}}?.let{return it.route}
        val result=uncachedRoute(points,steps,optimization)
        if(result.points.size<30_000)synchronized(recentRoutes){recentRoutes[key]=CachedRoute(result,android.os.SystemClock.elapsedRealtime())}
        return result
    }
    private suspend fun uncachedRoute(points:List<GeoPoint>,steps:Boolean,optimization:String):RoadRoute{
        try{return decodeIgn(call(points,steps,optimization,"bdtopo-osrm"),points.size-1,steps)}
        catch(e:CancellationException){throw e}catch(e:RoutingFailure){
            // Batch rejection: split first instead of repeating an identical
            // large request. For one real leg, try the other official engine.
            // Never retry authentication errors or circumvent a quota.
            val splittable=e.canSplit||e.status in setOf(400,404,413,414,422)
            if(points.size>2&&splittable)throw e
            if(e.status in 400..499&&e.status !in setOf(400,404,422))throw e
            return decodeIgn(call(points,steps,optimization,"bdtopo-valhalla"),points.size-1,steps)
        }
    }
    suspend fun leg(a:GeoPoint,b:GeoPoint):List<RoadRoute> = listOf(route(listOf(a,b),true))
    suspend fun alternative(a:GeoPoint,b:GeoPoint,first:RoadRoute):RoadRoute? {
        return try{route(listOf(a,b),true,"shortest").takeIf{abs(it.distance-first.distance)>70||abs(it.seconds-first.seconds)>25}}
        catch(e:CancellationException){throw e}catch(_:Exception){null}
    }
    fun estimateMatrix(points:List<GeoPoint>):RouteMatrix{
        require(points.size in 2..MAX_STOPS+2)
        val n=points.size;val meters=Array(n){i->DoubleArray(n){j->distanceMeters(points[i],points[j])*1.28}}
        return RouteMatrix(Array(n){i->DoubleArray(n){j->meters[i][j]/(42_000.0/60)}},meters)
    }
    suspend fun tour(points:List<GeoPoint>,progress:(String)->Unit):RoadRoute =
        assembleTour(points,progress,parallelism=2){ batch -> route(batch,false) }

    // A real batch may contain an inaccessible point or exceed an engine's
    // request limits. Use bounded bisection and report the exact failing leg.
    // The injected fetch is the same routing implementation in production;
    // tests may inject a simulated provider without using the public quota.
    internal suspend fun assembleTour(points:List<GeoPoint>,progress:(String)->Unit,parallelism:Int=1,fetch:suspend(List<GeoPoint>)->RoadRoute):RoadRoute{
        require(points.size in 2..MAX_STOPS+2&&points.all{it.valid})
        val line=mutableListOf<GeoPoint>();val legs=mutableListOf<RoadLeg>();var distance=0.0;var seconds=0.0
        fun report(){progress("Optimisation en cours · ${legs.size}/${points.lastIndex} portions")}
        fun add(r:RoadRoute){
            line.addAll(if(line.lastOrNull()==r.points.first())r.points.drop(1)else r.points)
            legs.addAll(r.legs);distance+=r.distance;seconds+=r.seconds;report()
        }
        // Limit attempts even in a worst-case provider rejection scenario.
        // A quota response always stops immediately, regardless of batch size.
        val attempts=java.util.concurrent.atomic.AtomicInteger()
        val attemptLimit=points.lastIndex*2
        suspend fun collect(start:Int,end:Int):List<RoadRoute>{
            currentCoroutineContext().ensureActive()
            if(start==end)return emptyList()
            val duplicate=(start until end).firstOrNull{coordinate(points[it])==coordinate(points[it+1])}
            if(duplicate!=null){
                // Retain zero-length portions in order, without sending duplicate waypoints.
                val zero=RoadRoute(listOf(points[duplicate],points[duplicate+1]),0.0,0.0,legs=listOf(RoadLeg(0.0,0.0)))
                return collect(start,duplicate)+listOf(zero)+collect(duplicate+1,end)
            }
            if(attempts.incrementAndGet()>attemptLimit)throw RoutingFailure("Trop de tentatives de calcul. Réessaie dans quelques instants.")
            val batch=points.subList(start,end+1)
            try{
                val result=fetch(batch)
                if(result.legs.size!=end-start||result.points.size<2)throw RoutingFailure("Tracé IGN incomplet.",canSplit=true)
                return listOf(result)
            }catch(e:CancellationException){throw e}catch(e:RoutingFailure){
                val splittable=e.canSplit||e.status in setOf(400,404,413,414,422)
                if(e.status==429||!splittable)throw e
                if(end-start==1)throw RoutingFailure(e.messageSafe,e.status,e.canSplit,start)
                val mid=start+(end-start)/2
                return collect(start,mid)+collect(mid,end)
            }
        }
        report()
        // Two independent batches at most, under the same global 300 ms
        // request spacing. Merge by their original order, never arrival order.
        val starts=(0 until points.lastIndex step BATCH_LEGS).toList()
        for(window in starts.chunked(parallelism.coerceIn(1,2))){
            val results=if(window.size==1)listOf(collect(window.first(),minOf(window.first()+BATCH_LEGS,points.lastIndex)))
                else coroutineScope{window.map{start->async{collect(start,minOf(start+BATCH_LEGS,points.lastIndex))}}.awaitAll()}
            results.flatten().forEach(::add)
        }
        if(legs.size!=points.size-1)throw RoutingFailure("Tracé IGN incomplet. Les arrêts sont conservés.")
        if(line.isEmpty())line.addAll(listOf(points.first(),points.first()))
        return RoadRoute(line,distance,seconds,legs=legs)
    }
    /** Put only actual validated leg timings into the matrix used to compute
     * the final displayed schedule; every missing arc stays unreachable. */
    fun verifiedMatrix(order:List<Int>,route:RoadRoute,n:Int,endIndex:Int?):Array<DoubleArray>{
        val path=listOf(0)+order.map{it+1}+listOfNotNull(endIndex)
        require(route.legs.size==path.size-1)
        val values=Array(n){DoubleArray(n){Double.POSITIVE_INFINITY}}
        for((i,edge) in path.zipWithNext().withIndex())values[edge.first][edge.second]=route.legs[i].seconds/60.0
        return values
    }
}

