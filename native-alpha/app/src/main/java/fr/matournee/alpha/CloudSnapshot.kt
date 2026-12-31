package fr.matournee.alpha

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

internal const val CLOUD_MAX_BYTES=850_000
internal fun checkData(ok:Boolean){if(!ok)throw CloudFailure("BAD_DATA")}
internal fun bounded(s:String):String{if(s.toByteArray(Charsets.UTF_8).size>CLOUD_MAX_BYTES)throw CloudFailure("TOO_LARGE");return s}
internal fun storedPoint(p:Candidate?)=p?.let{JSONObject().put("lat",it.point.latitude).put("lon",it.point.longitude).put("label",it.name)}
internal fun readPoint(j:JSONObject?):Candidate?=j?.let{val p=GeoPoint(it.optDouble("lat"),it.optDouble("lon"));checkData(p.valid);Candidate(p,it.optString("label",p.label()).take(240))}
internal data class CloudSettings(val departure:Candidate?=null,val end:Candidate?=null,val service:Int=2,val postcodes:String="",val muted:Boolean=true,val zones:List<List<GeoPoint>> = emptyList(),val favorites:List<Candidate> = emptyList(),val firstName:String="",val visual:VisualSettings?=null){
    fun encode():JSONObject=JSONObject().put("departure",storedPoint(departure)?:JSONObject.NULL).put("end",storedPoint(end)?:JSONObject.NULL)
        .put("service",service).put("postcodes",postcodes).put("muted",muted).put("zones",JSONArray().apply{zones.forEach{poly->put(JSONArray().apply{poly.forEach{p->put(JSONArray().put(p.latitude).put(p.longitude))}})}})
        .put("favorites",JSONArray(LocalPlaces.encode(favorites))).put("firstName",firstName).apply{visual?.let{put("visual",it.encode())}}
    companion object{
        fun prefs(c:Context,scope:String):SharedPreferences=c.getSharedPreferences(if(scope=="guest")"hent-alpha-preferences"else"hent-native-prefs-$scope",0)
        fun decode(j:JSONObject):CloudSettings{
            val svc=j.getInt("service");val codes=j.getString("postcodes");val name=j.optString("firstName")
            checkData(svc in 0..180&&codes.length<=25_000&&codes.split(',').all{it.isEmpty()||it.matches(Regex("\\d{5}"))}&&name.length<=80)
            val arr=j.getJSONArray("zones");checkData(arr.length()<=12)
            val zones=(0 until arr.length()).map{i->val poly=arr.getJSONArray(i);checkData(poly.length() in 3..160);(0 until poly.length()).map{k->val p=poly.getJSONArray(k);GeoPoint(p.getDouble(0),p.getDouble(1))}.also{checkData(it.all{p->p.valid}&&ZoneMath.valid(it))}}
            val fa=j.getJSONArray("favorites");checkData(fa.length()<=1000);val f=LocalPlaces.decode(fa);checkData(f.size==fa.length())
            return CloudSettings(readPoint(j.optJSONObject("departure")),readPoint(j.optJSONObject("end")),svc,codes,j.getBoolean("muted"),zones,f,name,j.optJSONObject("visual")?.let(VisualSettings::decode))
        }
        fun read(p:SharedPreferences):CloudSettings{
            val j=JSONObject().put("departure",p.getString("departure",null)?.let(::JSONObject)?:JSONObject.NULL).put("end",p.getString("end",null)?.let(::JSONObject)?:JSONObject.NULL)
                .put("service",p.getInt("defaultService",2)).put("postcodes",p.getString("postcodeFilter","")).put("muted",p.getBoolean("muted",true)).put("zones",JSONArray(p.getString("zones","[]"))).put("favorites",JSONArray(p.getString("favorites","[]"))).put("firstName",p.getString("firstName",""))
            p.getString("visualSettings",null)?.let{j.put("visual",JSONObject(it))}
            return decode(j)
        }
    }
    fun save(p:SharedPreferences){
        val e=p.edit();if(departure==null)e.remove("departure")else e.putString("departure",storedPoint(departure).toString());if(end==null)e.remove("end")else e.putString("end",storedPoint(end).toString())
        if(visual!=null)visual.write(e)else e.remove("visualSettings")
        val j=encode();check(e.putInt("defaultService",service).putString("postcodeFilter",postcodes).putBoolean("muted",muted).putString("zones",j.getJSONArray("zones").toString()).putString("favorites",j.getJSONArray("favorites").toString()).putString("firstName",firstName).commit())
    }
    fun empty()=this==CloudSettings()
}
internal data class CloudSnapshot(val stops:List<StopEntity>,val archives:List<TourArchive>,val settings:CloudSettings){
    fun root():String=bounded(JSONObject().put("version",1).put("stops",JSONArray().apply{stops.forEach{s->put(JSONObject().put("lat",s.latitude).put("lon",s.longitude).put("label",s.label).put("kind",s.kind).put("color",s.color).put("priority",s.priority).put("status",s.status).put("from",s.fromMinute?:JSONObject.NULL).put("to",s.toMinute?:JSONObject.NULL).put("service",s.serviceMinutes?:JSONObject.NULL).put("lunch",s.lunchClosed))}}).put("settings",settings.encode()).toString())
    fun archiveBodies():List<String> = archives.map{a->bounded(JSONObject().put("date",a.createdAt).put("delivered",a.delivered).put("absent",a.absent).put("remaining",a.remaining).put("details",JSONArray(a.details)).toString())}
    fun fingerprint():String=sha256(root()+"\n"+archiveBodies().joinToString("\n"){sha256(it)})
    fun empty()=stops.isEmpty()&&archives.isEmpty()&&settings.empty()
    companion object{
        fun stop(j:JSONObject,index:Int):StopEntity{
            val p=GeoPoint(j.getDouble("lat"),j.getDouble("lon"));val label=j.getString("label");val kind=j.getString("kind");val color=j.getString("color");val priority=j.getString("priority");val status=j.getString("status")
            fun number(k:String,max:Int):Int?=if(j.isNull(k))null else j.getInt(k).also{checkData(it in 0..max)}
            val from=number("from",1439);val to=number("to",1439);val svc=number("service",180)
            checkData(p.valid&&label.isNotBlank()&&label.length<=240&&kind in listOf("delivery","pickup")&&color in (STOP_COLORS+PICKUP_COLOR)&&priority in listOf("first","auto","last")&&status in listOf("pending","delivered","absent")&&(from==null||to==null||from<=to))
            return StopEntity(position=index,latitude=p.latitude,longitude=p.longitude,label=label,kind=kind,color=color,priority=priority,status=status,fromMinute=from,toMinute=to,serviceMinutes=svc,lunchClosed=j.getBoolean("lunch"))
        }
        fun archive(body:String):TourArchive{
            val j=JSONObject(bounded(body));val date=j.getLong("date");val d=j.getInt("delivered");val a=j.getInt("absent");val r=j.getInt("remaining");val details=j.getJSONArray("details")
            checkData(date>0&&d in 0..10000&&a in 0..10000&&r in 0..10000&&details.length()<=10000)
            // Old history may lack a geographic point; never fabricate one.
            for(i in 0 until details.length()){val row=details.getJSONObject(i);checkData(row.optString("label").isNotBlank()&&row.optString("status") in listOf("pending","delivered","absent"))}
            return TourArchive(createdAt=date,delivered=d,absent=a,remaining=r,details=details.toString())
        }
        fun decode(root:String,bodies:List<String>):CloudSnapshot{
            val j=JSONObject(bounded(root));checkData(j.getInt("version")==1&&bodies.size<=400)
            val stops=j.getJSONArray("stops");checkData(stops.length()<=MAX_STOPS)
            return CloudSnapshot((0 until stops.length()).map{stop(stops.getJSONObject(it),it)},bodies.map(::archive),CloudSettings.decode(j.getJSONObject("settings")))
        }
    }
}
internal object LegacyMigration {
    private val colors=mapOf("blue" to 0,"green" to 1,"orange" to 2,"purple" to 3,"red" to 4,"teal" to 5,"gray" to 6,"pink" to 7,"indigo" to 8,"brown" to 9,"lime" to 10,"sky" to 11,"cyan" to 11)
    private fun array(d:JSONObject,key:String):JSONArray=if(d.isNull(key)||d.optString(key).isBlank()||d.optString(key)=="null")JSONArray() else JSONArray(d.getString(key))
    private fun obj(d:JSONObject,key:String):JSONObject?=if(d.isNull(key)||d.optString(key).isBlank()||d.optString(key)=="null")null else JSONObject(d.getString(key))
    private fun point(j:JSONObject?):GeoPoint?=j?.let{GeoPoint(it.optDouble("lat"),it.optDouble("lon")).takeIf{p->p.valid}}
    private fun anchor(s:JSONObject?):Candidate?=s?.let{val p=point(it.optJSONObject("point"))?:throw CloudFailure("BAD_DATA");Candidate(p,it.optString("name",p.label()).take(240))}
    private fun time(value:String):Int?{if(value.isBlank())return null;val parts=value.split(':');checkData(parts.size==2);val h=parts[0].toIntOrNull()?:throw CloudFailure("BAD_DATA");val m=parts[1].toIntOrNull()?:throw CloudFailure("BAD_DATA");checkData(h in 0..23&&m in 0..59);return h*60+m}
    private fun stop(s:JSONObject,status:String,index:Int):StopEntity{
        val p=point(s.optJSONObject("point"))?:throw CloudFailure("BAD_DATA");val label=s.optString("address");checkData(label.isNotBlank()&&label.length<=240)
        val from=time(s.optString("from"));val to=time(s.optString("to"));checkData(from==null||to==null||from<=to)
        val dur=s.optString("dur").takeIf{it.isNotBlank()&&it!="null"}?.let{it.toIntOrNull()?:throw CloudFailure("BAD_DATA")};checkData(dur==null||dur in 0..180)
        val color=colors[s.optString("color")]?.let{STOP_COLORS[it]}?:DELIVERY_GREEN
        return StopEntity(position=index,latitude=p.latitude,longitude=p.longitude,label=label,kind=if(s.optString("kind")=="pickup")"pickup"else"delivery",color=color,priority=s.optString("priority").takeIf{it in listOf("first","last")}?:"auto",status=status,fromMinute=from,toMinute=to,serviceMinutes=dur,lunchClosed=s.optString("constraint")=="Fermeture entre midi et deux")
    }
    private fun archive(j:JSONObject):TourArchive{
        val date=j.optLong("date",j.optLong("closedAt",0));checkData(date>0)
        val d=j.optJSONArray("stops")?:JSONArray();val a=j.optJSONArray("absents")?:JSONArray();val r=j.optJSONArray("left")?:JSONArray()
        val details=JSONArray()
        for((rows,status) in listOf(d to "delivered",a to "absent",r to "pending"))for(i in 0 until rows.length()){
            val row=rows.getJSONObject(i);val label=row.optString("address");checkData(label.isNotBlank());val p=point(row.optJSONObject("point"))
            // Preserve the original archived stop as well as native-readable fields.
            val native=JSONObject().put("label",label).put("status",status).put("kind",if(row.optString("kind")=="pickup")"pickup"else"delivery").put("legacy",row)
            if(p!=null)native.put("lat",p.latitude).put("lon",p.longitude);details.put(native)
        }
        return TourArchive(createdAt=date,delivered=d.length(),absent=a.length(),remaining=r.length(),details=details.toString())
    }
    fun convert(data:JSONObject,history:List<JSONObject>):CloudSnapshot{
        val stops=mutableListOf<StopEntity>();for((key,status) in listOf("mt_log" to "delivered","mt_absents" to "absent","mt_stops" to "pending")){
            val rows=array(data,key);for(i in 0 until rows.length())stops.add(stop(rows.getJSONObject(i),status,stops.size))
        };if(stops.size>MAX_STOPS||history.size>400)throw CloudFailure("TOO_LARGE")
        val prefs=obj(data,"mt_prefs")?:JSONObject();val service=data.optString("mt_svc","2").toIntOrNull()?:2;checkData(service in 0..180)
        val zone=prefs.optJSONObject("zone");val codes=if(zone?.optBoolean("enabled")==true){val arr=zone.optJSONArray("codes")?:JSONArray();(0 until arr.length()).map{arr.getString(it)}.also{checkData(it.all{c->c.matches(Regex("\\d{5}"))})}.distinct().joinToString(",")}else""
        val rawZones=array(data,"mt_opt_zones");checkData(rawZones.length()<=12)
        val zones=(0 until rawZones.length()).map{i->val a=rawZones.getJSONArray(i);checkData(a.length() in 3..160);(0 until a.length()).map{k->point(a.getJSONObject(k))?:throw CloudFailure("BAD_DATA")}.also{checkData(ZoneMath.valid(it))}}
        val fa=array(data,"mt_favorites");if(fa.length()>1000)throw CloudFailure("TOO_LARGE")
        val favorites=(0 until fa.length()).map{i->val s=fa.getJSONObject(i);val p=point(s.optJSONObject("point"))?:throw CloudFailure("BAD_DATA");val label=s.optString("address");checkData(label.isNotBlank()&&label.length<=240);Candidate(p,label,localLabel="Favori")}
        val firstName=obj(data,"mt_profile")?.optString("firstName").orEmpty().take(80)
        val theme=data.optString("mt_theme",prefs.optString("theme"))
        val visual=if(theme.isNotBlank()||prefs.has("flat")||prefs.has("speedLimit"))VisualSettings(HentPalette.normalize(theme),DeliveryPrefs(
            showProcessed=prefs.optBoolean("showDone",true),defaultColor=colors[prefs.optString("color")]?.let{STOP_COLORS[it]}?:DELIVERY_GREEN,
            flat=prefs.optBoolean("flat",true),speedLimit=prefs.optBoolean("speedLimit",false),arrivalMode=prefs.optBoolean("arrival",true)
        ))else null
        val settings=CloudSettings(if(data.optString("mt_start_mode",prefs.optString("start"))=="manual")anchor(obj(data,"mt_start")?:obj(data,"mt_saved_start"))else null,if(data.optString("mt_endmode",prefs.optString("end"))=="addr")anchor(obj(data,"mt_end"))else null,service,codes,data.optString("mt_nav_mute")=="1"||!prefs.optBoolean("voice",true),zones,favorites,firstName,visual)
        return CloudSnapshot(stops,history.map(::archive).sortedByDescending{it.createdAt},settings).also{it.fingerprint()}
    }
}
