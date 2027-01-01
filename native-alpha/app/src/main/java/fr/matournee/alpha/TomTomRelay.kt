package fr.matournee.alpha

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.*

/** Only the trusted relay URL is distributed. No provider credential on Android. */
internal object TomTomConfig {
    const val RELAY = "https://hent-mat-tomtom.hent-mat.workers.dev"
}
internal data class RouteSpeed(val startMeters:Double,val endMeters:Double,val kmh:Int)
internal data class RouteTraffic(val first:Int,val last:Int,val delaySeconds:Int,val severity:Int)
internal object TomTomDecoder {
    private fun JSONObject.text(key:String)=optString(key).takeIf{it!="null"&&it.isNotBlank()}?.trim().orEmpty()
    private fun coordinate(j:JSONObject)=GeoPoint(j.getDouble("latitude"),j.getDouble("longitude")).also{require(it.valid)}
    private fun maneuver(code:String):Pair<String,String> = when(code){
        "DEPART"->"depart" to ""
        "ARRIVE","ARRIVE_LEFT","ARRIVE_RIGHT"->"arrive" to ""
        "KEEP_LEFT","BEAR_LEFT"->"fork" to "slight left"
        "KEEP_RIGHT","BEAR_RIGHT"->"fork" to "slight right"
        "TURN_LEFT","SHARP_LEFT"->"turn" to "left"
        "TURN_RIGHT","SHARP_RIGHT"->"turn" to "right"
        "MAKE_UTURN","TRY_MAKE_UTURN"->"turn" to "uturn"
        "MOTORWAY_EXIT_LEFT"->"off ramp" to "slight left"
        "MOTORWAY_EXIT_RIGHT"->"off ramp" to "slight right"
        "TAKE_EXIT"->"off ramp" to ""
        "ENTER_MOTORWAY","ENTER_FREEWAY","ENTER_HIGHWAY","ENTRANCE_RAMP"->"on ramp" to ""
        "ROUNDABOUT_CROSS","ROUNDABOUT_RIGHT","ROUNDABOUT_LEFT","ROUNDABOUT_BACK"->"roundabout" to ""
        "STRAIGHT","FOLLOW"->"continue" to "straight"
        "TAKE_FERRY","SWITCH_PARALLEL_ROAD","SWITCH_MAIN_ROAD"->"turn" to ""
        else->"unknown" to ""
    }
    fun decode(data:JSONObject,a:GeoPoint,b:GeoPoint):List<RoadRoute>{
        val rows=data.optJSONArray("routes")?:return emptyList()
        return (0 until minOf(rows.length(),3)).mapNotNull{ i->
            runCatching{route(rows.getJSONObject(i),a,b)}.getOrNull()
        }.let(RouteChoice::rank)
    }
    private fun route(j:JSONObject,a:GeoPoint,b:GeoPoint):RoadRoute{
        val summary=j.getJSONObject("summary")
        val distance=summary.getDouble("lengthInMeters")
        val seconds=summary.getDouble("travelTimeInSeconds")
        require(distance.isFinite()&&distance>0&&seconds.isFinite()&&seconds>0)
        val legs=j.getJSONArray("legs");require(legs.length()==1)
        val line=legs.getJSONObject(0).getJSONArray("points");require(line.length() in 2..100000)
        val points=(0 until line.length()).map{coordinate(line.getJSONObject(it))}
        require(distanceMeters(a,points.first())<350&&distanceMeters(b,points.last())<350)
        val cumulative=DoubleArray(points.size)
        for(i in 1 until points.size)cumulative[i]=cumulative[i-1]+distanceMeters(points[i-1],points[i])
        val total=cumulative.last();require(total>0&&abs(total-distance)<max(200.0,distance*.15))
        val guidance=j.getJSONObject("guidance").getJSONArray("instructions")
        require(guidance.length() in 1..10000)
        val maneuvers=mutableListOf<Maneuver>();val timing=mutableListOf<TimedSpan>()
        var timeAt=0.0;var lengthAt=0.0;var validTiming=true
        for(i in 0 until guidance.length()){
            val m=guidance.getJSONObject(i);val (type,modifier)=maneuver(m.text("maneuver"))
            val offset=m.optDouble("routeOffsetInMeters",Double.NaN)
            if(!offset.isFinite()||offset<0||offset>distance+100){validTiming=false;continue}
            // Provider offsets are in measured road metres; project onto actual route length.
            val at=(offset/distance*total).coerceIn(0.0,total)
            val street=m.text("street").ifBlank{m.text("streetName")}
            val numbers=m.optJSONArray("roadNumbers")
            val road=(0 until (numbers?.length()?:0)).mapNotNull{ k->numbers?.optString(k)?.takeIf{it.isNotBlank()&&it!="null"&&!it.startsWith("{")} }.joinToString(" / ").ifBlank{street}
            val human=m.text("message").take(150).takeIf{it.isNotBlank()&&!it.contains('<')}
            maneuvers.add(Maneuver(at,type,modifier,road,m.optInt("roundaboutExitNumber",0).takeIf{it>0},human))
            val t=m.optDouble("travelTimeInSeconds",Double.NaN)
            if(!t.isFinite()||t<timeAt||t>seconds+5||at<lengthAt){validTiming=false}
            else if(at>lengthAt+.01){
                timing.add(TimedSpan(at,t-timeAt));timeAt=t;lengthAt=at
            }
        }
        require(maneuvers.isNotEmpty()&&maneuvers.any{it.type!="unknown"})
        if(maneuvers.none{it.type=="arrive"})maneuvers.add(Maneuver(total,"arrive","","",null))
        if(lengthAt<total-.01&&seconds>=timeAt)timing.add(TimedSpan(total,seconds-timeAt))
        val sum=timing.sumOf{it.seconds}
        val validatedTiming=if(validTiming&&sum>0&&abs(sum-seconds)<=max(4.0,seconds*.03)&&abs((timing.lastOrNull()?.endMeters?:0.0)-total)<1)timing.map{it.copy(seconds=it.seconds*seconds/sum)}else emptyList()
        val speeds=mutableListOf<RouteSpeed>();val incidents=mutableListOf<RouteTraffic>()
        val sections=j.optJSONArray("sections")
        for(i in 0 until minOf(sections?.length()?:0,10000)){
            val s=sections!!.optJSONObject(i)?:continue
            val start=s.optInt("startPointIndex",-1);val end=s.optInt("endPointIndex",-1)
            if(start !in points.indices||end !in points.indices||end<=start)continue
            when(s.text("sectionType")){
                "SPEED_LIMIT"->{val kmh=s.optInt("maxSpeedLimitInKmh",-1);if(kmh in 5..150)speeds.add(RouteSpeed(cumulative[start],cumulative[end],kmh))}
                "TRAFFIC"->{val delay=s.optInt("delayInSeconds",0).coerceAtLeast(0);val severity=s.optInt("magnitudeOfDelay",0)
                    if(delay>0||s.text("simpleCategory") in setOf("JAM","ROAD_CLOSURE","ROAD_WORK"))
                        incidents.add(RouteTraffic(start,end,delay,severity.coerceIn(0,4)))}
            }
        }
        return RoadRoute(points,distance,seconds,maneuvers.sortedBy{it.atMeters},listOf(RoadLeg(distance,seconds)),validatedTiming,
            "tomtom",speeds,incidents,summary.optInt("trafficDelayInSeconds",-1).takeIf{it>=0})
    }
    fun places(data:JSONObject,codes:Set<String>):List<Candidate>{
        val rows=data.optJSONArray("results")?:return emptyList()
        return (0 until minOf(rows.length(),20)).mapNotNull{ i->runCatching{
            val row=rows.getJSONObject(i);val poi=row.getJSONObject("poi");val addr=row.getJSONObject("address")
            val name=poi.text("name");val address=addr.text("freeformAddress");val code=addr.text("postalCode").take(5)
            require(name.isNotBlank()&&address.isNotBlank()&&addr.text("countryCode")=="FR")
            require(codes.isEmpty()||code in codes)
            val pos=row.getJSONObject("position");val point=GeoPoint(pos.getDouble("lat"),pos.getDouble("lon"))
            require(point.valid&&point.latitude in 41.0..52.0&&point.longitude in -6.0..10.0)
            val label=if(address.contains(name,ignoreCase=true))address else "$name, $address"
            Candidate(point,label,true,false,name,"","")
        }.getOrNull()}
    }
}
internal object TomTomRelay {
    @Volatile private var context:Context?=null
    @Volatile private var uid:String?=null
    @Volatile private var blockedUntil=0L
    private val requestMutex=Mutex()
    private var lastSearchAt=0L
    val enabled:Boolean get()=uid!=null&&TomTomConfig.RELAY.startsWith("https://")&&SystemClock.elapsedRealtime()>=blockedUntil
    fun initialize(app:Context,accountUid:String?){
        context=app.applicationContext;uid=accountUid;blockedUntil=0L
    }
    private suspend fun call(path:String,body:JSONObject):JSONObject?=withContext(Dispatchers.IO){
        if(!enabled)return@withContext null
        val app=context?:return@withContext null
        val account=uid?:return@withContext null
        // Search is the only frequent operation: rate limited and never called by GPS fixes.
        if(path=="search")requestMutex.withLock{
            val now=SystemClock.elapsedRealtime();delay((lastSearchAt+800-now).coerceAtLeast(0));lastSearchAt=SystemClock.elapsedRealtime()
        }
        try{
            val id=NativeAccount.token(app,account).idToken
            if(id.isBlank()||uid!=account)return@withContext null
            val c=URL(TomTomConfig.RELAY+"/v1/"+path).openConnection() as HttpURLConnection
            try{
                c.requestMethod="POST";c.connectTimeout=3500;c.readTimeout=8500;c.instanceFollowRedirects=false;c.useCaches=false
                c.setRequestProperty("Authorization","Bearer $id");c.setRequestProperty("Accept","application/json")
                c.setRequestProperty("Content-Type","application/json");c.doOutput=true
                c.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))}
                val status=c.responseCode
                if(status!=200){
                    blockedUntil=SystemClock.elapsedRealtime()+when(status){401,403->3_600_000L;429->900_000L;else->60_000L}
                    return@withContext null
                }
                val raw=c.inputStream.bufferedReader(Charsets.UTF_8).use{r->val out=StringBuilder();val buff=CharArray(8192);while(true){val n=r.read(buff);if(n<0)break;if(out.length+n>3_000_000)error("oversize");out.append(buff,0,n)};out.toString()}
                ensureActive()
                JSONObject(raw)
            }finally{c.disconnect()}
        }catch(e:CancellationException){throw e}catch(_:Exception){blockedUntil=SystemClock.elapsedRealtime()+60_000L;null}
    }
    private fun point(p:GeoPoint)=JSONArray().put(p.latitude).put(p.longitude)
    suspend fun routes(a:GeoPoint,b:GeoPoint):List<RoadRoute> {
        if(!enabled||distanceMeters(a,b)<4)return emptyList()
        val body=JSONObject().put("points",JSONArray().put(point(a)).put(point(b)))
        val data=call("route",body)?:return emptyList()
        return withContext(Dispatchers.Default){TomTomDecoder.decode(data,a,b)}
    }
    suspend fun search(query:String,center:GeoPoint?,codes:Set<String>):List<Candidate>{
        if(!enabled||query.trim().length<3)return emptyList()
        val body=JSONObject().put("query",query.take(140));center?.let{body.put("center",point(it))}
        val data=call("search",body)?:return emptyList()
        return TomTomDecoder.places(data,codes)
    }
}
