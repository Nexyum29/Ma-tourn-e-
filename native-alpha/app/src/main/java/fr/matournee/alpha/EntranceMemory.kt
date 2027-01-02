package fr.matournee.alpha

import org.json.JSONArray
import org.json.JSONObject

/** Explicitly saved entrances are local to the account/device. A search result
 * is relocated only for the exact saved identity near its original position. */
internal data class SavedEntrance(val label:String,val original:GeoPoint,val access:GeoPoint)
internal object EntranceMemory{
    fun canRemember(fix:GpsFix,customer:GeoPoint,age:Long)=age in 0L..10_000L&&fix.accuracy in 0f..20f&&
        fix.speed!=null&&fix.speed<=1.5f&&fix.speed>=0f&&distanceMeters(fix.point,customer)<=100&&fix.point.valid
    fun save(rows:List<SavedEntrance>,stop:StopEntity,point:GeoPoint):List<SavedEntrance>{
        require(point.valid&&distanceMeters(stop.point,point)<=100)
        return (listOf(SavedEntrance(stop.label,stop.point,point))+rows.filterNot{
            SearchRank.normalize(it.label)==SearchRank.normalize(stop.label)&&distanceMeters(it.original,stop.point)<=100
        }).take(500)
    }
    fun encode(rows:List<SavedEntrance>)=JSONArray().apply{rows.forEach{put(JSONObject().put("label",it.label)
        .put("lat",it.original.latitude).put("lon",it.original.longitude).put("accessLat",it.access.latitude).put("accessLon",it.access.longitude))}}.toString()
    fun decode(raw:String):List<SavedEntrance> = runCatching{
        val a=JSONArray(raw)
        (0 until minOf(a.length(),500)).mapNotNull{i->
            val row=a.optJSONObject(i)?:return@mapNotNull null
            val original=GeoPoint(row.optDouble("lat"),row.optDouble("lon"));val access=GeoPoint(row.optDouble("accessLat"),row.optDouble("accessLon"))
            val label=row.optString("label")
            if(label.isNotBlank()&&original.valid&&access.valid&&distanceMeters(original,access)<=100)SavedEntrance(label,original,access)else null
        }
    }.getOrDefault(emptyList())
    fun suggestions(rows:List<SavedEntrance>,query:String,codes:Set<String>,mode:String):List<Candidate>{
        if(mode=="poi"||query.trim().length<3)return emptyList()
        return rows.filter{SearchRank.match(query,it.label)>=.58&&(codes.isEmpty()||Regex("\\b\\d{5}\\b").find(it.label)?.value?.let{code->code in codes}==true)}
            .take(20).map{Candidate(it.access,it.label,localLabel="Entrée mémorisée")}
    }
    fun apply(rows:List<SavedEntrance>,items:List<Candidate>)=items.map{candidate->
        rows.firstOrNull{SearchRank.normalize(it.label)==SearchRank.normalize(candidate.name)&&distanceMeters(it.original,candidate.point)<=100}
            ?.let{candidate.copy(point=it.access,localLabel="Entrée mémorisée",approximate=false)}?:candidate
    }
}
