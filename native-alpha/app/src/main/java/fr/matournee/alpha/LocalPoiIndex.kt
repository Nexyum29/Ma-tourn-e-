package fr.matournee.alpha

import android.content.Context
import org.json.JSONArray
import java.util.zip.GZIPInputStream

/** Read-only regional catalogue compiled from the public OSM extract.
 * It remains separate from IGN, the registry and private tour data. */
internal object LocalPoiIndex {
    private data class Row(val candidate:Candidate,val code:String,val terms:Set<String>,val names:Set<String>)
    @Volatile private var catalogue:List<Row>?=null
    private fun load(context:Context):List<Row>{
        catalogue?.let{return it}
        return synchronized(this){
            catalogue?:runCatching{
                val a=GZIPInputStream(context.assets.open("osm-poi.json.gz")).bufferedReader().use{JSONArray(it.readText())}
                (0 until minOf(a.length(),250000)).mapNotNull{i->
                    val r=a.optJSONArray(i)?:return@mapNotNull null
                    val name=r.optString(0);val address=r.optString(1);val pc=r.optString(2);val city=r.optString(3)
                    val point=GeoPoint(r.optDouble(4),r.optDouble(5));val aliases=r.optString(6)
                    if(name.isBlank()||!pc.matches(Regex("\\d{5}"))||city.isBlank()||!point.valid)return@mapNotNull null
                    val label=listOf(name,address,"$pc $city").filter{it.isNotBlank()}.joinToString(", ")
                    val c=Candidate(point,label,true,r.optBoolean(7,true),name,"OpenStreetMap",aliases)
                    Row(c,pc,SearchRank.terms("$label $aliases").toSet(),SearchRank.terms("$name $aliases").toSet())
                }
            }.getOrDefault(emptyList()).also{catalogue=it}
        }
    }
    fun count(context:Context)=load(context).size
    fun suggest(context:Context,query:String,center:GeoPoint?,allowed:Set<String>,mode:String):List<Candidate>{
        if(mode=="address"||query.trim().length<3)return emptyList()
        val words=SearchRank.terms(query)
        if(words.isEmpty())return emptyList()
        val explicit=Regex("\\b\\d{5}\\b").findAll(query).map{it.value}.toSet()
        var hits=load(context).asSequence().filter{row->
            (allowed.isEmpty()||row.code in allowed)&&(explicit.isEmpty()||row.code in explicit)&&
            words.all{term->row.terms.any{SearchRank.tokenMatches(term,it)}}&&
            words.any{term->row.names.any{SearchRank.tokenMatches(term,it)}}
        }.map{it.candidate}.toList()
        // Only try one-edit matches if the reliable prefix pass found nothing.
        if(hits.isEmpty()&&words.any{it.length>=5}){
            hits=load(context).asSequence().filter{row->
                (allowed.isEmpty()||row.code in allowed)&&(explicit.isEmpty()||row.code in explicit)&&
                words.count{term->row.terms.none{SearchRank.tokenMatches(term,it)}}==1&&
                words.all{term->row.terms.any{SearchRank.tokenMatches(term,it)||SearchRank.oneEdit(term,it)}}&&
                words.any{term->row.names.any{SearchRank.tokenMatches(term,it)||SearchRank.oneEdit(term,it)}}
            }.map{it.candidate}.toList()
        }
        return SearchRank.deduplicate(query,hits,center)
    }
}
