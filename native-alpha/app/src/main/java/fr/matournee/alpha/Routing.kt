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

internal data class Maneuver(val atMeters: Double, val type: String, val modifier: String, val road: String, val exit: Int?, val providerText:String?=null)
internal data class RoadLeg(val distance:Double,val seconds:Double)
internal data class TimedSpan(val endMeters:Double,val seconds:Double)
internal data class RoadRoute(val points: List<GeoPoint>, val distance: Double, val seconds: Double, val maneuvers: List<Maneuver> = emptyList(),val legs:List<RoadLeg> = emptyList(),val timing:List<TimedSpan> = emptyList(),val engine:String="",val speedSections:List<RouteSpeed> = emptyList(),val trafficSections:List<RouteTraffic> = emptyList(),val trafficDelaySeconds:Int?=null,val relayState:RelayState?=null) {
    fun speedAt(along:Double):Int?=speedSections.filter{along>=it.startMeters+3&&along<it.endMeters-3}.map{it.kmh}.distinct().singleOrNull()
    /** Use actual provider segment durations when available; no traffic invented. */
    fun remainingTime(along:Double,totalGeometry:Double):Double?{
        if(timing.isEmpty()||totalGeometry<=0)return null
        val end=timing.last().endMeters
        if(end<=0)return null
        val at=(along/totalGeometry).coerceIn(0.0,1.0)*end
        var start=0.0;var left=0.0
        for(span in timing){
            val length=span.endMeters-start
            if(span.endMeters>at&&length>0)left+=span.seconds*((span.endMeters-max(start,at))/length).coerceIn(0.0,1.0)
            start=span.endMeters
        }
        return left.coerceIn(0.0,seconds)
    }
}
internal object RouteChoice {
    fun distinct(a:RoadRoute,b:RoadRoute):Boolean {
        if(abs(a.distance-b.distance)>100)return true
        // Sparse symmetric geometry comparison, not a difference in ETA alone.
        fun samples(r:RoadRoute):List<GeoPoint>{
            val stride=max(1,r.points.size/70)
            return r.points.filterIndexed{i,_->i%stride==0}+r.points.last()
        }
        val aa=samples(a);val bb=samples(b)
        fun deviation(x:List<GeoPoint>,y:List<GeoPoint>):Boolean {
            if(y.size<2)return false
            fun cross(p:GeoPoint,a:GeoPoint,b:GeoPoint):Double{
                val sy=111_195.0;val sx=sy*cos(Math.toRadians(p.latitude))
                val ax=(a.longitude-p.longitude)*sx;val ay=(a.latitude-p.latitude)*sy
                val dx=(b.longitude-a.longitude)*sx;val dy=(b.latitude-a.latitude)*sy
                val den=dx*dx+dy*dy;val f=if(den<.001)0.0 else (-(ax*dx+ay*dy)/den).coerceIn(0.0,1.0)
                return hypot(ax+dx*f,ay+dy*f)
            }
            return x.count{p->y.zipWithNext().minOf{(a,b)->cross(p,a,b)}>65.0}>=3
        }
        return deviation(aa,bb)||deviation(bb,aa)
    }
    /** Display a meaningful alternative, not every route returned by a provider.
     * Always preserve the chosen primary even if all alternatives are rejected. */
    fun usefulAlternative(primary:RoadRoute,other:RoadRoute):Boolean {
        if(listOf(primary,other).any{!it.seconds.isFinite()||it.seconds<=0||!it.distance.isFinite()||it.distance<=0||it.points.size<2})return false
        if(!distinct(primary,other))return false
        val extra=other.seconds-primary.seconds
        if(extra<=60.0)return true
        // A slightly slower but meaningfully shorter route may still be useful.
        val shorter=primary.distance-other.distance
        return extra<=min(180.0,max(60.0,primary.seconds*.12))&&shorter>=max(300.0,primary.distance*.08)
    }
    fun visible(routes:List<RoadRoute>):List<RoadRoute>{
        val first=routes.firstOrNull()?:return emptyList()
        return listOf(first)+listOfNotNull(routes.drop(1).filter{usefulAlternative(first,it)}.minByOrNull{it.seconds})
    }
    fun rankUseful(routes:List<RoadRoute>):List<RoadRoute>{
        val valid=routes.filter{it.seconds.isFinite()&&it.seconds>0&&it.distance.isFinite()&&it.distance>0&&it.points.size>=2}
        return visible(valid.sortedWith(compareBy<RoadRoute>{it.seconds}.thenBy{it.distance}))
    }
    fun rank(routes:List<RoadRoute>):List<RoadRoute>{
        val valid=routes.filter{it.seconds.isFinite()&&it.seconds>=0&&it.distance>=0&&it.points.size>=2}
        if(valid.isEmpty())return emptyList()
        val sorted=valid.sortedWith(compareBy<RoadRoute>{it.seconds}.thenBy{it.distance})
        val first=sorted.first()
        return listOf(first)+sorted.drop(1).firstOrNull{distinct(first,it)}.let{listOfNotNull(it)}
    }
}
internal data class RouteMatrix(val minutes: Array<DoubleArray>, val meters: Array<DoubleArray>)
internal data class PlannedTour(val order: List<Long>, val route: RoadRoute, val schedule: Schedule, val originalMinutes: Double, val departure: GeoPoint, val end: GeoPoint?,val estimatedOrder:Boolean=true,val comparisonMeters:Double?=null,val comparisonMinutes:Double?=null,val optimizationMs:Long?=null,val verificationBatches:Int?=null,val reusedPreparation:Boolean=false,val continuedPreparation:Boolean=false)
internal class RoutingFailure(val messageSafe:String,val status:Int=0,val canSplit:Boolean=false,val legIndex:Int?=null,val retryAtElapsed:Long=0L):Exception(messageSafe)

/** Honor both HTTP Retry-After formats. The local preparation allowance
 * does not alter or reset this provider cooldown, including on manual optimize. */
internal object RoutingRetryPolicy{
    fun delayMs(header:String?,wallNow:Long):Long{
        val value=header?.trim().orEmpty()
        val seconds=value.toLongOrNull()?.takeIf{it>=0}
        if(seconds!=null)return (seconds.coerceAtMost(Long.MAX_VALUE/2000)*1000).coerceAtLeast(2000)
        val date=runCatching{java.time.ZonedDateTime.parse(value,java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()}.getOrNull()
        return if(date==null)10_000L else (date-wallNow).coerceAtLeast(2000)
    }
}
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
    private suspend fun call(points:List<GeoPoint>,steps:Boolean,optimization:String,resource:String,quick:Boolean=false,onRequest:()->Unit={}):JSONObject=withContext(Dispatchers.IO){
        require(points.size in 2..12&&points.all{it.valid})
        val params=linkedMapOf("resource" to resource,"start" to coordinate(points.first()),"end" to coordinate(points.last()),"profile" to "car","optimization" to optimization,"geometryFormat" to "geojson","getSteps" to steps.toString(),"distanceUnit" to "meter","timeUnit" to "second","crs" to "EPSG:4326")
        // Bounded multi-waypoint requests, documented POST body. The IGN API
        // returns one portion per leg, which is checked before accepting it.
        val url=if(points.size==2)BASE+"?"+params.entries.joinToString("&"){encParam(it.key)+"="+encParam(it.value)}+(if(steps)"&waysAttributes=name"else "")else BASE
        val body=if(points.size>2)JSONObject().apply{params.forEach{(k,v)->put(k,if(k=="getSteps")steps else v)};put("intermediates",JSONArray(points.drop(1).dropLast(1).map(::coordinate)))}.toString()else null
        requestLock.withLock{
            val now=android.os.SystemClock.elapsedRealtime()
            if(rateUntil>now)throw RoutingFailure("Service routier temporairement limité. Réessaie après la pause du serveur.",429,retryAtElapsed=rateUntil)
            delay((lastRequestAt+300-now).coerceAtLeast(0))
            currentCoroutineContext().ensureActive()
            onRequest();lastRequestAt=android.os.SystemClock.elapsedRealtime()
        }
        val c=URL(url).openConnection() as HttpURLConnection
        try{
            c.connectTimeout=if(quick)3500 else 6000;c.readTimeout=if(quick)5500 else 16000;c.useCaches=false;c.instanceFollowRedirects=false
            c.setRequestProperty("Accept","application/json");c.setRequestProperty("User-Agent","HentMat-Android/30.0-rc7")
            if(body!=null){c.requestMethod="POST";c.doOutput=true;c.setRequestProperty("Content-Type","application/json; charset=utf-8");c.outputStream.use{it.write(body.toByteArray(Charsets.UTF_8))}}
            val status=c.responseCode
            if(status==429){
                val retry=requestLock.withLock{
                    val at=android.os.SystemClock.elapsedRealtime()
                    val hold=RoutingRetryPolicy.delayMs(c.getHeaderField("Retry-After"),System.currentTimeMillis())
                    rateUntil=maxOf(rateUntil,at+hold.coerceAtMost(Long.MAX_VALUE-at))
                    rateUntil
                }
                throw RoutingFailure("Service routier temporairement limité. Réessaie après la pause du serveur.",status,retryAtElapsed=retry)
            }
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
        val attr=step.optJSONObject("attributes")?:return step.optString("name").takeIf{it!="null"}.orEmpty()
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
            val legs=mutableListOf<RoadLeg>();val instructions=mutableListOf<Maneuver>();val timing=mutableListOf<TimedSpan>();var at=0.0;var validTiming=true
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
                    val length=if(geom.size>=2)segment else st.optDouble("distance",0.0).coerceAtLeast(0.0)*ds
                    at+=length
                    if(length>0.01){
                        val time=st.optDouble("duration",Double.NaN)*ts
                        if(!time.isFinite()||time<0)validTiming=false else timing.add(TimedSpan(at,time))
                    }
                }
            }
            require(abs(legs.sumOf{it.seconds}-duration)<=max(4.0,duration*.015)&&abs(legs.sumOf{it.distance}-distance)<=max(10.0,distance*.015))
            if(steps){
                val actual=line.zipWithNext().sumOf{(a,b)->distanceMeters(a,b)}
                // No fabricated turns. The final arrival is tied to the real end of the line.
                if(instructions.none{it.type=="arrive"})instructions.add(Maneuver(actual,"arrive","","",null))
                if(instructions.none{it.type!="unknown"})throw RoutingFailure("Instructions de guidage IGN non reconnues.")
            }
            val timedTotal=timing.sumOf{it.seconds}
            val profile=if(validTiming&&timedTotal>0&&abs(timedTotal-duration)<=max(10.0,duration*.08)&&timing.lastOrNull()?.endMeters?.let{it>0}==true)
                timing.map{it.copy(seconds=it.seconds*duration/timedTotal)} else emptyList()
            return RoadRoute(line,distance,duration,instructions,legs,profile)
        }catch(e:RoutingFailure){throw e}catch(_:Exception){throw RoutingFailure("Réponse routière IGN incomplète. Aucun itinéraire fictif affiché.",canSplit=expectedLegs>1)}
    }
    private data class CachedRoute(val route:RoadRoute,val at:Long)
    private val recentRoutes=object:LinkedHashMap<String,CachedRoute>(48,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,CachedRoute>?)=size>48
    }
    private suspend fun route(points:List<GeoPoint>,steps:Boolean,optimization:String="fastest",resource:String?=null,quick:Boolean=false,onRequest:()->Unit={}):RoadRoute{
        val key=points.joinToString(";"){String.format(Locale.US,"%.7f,%.7f",it.latitude,it.longitude)}+"|$steps|$optimization|${resource.orEmpty()}"
        synchronized(recentRoutes){recentRoutes[key]?.takeIf{android.os.SystemClock.elapsedRealtime()-it.at<300_000L}}?.let{return it.route}
        val result=withContext(Dispatchers.IO){if(resource==null)uncachedRoute(points,steps,optimization,quick,onRequest)else decodeIgn(call(points,steps,optimization,resource,quick,onRequest),points.size-1,steps).copy(engine=resource)}
        if(result.points.size<30_000)synchronized(recentRoutes){recentRoutes[key]=CachedRoute(result,android.os.SystemClock.elapsedRealtime())}
        return result
    }
    private suspend fun uncachedRoute(points:List<GeoPoint>,steps:Boolean,optimization:String,quick:Boolean,onRequest:()->Unit):RoadRoute{
        try{return decodeIgn(call(points,steps,optimization,"bdtopo-osrm",quick,onRequest),points.size-1,steps).copy(engine="bdtopo-osrm")}
        catch(e:CancellationException){throw e}catch(e:RoutingFailure){
            // Batch rejection: split first instead of repeating an identical
            // large request. For one real leg, try the other official engine.
            // Never retry authentication errors or circumvent a quota.
            val splittable=e.canSplit||e.status in setOf(400,404,413,414,422)
            if(points.size>2&&splittable)throw e
            if(e.status in 400..499&&e.status !in setOf(400,404,422))throw e
            return decodeIgn(call(points,steps,optimization,"bdtopo-valhalla",quick,onRequest),points.size-1,steps).copy(engine="bdtopo-valhalla")
        }
    }
    suspend fun leg(a:GeoPoint,b:GeoPoint):List<RoadRoute> = supervisorScope {
        val live=TomTomRelay.routes(a,b)
        if(live.routes.isNotEmpty())return@supervisorScope RouteChoice.visible(live.routes)
        // Compare two independent official car-route engines before driving.
        // Each candidate is a complete validated road route; never splice them.
        suspend fun candidate(engine:String,quick:Boolean):Result<RoadRoute>{
            return try{Result.success(route(listOf(a,b),true,resource=engine,quick=quick))}
            catch(e:CancellationException){throw e}catch(e:Exception){Result.failure(e)}
        }
        val primary=async{candidate("bdtopo-osrm",false)}
        val other=async{candidate("bdtopo-valhalla",true)}
        val results=listOf(primary.await(),other.await())
        val choices=RouteChoice.rank(results.mapNotNull{it.getOrNull()})
        if(choices.isEmpty())throw (results.firstNotNullOfOrNull{it.exceptionOrNull() as? RoutingFailure}?:RoutingFailure("Aucun itinéraire routier disponible."))
        RouteChoice.visible(choices).map{it.copy(relayState=live.state)}
    }
    suspend fun alternative(a:GeoPoint,b:GeoPoint,first:RoadRoute):RoadRoute? {
        if(first.engine=="tomtom")return null
        return try{route(listOf(a,b),true,"shortest",resource=first.engine.ifBlank{"bdtopo-osrm"},quick=true).takeIf{RouteChoice.usefulAlternative(first,it)}?.copy(relayState=first.relayState)}
        catch(e:CancellationException){throw e}catch(_:Exception){null}
    }
    fun estimateMatrix(points:List<GeoPoint>):RouteMatrix{
        require(points.size in 2..MAX_STOPS+2)
        val n=points.size;val meters=Array(n){i->DoubleArray(n){j->distanceMeters(points[i],points[j])*1.28}}
        return RouteMatrix(Array(n){i->DoubleArray(n){j->meters[i][j]/(42_000.0/60)}},meters)
    }
    suspend fun tour(points:List<GeoPoint>,cache:TourRoadCache?=null,preparing:Boolean=false,beforeFetch:()->Unit={},progress:(String)->Unit):RoadRoute =
        assembleTour(points,progress,parallelism=if(preparing)1 else 2,cache=cache){ batch ->
            // Cached requests cost no speculative allowance, even in the
            // inner routing cache; actual fallback HTTP attempts cost one each.
            if(preparing)route(batch,false,quick=true,onRequest=beforeFetch)
            else{beforeFetch();route(batch,false)}
        }

    // A real batch may contain an inaccessible point or exceed an engine's
    // request limits. Use bounded bisection and report the exact failing leg.
    // The injected fetch is the same routing implementation in production;
    // tests may inject a simulated provider without using the public quota.
    internal suspend fun assembleTour(points:List<GeoPoint>,progress:(String)->Unit,parallelism:Int=1,cache:TourRoadCache?=null,fetch:suspend(List<GeoPoint>)->RoadRoute):RoadRoute{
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
            val batch=points.subList(start,end+1)
            cache?.get(batch)?.let{return listOf(it)}
            if(attempts.incrementAndGet()>attemptLimit)throw RoutingFailure("Trop de tentatives de calcul. Réessaie dans quelques instants.")
            try{
                val result=fetch(batch)
                if(result.legs.size!=end-start||result.points.size<2)throw RoutingFailure("Tracé IGN incomplet.",canSplit=true)
                cache?.put(batch,result)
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
        val ranges=cache?.ranges(points,BATCH_LEGS)?: (0 until points.lastIndex step BATCH_LEGS).map{it..minOf(it+BATCH_LEGS,points.lastIndex)}
        for(window in ranges.chunked(parallelism.coerceIn(1,2))){
            val results=if(window.size==1)listOf(collect(window.first().first,window.first().last))
                else coroutineScope{window.map{span->async{collect(span.first,span.last)}}.awaitAll()}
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

