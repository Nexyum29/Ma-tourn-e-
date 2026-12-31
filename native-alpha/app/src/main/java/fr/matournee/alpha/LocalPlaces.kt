package fr.matournee.alpha

import org.json.JSONArray
import org.json.JSONObject
internal object LocalPlaces {
    fun same(a:Candidate,b:Candidate)=SearchRank.normalize(a.name)==SearchRank.normalize(b.name)&&distanceMeters(a.point,b.point)<70
    fun decode(a:JSONArray):List<Candidate> =(0 until minOf(a.length(),1000)).mapNotNull{ i->
        val row=a.optJSONObject(i)?:return@mapNotNull null
        val point=GeoPoint(row.optDouble("lat"),row.optDouble("lon"));val label=row.optString("label")
        if(point.valid&&label.isNotBlank())Candidate(point,label.take(240),localLabel="Favori")else null
    }
    fun encode(rows:List<Candidate>)=JSONArray().apply{rows.forEach{put(JSONObject().put("lat",it.point.latitude).put("lon",it.point.longitude).put("label",it.name))}}.toString()
    fun suggestions(favorites:List<Candidate>,history:List<TourArchive>,query:String,center:GeoPoint?,allowed:Set<String>,mode:String):List<Candidate>{
        if(mode=="poi")return emptyList() // no invented type for manually placed stops
        val counts=linkedMapOf<String,Pair<Candidate,Int>>()
        for(tour in history.take(30)){
            val rows=runCatching{JSONArray(tour.details)}.getOrNull()?:continue
            val seen=hashSetOf<String>()
            for(i in 0 until minOf(rows.length(),MAX_STOPS)){
                val r=rows.optJSONObject(i)?:continue
                if(r.optString("status")!="delivered")continue
                val point=GeoPoint(r.optDouble("lat"),r.optDouble("lon"));val label=r.optString("label")
                if(!point.valid||label.isBlank())continue
                val key=SearchRank.normalize(label)
                if(!seen.add(key))continue
                val prior=counts[key];counts[key]=Pair(prior?.first?:Candidate(point,label),1+(prior?.second?:0))
            }
        }
        val visits=counts.values.sortedByDescending{it.second}.map{(p,n)->p.copy(localLabel=if(n>1)"Client habituel · $n tournées"else"Récent")}
        val all=favorites+visits.filter{p->favorites.none{same(it,p)}}
        val filtered=all.filter{p->(query.isBlank()||SearchRank.match(query,p.name)>=.58)&&(allowed.isEmpty()||query.isBlank()||Regex("\\b\\d{5}\\b").find(p.name)?.value?.let{it in allowed}==true)}
        return if(query.isBlank())filtered.take(20)else filtered.sortedByDescending{SearchRank.rank(query,it,center)}.take(15)
    }
}
