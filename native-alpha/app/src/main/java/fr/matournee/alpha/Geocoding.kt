package fr.matournee.alpha

import android.content.Context
import kotlinx.coroutines.*
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import kotlin.math.*

internal object SearchRank {
    fun normalize(s: String) = Normalizer.normalize(s.lowercase(Locale.ROOT),Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"),"").replace(Regex("[^a-z0-9]+")," ").trim().replace(Regex("\\bst\\b"),"saint").replace(Regex("\\bste\\b"),"sainte")
    fun match(query: String, label: String): Double {
        val q=normalize(query); val l=normalize(label)
        if(q.isBlank()||l.isBlank()) return 0.0
        if(q==l) return 1.0
        if(l.startsWith(q)) return .95
        if(l.contains(q)) return .86
        val words=l.split(' ')
        return q.split(' ').map { term ->
            if(words.any {it==term}) 1.0 else if(term.length>=2&&words.any {it.startsWith(term)}) .88 else 0.0
        }.average()*.80
    }
    fun rank(query: String, item: Candidate, center: GeoPoint?): Double {
        val dist=if(center==null) 0.0 else distanceMeters(center,item.point)/1000.0
        return max(match(query,item.name),match(query,item.nameOnly))*.82 + .18/(1+dist/12) - (if(item.approximate) .04 else 0.0) + (if(item.localLabel=="Favori") .045 else if(item.localLabel.isNotEmpty()) .025 else 0.0)
    }
    fun deduplicate(query: String, rows: List<Candidate>, center: GeoPoint?): List<Candidate> {
        val result=ArrayList<Candidate>()
        for(item in rows.sortedByDescending {rank(query,it,center)}) {
            if(result.any { old ->
                val sameText=normalize(old.name)==normalize(item.name)
                val oldName=normalize(old.nameOnly);val name=normalize(item.nameOnly)
                val near=distanceMeters(old.point,item.point)
                (sameText && near<150) || (old.isPro && item.isPro && oldName.isNotBlank() && name==oldName && near<90)
            }) continue
            result.add(item)
        }
        return result.take(20)
    }
}
internal object Geocoding {
    private const val BASE = "https://data.geopf.fr/geocodage/"
    private const val DIRECTORY = "https://recherche-entreprises.api.gouv.fr/search"
    private const val POSTAL_RE = "\\b\\d{5}\\b"
    private data class Town(val name: String, val code: String, val center: GeoPoint)
    private data class Ref(val name: String, val address: String, val keys: String, val siret:String?=null)
    private val refs = listOf(
        Ref("SB Décoration","2 Rue de la Villeneuve 29600 Morlaix","sb decoration sophie bozec tapissier morlaix"),
        Ref("Marionnaud","23 Grand Rue 29600 Morlaix","marionnaud morlaix parfumerie institut beauté"),
        Ref("Exatourne Groupe","13 Rue de Paris 29600 Morlaix","exatourne groupe morlaix electromenager"),
        Ref("Pâtisserie Traon","24 Place Cornic 29600 Morlaix","traon boulangerie pâtisserie chocolatier morlaix"),
        Ref("Au Coin Fumeur","12 Rue des Fontaines 29410 Pleyber-Christ","au coin fumeur tabac presse pleyber christ"),
        Ref("Super U","33 Rue des Quatre Vents 29620 Lanmeur","super u lanmeur"),
        // Verified public trading name and establishment, live coordinates only.
        // https://www.magasins-u.com/magasin/superu-plestinlesgreves
        // https://annuaire-entreprises.data.gouv.fr/entreprise/393954730
        Ref("Super U","Rue des Clos 22310 Plestin-les-Grèves","super u plestin les greves plesdis","39395473000015"),
        // Official store address and public SIRET:
        // https://www.magasins-u.com/magasin/superu-pleyberchrist
        // https://annuaire-entreprises.data.gouv.fr/etablissement/33864748000049
        Ref("Super U","Zone Artisanale de la Justice 29410 Pleyber-Christ","super u pleyber christ pleyberienne distribution","33864748000049"),
        Ref("Gémo","Rue des Kerelisa 29600 Saint-Martin-des-Champs","gemo saint martin des champs morlaix"),
        Ref("Servimedia","6 Domaine Artisanal de la Justice 29410 Pleyber-Christ","servimedia publicite pleyber christ")
    )
    @Volatile private var towns = emptyList<Town>()
    @Volatile private var backoffUntil = 0L
    fun initialize(context: Context) {
        if(towns.isNotEmpty()) return
        runCatching {
            val a=JSONArray(context.assets.open("bretagne-postal.json").bufferedReader().use {it.readText()})
            towns=(0 until a.length()).flatMap { i ->
                val row=a.getJSONObject(i);val places=row.getJSONArray("places")
                (0 until places.length()).map { j -> Town(SearchRank.normalize(places.getString(j)),row.getString("code"),GeoPoint(row.getDouble("lat"),row.getDouble("lon"))) }
            }.sortedByDescending { it.name.length }
        }
    }
    private fun encode(s: String)=URLEncoder.encode(s,"UTF-8")
    private data class Cached(val at:Long,val body:String)
    private val cache=ConcurrentHashMap<String,Cached>()
    // One short local cache for repeated keystrokes, no persistent address history.
    private fun cleanValue(value:String)=value.trim().takeUnless{it.isBlank()||it=="null"||it=="[PROTÉGÉ]"}.orEmpty()
    private fun nameQuery(q:String):String {
        val clean=SearchRank.normalize(q.replace(Regex(POSTAL_RE)," "))
        val street=Regex("^(.{3,}?)\\s+(?:\\d+\\s+)?(?:rue|avenue|place|boulevard|route|impasse|allee|quai|chemin)\\s+.+$").find(clean)?.groupValues?.get(1)?:clean
        val category=setOf("boulangerie","patisserie","chocolaterie","chocolatier","glacier","magasin","entreprise","societe","commerce","restaurant","garage","parfumerie","institut","pharmacie","tabac","supermarche")
        val rest=street.split(' ').filter{it !in category}.joinToString(" ")
        return if(rest.length>=3)rest else street
    }
    private fun get(url: String): JSONObject {
        cache[url]?.takeIf{System.currentTimeMillis()-it.at<90_000}?.let{return JSONObject(it.body)}
        val c=URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout=7000;c.readTimeout=10000;c.instanceFollowRedirects=false;c.useCaches=false
            c.setRequestProperty("Accept","application/json");c.setRequestProperty("User-Agent","HentMat-Android/30.0-rc5")
            val status=c.responseCode
            if (status==429 && url.startsWith(DIRECTORY)) backoffUntil=System.currentTimeMillis()+(c.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(2,120)?:5)*1000
            if(status !in 200..299) error("Service indisponible")
            val body=c.inputStream.bufferedReader(Charsets.UTF_8).use { r ->
                val buf=CharArray(4096);val out=StringBuilder()
                while(true) { val n=r.read(buf);if(n<0)break;check(out.length+n<=2_500_000);out.append(buf,0,n) }
                out.toString()
            }
            val json=JSONObject(body)
            if(cache.size>=80)cache.entries.minByOrNull{it.value.at}?.let{cache.remove(it.key)}
            cache[url]=Cached(System.currentTimeMillis(),body)
            return json
        }finally{c.disconnect()}
    }
    internal fun candidates(value: JSONObject, isPro: Boolean = false): List<Candidate> {
        val a=value.optJSONArray("features")?:return emptyList()
        return (0 until minOf(a.length(),25)).mapNotNull { i ->
            val f=a.optJSONObject(i)?:return@mapNotNull null
            val coord=f.optJSONObject("geometry")?.optJSONArray("coordinates")?:return@mapNotNull null
            val p=f.optJSONObject("properties")?:return@mapNotNull null
            val point=GeoPoint(coord.optDouble(1),coord.optDouble(0))
            val label0=cleanValue(p.optString("label")).ifBlank { cleanValue(p.optString("name")) }
            val name=cleanValue(p.optString("name")).ifBlank{label0.substringBefore(",")}
            val pc=cleanValue(p.optString("postcode"));val city=cleanValue(p.optString("city"))
            val label=if(isPro&&postal(label0)==null&&pc.matches(Regex("\\d{5}"))) listOf(label0,"$pc $city".trim()).filter{it.isNotBlank()}.joinToString(", ") else label0
            if(!point.valid||label.isBlank()) null else Candidate(point,label,isPro,p.optString("type") in listOf("street","municipality","locality"),if(isPro)name else "")
        }
    }
    private fun postal(label: String) = Regex(POSTAL_RE).find(label)?.value
    // The enterprise directory is a full-text search, not an autocomplete API.
    // For an unambiguous prefix of a known local brand, query its full name.
    // The returned coordinates still come from the live public indexes.
    private val knownBrands=listOf("Décathlon","Intermarché","Super U","Hyper U","Carrefour","E.Leclerc","Lidl","Aldi","Bricomarché","Brico Dépôt","Leroy Merlin","Point P","McDonald’s","Norauto","Feu Vert","Boulanger","Darty","Conforama","Action","Gifi","Intersport")
    private data class Learned(val candidate:Candidate,val at:Long)
    private val learned=ConcurrentHashMap<String,Learned>()
    private fun rememberResults(rows:List<Candidate>){
        val now=System.currentTimeMillis()
        rows.forEach{learned[SearchRank.normalize(it.name)+"|"+it.point.label()]=Learned(it,now)}
        if(learned.size>800)learned.entries.sortedBy{it.value.at}.take(learned.size-800).forEach{learned.remove(it.key)}
    }
    fun cachedSuggestions(query:String,center:GeoPoint?,codes:Set<String>,index:String):List<Candidate>{
        val q=SearchRank.normalize(query)
        if(q.length<3)return emptyList()
        return SearchRank.deduplicate(query,learned.values.filter{System.currentTimeMillis()-it.at<86_400_000L}.map{it.candidate}.filter{
            (codes.isEmpty()||postal(it.name)?.let{pc->pc in codes}==true)&&(index=="all"||(index=="poi")==it.isPro)&&q.split(' ').all{word->SearchRank.normalize(it.name).split(' ').any{w->w.startsWith(word)}}
        },center)
    }
    internal fun expandKnownPrefix(brand:String,codes:Set<String>):String {
        val q=SearchRank.normalize(brand)
        if(q.length<3)return brand
        val names=refs.filter{ref->
            val n=SearchRank.normalize(ref.name)
            n.startsWith(q)&&n.length>q.length&&(codes.isEmpty()||postal(ref.address)?.let{it in codes}==true)
        }.map{it.name}
        val candidates=(names+knownBrands+learned.values.map{it.candidate}.filter{it.isPro&&(codes.isEmpty()||postal(it.name)?.let{pc->pc in codes}==true)}.map{it.nameOnly})
            .filter{SearchRank.normalize(it).startsWith(q)&&SearchRank.normalize(it).length>q.length}
            .distinctBy{SearchRank.normalize(it)}
        return candidates.singleOrNull()?:brand
    }
    private fun geo(query: String, index: String, center: GeoPoint?, codes: Set<String> = emptySet()): List<Candidate> {
        val bias=center?.takeIf{it.valid}?.let{String.format(Locale.US,"&lat=%.5f&lon=%.5f",it.latitude,it.longitude)}.orEmpty()
        val filter=if(codes.size in 1..25) "&postcode="+encode(codes.joinToString(",")) else ""
        return candidates(get(BASE+"search?index=$index&autocomplete=1&limit=18&q="+encode(query)+bias+filter),index=="poi")
            .filter { codes.isEmpty() || postal(it.name)?.let { code -> code in codes } == true }
    }
    // The full-text endpoint is distinct from geocoding/search. Its response is
    // not GeoJSON: IGN returns actual x/y coordinates and postal metadata.
    internal fun completionCandidates(value:JSONObject,codes:Set<String>):List<Candidate>{
        val a=value.optJSONArray("results")?:return emptyList()
        return (0 until minOf(a.length(),15)).mapNotNull{i->
            val row=a.optJSONObject(i)?:return@mapNotNull null
            val point=GeoPoint(row.optDouble("y"),row.optDouble("x"))
            val full=cleanValue(row.optString("fulltext")).ifBlank{cleanValue(row.optString("label"))}.ifBlank{cleanValue(row.optString("name"))}
            val pc=cleanValue(row.optString("zipcode")).ifBlank{cleanValue(row.optString("postcode"))}.ifBlank{postal(full).orEmpty()}
            val name=cleanValue(row.optString("name")).ifBlank{full.substringBefore(",")}.substringBefore(",")
            if(!point.valid||name.isBlank()||full.isBlank()||(codes.isNotEmpty()&&pc !in codes))return@mapNotNull null
            val city=cleanValue(row.optString("city"));val street=cleanValue(row.optString("street"))
            val label=if(postal(full)!=null||pc.isBlank())full else listOf(name,listOf(street,pc,city).filter{it.isNotBlank()}.joinToString(" ")).joinToString(", ")
            Candidate(point,label,true,street.isBlank(),name)
        }
    }
    private fun complete(query:String,center:GeoPoint?,codes:Set<String>):List<Candidate>{
        val bias=center?.takeIf{it.valid}?.let{String.format(Locale.US,"&lonlat=%.5f,%.5f",it.longitude,it.latitude)}.orEmpty()
        val terr=if(codes.size<=50)codes else codes.map{it.take(2)}.toSet()
        val filter=if(terr.isEmpty())""else "&terr="+encode(terr.joinToString(","))
        return completionCandidates(get(BASE+"completion/?text="+encode(query)+"&type=PositionOfInterest&maximumResponses=15"+bias+filter),codes)
    }
    suspend fun search(query: String,index: String,center: GeoPoint?,allowedCodes: Set<String> = emptySet()): List<Candidate> = supervisorScope {
        require(index in setOf("address","poi","all"))
        val explicit=Regex(POSTAL_RE).findAll(query).map{it.value}.toSet()
        if(allowedCodes.isNotEmpty()&&explicit.isNotEmpty()&&explicit.intersect(allowedCodes).isEmpty()) return@supervisorScope emptyList()
        val text=SearchRank.normalize(query.replace(Regex(POSTAL_RE)," "))
        val eligible=towns.filter{(allowedCodes.isEmpty()||it.code in allowedCodes)&&(explicit.isEmpty()||it.code in explicit)}
        val exact=eligible.filter{text.endsWith(" "+it.name)&&text.length>it.name.length+2}.maxByOrNull{it.name.length}
        var partial:String?=null
        val scope=exact?:if(index!="address"){
            val words=text.split(' ')
            (minOf(4,words.size-1) downTo 1).firstNotNullOfOrNull{k->
                val suffix=words.takeLast(k).joinToString(" ")
                if(suffix.length<3)return@firstNotNullOfOrNull null
                val matches=eligible.filter{it.name.startsWith("$suffix ")}.distinctBy{it.name}
                val sorted=if(center==null)matches else matches.sortedBy{distanceMeters(center,it.center)}
                val nearest=sorted.firstOrNull()
                val choice=nearest?.takeIf{sorted.size==1||(center!=null&&distanceMeters(center,it.center)<60_000&&distanceMeters(center,sorted[1].center)-distanceMeters(center,it.center)>10_000)}
                if(choice!=null)partial=suffix
                choice
            }
        }else null
        val townCodes=scope?.let{ t->towns.filter{it.name==t.name}.map{it.code}.toSet() }.orEmpty()
        val requested=when{explicit.isNotEmpty()->explicit;townCodes.isNotEmpty()&&index!="address"->townCodes;else->allowedCodes}
        val codes=if(allowedCodes.isEmpty())requested else if(requested.isEmpty())allowedCodes else requested.intersect(allowedCodes)
        if(requested.isNotEmpty()&&codes.isEmpty())return@supervisorScope emptyList()
        val bias=scope?.center?.takeIf{it.valid}?:center
        val brand=scope?.let{text.removeSuffix(partial?:it.name).trim()}?:query
        val rawShort=nameQuery(brand).ifBlank{brand}
        val short=expandKnownPrefix(rawShort,codes)
        val canonical=scope?.let{"$short ${it.name}"}?:short
        val tasks=mutableListOf<Deferred<List<Candidate>?>>()
        fun task(block:suspend ()->List<Candidate>) { tasks.add(async(Dispatchers.IO) { try{block()}catch(e:CancellationException){throw e}catch(_:Exception){null} }) }
        if(index!="poi") task {geo(query,"address",bias,if(index=="all")allowedCodes.takeIf{explicit.isEmpty()}?:codes else codes)}
        if(index!="address") {
            // Query the three independent official indexes; after empty results
            // retry the short brand, not every prefix or every postal code.
            task {geo(canonical,"poi",bias,codes).ifEmpty{if(short!=canonical)geo(short,"poi",bias,codes)else if(query!=canonical)geo(query,"poi",bias,codes)else emptyList()}}
            task {complete(canonical,bias,codes).ifEmpty{if(short!=canonical)complete(short,bias,codes)else if(query!=canonical)complete(query,bias,codes)else emptyList()}}
            task {companies(short,bias,codes,query).ifEmpty{if(short!=rawShort)companies(rawShort,bias,codes,query)else if(short!=brand)companies(brand,bias,codes,query)else emptyList()}}
        }
        val referenceTask:Deferred<List<Candidate>>?=if(index!="address")async<List<Candidate>>(Dispatchers.IO){try{reference(query,bias,codes)}catch(e:CancellationException){throw e}catch(_:Exception){emptyList<Candidate>()}}else null
        val batches=tasks.awaitAll();val references=referenceTask?.await().orEmpty()
        if(batches.all{it==null}&&references.isEmpty())error("Recherche indisponible")
        val merged=(batches.filterNotNull().flatten()+references).filter{ item->index=="address"||!item.isPro||
            (SearchRank.match(query,item.name)>=.4||SearchRank.match(rawShort,item.nameOnly)>=.62||SearchRank.match(short,item.nameOnly)>=.85)&&
            (scope==null||(" "+SearchRank.normalize(item.name)+" ").contains(" "+scope.name+" ")) }
        SearchRank.deduplicate(query,merged,bias).also(::rememberResults)
    }
    private fun companies(brand:String,center:GeoPoint?,codes:Set<String>,fullQuery:String):List<Candidate>{
        if(System.currentTimeMillis()<backoffUntil)error("Recherche entreprises temporairement limitée")
        val nearDept=center?.let{c->towns.minByOrNull{distanceMeters(c,it.center)}?.takeIf{distanceMeters(c,it.center)<60_000}?.code?.take(2)}
        val filter=when{codes.size in 1..50->"&code_postal="+encode(codes.joinToString(","));codes.size>50->"&departement="+encode(codes.map{it.take(2)}.distinct().joinToString(","));nearDept!=null->"&departement="+nearDept;else->""}
        val base=DIRECTORY+"?etat_administratif=A&per_page=25&limite_matching_etablissements=80&minimal=true&include=siege,matching_etablissements&q="+encode(brand)
        val local=get(base+filter).optJSONArray("results")?:JSONArray()
        val a=if(local.length()==0&&codes.isEmpty()&&filter.isNotEmpty())get(base).optJSONArray("results")?:JSONArray()else local
        val result=ArrayList<Candidate>();var fallbackCount=0
        for(i in 0 until a.length()){
            val u=a.optJSONObject(i)?:continue
            val matches=u.optJSONArray("matching_etablissements")?:JSONArray()
            val establishments=(0 until matches.length()).mapNotNull{matches.optJSONObject(it)}+listOfNotNull(u.optJSONObject("siege"))
            for(e in establishments){
                if(e.optString("etat_administratif")=="F")continue
                val address0=cleanValue(e.optString("adresse"));val pc=cleanValue(e.optString("code_postal")).ifBlank{postal(address0).orEmpty()}
                val city=cleanValue(e.optString("libelle_commune"))
                val address=if(address0.isNotBlank()&&postal(address0)==null&&pc.matches(Regex("\\d{5}"))) "$address0, $pc $city".trim() else address0
                if(address.isBlank()||codes.isNotEmpty()&&pc !in codes)continue
                val enseignes=e.optJSONArray("liste_enseignes")?:JSONArray()
                val names=((0 until enseignes.length()).map{enseignes.optString(it)}+listOf(e.optString("nom_commercial"),e.optString("enseigne"),e.optString("enseigne_1"),e.optString("enseigne_2"),e.optString("enseigne_3"),u.optString("nom_complet"),u.optString("nom_raison_sociale")))
                    .filter{it.isNotBlank()&&it!="null"&&!it.contains("PROTÉGÉ")}
                val name=names.maxByOrNull{SearchRank.match(brand,it)}?:continue
                if(SearchRank.match(brand,name)<.5&&SearchRank.match(fullQuery,"$name $address")<.57)continue
                val p=registryPoint(e)
                if(p.valid)result.add(Candidate(p,"$name, $address",true,false,name))
                else if(fallbackCount<4&&pc.length==5) {
                    fallbackCount++
                    val hit=runCatching{geo(address,"address",center,setOf(pc)).firstOrNull{SearchRank.match(address,it.name)>.62}}.getOrNull()
                    if(hit!=null&&addressNumberMatches(address,hit.name))result.add(Candidate(hit.point,"$name, $address",true,true,name))
                }
            }
        }
        return result.take(40)
    }
    private fun registryPoint(e:JSONObject):GeoPoint {
        val point=GeoPoint(e.optDouble("latitude"),e.optDouble("longitude"))
        if(point.valid && point!=GeoPoint(0.0,0.0))return point
        val xy=cleanValue(e.optString("coordonnees")).split(',')
        val fallback=GeoPoint(xy.getOrNull(0)?.trim()?.toDoubleOrNull()?:Double.NaN,xy.getOrNull(1)?.trim()?.toDoubleOrNull()?:Double.NaN)
        return if(fallback==GeoPoint(0.0,0.0))GeoPoint(Double.NaN,Double.NaN)else fallback
    }
    // A verified alias may use a SIRET rather than its trading name. Never
    // use an inactive establishment or a different branch of the chain.
    internal fun registeredAlias(data:JSONObject,siret:String,code:String,name:String,address:String):Candidate?{
        val rows=data.optJSONArray("results")?:return null
        for(i in 0 until rows.length()){
            val row=rows.optJSONObject(i)?:continue
            val matches=row.optJSONArray("matching_etablissements")?:JSONArray()
            val establishments=(0 until matches.length()).mapNotNull{matches.optJSONObject(it)}+listOfNotNull(row.optJSONObject("siege"))
            for(e in establishments){
                if(e.optString("siret")!=siret||e.optString("etat_administratif")!="A"||e.optString("code_postal")!=code)continue
                val point=registryPoint(e)
                if(point.valid)return Candidate(point,"$name, $address",true,true,name)
            }
        }
        return null
    }
    private fun addressNumberMatches(requested:String,result:String):Boolean{
        val number=Regex("^\\d+(?:\\s+(?:bis|ter))?\\b").find(SearchRank.normalize(requested))?.value?:return true
        return SearchRank.normalize(result).startsWith("$number ")
    }
    private fun reference(query:String,center:GeoPoint?,codes:Set<String>):List<Candidate>{
        val matching=refs.filter{SearchRank.match(query.replace(Regex(POSTAL_RE)," "),it.keys)>=.64&&(codes.isEmpty()||postal(it.address)?.let { code -> code in codes } == true)}.take(4)
        return matching.mapNotNull{ref->
            val code=postal(ref.address)?:return@mapNotNull null
            if(ref.siret!=null&&System.currentTimeMillis()>=backoffUntil){
                val data=runCatching{get(DIRECTORY+"?minimal=true&include=siege,matching_etablissements&q="+ref.siret)}.getOrNull()
                val hit=data?.let{registeredAlias(it,ref.siret,code,ref.name,ref.address)}
                if(hit!=null)return@mapNotNull hit
            }
            val found=runCatching{geo(ref.address,"address",center,setOf(code)).firstOrNull{SearchRank.match(ref.address,it.name)>=.65&&addressNumberMatches(ref.address,it.name)}}.getOrNull()?:return@mapNotNull null
            Candidate(found.point,"${ref.name}, ${ref.address}",true,true,ref.name)
        }
    }
    suspend fun reverse(point:GeoPoint):String?=withContext(Dispatchers.IO){
        require(point.valid)
        candidates(get(BASE+String.format(Locale.US,"reverse?limit=1&lat=%.7f&lon=%.7f",point.latitude,point.longitude))).firstOrNull()?.name
    }
}

