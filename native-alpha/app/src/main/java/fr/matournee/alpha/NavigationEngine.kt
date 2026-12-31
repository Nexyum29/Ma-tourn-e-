package fr.matournee.alpha

import kotlin.math.*

internal data class Progress(val along: Double, val cross: Double, val matched: GeoPoint?, val next: Maneuver?, val toNext: Double, val remaining: Double, val routeBearing: Double? = null)
internal class RouteTracker(private val route: RoadRoute) {
    private val coordinates = route.points
    private val cumulative = DoubleArray(coordinates.size)
    init { for(i in 1 until coordinates.size) cumulative[i] = cumulative[i-1]+distanceMeters(coordinates[i-1],coordinates[i]) }
    val total get() = cumulative.lastOrNull() ?: 0.0
    fun project(point: GeoPoint, prior: Double?, maxAhead: Double = 180.0): Progress {
        if(coordinates.size < 2 || !point.valid) return Progress(0.0,Double.POSITIVE_INFINITY,null,null,0.0,total)
        val rad = Math.PI/180
        val scaleY = 6371000.0 * rad; val scaleX = scaleY * cos(point.latitude*rad)
        var closest = Double.POSITIVE_INFINITY; var along = prior ?: 0.0; var matched: GeoPoint? = null; var bearing: Double? = null
        for(i in 0 until coordinates.lastIndex) {
            if(prior != null && (cumulative[i+1] < prior-65 || cumulative[i] > prior+maxAhead)) continue
            if(prior == null && cumulative[i] > 350.0) break
            val a=coordinates[i];val b=coordinates[i+1]
            val ax=(a.longitude-point.longitude)*scaleX; val ay=(a.latitude-point.latitude)*scaleY
            val dx=(b.longitude-a.longitude)*scaleX; val dy=(b.latitude-a.latitude)*scaleY
            val denom=dx*dx+dy*dy
            val f=if(denom<=1e-8)0.0 else (-(ax*dx+ay*dy)/denom).coerceIn(0.0,1.0)
            val dist=hypot(ax+f*dx,ay+f*dy)
            if(dist<closest) { closest=dist; along=cumulative[i]+(cumulative[i+1]-cumulative[i])*f
                matched=GeoPoint(a.latitude+(b.latitude-a.latitude)*f,a.longitude+(b.longitude-a.longitude)*f); bearing=if(denom>1.0)((Math.toDegrees(atan2(dx,dy))+360)%360)else null }
        }
        // Never announce an apparently passed turn purely because a nearby
        // parallel segment is slightly closer. A new leg resets the tracker.
        if(prior!=null) along=max(prior-12,along)
        val next=route.maneuvers.firstOrNull { it.type!="depart" && it.atMeters >= along+8.0 }
            ?: route.maneuvers.lastOrNull { it.type=="arrive" }
        return Progress(along,closest,matched,next,max(0.0,(next?.atMeters ?: total)-along),max(0.0,total-along),bearing)
    }
}
internal fun instruction(m: Maneuver?): String = when {
    m == null || m.type=="unknown" -> "Suivez la signalisation"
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
    val estimatedSeconds:Double?=null
) {
    val route get() = routes.getOrNull(selected)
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


/** Adapt the provider ETA using sustained, valid progress, never a speed target. */
internal class AdaptiveEta {
    private var lastTime:Long?=null
    private var lastAlong=0.0
    private var elapsed=0.0
    private var covered=0.0
    fun reset(){lastTime=null;lastAlong=0.0;elapsed=0.0;covered=0.0}
    fun update(seconds:Double,total:Double,p:Progress,nanos:Long):Double?{
        if(!seconds.isFinite()||seconds<0||total<=0)return null
        val dt=lastTime?.let{(nanos-it)/1e9}
        if(dt!=null&&dt in 0.1..15.0){
            val advance=p.along-lastAlong
            if(advance>=-12.0&&advance<=dt*45+25){elapsed+=dt;covered+=advance}
        }
        lastTime=nanos;lastAlong=p.along
        val base=seconds*(p.remaining/total).coerceIn(0.0,1.0)
        if(elapsed<45||covered<500||seconds==0.0)return base
        val ratio=(elapsed/(seconds*covered/total)).coerceIn(.75,1.35)
        val weight=(covered/2000).coerceIn(0.0,.8)
        return base*(1+(ratio-1)*weight)
    }
}
