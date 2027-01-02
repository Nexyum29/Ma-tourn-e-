package fr.matournee.alpha

import kotlin.math.*

/** One interpolation clock for the visible vehicle and following camera.
 * No extrapolation: real fixes remain the only input to guidance and routing. */
internal data class NavigationPose(val point:GeoPoint,val bearing:Double?,val zoom:Double)
internal object DrivingCamera {
    fun zoom(speed:Float?,toNext:Double?):Double {
        val kmh=((speed?:0f)*3.6).coerceAtLeast(0.0)
        val cruise=when{
            kmh<12->17.1
            kmh<45->17.1-(kmh-12)/33*.65
            kmh<85->16.45-(kmh-45)/40*.9
            else->(15.55-(kmh-85)/45*.5).coerceAtLeast(14.9)
        }
        // Anticipation while cruising; closer view only near a real turn.
        val near=toNext?.let{((210-it)/180).coerceIn(0.0,1.0)}?:0.0
        return (cruise+(17.15-cruise)*near*.7).coerceIn(14.9,17.2)
    }
    // Planning remains flat even when the driver prefers perspective in navigation.
    fun pitch(navigating:Boolean,flat:Boolean):Double=if(navigating&&!flat)50.0 else 0.0
    fun frameIntervalMs(speed:Float?,restricted:Boolean):Long {
        val kmh=(speed?:0f)*3.6f
        return when {
            restricted&&kmh<5f->125L
            restricted->66L
            kmh<3f->100L
            kmh<15f->50L
            else->33L
        }
    }
    fun renderFps(navigating:Boolean,speed:Float?,restricted:Boolean,severe:Boolean,manualGesture:Boolean=false):Int=when{
        severe->12
        restricted->20
        manualGesture->45
        navigating&&speed!=null&&speed<.9f->15
        else->30
    }
    // Put the vehicle at ~79% of the unobstructed map, keeping more road ahead.
    fun paddingTop(height:Int,bottom:Int):Int {
        val visible=(height-bottom.coerceAtLeast(0)).coerceAtLeast(0)
        return min((visible*.58).roundToInt(),(visible-100).coerceAtLeast(0))
    }
    fun angle(a:Double,b:Double,t:Double)=(a+(((b-a+540)%360)-180)*t+360)%360
}
internal class NavigationMotion {
    private var start:NavigationPose?=null
    private var end:NavigationPose?=null
    private var began=0L
    private var length=0L
    private var fixTime=0L
    fun reset(){start=null;end=null;began=0;length=0;fixTime=0}
    fun moving(now:Long)=end!=null&&now-began<length
    fun pose(now:Long):NavigationPose?{
        val b=end?:return null;val a=start?:b
        val t=if(length<=0)1.0 else ((now-began).toDouble()/length).coerceIn(0.0,1.0)
        return NavigationPose(GeoPoint(a.point.latitude+(b.point.latitude-a.point.latitude)*t,a.point.longitude+(b.point.longitude-a.point.longitude)*t),
            if(a.bearing!=null&&b.bearing!=null)DrivingCamera.angle(a.bearing,b.bearing,t)else b.bearing,
            a.zoom+(b.zoom-a.zoom)*t)
    }
    fun accept(fix:GpsFix,point:GeoPoint,progress:Progress?,now:Long){
        if(fix.elapsedNanos<=fixTime&&end!=null)return
        val previous=pose(now)
        val gap=if(fixTime>0)((fix.elapsedNanos-fixTime)/1_000_000L).coerceIn(300L,1500L)else 650L
        val rawBearing=fix.bearing?.toDouble()
        val bearing=if(rawBearing!=null&&(fix.speed?:0f)>=2f)rawBearing else previous?.bearing
        val zoom=DrivingCamera.zoom(fix.speed,progress?.toNext)
        val targetZoom=if(previous==null)zoom else if(abs(zoom-previous.zoom)<.12)previous.zoom else previous.zoom+(zoom-previous.zoom)*.55
        val stablePoint=if(previous!=null&&(fix.speed?:99f)<.9f&&distanceMeters(previous.point,point)<(fix.accuracy*.5f).coerceIn(4f,8f))previous.point else point
        val next=NavigationPose(stablePoint,bearing,targetZoom)
        fixTime=fix.elapsedNanos
        start=previous?:next;end=next;began=now
        length=if(previous!=null&&distanceMeters(previous.point,next.point)<110&&previous!=next)gap else 0L
    }
}
