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
        }.let(RouteChoice::rankUseful)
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
internal enum class RelayState(val caption:String) {
    ACTIVE("TomTom actif"),
    GUEST("compte non connecté"),
    CONFIG("configuration indisponible"),
    SESSION("session Firebase à vérifier"),
    FORBIDDEN("authentification refusée (401/403)"),
    QUOTA("quota temporaire (429)"),
    REQUEST("requête refusée (400)"),
    NETWORK("connexion au relais impossible"),
    SERVER("service TomTom indisponible (5xx)"),
    INVALID("réponse TomTom non exploitable"),
    NO_ROUTE("aucun itinéraire TomTom"),
    NEARBY("arrêt très proche")
}
internal data class RelayAttempt(val routes:List<RoadRoute>,val state:RelayState)
internal data class RelayReply(val data:JSONObject?,val state:RelayState)
internal object TomTomRelay {
    @Volatile private var context:Context?=null
    @Volatile private var uid:String?=null
    private data class Cooldown(val until:Long=0,val state:RelayState=RelayState.NETWORK)
    @Volatile private var routeCooldown=Cooldown()
    @Volatile private var searchCooldown=Cooldown()
    private val requestMutex=Mutex()
    private var lastSearchAt=0L
    fun initialize(app:Context,accountUid:String?){
        context=app.applicationContext;uid=accountUid;routeCooldown=Cooldown();searchCooldown=Cooldown()
    }
    private fun cooldown(path:String)=if(path=="route")routeCooldown else searchCooldown
    private fun block(path:String,state:RelayState){
        val period=when(state){
            RelayState.FORBIDDEN->600_000L
            RelayState.QUOTA->900_000L
            RelayState.NETWORK,RelayState.SERVER,RelayState.SESSION->60_000L
            else->0L
        }
        if(period==0L)return
        val next=Cooldown(SystemClock.elapsedRealtime()+period,state)
        if(path=="route")routeCooldown=next else searchCooldown=next
    }
    internal fun classifyHttp(status:Int)=when(status){
        200->RelayState.ACTIVE
        400->RelayState.REQUEST
        401,403->RelayState.FORBIDDEN
        429->RelayState.QUOTA
        in 500..599->RelayState.SERVER
        else->RelayState.CONFIG
    }
    private fun request(path:String,body:JSONObject,id:String):RelayReply{
        val c=URL(TomTomConfig.RELAY+"/v1/"+path).openConnection() as HttpURLConnection
        try{
            // The first Worker call can include public-key discovery, quota reservation and provider IO.
            c.requestMethod="POST";c.connectTimeout=4000;c.readTimeout=14500;c.instanceFollowRedirects=false;c.useCaches=false
            c.setRequestProperty("Authorization","Bearer $id");c.setRequestProperty("Accept","application/json")
            c.setRequestProperty("Content-Type","application/json");c.doOutput=true
            c.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))}
            val status=classifyHttp(c.responseCode)
            if(status!=RelayState.ACTIVE)return RelayReply(null,status)
            val raw=c.inputStream.bufferedReader(Charsets.UTF_8).use{r->val out=StringBuilder();val buff=CharArray(8192);while(true){val n=r.read(buff);if(n<0)break;if(out.length+n>3_000_000)error("oversize");out.append(buff,0,n)};out.toString()}
            return RelayReply(runCatching{JSONObject(raw)}.getOrNull(),RelayState.ACTIVE)
        }finally{c.disconnect()}
    }
    private suspend fun call(path:String,body:JSONObject):RelayReply=withContext(Dispatchers.IO){
        val app=context?:return@withContext RelayReply(null,RelayState.CONFIG)
        val account=uid?:return@withContext RelayReply(null,RelayState.GUEST)
        if(!TomTomConfig.RELAY.startsWith("https://"))return@withContext RelayReply(null,RelayState.CONFIG)
        val recent=cooldown(path)
        if(SystemClock.elapsedRealtime()<recent.until)return@withContext RelayReply(null,recent.state)
        // Search failures cannot silently disable navigation, and vice versa.
        if(path=="search")requestMutex.withLock{
            val now=SystemClock.elapsedRealtime();delay((lastSearchAt+800-now).coerceAtLeast(0));lastSearchAt=SystemClock.elapsedRealtime()
        }
        var result=RelayReply(null,RelayState.NETWORK)
        for(attempt in 0..1){
            val id=try {NativeAccount.token(app,account,forceRefresh=attempt==1).idToken}
                catch(e:CancellationException){throw e}
                catch(_:Exception){block(path,RelayState.SESSION);return@withContext RelayReply(null,RelayState.SESSION)}
            if(id.isBlank()||uid!=account)return@withContext RelayReply(null,RelayState.SESSION)
            result=try{request(path,body,id)}catch(e:CancellationException){throw e}catch(_:Exception){RelayReply(null,RelayState.NETWORK)}
            ensureActive()
            // Once, renew the legitimate Firebase credential. Never bypass server authorization.
            if(result.state!=RelayState.FORBIDDEN||attempt==1)break
        }
        block(path,result.state)
        if(result.state==RelayState.ACTIVE&&result.data==null)RelayReply(null,RelayState.INVALID)else result
    }
    private fun point(p:GeoPoint)=JSONArray().put(p.latitude).put(p.longitude)
    suspend fun routes(a:GeoPoint,b:GeoPoint):RelayAttempt{
        if(distanceMeters(a,b)<4)return RelayAttempt(emptyList(),RelayState.NEARBY)
        val body=JSONObject().put("points",JSONArray().put(point(a)).put(point(b)))
        val reply=call("route",body)
        val data=reply.data?:return RelayAttempt(emptyList(),reply.state)
        val routes=withContext(Dispatchers.Default){TomTomDecoder.decode(data,a,b)}
        val state=if(routes.isNotEmpty())RelayState.ACTIVE else if(data.optJSONArray("routes")?.length()==0)RelayState.NO_ROUTE else RelayState.INVALID
        return RelayAttempt(routes,state)
    }
    suspend fun search(query:String,center:GeoPoint?,codes:Set<String>):List<Candidate>{
        if(uid==null||query.trim().length<3)return emptyList()
        val body=JSONObject().put("query",query.take(140));center?.let{body.put("center",point(it))}
        val data=call("search",body).data?:return emptyList()
        return TomTomDecoder.places(data,codes)
    }
}
