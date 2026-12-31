package fr.matournee.alpha

import org.json.JSONArray
import java.time.*
import java.time.temporal.TemporalAdjusters

internal data class DeliveryPrefs(
    val showProcessed:Boolean=true,
    val labels:String="auto",
    val defaultColor:String=DELIVERY_GREEN,
    val flat:Boolean=true,
    val speedLimit:Boolean=false,
    val arrivalMode:Boolean=true
)
internal object ManualOrder{
    fun move(order:List<Long>,id:Long,target:Long):List<Long>{
        val from=order.indexOf(id);val to=order.indexOf(target)
        if(from<0||to<0||from==to)return order
        return order.toMutableList().apply{add(to,removeAt(from))}
    }
}
internal object ArchiveReuse{
    fun parse(details:String):List<StopEntity>{
        val rows=JSONArray(details)
        require(rows.length() in 1..MAX_STOPS){"Tournée trop grande ou vide"}
        return (0 until rows.length()).map{i->
            val row=rows.getJSONObject(i)
            val legacy=row.optJSONObject("legacy")
            val nested=row.optJSONObject("point")?:legacy?.optJSONObject("point")
            val direct=GeoPoint(row.optDouble("lat"),row.optDouble("lon"))
            val point=if(direct.valid)direct else GeoPoint(nested?.optDouble("lat")?:Double.NaN,nested?.optDouble("lon")?:Double.NaN)
            val label=row.optString("label").ifBlank{legacy?.optString("address").orEmpty()}
            require(point.valid&&label.isNotBlank()){"Arrêt ${i+1} sans position valide. La tournée originale est conservée."}
            fun number(key:String,max:Int):Int?=row.optInt(key,-1).takeIf{it in 0..max}
            fun legacyTime(k:String):Int?{val raw=legacy?.optString(k).orEmpty();val p=raw.split(':');if(p.size!=2)return null;val h=p[0].toIntOrNull()?:return null;val m=p[1].toIntOrNull()?:return null;return (h*60+m).takeIf{h in 0..23&&m in 0..59}}
            val from=number("from",1439)?:legacyTime("from");val to=number("to",1439)?:legacyTime("to")
            StopEntity(position=i,latitude=point.latitude,longitude=point.longitude,label=label.take(240),
                kind=row.optString("kind").takeIf{it=="pickup"}?:"delivery",
                color=row.optString("color").takeIf{it in (STOP_COLORS+PICKUP_COLOR)}?:DELIVERY_GREEN,
                priority=row.optString("priority").ifBlank{legacy?.optString("priority").orEmpty()}.takeIf{it in listOf("first","last")}?:"auto",
                fromMinute=from?.takeIf{to==null||it<=to},toMinute=to,serviceMinutes=number("service",180)?:legacy?.optString("dur")?.toIntOrNull()?.takeIf{it in 0..180},
                lunchClosed=row.optBoolean("lunch")||legacy?.optString("constraint")=="Fermeture entre midi et deux")
        }
    }
}
internal object DeliveryStats{
    fun since(period:String,now:LocalDate,zone:ZoneId):Long?=when(period){
        "day"->now
        "week"->now.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        "month"->now.withDayOfMonth(1)
        else->null
    }?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
    fun archived(history:List<TourArchive>,period:String,now:LocalDate=LocalDate.now(),zone:ZoneId=ZoneId.systemDefault()):List<TourArchive>{
        val since=since(period,now,zone)?:return history
        return history.filter{it.createdAt>=since}
    }
}

internal object SearchZone{
    val bretagne:Set<String> by lazy{
        listOf("22","29","35","56").flatMap{dept->(0..999).map{dept+it.toString().padStart(3,'0')}}.toSet()
    }
}
