package fr.matournee.alpha

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import org.json.JSONArray
import org.json.JSONObject
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class PostalEntry(val code:String,val places:String,val point:GeoPoint,val geometry:String?=null)
internal object PostalCatalogue{
    fun load(context:Context):List<PostalEntry>{
        val a=JSONArray(context.assets.open("bretagne-postal.json").bufferedReader().use{it.readText()})
        val shapes=runCatching{GZIPInputStream(context.assets.open("postal-areas.bin")).bufferedReader().use{JSONObject(it.readText())}}.onFailure{android.util.Log.e("HentPostal","Cannot open postal shapes",it)}.getOrDefault(JSONObject())
        return (0 until a.length()).mapNotNull{i->
            val row=a.getJSONObject(i);val c=row.getString("code");val p=GeoPoint(row.getDouble("lat"),row.getDouble("lon"))
            val names=row.getJSONArray("places")
            if(c.matches(Regex("\\d{5}"))&&p.valid)PostalEntry(c,(0 until names.length()).joinToString(", "){names.getString(it)},p,shapes.optJSONObject(c)?.toString())else null
        }
    }
}
@Composable
internal fun PostalSectorPanel(initial:String,close:()->Unit,save:(String)->Unit,palette:HentPalette){
    val context=LocalContext.current
    val entries by produceState<List<PostalEntry>>(emptyList()){value=withContext(Dispatchers.IO){runCatching{PostalCatalogue.load(context)}.getOrDefault(emptyList())}}
    var selected by remember{mutableStateOf(initial.split(',',' ',';').filter{it.matches(Regex("\\d{5}"))}.toSet())}
    var dept by remember{mutableStateOf("")}
    var query by remember{mutableStateOf("")}
    var manual by remember{mutableStateOf("")}
    val filtered=remember(entries,dept,query){entries.filter{it.code.startsWith(dept)&&(query.isBlank()||it.code.contains(query)||SearchRank.normalize(it.places).contains(SearchRank.normalize(query)))}}
    fun toggle(code:String){selected=if(code in selected)selected-code else selected+code}
    MotionDialog(close,DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize().safeDrawingPadding().padding(8.dp),shape=RoundedCornerShape(22.dp)){
            Column(Modifier.fillMaxSize().padding(13.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){HentIconButton("back","Retour",close);Spacer(Modifier.width(10.dp));Text("Mon secteur",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)}
                Text(if(selected.isEmpty())"Bretagne entière · aucun filtre personnalisé"else"${selected.size} codes postaux sélectionnés",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.primary)
                OutlinedTextField(query,{query=it.take(60)},Modifier.fillMaxWidth(),placeholder={Text("Ville ou code postal")},singleLine=true)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    listOf("" to "Tous","22" to "22","29" to "29","35" to "35","56" to "56").forEach{(key,title)->
                        FilterChip(dept==key,{dept=key},{Text(title)})
                    }
                }
                PostalMap(filtered,selected,{toggle(it)},palette,Modifier.fillMaxWidth().weight(1.5f).clip(RoundedCornerShape(14.dp)))
                Text(if(entries.any{it.geometry!=null})"Contours indicatifs des communes · vert = sélectionné"else"Contours indisponibles · sélection par repère ou liste",style=MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    TextButton(onClick={selected=selected+filtered.map{it.code}}){Text("Tout sélectionner")}
                    TextButton(onClick={selected=selected-filtered.map{it.code}.toSet()}){Text("Tout désélect.")}
                }
                LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                    items(filtered,key={it.code}){entry->
                        Row(Modifier.fillMaxWidth().clickable{toggle(entry.code)},verticalAlignment=Alignment.CenterVertically){
                            Checkbox(entry.code in selected,{toggle(entry.code)})
                            Column(Modifier.weight(1f)){
                                Text(entry.code,fontWeight=FontWeight.Bold)
                                Text(entry.places,style=MaterialTheme.typography.labelSmall,maxLines=2)
                            }
                        }
                    }
                }
                Row(verticalAlignment=Alignment.CenterVertically){
                    OutlinedTextField(manual,{manual=it.filter(Char::isDigit).take(5)},Modifier.weight(1f),label={Text("Code manuel")},singleLine=true)
                    TextButton(onClick={selected=selected+manual;manual=""},enabled=manual.length==5){Text("Ajouter")}
                    TextButton(onClick={selected=emptySet()}){Text("Réinitialiser")}
                }
                Button(onClick={save(selected.sorted().joinToString(","))},modifier=Modifier.fillMaxWidth()){Text("Enregistrer le secteur")}
            }
        }
    }
}

@Composable
private fun PostalMap(entries:List<PostalEntry>,selected:Set<String>,toggle:(String)->Unit,palette:HentPalette,modifier:Modifier){
    val activity=LocalContext.current.activity()?:return
    val click by rememberUpdatedState(toggle)
    val map=remember(activity){PlannerMap(activity,null,{},{},{},{},{},onPostal={click(it)})}
    val status by map.status.collectAsState()
    DisposableEffect(map){map.start();map.resume();onDispose{map.pause();map.stop();map.destroy()}}
    LaunchedEffect(palette){map.setPalette(palette)}
    LaunchedEffect(status,entries){if(status==MapStatus.READY){map.setPostal(entries,selected);map.postalOverview()}}
    Box(modifier){
        AndroidView(factory={map.view},modifier=Modifier.fillMaxSize(),update={map.setPostal(entries,selected)})
        if(status!=MapStatus.READY)Surface(Modifier.align(Alignment.Center),shape=RoundedCornerShape(12.dp)){
            if(status==MapStatus.LOADING)CircularProgressIndicator(Modifier.padding(10.dp).size(28.dp))
            else TextButton(map::retry){Text("Réessayer")}
        }
        Surface(Modifier.align(Alignment.BottomCenter),color=MaterialTheme.colorScheme.surface.copy(alpha=.94f)){
            Text("© OpenFreeMap · © OpenStreetMap · geo.api.gouv.fr",style=MaterialTheme.typography.labelSmall)
        }
    }
}

