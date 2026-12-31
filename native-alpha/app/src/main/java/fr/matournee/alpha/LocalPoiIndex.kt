package fr.matournee.alpha

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import java.io.File
import java.util.zip.GZIPInputStream

/** Indexed, independent, read-only public OSM catalogue. Never contains delivery data. */
internal object LocalPoiIndex {
    @Volatile private var catalogue:SQLiteDatabase?=null
    private fun open(context:Context):SQLiteDatabase?{
        catalogue?.takeIf{it.isOpen}?.let{return it}
        return synchronized(this){
            catalogue?.takeIf{it.isOpen}?.let{return@synchronized it}
            val file=File(context.noBackupFilesDir,"hent-rc6-osm-v15.sqlite")
            val tmp=File(file.parentFile,file.name+".tmp")
            try{
                if(!file.exists()){
                    GZIPInputStream(context.assets.open("osm-index.bin")).use{src->tmp.outputStream().use{src.copyTo(it)}}
                    check(tmp.length()>100000&&tmp.renameTo(file)){"Catalogue extraction failed"}
                }
                SQLiteDatabase.openDatabase(file.absolutePath,null,SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS).also{catalogue=it}
            }catch(e:Exception){
                Log.e("HentPoi","Cannot open regional index",e)
                tmp.delete();file.delete();null
            }
        }
    }
    fun count(context:Context):Int{
        val db=open(context)?:return 0
        return try{db.rawQuery("SELECT count(*) FROM poi",null).use{if(it.moveToFirst())it.getInt(0)else 0}}
        catch(e:Exception){Log.e("HentPoi","Cannot count regional index",e);0}
    }
    fun suggest(context:Context,query:String,center:GeoPoint?,allowed:Set<String>,mode:String):List<Candidate>{
        if(mode=="address"||query.trim().length<3)return emptyList()
        val words=SearchRank.terms(query).distinct().take(12)
        if(words.isEmpty())return emptyList()
        val explicit=Regex("\\b\\d{5}\\b").findAll(query).map{it.value}.toSet()
        val scope=if(explicit.isEmpty())allowed else if(allowed.isEmpty())explicit else explicit.intersect(allowed)
        if((explicit.isNotEmpty()||allowed.isNotEmpty())&&scope.isEmpty())return emptyList()
        val codes=scope.filter{it.take(2) in setOf("22","29","35","56")}.take(900)
        if(scope.isNotEmpty()&&codes.isEmpty())return emptyList()
        val db=open(context)?:return emptyList()
        fun fetch(fuzzy:Boolean):List<Candidate>{
            val match=words.joinToString(" "){if(it.length>=3&&!it.all(Char::isDigit)) (if(fuzzy&&it.length>=5)it.take(3)else it)+"*" else it}
            val args=ArrayList<String>();args.add(match)
            val filter=if(codes.isEmpty())"" else " AND p.code IN ("+codes.joinToString(","){"?"}+")"
            args.addAll(codes)
            val order=if(center?.valid==true){
                args.add(center.latitude.toString());args.add(center.latitude.toString());args.add(center.longitude.toString());args.add(center.longitude.toString())
                " ORDER BY (p.lat-?)*(p.lat-?)+(p.lon-?)*(p.lon-?)*.45"
            }else " ORDER BY p.id"
            val hits=ArrayList<Candidate>()
            val sql="SELECT p.name,p.address,p.code,p.city,p.lat,p.lon,p.aliases,p.approximate FROM poi_fts JOIN poi p ON p.id=poi_fts.rowid WHERE poi_fts MATCH ?"+filter+order+" LIMIT 350"
            try{
                db.rawQuery(sql,args.toTypedArray()).use{c->
                    while(c.moveToNext()){
                        val name=c.getString(0);val address=c.getString(1);val pc=c.getString(2);val city=c.getString(3)
                        val point=GeoPoint(c.getDouble(4),c.getDouble(5));val aliases=c.getString(6)
                        if(!point.valid||name.isBlank())continue
                        val label=listOf(name,address,"$pc $city").filter{it.isNotBlank()}.joinToString(", ")
                        val item=Candidate(point,label,true,c.getInt(7)!=0,name,"OpenStreetMap",aliases)
                        val terms=SearchRank.terms("$label $aliases");val names=SearchRank.terms("$name $aliases")
                        fun matches(term:String,word:String)=SearchRank.tokenMatches(term,word)||(fuzzy&&SearchRank.oneEdit(term,word))
                        if(words.all{term->terms.any{matches(term,it)}}&&words.any{term->names.any{matches(term,it)}}&&(!fuzzy||words.count{term->terms.none{SearchRank.tokenMatches(term,it)}}<=1))hits.add(item)
                    }
                }
            }catch(e:Exception){Log.e("HentPoi","Regional search failed",e)}
            return hits
        }
        var hits=fetch(false)
        if(hits.isEmpty()&&words.any{it.length>=5})hits=fetch(true)
        return SearchRank.deduplicate(query,hits,center)
    }
}
