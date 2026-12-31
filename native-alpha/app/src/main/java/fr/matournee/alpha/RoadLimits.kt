package fr.matournee.alpha

import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.*

internal data class LimitWay(val points:List<GeoPoint>,val tags:Map<String,String>)
internal object RoadLimitMatcher{
    fun explicit(tags:Map<String,String>,forward:Boolean):Int?{
        if(tags.keys.any{it.startsWith("maxspeed:")&&(it.contains("conditional")||it.contains("variable"))})return null
        val raw=tags[if(forward)"maxspeed:forward"else"maxspeed:backward"]?:tags["maxspeed"]?:return null
        if(!raw.trim().matches(Regex("[0-9]{1,3}")))return null
        return raw.trim().toIntOrNull()?.takeIf{it in 5..130}
    }
    private data class Match(val distance:Double,val aligned:Boolean,val limit:Int?)
    fun match(ways:List<LimitWay>,fix:GpsFix,progress:Progress):Int?{
        val heading=fix.bearing?.toDouble()?:return null
        val bearing=progress.routeBearing?:return null
        if(fix.accuracy>18f||progress.cross>12.0||progress.matched==null||DisplayLocation.headingDelta(heading,bearing)>35)return null
        val y=111195.0;val x=y*cos(Math.toRadians(fix.point.latitude))
        val matches=ways.mapNotNull{way->
            var best:Match?=null
            for((a,b) in way.points.zipWithNext()){
                val ax=(a.longitude-fix.point.longitude)*x;val ay=(a.latitude-fix.point.latitude)*y
                val dx=(b.longitude-a.longitude)*x;val dy=(b.latitude-a.latitude)*y
                val denom=dx*dx+dy*dy
                if(denom<.25)continue
                val f=(-(ax*dx+ay*dy)/denom).coerceIn(0.0,1.0)
                val d=hypot(ax+f*dx,ay+f*dy)
                if(d>20||d>=(best?.distance?:Double.POSITIVE_INFINITY))continue
                val angle=DisplayLocation.headingDelta(bearing,(Math.toDegrees(atan2(dx,dy))+360)%360)
                best=Match(d,min(angle,180-angle)<=32,explicit(way.tags,angle<=90))
            };best
        }.sortedBy{it.distance}
        val first=matches.firstOrNull()?:return null
        if(!first.aligned||first.distance>min(12.0,fix.accuracy+3.0)||first.limit==null)return null
        if(matches.drop(1).any{it.distance<=first.distance+7&&(!it.aligned||it.limit!=first.limit)})return null
        return first.limit
    }
}
/** Same coarse-cell, opt-in OSM approach as V29.3. Never uses estimated
 * travel speed or guessed limits. Network failures produce no advisory. */
internal class RoadLimits {
    private data class Cell(val key:String,val bbox:String)
    private data class Cache(val at:Long,val ways:List<LimitWay>)
    private val cache=linkedMapOf<String,Cache>()
    private var lastRequest=-45000L
    private fun cell(p:GeoPoint):Cell{
        val y=floor(p.latitude/.02)*.02;val x=floor(p.longitude/.02)*.02
        fun f(v:Double)=String.format(Locale.US,"%.3f",v)
        return Cell("${f(y)},${f(x)}",listOf(y-.003,x-.003,y+.023,x+.023).joinToString(","){f(it)})
    }
    suspend fun lookup(fix:GpsFix,progress:Progress):Int?{
        if(fix.accuracy>18||fix.bearing==null||progress.cross>12)return null
        val cell=cell(fix.point);val now=android.os.SystemClock.elapsedRealtime()
        var data=cache[cell.key]?.takeIf{now-it.at<1800000}
        if(data==null&&now-lastRequest>=45000){
            lastRequest=now
            val ways=withContext(Dispatchers.IO){fetch(cell.bbox)}
            if(ways!=null){data=Cache(now,ways);cache[cell.key]=data;while(cache.size>12)cache.remove(cache.keys.first())}
        }
        val ways=data?.ways?:return null
        return withContext(Dispatchers.Default){RoadLimitMatcher.match(ways,fix,progress)}
    }
    private fun fetch(bbox:String):List<LimitWay>?{
        val query="""[out:json][timeout:12];way["highway"~"^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street|service|road|motorway_link|trunk_link|primary_link|secondary_link|tertiary_link)$"]($bbox);out geom;"""
        val con=URL("https://overpass-api.de/api/interpreter?data="+URLEncoder.encode(query,"UTF-8")).openConnection() as HttpURLConnection
        return try{
            con.connectTimeout=6000;con.readTimeout=15000;con.instanceFollowRedirects=false
            con.setRequestProperty("User-Agent","HentMat-Android/30.0-rc3");con.setRequestProperty("Accept","application/json")
            if(con.responseCode!=200)return null
            val raw=con.inputStream.bufferedReader().use{r->val b=StringBuilder();val buf=CharArray(8192);while(true){val n=r.read(buf);if(n<0)break;if(b.length+n>4_000_000)return null;b.append(buf,0,n)};b.toString()}
            val response=JSONObject(raw);if(response.has("remark"))return null
            val rows=response.getJSONArray("elements");if(rows.length()>8000)return null
            (0 until rows.length()).mapNotNull{i->
                val row=rows.optJSONObject(i)?:return@mapNotNull null
                val geom=row.optJSONArray("geometry")?:return@mapNotNull null
                val tags=row.optJSONObject("tags")?:return@mapNotNull null
                if(geom.length()>10000)return@mapNotNull null
                val points=(0 until geom.length()).map{j->val p=geom.getJSONObject(j);GeoPoint(p.getDouble("lat"),p.getDouble("lon"))}
                if(points.size<2||points.any{!it.valid})null else LimitWay(points,tags.keys().asSequence().associateWith{tags.optString(it)})
            }
        }catch(_:Exception){null}finally{con.disconnect()}
    }
}
