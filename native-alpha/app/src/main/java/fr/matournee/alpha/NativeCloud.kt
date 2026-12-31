package fr.matournee.alpha

import android.content.Context
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

/** Firestore's typed wire format. Legacy maps are decoded without changing
 * their data and their current document is never a write target. */
internal object FirestoreWire {
    private fun decode(v:JSONObject,depth:Int):Any{
        checkData(depth<35)
        return when{
            v.has("nullValue")->JSONObject.NULL
            v.has("stringValue")->v.getString("stringValue")
            v.has("integerValue")->v.getString("integerValue").toLongOrNull()?:throw CloudFailure("BAD_DATA")
            v.has("doubleValue")->v.getDouble("doubleValue").also{checkData(it.isFinite())}
            v.has("booleanValue")->v.getBoolean("booleanValue")
            v.has("timestampValue")->v.getString("timestampValue")
            v.has("mapValue")->fields(v.getJSONObject("mapValue").optJSONObject("fields")?:JSONObject(),depth+1)
            v.has("arrayValue")->JSONArray().apply{val a=v.getJSONObject("arrayValue").optJSONArray("values")?:JSONArray();for(i in 0 until a.length())put(decode(a.getJSONObject(i),depth+1))}
            else->throw CloudFailure("BAD_DATA")
        }
    }
    fun fields(input:JSONObject,depth:Int=0):JSONObject=JSONObject().apply{val iter=input.keys();while(iter.hasNext()){val k=iter.next();put(k,decode(input.getJSONObject(k),depth))}}
    fun value(v:Any):JSONObject=when(v){
        is String->JSONObject().put("stringValue",v)
        is Long->JSONObject().put("integerValue",v.toString())
        is Int->JSONObject().put("integerValue",v.toString())
        is Boolean->JSONObject().put("booleanValue",v)
        is JSONArray->JSONObject().put("arrayValue",JSONObject().put("values",JSONArray().apply{for(i in 0 until v.length())put(value(v.get(i)))}))
        else->throw CloudFailure("BAD_DATA")
    }
    fun document(data:JSONObject):JSONObject=JSONObject().put("fields",JSONObject().apply{val iter=data.keys();while(iter.hasNext()){val k=iter.next();put(k,value(data.get(k)))}})
}
internal data class CloudDocument(val data:JSONObject,val updateTime:String)
internal data class NativeHeader(val revision:Long,val legacyRevision:Long,val payload:String,val refs:List<String>,val fingerprint:String,val updateTime:String)
internal data class RemoteNative(val header:NativeHeader,val snapshot:CloudSnapshot)
internal data class LegacyHeader(val revision:Long,val data:JSONObject,val refs:List<String>,val updateTime:String)
internal class NativeCloud(private val context:Context,private val uid:String){
    init{require(uid.isNotBlank()&&uid.length<=128&&!uid.contains('/'))}
    private val base="https://firestore.googleapis.com/v1/projects/${FirebaseConfig.PROJECT}/databases/(default)/documents/users/${enc(uid)}"
    private suspend fun call(path:String,method:String="GET",body:JSONObject?=null,query:String=""):JSONObject{
        val token=NativeAccount.token(context,uid).idToken
        return CloudHttp.request(base+path+query,method,body?.toString(),token)
    }
    private suspend fun get(path:String):CloudDocument?{
        val d=try{call(path)}catch(e:CloudFailure){if(e.http==404)return null;throw e}
        val t=d.optString("updateTime");checkData(t.isNotBlank())
        return CloudDocument(FirestoreWire.fields(d.getJSONObject("fields")),t)
    }
    private suspend fun checkDeletion(){if(get("/meta/deletion")!=null)throw CloudFailure("DELETE_PENDING")}
    private fun refs(j:JSONObject,key:String,native:Boolean):List<String>{
        val a=j.getJSONArray(key);checkData(a.length()<=400)
        return (0 until a.length()).map{a.getString(it).also{id->checkData(if(native)id.matches(Regex("native-v30-[a-f0-9]{64}"))else id.matches(Regex("[a-f0-9]{64}")))}}
    }
    suspend fun header():NativeHeader?{
        checkDeletion();val doc=get("/state/native-v30")?:return null;val d=doc.data
        checkData(d.getLong("schema")==1L&&d.getLong("rev")>=1&&d.optLong("legacyRevision",0)>=0&&d.getString("fingerprint").matches(Regex("[a-f0-9]{64}")))
        return NativeHeader(d.getLong("rev"),d.optLong("legacyRevision"),bounded(d.getString("payload")),refs(d,"historyRefs",true),d.getString("fingerprint"),doc.updateTime)
    }
    private suspend fun legacyHeader():LegacyHeader?{
        checkDeletion();val doc=get("/state/current")?:return null;val d=doc.data;checkData(d.getLong("rev")>=1)
        return LegacyHeader(d.getLong("rev"),d.getJSONObject("data"),refs(d,"historyRefs",false),doc.updateTime)
    }
    suspend fun legacyExists():Boolean=legacyHeader()!=null
    suspend fun legacySnapshot():Pair<CloudSnapshot,Long>{
        if(header()!=null)throw CloudFailure("NATIVE_EXISTS")
        val old=legacyHeader()?:throw CloudFailure("NO_LEGACY")
        val trips=collect(old.refs){id->(get("/trips/$id")?:throw CloudFailure("BAD_DATA")).data.getJSONObject("trip")}
        if(legacyHeader()?.updateTime!=old.updateTime||header()!=null)throw CloudFailure("CONFLICT")
        return LegacyMigration.convert(old.data,trips) to old.revision
    }
    suspend fun nativeSnapshot(h:NativeHeader):RemoteNative{
        val bodies=collect(h.refs){id->val body=bounded((get("/trips/$id")?:throw CloudFailure("BAD_DATA")).data.getString("payload"));checkData("native-v30-${sha256(body)}"==id);body}
        if(header()?.updateTime!=h.updateTime)throw CloudFailure("CONFLICT")
        val snap=CloudSnapshot.decode(h.payload,bodies);checkData(snap.fingerprint()==h.fingerprint)
        return RemoteNative(h,snap)
    }
    private suspend fun <T> collect(ids:List<String>,operation:suspend(String)->T):List<T>{
        val out=mutableListOf<T>();for(chunk in ids.chunked(6)){currentCoroutineContext().ensureActive();out+=coroutineScope{chunk.map{id->async{operation(id)}}.awaitAll()}};return out
    }
    /** Immutable archive uploads first, then compare-and-set the single root.
     * A failed root CAS leaves at most unreferenced native archive docs and
     * never overwrites another device or anything in the V29 namespace. */
    suspend fun publish(snapshot:CloudSnapshot,record:CloudRecord?,remote:NativeHeader?):NativeHeader{
        val previous=record?.revision?:0
        if((remote?.revision?:0)!=previous)throw CloudFailure("CONFLICT")
        if(remote!=null&&remote.fingerprint!=record?.fingerprint)throw CloudFailure("CONFLICT")
        if(remote==null&&previous>0)throw CloudFailure("CONFLICT")
        if(remote==null&&(record?.legacyRevision?:0)==0L&&legacyExists())throw CloudFailure("LEGACY_EXISTS")
        if(snapshot.archives.size>400)throw CloudFailure("TOO_LARGE")
        val root=snapshot.root();val bodies=snapshot.archiveBodies();val ids=bodies.map{"native-v30-${sha256(it)}"};val fingerprint=snapshot.fingerprint()
        if(remote!=null&&remote.fingerprint==fingerprint)return remote
        val known=remote?.refs.orEmpty().toSet()
        for(i in ids.indices){
            currentCoroutineContext().ensureActive();val id=ids[i];if(id in known)continue
            val data=FirestoreWire.document(JSONObject().put("payload",bodies[i]));val path="/trips/$id"
            try{call(path,"PATCH",data,"?currentDocument.exists=false")}catch(e:CloudFailure){
                if(e.code !in listOf("ALREADY_EXISTS","FAILED_PRECONDITION","ABORTED")&&e.http!=409&&e.http!=412)throw e
                if(get(path)?.data?.optString("payload")!=bodies[i])throw CloudFailure("CONFLICT")
            }
        }
        val rev=previous+1;val legacy=record?.legacyRevision?:0
        val data=FirestoreWire.document(JSONObject().put("schema",1).put("rev",rev).put("legacyRevision",legacy).put("payload",root).put("historyRefs",JSONArray(ids)).put("fingerprint",fingerprint))
        checkData(data.toString().toByteArray(Charsets.UTF_8).size<980_000)
        checkDeletion()
        val query=if(remote==null)"?currentDocument.exists=false"else"?currentDocument.updateTime=${enc(remote.updateTime)}"
        val saved=call("/state/native-v30","PATCH",data,query)
        return NativeHeader(rev,legacy,root,ids,fingerprint,saved.getString("updateTime"))
    }
}
