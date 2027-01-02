package fr.matournee.alpha

import kotlin.math.*

internal data class Progress(val along: Double, val cross: Double, val matched: GeoPoint?, val next: Maneuver?, val toNext: Double, val remaining: Double, val routeBearing: Double? = null, val currentRoad:String="", val providerRemainingSeconds:Double?=null)
internal class RouteTracker(private val route: RoadRoute) {
    private val coordinates = route.points
    private val cumulative = DoubleArray(coordinates.size)
    init { for(i in 1 until coordinates.size) cumulative[i] = cumulative[i-1]+distanceMeters(coordinates[i-1],coordinates[i]) }
    val total get() = cumulative.lastOrNull() ?: 0.0
    fun project(point: GeoPoint, prior: Double?, maxAhead: Double = 180.0, heading:Double?=null): Progress {
        if(coordinates.size < 2 || !point.valid) return Progress(0.0,Double.POSITIVE_INFINITY,null,null,0.0,total)
        val rad = Math.PI/180
        val scaleY = 6371000.0 * rad; val scaleX = scaleY * cos(point.latitude*rad)
        var closest = Double.POSITIVE_INFINITY; var score=Double.POSITIVE_INFINITY; var along = prior ?: 0.0; var matched: GeoPoint? = null; var bearing: Double? = null
        val lower=(prior?.minus(65.0)?:0.0).coerceAtLeast(0.0)
        val upper=if(prior==null)800.0 else prior+maxAhead
        val index=cumulative.binarySearch(lower)
        val begin=(if(index<0)-index-2 else index-1).coerceAtLeast(0)
        for(i in begin until coordinates.lastIndex) {
            if(cumulative[i]>upper)break
            val a=coordinates[i];val b=coordinates[i+1]
            val ax=(a.longitude-point.longitude)*scaleX; val ay=(a.latitude-point.latitude)*scaleY
            val dx=(b.longitude-a.longitude)*scaleX; val dy=(b.latitude-a.latitude)*scaleY
            val denom=dx*dx+dy*dy
            val f=if(denom<=1e-8)0.0 else (-(ax*dx+ay*dy)/denom).coerceIn(0.0,1.0)
            val dist=hypot(ax+f*dx,ay+f*dy)
            val direction=if(denom>1.0)((Math.toDegrees(atan2(dx,dy))+360)%360)else null
            val penalty=if(heading!=null&&direction!=null) (DisplayLocation.headingDelta(heading,direction)/180.0).pow(2)*24.0 else 0.0
            if(dist+penalty<score) { score=dist+penalty; closest=dist; along=cumulative[i]+(cumulative[i+1]-cumulative[i])*f
                matched=GeoPoint(a.latitude+(b.latitude-a.latitude)*f,a.longitude+(b.longitude-a.longitude)*f);bearing=direction }
        }
        // Never announce an apparently passed turn purely because a nearby
        // parallel segment is slightly closer. A new leg resets the tracker.
        if(prior!=null) along=max(prior-12,along)
        val next=route.maneuvers.firstOrNull { meaningfulManeuver(it) && it.atMeters >= along-5.0 }
            ?: route.maneuvers.lastOrNull { it.type=="arrive" }
        val road=route.maneuvers.lastOrNull{it.atMeters<=along+3&&it.road.isNotBlank()}?.road.orEmpty()
        return Progress(along,closest,matched,next,max(0.0,(next?.atMeters ?: total)-along),max(0.0,total-along),bearing,road,route.remainingTime(along,total))
    }
}
internal fun meaningfulManeuver(m:Maneuver):Boolean=when(m.type){
    "depart","new name","notification","unknown"->false
    "continue"->m.modifier.isNotBlank()&&m.modifier!="straight"
    "turn"->m.modifier!="straight"
    else->true
}
internal fun instruction(m: Maneuver?): String = when {
    m == null || m.type=="unknown" -> "Suivez la signalisation"
    m.providerText!=null -> m.providerText
    m.type == "arrive" -> "Arrivée au prochain arrêt"
    m.type == "roundabout" || m.type == "rotary" || m.type == "roundabout turn" ->
        m.exit?.let { "Rond-point, sortie $it" } ?: "Rond-point"
    m.modifier == "uturn" -> "Demi-tour si autorisé"
    m.modifier.contains("left") -> if(m.modifier.startsWith("slight")) "Serrez à gauche" else "Tournez à gauche"
    m.modifier.contains("right") -> if(m.modifier.startsWith("slight")) "Serrez à droite" else "Tournez à droite"
    m.type == "merge" -> "Insérez-vous"
    m.modifier=="straight" || m.type=="continue" -> "Continuez tout droit"
    else -> "Suivez la signalisation"
}
internal const val RETURN_TARGET_ID = -1L
internal data class Guidance(
    val targetId: Long,
    val routes: List<RoadRoute> = emptyList(),
    val selected: Int = 0,
    val progress: Progress? = null,
    val message: String = "Calcul de l’itinéraire…",
    val following: Boolean = true,
    val busy: Boolean = true,
    val session: String = java.util.UUID.randomUUID().toString(),
    val speedLimit:Int?=null,
    val estimatedSeconds:Double?=null,
    val trafficUpdatedAt:Long?=null,
    val returnDestination:Candidate?=null
) {
    val route get() = routes.getOrNull(selected)
    val isReturn get() = targetId==RETURN_TARGET_ID&&returnDestination!=null
    fun destination(stops:List<StopEntity>):GeoPoint? =
        if(isReturn)returnDestination?.point else stops.firstOrNull{it.id==targetId&&it.status=="pending"}?.point
}

/** Adjust only the displayed position and only with positive motion, good
 * accuracy, distance and independent direction agreement. Raw GPS is always
 * retained for recalculation. Never snap to a road solely because it is close. */
internal object DisplayLocation {
    fun headingDelta(a:Double,b:Double):Double=abs(((a-b+540)%360)-180)
    fun roadPoint(fix:GpsFix,progress:Progress?):GeoPoint {
        val bearing=fix.bearing?.toDouble()?:return fix.point
        val state=progress?:return fix.point
        val road=state.routeBearing?:return fix.point
        val matched=state.matched?:return fix.point
        if((fix.speed?:0f)<2f||fix.accuracy>25f||max(state.cross,distanceMeters(fix.point,matched))>minOf(18.0,max(6.0,fix.accuracy.toDouble()))||headingDelta(bearing,road)>35)return fix.point
        return matched
    }
}


/** Alert only with a fresh, accurate fix near the actual customer. A short
 * direct-distance fallback also handles duplicate stops or unavailable routing. */
internal object ArrivalPolicy{
    fun near(fix:GpsFix?,target:GeoPoint?,progress:Progress?,ageMs:Long):Boolean{
        if(fix==null||target==null||!fix.point.valid||!target.valid||ageMs !in 0L..15000L||
            !fix.accuracy.isFinite()||fix.accuracy !in 0f..40f||(fix.speed?:0f)>=8f)return false
        val distance=distanceMeters(fix.point,target)
        if(distance>65)return false
        if(progress!=null&&progress.remaining<75&&progress.cross<35)return true
        // Do not announce arrival from direct distance if the route still has a detour.
        return progress==null&&distance<=25&&fix.accuracy<=20f&&(fix.speed?:0f)<=5f
    }
}

/** Require two consecutive, distinct, accurate slow fixes at the chosen return.
 * A known route must also be almost finished; proximity alone cannot skip a detour. */
internal class ReturnArrival {
    private var lastNanos:Long?=null
    fun reset(){lastNanos=null}
    fun accept(fix:GpsFix,target:GeoPoint,progress:Progress?,routeKnown:Boolean,ageMs:Long):Boolean{
        val speed=fix.speed
        val distance=distanceMeters(fix.point,target)
        val valid=fix.point.valid&&target.valid&&ageMs in 0L..15000L&&fix.accuracy in 0f..25f&&
            speed!=null&&speed in 0f..3f&&distance<=30.0&&
            (if(routeKnown)progress!=null&&progress.remaining<=40.0&&progress.cross<=25.0
                else distance<=15.0&&fix.accuracy<=15f)
        if(!valid){reset();return false}
        val previous=lastNanos
        if(previous==null){lastNanos=fix.elapsedNanos;return false}
        if(fix.elapsedNanos<=previous)return false
        val gap=fix.elapsedNanos-previous
        if(gap<500_000_000L)return false
        lastNanos=fix.elapsedNanos
        return gap<=15_000_000_000L
    }
}

/** Adapt the provider ETA using sustained, valid progress, never a speed target. */
internal class AdaptiveEta {
    private var lastTime:Long?=null
    private var lastAlong=0.0
    private var elapsed=0.0
    private var covered=0.0
    private var expected=0.0
    private var lastBase:Double?=null
    fun reset(){lastTime=null;lastAlong=0.0;elapsed=0.0;covered=0.0;expected=0.0;lastBase=null}
    fun update(seconds:Double,total:Double,p:Progress,nanos:Long,liveTraffic:Boolean=false):Double?{
        if(!seconds.isFinite()||seconds<0||total<=0)return null
        val base=p.providerRemainingSeconds?.takeIf{it.isFinite()&&it>=0}?:seconds*(p.remaining/total).coerceIn(0.0,1.0)
        val dt=lastTime?.let{(nanos-it)/1e9}
        if(dt!=null&&dt in 0.1..15.0){
            val advance=p.along-lastAlong
            if(advance>=-12.0&&advance<=dt*45+25){elapsed+=dt;covered+=advance;expected+=(lastBase?.minus(base)?:0.0).coerceAtLeast(0.0)}
        }
        lastTime=nanos;lastAlong=p.along;lastBase=base
        if(elapsed<35||covered<400||expected<20||seconds==0.0)return base
        val ratio=(elapsed/expected).coerceIn(.75,1.35)
        val weight=(covered/2000).coerceIn(0.0,if(liveTraffic).35 else .8)
        return base*(1+(ratio-1)*weight)
    }
}


/** Refresh only a long active leg, away from a turn, with a bounded relay budget.
 * A slow or unusable reply never interrupts the original instructions. */
internal object TrafficRefreshPolicy{
    fun shouldRequest(elapsed:Long,used:Int,p:Progress,fix:GpsFix)=
        elapsed>=360_000L&&used<8&&p.remaining>=3000&&p.toNext>=350&&p.cross<=20&&
            fix.accuracy<=25f&&(fix.speed?:0f)>=4f&&fix.bearing!=null
    fun accept(fix:GpsFix,p:Progress):Boolean{
        val bearing=fix.bearing?.toDouble()?:return false
        val road=p.routeBearing?:return false
        return p.cross<=minOf(25.0,maxOf(10.0,fix.accuracy.toDouble()*1.5))&&p.toNext>130&&DisplayLocation.headingDelta(bearing,road)<50
    }
}
