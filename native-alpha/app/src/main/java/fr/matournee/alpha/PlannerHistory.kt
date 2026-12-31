package fr.matournee.alpha

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.time.LocalDate

private fun dateLabel(timestamp:Long)=SimpleDateFormat("EEEE d MMMM yyyy · HH:mm",Locale.FRANCE).format(Date(timestamp))
@Composable
internal fun HistoryPanel(history:List<TourArchive>,close:()->Unit,canReuse:Boolean,reuse:(Long)->Unit,palette:HentPalette=HentPalette.HENT){
    var selected by rememberSaveable{mutableStateOf<Long?>(null)}
    val detail=history.firstOrNull{it.id==selected}
    MotionDialog(onDismissRequest={if(detail!=null)selected=null else close()},properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize().padding(10.dp),shape=RoundedCornerShape(22.dp)){
            Column(Modifier.fillMaxSize().padding(14.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    HentIconButton("back","Retour",{if(detail!=null)selected=null else close()})
                    Text(if(detail==null)"Historique"else"Tournée archivée",Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=22.sp)
                    HentIconButton("close","Fermer l’historique",close)
                }
                if(detail==null){
                    if(history.isEmpty())Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center){Text("Aucune tournée archivée")}
                    else LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        itemsIndexed(history,key={_,h->h.id}){_,h->
                            Surface(color=MaterialTheme.colorScheme.surfaceVariant,shape=RoundedCornerShape(13.dp)){
                                Column(Modifier.fillMaxWidth().padding(12.dp)){
                                Row(Modifier.fillMaxWidth().clickable{selected=h.id},verticalAlignment=Alignment.CenterVertically){
                                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){
                                        Text(dateLabel(h.createdAt).replaceFirstChar{it.uppercase()},fontWeight=FontWeight.SemiBold,fontSize=14.sp)
                                        Text("${h.delivered+h.absent+h.remaining} arrêts",fontSize=22.sp,fontWeight=FontWeight.Bold)
                                        Text("${h.delivered} effectués · ${h.absent} absents · ${h.remaining} restants",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                        LinearProgressIndicator(progress={val total=h.delivered+h.absent+h.remaining;if(total>0)(h.delivered+h.absent).toFloat()/total else 0f},modifier=Modifier.fillMaxWidth())
                                    }
                                    HentGlyph("chevron",Modifier.size(20.dp))
                                }
                                TextButton(onClick={reuse(h.id)},modifier=Modifier.align(Alignment.End)){Text("Reprendre")}
                                }
                            }
                        }
                    }
                }else{
                    Text(dateLabel(detail.createdAt).replaceFirstChar{it.uppercase()},color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)
                    Surface(color=MaterialTheme.colorScheme.surfaceVariant,shape=RoundedCornerShape(12.dp)){
                        Row(Modifier.fillMaxWidth().padding(vertical=10.dp)){
                            MetricCell("Effectués",detail.delivered.toString(),Modifier.weight(1f))
                            MetricCell("Absents",detail.absent.toString(),Modifier.weight(1f))
                            MetricCell("Restants",detail.remaining.toString(),Modifier.weight(1f))
                        }
                    }
                    val rows=remember(detail.id){runCatching{JSONArray(detail.details).let{a->(0 until a.length()).map{a.getJSONObject(it)}}}.getOrDefault(emptyList())}
                    val valid=remember(detail.id){runCatching{ArchiveReuse.parse(detail.details)}.getOrNull()}
                    var route by remember(detail.id){mutableStateOf<RoadRoute?>(null)}
                    var rebuilding by remember(detail.id){mutableStateOf(false)}
                    var routeNotice by remember(detail.id){mutableStateOf("")}
                    val scope=rememberCoroutineScope()
                    val processed=remember(detail.id){rows.filter{it.optString("status")!="pending"}.mapNotNull{row->GeoPoint(row.optDouble("lat"),row.optDouble("lon")).takeIf{it.valid}}}
                    
                    if(valid!=null){
                        ArchiveMap(valid,palette,Modifier.fillMaxWidth().height(218.dp).clip(RoundedCornerShape(13.dp)),route)
                        Text(if(route!=null)"Tracé routier reconstitué · pas le parcours GPS réellement suivi"else"Positions des arrêts archivés",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        if(processed.size in 2..MAX_STOPS&&route==null)TextButton(onClick={scope.launch{
                            rebuilding=true;routeNotice="Calcul IGN…"
                            try{route=Routing.tour(processed){routeNotice=it};routeNotice=""}
                            catch(e:kotlinx.coroutines.CancellationException){throw e}
                            catch(_:Exception){routeNotice="Tracé indisponible. Les arrêts restent visibles."}
                            finally{rebuilding=false}
                        }},enabled=!rebuilding){Text(if(rebuilding)"Reconstitution en cours…"else"Afficher le tracé reconstitué")}
                        if(routeNotice.isNotBlank())Text(routeNotice,style=MaterialTheme.typography.labelSmall)
                    }
                    LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){
                        itemsIndexed(rows){i,row->
                            Surface(color=MaterialTheme.colorScheme.surfaceVariant,shape=RoundedCornerShape(11.dp)){
                                Row(Modifier.fillMaxWidth().padding(9.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
                                    Text((i+1).toString(),Modifier.width(27.dp),fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)
                                    Column(Modifier.weight(1f)){
                                        Text(row.optString("label"),fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
                                        Text(when(row.optString("status")){"delivered"->"Effectué";"absent"->"Absent";else->"Non traité"},style=MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                    Button(onClick={reuse(detail.id)},enabled=valid!=null,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp)){Text("Reprendre cette tournée")}
                    if(!canReuse)Text("Ta tournée en cours sera archivée avant la reprise.",style=MaterialTheme.typography.labelSmall)
                    if(valid==null)Text("Certaines positions ne sont plus disponibles.",style=MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
internal tailrec fun Context.activity():Activity?=when(this){is Activity->this;is ContextWrapper->baseContext.activity();else->null}

@Composable
private fun ArchiveMap(stops:List<StopEntity>,palette:HentPalette,modifier:Modifier=Modifier,route:RoadRoute?=null){
    val activity=LocalContext.current.activity()?:return
    val map=remember(stops,activity){PlannerMap(activity,null,{},{},{},{},{})}
    val status by map.status.collectAsState()
    DisposableEffect(map){map.start();map.resume();onDispose{map.pause();map.stop();map.destroy()}}
    LaunchedEffect(palette){map.setPalette(palette)}
    LaunchedEffect(status){if(status==MapStatus.READY)map.overview()}
    Box(modifier){
        AndroidView(factory={map.view},modifier=Modifier.fillMaxSize(),update={map.setStops(stops,null,true,"numbers-only");map.setArchiveRoute(route)})
        if(status!=MapStatus.READY)Surface(Modifier.align(Alignment.Center),shape=RoundedCornerShape(12.dp),shadowElevation=3.dp){
            if(status==MapStatus.LOADING)CircularProgressIndicator(Modifier.padding(12.dp).size(28.dp))
            else TextButton(onClick=map::retry){Text("Réessayer la carte")}
        }
        Surface(Modifier.align(Alignment.BottomCenter).padding(3.dp),shape=RoundedCornerShape(6.dp),color=MaterialTheme.colorScheme.surface.copy(alpha=.96f)){
            Text("© OpenFreeMap · © OpenMapTiles · © OpenStreetMap",fontSize=9.sp,modifier=Modifier.padding(3.dp))
        }
    }
}

@Composable
internal fun StatsPanel(history:List<TourArchive>,close:()->Unit){
    var period by rememberSaveable{mutableStateOf("week")}
    val now=LocalDate.now()
    val rows=remember(history,period,now){DeliveryStats.archived(history,period,now)}
    val total=rows.sumOf{it.delivered+it.absent+it.remaining}
    MotionDialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize().padding(10.dp),shape=RoundedCornerShape(22.dp)){
            Column(Modifier.fillMaxSize().padding(14.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
                    HentIconButton("back","Retour",close)
                    Text("Statistiques",Modifier.weight(1f),fontSize=23.sp,fontWeight=FontWeight.Bold)
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    listOf("day" to "Jour","week" to "Semaine","month" to "Mois","all" to "Tout").forEach{(key,label)->
                        Surface(onClick={period=key},color=if(period==key)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor=if(period==key)MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            shape=RoundedCornerShape(10.dp),modifier=Modifier.weight(1f).height(42.dp)){
                            Box(contentAlignment=Alignment.Center){Text(label,fontSize=12.sp,fontWeight=FontWeight.SemiBold)}
                        }
                    }
                }
                Surface(color=MaterialTheme.colorScheme.primaryContainer,shape=RoundedCornerShape(17.dp)){
                    Column(Modifier.fillMaxWidth().padding(17.dp),horizontalAlignment=Alignment.CenterHorizontally){
                        Text(total.toString(),fontSize=42.sp,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)
                        Text("Arrêts dans les tournées archivées",fontWeight=FontWeight.SemiBold)
                    }
                }
                Surface(color=MaterialTheme.colorScheme.surfaceVariant,shape=RoundedCornerShape(14.dp)){
                    Row(Modifier.fillMaxWidth().padding(vertical=13.dp)){
                        MetricCell("Effectués",rows.sumOf{it.delivered}.toString(),Modifier.weight(1f))
                        MetricCell("Absents",rows.sumOf{it.absent}.toString(),Modifier.weight(1f))
                        MetricCell("Restants",rows.sumOf{it.remaining}.toString(),Modifier.weight(1f))
                    }
                }
                Text("Détail des tournées",fontWeight=FontWeight.Bold)
                if(rows.isEmpty())Text("Aucune tournée archivée pour cette période.")
                LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    itemsIndexed(rows,key={_,h->h.id}){_,h->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(10.dp),verticalAlignment=Alignment.CenterVertically){
                            Text(dateLabel(h.createdAt),Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                            Text((h.delivered+h.absent+h.remaining).toString(),color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
