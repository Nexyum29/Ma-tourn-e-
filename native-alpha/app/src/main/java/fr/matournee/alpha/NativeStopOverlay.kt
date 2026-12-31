package fr.matournee.alpha

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.os.SystemClock
import org.json.JSONArray
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import kotlin.math.*

/** Local Android overlay on the native MapLibre view; one badge per real stop.
 * The leader always terminates at the projected geographic position. No route
 * coordinate is changed. The actual painted badge is also the touch target. */
internal class NativeStopOverlay(context: Context, private val nativeMap: () -> MapLibreMap?) : View(context) {
    private data class Stop(val index: Int, val point: LatLng, val name: String,
                            val priority: String, val color: Int, val active: Boolean, val processed: Boolean)
    private data class Pin(val stop: Stop, val anchor: PointF, val badge: RectF, val label: RectF? = null)
    private data class Hit(val index: Int, val badge: RectF, val label: RectF?)
    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface=Typeface.DEFAULT_BOLD; textAlign=Paint.Align.CENTER }
    private val shape = Path()
    private val ermine = Path().apply {
        moveTo(12f,7.6f);cubicTo(11f,12.5f,8.5f,16.8f,4f,19.3f)
        lineTo(9.5f,18.4f);lineTo(12f,23f);lineTo(14.5f,18.4f);lineTo(20f,19.3f)
        cubicTo(15.5f,16.8f,13f,12.5f,12f,7.6f);close()
        addCircle(12f,2.5f,1.8f,Path.Direction.CW)
        addCircle(7.1f,6.1f,1.8f,Path.Direction.CW)
        addCircle(16.9f,6.1f,1.8f,Path.Direction.CW)
    }
    private var stops = emptyList<Stop>()
    private var hits = emptyList<Hit>()
    private var area = RectF()
    private var blocked = emptyList<RectF>()
    private var mode = "numbers-only"
    private var dark=false
    fun setDark(value:Boolean){if(dark!=value){dark=value;invalidate()}}
    private var vehiclePosition:LatLng?=null
    private var vehicleBearing:Float?=null
    private var navigation=false
    private var vehicleTarget:LatLng?=null
    private var vehicleStart:LatLng?=null
    private var headingStart:Float?=null
    private var headingTarget:Float?=null
    private var motionStart=0L
    private var motionDuration=0L
    private var lastFixTime=0L
    private fun updateVehicle(now:Long):Boolean{
        val end=vehicleTarget?:return false
        val start=vehicleStart?:end
        val fraction=if(motionDuration<=0)1.0 else ((now-motionStart).toDouble()/motionDuration).coerceIn(0.0,1.0)
        vehiclePosition=LatLng(start.latitude+(end.latitude-start.latitude)*fraction,start.longitude+(end.longitude-start.longitude)*fraction)
        val a=headingStart;val b=headingTarget
        vehicleBearing=if(a!=null&&b!=null)((a+(((b-a+540)%360)-180)*fraction+360)%360).toFloat() else b
        return fraction<1.0
    }
    private var lastDraw=0L
    private var framePending=false
    private val candidates = (0..14).flatMap { ring ->
        if(ring==0) listOf(PointF(0f,0f)) else (0..11).map { k ->
            val theta=k*Math.PI/6; PointF((cos(theta)*ring*5).roundToInt().toFloat()*dp,(sin(theta)*ring*5).roundToInt().toFloat()*dp)
        }
    }
    init { isClickable=false; isFocusable=false; importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO }
    fun setStops(items: JSONArray, labels: String) {
        mode = labels
        stops=(0 until min(items.length(),300)).mapNotNull { i ->
            val p=items.optJSONObject(i) ?: return@mapNotNull null
            val lat=p.optDouble("lat");val lon=p.optDouble("lon")
            if(!lat.isFinite()||!lon.isFinite()||abs(lat)>85||abs(lon)>180)return@mapNotNull null
            val processed=p.optBoolean("processed")
            val color=if(processed)Color.rgb(141,150,155) else try { Color.parseColor(p.optString("color","#218556")) } catch(_:Exception){Color.rgb(33,133,86)}
            val priority=if(processed)"auto" else p.optString("priority").takeIf{it=="first"||it=="last"}?:"auto"
            Stop(p.optInt("idx",i),LatLng(lat,lon),p.optString("name").take(60),
                priority,color,p.optBoolean("active")&&!processed,processed)
        }
        hits=emptyList();invalidate()
    }
    fun frame(){
        if(framePending)return
        framePending=true
        val wait=(16L-(SystemClock.uptimeMillis()-lastDraw)).coerceAtLeast(0L)
        if(wait==0L)postInvalidateOnAnimation()else postInvalidateDelayed(wait)
    }
    fun setVehicle(point:LatLng?,bearing:Float?,nav:Boolean,fixNanos:Long=0L){
        val now=SystemClock.uptimeMillis()
        if(point==vehicleTarget&&bearing==headingTarget&&nav==navigation)return
        updateVehicle(now)
        val from=vehiclePosition
        val moving=nav&&navigation&&point!=null&&from!=null&&distanceMeters(GeoPoint(from.latitude,from.longitude),GeoPoint(point.latitude,point.longitude))<110
        val cadence=if(lastFixTime>0&&fixNanos>lastFixTime)((fixNanos-lastFixTime)/1_000_000L).coerceIn(250L,1600L)else 650L
        if(fixNanos>lastFixTime)lastFixTime=fixNanos
        vehicleStart=if(moving)from else point
        vehicleTarget=point
        headingStart=if(moving)vehicleBearing else bearing
        headingTarget=bearing
        motionStart=now
        motionDuration=if(moving)cadence else 0L
        navigation=nav
        if(point==null){vehiclePosition=null;vehicleBearing=null;lastFixTime=0L}
        else updateVehicle(now)
        frame()
    }
    fun updateBounds(rect: RectF, exclusions: List<RectF>) {
        if(area!=rect || blocked!=exclusions) {area=RectF(rect);blocked=exclusions.map{RectF(it)};invalidate()}
    }
    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView,visibility)
        framePending=false
        if(visibility==VISIBLE)invalidate()
    }
    fun hit(x: Float,y: Float): Int? {
        // Prefer a real badge to a text label, including when partially overlapping.
        return hits.lastOrNull{it.badge.contains(x,y)}?.index ?: hits.lastOrNull{it.label?.contains(x,y)==true}?.index
    }
    private fun overlaps(a: RectF,b: RectF,padding: Float): Boolean =
        a.left<b.right+padding&&a.right>b.left-padding&&a.top<b.bottom+padding&&a.bottom>b.top-padding
    private inner class Grid {
        private val buckets=HashMap<Long,MutableList<RectF>>()
        private val cell=32f*dp
        private fun key(x:Int,y:Int)=x.toLong().shl(32) xor (y.toLong() and 0xffffffffL)
        private fun keys(r:RectF,p:Float=0f):Sequence<Long> = sequence {
            for(x in floor((r.left-p)/cell).toInt()..floor((r.right+p)/cell).toInt())
                for(y in floor((r.top-p)/cell).toInt()..floor((r.bottom+p)/cell).toInt())yield(key(x,y))
        }
        fun add(r:RectF){for(k in keys(r))buckets.getOrPut(k){ArrayList()}.add(r)}
        fun count(r:RectF,p:Float):Int{
            val found=HashSet<RectF>()
            for(k in keys(r,p))for(o in buckets[k].orEmpty())if(overlaps(r,o,p))found.add(o)
            return found.size
        }
    }
    private fun rect(x:Float,y:Float,w:Float,h:Float)=RectF(x-w/2,y-h/2,x+w/2,y+h/2)
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        framePending=false;lastDraw=SystemClock.uptimeMillis()
        val moving=updateVehicle(lastDraw)
        val map=nativeMap()?:return
        if(width<=0||height<=0)return
        val projection=map.projection
        val z=map.cameraPosition.zoom
        val sz=(if(z<14)21 else if(z<16)23 else if(z<17)27 else 31)*dp
        val h=round(sz*.82f);val baseY=-(h/2+5*dp)
        val maxShift=(if(z<14)55 else if(z<17)62 else 70)*dp
        val viewport=if(area.width()>0&&area.height()>0)area else RectF(0f,0f,width.toFloat(),height.toFloat())
        val occupied=Grid();val pins=ArrayList<Pin>()
        // Keep the live navigation arrow unobscured, even at the next address.
        vehiclePosition?.let{val p=projection.toScreenLocation(it);if(p.x.isFinite()&&p.y.isFinite())occupied.add(rect(p.x,p.y,(if(z<14)34 else if(z<17)43 else 54)*dp,(if(z<14)34 else if(z<17)43 else 54)*dp))}

        for(s in stops){
            val p=projection.toScreenLocation(s.point)
            if(!p.x.isFinite()||!p.y.isFinite()||p.x<viewport.left-maxShift||p.x>viewport.right+maxShift||p.y<viewport.top-maxShift||p.y>viewport.bottom+maxShift)continue
            val box=rect(p.x,p.y+baseY,sz,h)
            var best=box;var bestScore=Float.POSITIVE_INFINITY
            for(o in candidates){
                val distance=hypot(o.x,o.y);if(distance>maxShift)continue
                val q=rect(p.x+o.x,p.y+baseY+o.y,sz,h)
                val n=occupied.count(q,2*dp)
                val score=n*1000f*dp+distance
                if(score<bestScore){bestScore=score;best=q}
                if(n==0)break
            }
            occupied.add(best);pins.add(Pin(s,p,best))
        }
        val displayNames=mode!="numbers-only"&&z>=(if(mode=="names")15.0 else 16.0)
        if(displayNames)for(b in blocked)occupied.add(b)
        val drawn=if(!displayNames)pins else pins.map { pin ->
            if(pin.stop.processed||pin.stop.name.isBlank())pin else {
                paint.textSize=11*dp
                val name=pin.stop.name
                val w=min(188*dp,paint.measureText(name)+12*dp);val labelY=pin.badge.top-4*dp-11*dp
                val shift=min(38*dp,w/4)
                val label=listOf(0f,-shift,shift).map{rect(pin.badge.centerX()+it,labelY,w,22*dp)}
                    .firstOrNull{viewport.contains(it)&&occupied.count(it,2*dp)==0}
                if(label!=null){occupied.add(label);pin.copy(label=label)}else pin
            }
        }
        // All stems underneath all badges (not over neighbouring ermine motifs).
        canvas.save();canvas.clipRect(viewport)
        for(p in drawn){
            paint.style=Paint.Style.STROKE;paint.strokeWidth=1.5f*dp;paint.color=p.stop.color
            canvas.drawLine(p.anchor.x,p.anchor.y,p.badge.centerX(),p.badge.centerY(),paint)
            paint.style=Paint.Style.FILL;paint.color=Color.WHITE;canvas.drawCircle(p.anchor.x,p.anchor.y,3.2f*dp,paint)
            paint.color=p.stop.color;canvas.drawCircle(p.anchor.x,p.anchor.y,2.4f*dp,paint)
        }
        for(p in drawn){
            val b=p.badge;val s=p.stop
            shape.reset()
            if(s.priority=="first"){shape.moveTo(b.centerX(),b.top);shape.lineTo(b.right,b.top+b.height()*.29f);shape.lineTo(b.right,b.bottom);shape.lineTo(b.left,b.bottom);shape.lineTo(b.left,b.top+b.height()*.29f);shape.close()}
            else if(s.priority=="last"){shape.moveTo(b.left,b.top);shape.lineTo(b.right,b.top);shape.lineTo(b.right,b.bottom-b.height()*.29f);shape.lineTo(b.centerX(),b.bottom);shape.lineTo(b.left,b.bottom-b.height()*.29f);shape.close()}
            else shape.addRoundRect(b,sz*.2f,sz*.2f,Path.Direction.CW)
            // The chosen stop color is used for both outline and ermine, across priorities.
            paint.style=Paint.Style.FILL;paint.color=Color.WHITE;canvas.drawPath(shape,paint)
            paint.style=Paint.Style.STROKE;paint.strokeWidth=(if(s.active)2.2f else 1.55f)*dp;paint.color=s.color;canvas.drawPath(shape,paint)
            paint.style=Paint.Style.FILL;paint.color=s.color
            val dy=if(s.priority=="first")2*dp else if(s.priority=="last")-2*dp else 0f
            val glyphSize=(b.height()*.76f).coerceIn(11*dp,20*dp)
            canvas.save();canvas.translate(b.centerX()-glyphSize/2,b.centerY()+dy-glyphSize/2)
            canvas.scale(glyphSize/24f,glyphSize/24f);canvas.drawPath(ermine,paint);canvas.restore()
            p.label?.let{r->
                paint.color=if(dark)Color.rgb(29,41,56)else Color.WHITE;canvas.drawRoundRect(r,5*dp,5*dp,paint)
                paint.color=if(dark)Color.WHITE else Color.rgb(25,57,46);paint.textSize=11*dp
                val label=s.name
                var text=label
                while(text.length>1&&paint.measureText(text)>r.width()-12*dp)text=text.dropLast(1)
                if(text!=label)text=text.dropLast(1)+"…"
                canvas.drawText(text,r.centerX(),r.centerY()-(paint.ascent()+paint.descent())/2,paint)
            }
        }
        // Native vehicle arrow, scaled with zoom. Rotate against the actual
        // projected direction, including map bearing and perspective.
        if(navigation)vehiclePosition?.let{v->
            val bearing=vehicleBearing
            val p=projection.toScreenLocation(v)
            if(bearing==null&&p.x.isFinite()&&p.y.isFinite()&&viewport.contains(p.x,p.y)){
                paint.style=Paint.Style.FILL;paint.color=Color.WHITE;canvas.drawCircle(p.x,p.y,10*dp,paint)
                paint.color=Color.rgb(16,109,219);canvas.drawCircle(p.x,p.y,7*dp,paint)
            }
            if(bearing!=null){
            if(p.x.isFinite()&&p.y.isFinite()&&viewport.contains(p.x,p.y)){
                val rad=Math.toRadians(bearing.toDouble());val lat=v.latitude+cos(rad)*0.00015
                val lon=v.longitude+sin(rad)*0.00015/cos(Math.toRadians(v.latitude)).coerceAtLeast(.08)
                val q=projection.toScreenLocation(LatLng(lat,lon))
                val rotation=if(q.x.isFinite()&&q.y.isFinite()&&hypot(q.x-p.x,q.y-p.y)>.05f)Math.toDegrees(atan2((q.x-p.x).toDouble(),(p.y-q.y).toDouble())).toFloat() else bearing-map.cameraPosition.bearing.toFloat()
                val size=(if(z<12)12 else if(z<15)16 else if(z<17)22 else 28)*dp
                canvas.save();canvas.translate(p.x,p.y);canvas.rotate(rotation)
                paint.style=Paint.Style.FILL;paint.color=Color.argb(160,226,242,255);canvas.drawCircle(0f,0f,size*.76f,paint)
                shape.reset();shape.moveTo(0f,-size*.8f);shape.lineTo(size*.66f,size*.55f);shape.lineTo(0f,size*.27f);shape.lineTo(-size*.66f,size*.55f);shape.close()
                paint.style=Paint.Style.FILL;paint.color=Color.rgb(16,109,219);canvas.drawPath(shape,paint)
                paint.style=Paint.Style.STROKE;paint.strokeWidth=2.3f*dp;paint.strokeJoin=Paint.Join.ROUND;paint.color=Color.WHITE;canvas.drawPath(shape,paint)
                paint.style=Paint.Style.FILL;canvas.restore()
            }
        }}
        canvas.restore()
        hits=drawn.map{Hit(it.stop.index,it.badge,it.label)}
        if(moving&&isShown)frame()
    }
}

