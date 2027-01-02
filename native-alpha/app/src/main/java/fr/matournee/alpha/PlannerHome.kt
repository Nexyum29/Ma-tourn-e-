package fr.matournee.alpha

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import android.graphics.Color.parseColor
import kotlin.math.*
import kotlinx.coroutines.launch

@Composable
internal fun HentGlyph(name:String,modifier:Modifier=Modifier,color:Color=MaterialTheme.colorScheme.onSurface){
    Canvas(modifier.size(24.dp)){
        val sx=size.width/24f;val sy=size.height/24f
        fun p(x:Float,y:Float)=Offset(x*sx,y*sy)
        fun line(x:Float,y:Float,u:Float,v:Float)=drawLine(color,p(x,y),p(u,v),1.85f*sx,StrokeCap.Round)
        fun path(vararg points:Pair<Float,Float>,closed:Boolean=false){
            val q=Path()
            points.forEachIndexed{i,(x,y)->if(i==0)q.moveTo(x*sx,y*sy)else q.lineTo(x*sx,y*sy)}
            if(closed)q.close()
            drawPath(q,color,style=Stroke(1.85f*sx,cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
        fun circle(x:Float,y:Float,r:Float)=drawCircle(color,r*sx,p(x,y),style=Stroke(1.85f*sx))
        when(name){
            "menu"->{line(4f,6f,20f,6f);line(4f,12f,20f,12f);line(4f,18f,20f,18f)}
            "search"->{circle(10f,10f,6f);line(14.5f,14.5f,20f,20f)}
            "satellite"->{path(2f to 7f,12f to 2f,22f to 7f,12f to 12f,closed=true);path(2f to 12f,12f to 17f,22f to 12f);path(2f to 17f,12f to 22f,22f to 17f)}
            "bubble"->{drawArc(color,36f,290f,false,p(3f,3f),Size(17*sx,17*sy),style=Stroke(1.8f*sx,cap=StrokeCap.Round));path(12f to 12f,15f to 7f,20f to 2f,22f to 4f,17f to 9f,12f to 12f)}
            "overview"->{path(3f to 9f,3f to 3f,9f to 3f);path(15f to 3f,21f to 3f,21f to 9f);path(21f to 15f,21f to 21f,15f to 21f);path(9f to 21f,3f to 21f,3f to 15f)}
            "locate"->{circle(12f,12f,7f);circle(12f,12f,2f);line(12f,1f,12f,5f);line(12f,19f,12f,23f);line(1f,12f,5f,12f);line(19f,12f,23f,12f)}
            "close"->{line(5f,5f,19f,19f);line(19f,5f,5f,19f)}
            "plus"->{line(5f,12f,19f,12f);line(12f,5f,12f,19f)}
            "chevron"->path(9f to 5f,16f to 12f,9f to 19f)
            "back"->{path(12f to 4f,4f to 12f,12f to 20f);line(4f,12f,21f,12f)}
            "clock"->{circle(12f,12f,9f);path(12f to 6f,12f to 12f,16f to 14f)}
            "route"->{path(4f to 18f,10f to 18f,10f to 6f,20f to 6f);path(16f to 2f,20f to 6f,16f to 10f)}
            "drag"->{for(y in listOf(5f,12f,19f))for(x in listOf(9f,15f))drawCircle(color,1.35f*sx,p(x,y))}
            "cloud"->{val q=Path();q.moveTo(6*sx,18*sy);q.cubicTo(0f,18*sy,0f,10*sy,6*sx,9*sy);q.cubicTo(7*sx,1*sy,16*sx,2*sy,18*sx,9*sy);q.cubicTo(24*sx,9*sy,25*sx,18*sy,18*sx,18*sy);q.close();drawPath(q,color,style=Stroke(1.8f*sx,join=StrokeJoin.Round))}
            "person"->{circle(12f,7f,4f);val q=Path();q.moveTo(4*sx,21*sy);q.cubicTo(4*sx,11*sy,20*sx,11*sy,20*sx,21*sy);drawPath(q,color,style=Stroke(1.85f*sx,cap=StrokeCap.Round))}
            "map"->{path(2f to 5f,8f to 2f,16f to 5f,22f to 2f,22f to 19f,16f to 22f,8f to 19f,2f to 22f,closed=true);line(8f,2f,8f,19f);line(16f,5f,16f,22f)}
            "history"->{drawArc(color,-140f,285f,false,p(3f,3f),Size(18*sx,18*sy),style=Stroke(1.85f*sx,cap=StrokeCap.Round));path(3f to 3f,3f to 9f,9f to 9f);path(12f to 7f,12f to 12f,16f to 15f)}
            "stats"->{path(3f to 3f,3f to 21f,21f to 21f);line(8f,17f,8f,12f);line(13f,17f,13f,7f);line(18f,17f,18f,4f)}
            "download"->{path(12f to 3f,12f to 15f);path(7f to 10f,12f to 15f,17f to 10f);path(3f to 16f,3f to 21f,21f to 21f,21f to 16f)}
            "info"->{circle(12f,12f,9f);line(12f,11f,12f,17f);drawCircle(color,1.1f*sx,p(12f,7f))}
            "theme"->{circle(12f,12f,9f);val q=Path();q.moveTo(12*sx,3*sy);q.arcTo(androidx.compose.ui.geometry.Rect(3*sx,3*sy,21*sx,21*sy),-90f,180f,false);q.close();drawPath(q,color)}
            "bell"->{path(4f to 17f,6f to 14f,6f to 9f,8f to 5f,12f to 3f,16f to 5f,18f to 9f,18f to 14f,20f to 17f,closed=true);drawArc(color,0f,180f,false,p(9f,17f),Size(6*sx,5*sy),style=Stroke(1.85f*sx))}
            "backup"->{path(3f to 4f,17f to 4f,21f to 8f,21f to 21f,3f to 21f,closed=true);path(7f to 4f,7f to 10f,16f to 10f,16f to 4f);path(7f to 21f,7f to 15f,17f to 15f,17f to 21f)}
            "logout"->{path(12f to 3f,4f to 3f,4f to 21f,12f to 21f);line(10f,12f,21f,12f);path(16f to 7f,21f to 12f,16f to 17f)}
            "down"->path(5f to 9f,12f to 16f,19f to 9f)
            "up"->path(5f to 15f,12f to 8f,19f to 15f)
            "settings"->{circle(12f,12f,5f);circle(12f,12f,9f);for(i in 0..7){val a=i*PI/4;line((12+9*cos(a)).toFloat(),(12+9*sin(a)).toFloat(),(12+11*cos(a)).toFloat(),(12+11*sin(a)).toFloat())}}
            else->{path(12f to 3f,12f to 21f)}
        }
    }
}
@Composable
internal fun HentIconButton(name:String,description:String,onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,active:Boolean=false){
    val scheme=MaterialTheme.colorScheme
    val shape=RoundedCornerShape(13.dp)
    Surface(onClick=onClick,enabled=enabled,modifier=modifier.size(44.dp).semantics{contentDescription=description},
        shape=shape,color=if(active)scheme.primary else scheme.surface,
        contentColor=if(active)scheme.onPrimary else if(enabled)scheme.onSurface else scheme.onSurface.copy(alpha=.35f),
        border=androidx.compose.foundation.BorderStroke(1.dp,scheme.outline),shadowElevation=3.dp){
        Box(contentAlignment=Alignment.Center){HentGlyph(name,color=LocalContentColor.current)}
    }
}

/** Common compact preference row used by the account, drawer and app settings. */
@Composable
internal fun HentPreferenceRow(icon:String,label:String,detail:String="",onClick:()->Unit,
    modifier:Modifier=Modifier,enabled:Boolean=true,expanded:Boolean?=null,destructive:Boolean=false){
    val scheme=MaterialTheme.colorScheme
    val accent=if(destructive)scheme.error else scheme.primary
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .clickable(enabled=enabled,role=Role.Button,onClick=onClick)
        .padding(horizontal=8.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp))
            .background(if(destructive)scheme.errorContainer else scheme.surfaceVariant),contentAlignment=Alignment.Center){
            HentGlyph(icon,Modifier.size(21.dp),if(enabled)accent else accent.copy(alpha=.45f))
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
            Text(label,style=MaterialTheme.typography.bodyLarge,fontWeight=FontWeight.SemiBold,
                color=if(destructive)scheme.error else scheme.onSurface,maxLines=2,overflow=TextOverflow.Ellipsis)
            if(detail.isNotBlank())Text(detail,style=MaterialTheme.typography.bodySmall,
                color=scheme.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
        }
        HentGlyph(if(expanded==null)"chevron"else if(expanded)"up"else"down",Modifier.size(17.dp),scheme.onSurfaceVariant)
    }
}
@Composable
internal fun HentPreferenceDivider(){
    HorizontalDivider(color=MaterialTheme.colorScheme.outline.copy(alpha=.45f))
}
@Composable
internal fun HentPreferenceSwitch(label:String,checked:Boolean,onChange:(Boolean)->Unit,enabled:Boolean=true){
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).padding(horizontal=8.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
        Switch(checked,onChange,enabled=enabled,modifier=Modifier.semantics{contentDescription=label})
    }
}

@Composable
internal fun HomeHeader(account:AccountUi,onMenu:()->Unit,onAccount:()->Unit,modifier:Modifier=Modifier){
    Row(modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        HentIconButton("menu","Menu",onMenu)
        Surface(shape=RoundedCornerShape(13.dp),color=MaterialTheme.colorScheme.surface,shadowElevation=3.dp,
            border=androidx.compose.foundation.BorderStroke(1.dp,MaterialTheme.colorScheme.outline)){
            Row(Modifier.padding(start=5.dp,end=12.dp,top=3.dp,bottom=3.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                Box(Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)),contentAlignment=Alignment.Center){
                    Image(painterResource(R.drawable.hent_logo),"Hent Mat",Modifier.fillMaxSize().graphicsLayer{scaleX=1.48f;scaleY=1.48f})
                }
                Text("Hent",fontWeight=FontWeight.Bold,fontSize=19.sp)
                Text("Mat",fontWeight=FontWeight.Bold,fontSize=19.sp,color=MaterialTheme.colorScheme.primary)
            }
        }
        Spacer(Modifier.weight(1f))
        if(account.email!=null){
            Box{
                HentIconButton("cloud","Compte et synchronisation",onAccount)
                val pulse=if(account.busy){
                    val cloudAnimation=rememberInfiniteTransition(label="synchronisation")
                    val value by cloudAnimation.animateFloat(.45f,1f,infiniteRepeatable(tween(600),RepeatMode.Reverse),label="nuage")
                    value
                }else 1f
                if(account.auto)Box(Modifier.align(Alignment.BottomEnd).graphicsLayer{alpha=if(account.busy)pulse else 1f}.offset(x=(-3).dp,y=(-3).dp).size(9.dp).clip(CircleShape)
                    .background(if(account.busy)Color(0xFFE5AD39)else if(account.checkedAt>0)Color(0xFF32A46F)else MaterialTheme.colorScheme.outline))
            }
        }
        Surface(color=MaterialTheme.colorScheme.surface.copy(alpha=.96f),shape=RoundedCornerShape(9.dp)){
            Text(NativeUpdates.displayVersion(LocalContext.current),Modifier.padding(horizontal=7.dp,vertical=5.dp),style=MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
internal fun Modifier.panelDrag(onDrag:(Float?)->Unit,onRelease:(Float)->Unit):Modifier{
    val drag by rememberUpdatedState(onDrag)
    val release by rememberUpdatedState(onRelease)
    return pointerInput(Unit){
        var distance=0f
        detectVerticalDragGestures(
            onDragStart={distance=0f;drag(0f)},
            onVerticalDrag={change,dy->change.consume();distance+=dy;drag(distance)},
            onDragEnd={release(distance);drag(null);distance=0f},
            onDragCancel={drag(null);distance=0f}
        )
    }
}
@Composable
internal fun SheetGrip(level:Int,onLevel:(Int)->Unit,modifier:Modifier=Modifier){
    Box(modifier.fillMaxWidth().height(22.dp)
        .semantics{contentDescription=if(level==0)"Agrandir le panneau"else "Agrandir ou réduire le panneau"}
        .clickable(role=Role.Button){onLevel((level+1)%3)},contentAlignment=Alignment.Center){
        Box(Modifier.size(42.dp,5.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outline))
    }
}
@Composable
internal fun ColorStrip(selected:String,colors:List<String> = STOP_COLORS,onColor:(String)->Unit){
    val names=listOf("Bleu","Vert","Orange","Violet","Rouge","Sarcelle","Gris","Rose","Indigo","Brun","Olive","Cyan")
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(3.dp),verticalAlignment=Alignment.CenterVertically){
        colors.forEach{color->
            val chosen=selected==color
            val name=names.getOrNull(STOP_COLORS.indexOf(color))?:"Doré"
            Box(Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(5.dp))
                .clickable(role=Role.Button){onColor(color)}.semantics{contentDescription=name+if(chosen)", sélectionnée"else""}
                .border(if(chosen)2.dp else 0.dp,if(chosen)MaterialTheme.colorScheme.onSurface else Color.Transparent,RoundedCornerShape(5.dp))
                .padding(2.dp),contentAlignment=Alignment.Center){
                Box(Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(4.dp)).background(Color(parseColor(color))),contentAlignment=Alignment.Center){
                    if(chosen)Text("✓",color=Color.White,fontWeight=FontWeight.Bold,fontSize=11.sp)
                }
            }
        }
    }
}
@Composable
internal fun SearchEntry(onClick:()->Unit,enabled:Boolean=true){
    Surface(onClick=onClick,enabled=enabled,shape=RoundedCornerShape(13.dp),
        color=MaterialTheme.colorScheme.surfaceVariant,contentColor=MaterialTheme.colorScheme.onSurface,
        border=androidx.compose.foundation.BorderStroke(1.dp,MaterialTheme.colorScheme.outline),
        modifier=Modifier.fillMaxWidth().height(48.dp)){
        Row(Modifier.padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            HentGlyph("search",color=MaterialTheme.colorScheme.primary)
            Text("Ajouter une adresse",Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
            HentGlyph("plus",color=MaterialTheme.colorScheme.primary)
        }
    }
}
@Composable
internal fun StopList(
    stops:List<StopEntity>,onSelect:(StopEntity)->Unit,move:((Long,Long)->Unit)?=null,active:Long?=null,plan:PlannedTour?=null,
    modifier:Modifier=Modifier,numberedStops:List<StopEntity> = stops,liveArrivals:Map<Long,ArrivalEstimate>?=null
){
    var query by rememberSaveable{mutableStateOf("")}
    val rows=remember(stops,query){stops.filter{query.isBlank()||SearchRank.normalize(it.label).contains(SearchRank.normalize(query))}}
    val slots=remember(numberedStops){numberedStops.mapIndexed{i,s->s.id to i+1}.toMap()}
    val visits=remember(plan){plan?.order?.zip(plan.schedule.visits)?.toMap().orEmpty()}
    val listState=rememberLazyListState()
    var dragging by remember{mutableStateOf<Long?>(null)}
    var dy by remember{mutableFloatStateOf(0f)}
    var origin by remember{mutableFloatStateOf(0f)}
    val moveNow by rememberUpdatedState(move)
    val canDrag=move!=null&&query.isBlank()
    Column(modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
        if(stops.size>=6)OutlinedTextField(query,{query=it.take(100)},modifier=Modifier.fillMaxWidth(),
            placeholder={Text("Rechercher dans la tournée",fontSize=13.sp)},singleLine=true,
            leadingIcon={HentGlyph("search",Modifier.size(19.dp))},trailingIcon={if(query.isNotEmpty())IconButton(onClick={query=""}){HentGlyph("close")}},
            shape=RoundedCornerShape(12.dp))
        if(rows.isEmpty())Text("Aucun arrêt trouvé",style=MaterialTheme.typography.bodySmall)
        LazyColumn(state=listState,modifier=Modifier.fillMaxWidth().weight(1f,fill=false),verticalArrangement=Arrangement.spacedBy(5.dp)){
            itemsIndexed(rows,key={_,stop->stop.id}){_,stop->
                val isDragging=dragging==stop.id
                val handle=if(canDrag&&stop.status=="pending")Modifier.pointerInput(stop.id){
                    detectDragGesturesAfterLongPress(
                        onDragStart={
                            dragging=stop.id;dy=0f
                            val item=listState.layoutInfo.visibleItemsInfo.firstOrNull{it.key==stop.id}
                            origin=(item?.offset?:0)+(item?.size?:0)/2f
                        },
                        onDrag={change,amount->change.consume();dy+=amount.y},
                        onDragCancel={dragging=null;dy=0f},
                        onDragEnd={
                            val target=listState.layoutInfo.visibleItemsInfo.filter{item->rows.firstOrNull{it.id==item.key}?.status=="pending"}
                                .minByOrNull{abs(it.offset+it.size/2f-(origin+dy))}?.key as? Long
                            if(target!=null&&target!=stop.id)moveNow?.invoke(stop.id,target)
                            dragging=null;dy=0f
                        })
                }else Modifier
                Surface(shape=RoundedCornerShape(12.dp),color=if(isDragging||active==stop.id)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    border=androidx.compose.foundation.BorderStroke(1.dp,if(isDragging||active==stop.id)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
                    modifier=Modifier.fillMaxWidth().animateItem(fadeInSpec=tween(180),placementSpec=spring(dampingRatio=.9f,stiffness=Spring.StiffnessMediumLow),fadeOutSpec=tween(150)).zIndex(if(isDragging)2f else 0f).graphicsLayer{translationY=if(isDragging)dy else 0f}){
                    Row(Modifier.padding(horizontal=7.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically){
                        Row(Modifier.weight(1f).clickable{onSelect(stop)}.padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            Box(Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)).background(if(stop.status=="pending")Color(parseColor(stop.mapColor))else Color(0xFF818B93)),contentAlignment=Alignment.Center){
                                Text(slots[stop.id].toString(),color=Color.White,fontWeight=FontWeight.Bold,fontSize=14.sp)
                            }
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                                Text(stop.label,fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis,fontSize=14.sp)
                                Row(horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically){
                                    val label=when(stop.status){"delivered"->"Effectué";"absent"->"Absent";else->if(stop.kind=="pickup")"Ramasse"else when(stop.priority){"first"->"Premier";"last"->"Dernier";else->"Livraison"}}
                                    Text(label,color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=11.sp)
                                    if(liveArrivals!=null&&stop.status=="pending"){
                                        val arrival=liveArrivals[stop.id]
                                        Text("· Arrivée "+(arrival?.let{formatClock(it.minute)}?:"—"),
                                            color=if(arrival?.late==true)MaterialTheme.colorScheme.error else if(arrival!=null)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize=11.sp,fontWeight=if(arrival!=null)FontWeight.SemiBold else FontWeight.Normal)
                                    }else visits[stop.id]?.let{visit->Text("· "+formatClock(visit.arrival),color=if(visit.late>0)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,fontSize=11.sp)}
                                }
                            }
                        }
                        if(canDrag&&stop.status=="pending")Box(handle.size(42.dp).clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                            .semantics{contentDescription="Maintenir pour déplacer cet arrêt"},contentAlignment=Alignment.Center){HentGlyph("drag",Modifier.size(21.dp))}
                        else HentGlyph("chevron",Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun HomeTourSheet(
    stops:List<StopEntity>,ui:PlannerUi,level:Int,onLevel:(Int)->Unit,
    onConfig:()->Unit,onHistory:()->Unit,onOptimize:()->Unit,onLaunch:()->Unit,onArchive:()->Unit,
    onSelect:(StopEntity)->Unit,onMove:(Long,Long)->Unit,addressEntry:@Composable ()->Unit,searching:Boolean=false
){
    val remaining=stops.count{it.status=="pending"}
    Column(Modifier.fillMaxSize().padding(horizontal=14.dp).padding(bottom=8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
        SheetGrip(level,onLevel)
        Row(Modifier.fillMaxWidth().testTag("tour-header"),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f).clickable{onLevel((level+1)%3)}){
                Text("Ma tournée",fontSize=22.sp,fontWeight=FontWeight.Bold)
                val count=if(stops.isEmpty())"Aucun arrêt"else"${stops.size} arrêt${if(stops.size>1)"s"else""} · $remaining restant${if(remaining>1)"s"else""}"
                Text(count,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
                if(remaining>0&&ui.plan==null&&ui.optimizing==null){
                    val prep=ui.preparationHint
                    if(prep!=null)Text(prep,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary,
                        maxLines=2,overflow=TextOverflow.Ellipsis)
                }
            }
            HentIconButton("settings","Configuration de la tournée",onConfig,modifier=Modifier.size(40.dp))
        }
        addressEntry()
        if(searching){Spacer(Modifier.weight(1f));return@Column}
        if(level>0){
            Surface(onClick=onConfig,shape=RoundedCornerShape(12.dp),color=MaterialTheme.colorScheme.surfaceVariant,modifier=Modifier.fillMaxWidth()){
                Row(Modifier.padding(9.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
                    HentGlyph("route",color=MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)){
                        Text(ui.departure?.name?:"Départ de ma position",fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=13.sp)
                        Text(ui.end?.name?:"Fin au dernier arrêt",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    HentGlyph("chevron",Modifier.size(18.dp))
                }
            }
            if(stops.isEmpty()){
                Column(Modifier.weight(1f).fillMaxWidth().padding(vertical=7.dp),horizontalAlignment=Alignment.CenterHorizontally){
                    Text("Prêt pour une nouvelle tournée ?",fontWeight=FontWeight.SemiBold)
                    TextButton(onClick=onHistory){Text("Reprendre une tournée précédente")}
                }
            }else StopList(stops,onSelect,onMove,plan=ui.plan,modifier=Modifier.weight(1f))
        }else Spacer(Modifier.weight(1f))
        // List scrolls independently; the action bar is fixed at the bottom of the sheet.
        ui.plan?.let{plan->
            Surface(color=MaterialTheme.colorScheme.surfaceVariant,shape=RoundedCornerShape(12.dp)){
                Row(Modifier.fillMaxWidth().padding(vertical=7.dp),horizontalArrangement=Arrangement.SpaceEvenly){
                    MetricCell("Distance",formatKm(plan.route.distance),Modifier.weight(1f))
                    MetricCell("Conduite",formatDuration(plan.route.seconds),Modifier.weight(1f))
                    MetricCell("Fin estimée",formatClock(plan.schedule.end),Modifier.weight(1f))
                }
            }
            val save=buildList{
                plan.comparisonMeters?.takeIf{it>=100}?.let{add(formatKm(it))}
                plan.comparisonMinutes?.takeIf{it>=1}?.let{add(formatDuration(it*60))}
            }
            if(save.isNotEmpty())Text("Gain sur l’autre parcours : "+save.joinToString(" · "),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.primary)
            plan.optimizationMs?.let{ms->
                val duration=String.format(java.util.Locale.FRANCE,"%.1f s",ms/1000.0)
                val mode=if(plan.reusedPreparation)"préparation réutilisée"else if(plan.continuedPreparation)"préparation en cours reprise"else "${plan.verificationBatches?:0} lot(s) à vérifier"
                Text("Calcul : $duration · $mode",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if(plan.schedule.lateCount>0)Text("${plan.schedule.lateCount} contrainte(s) horaire(s) non respectée(s)",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.error)
        }
        if(remaining>0){
            if(ui.plan==null||ui.optimizing!=null)Button(onClick=onOptimize,modifier=Modifier.fillMaxWidth().height(48.dp).testTag("optimize-fixed"),shape=RoundedCornerShape(13.dp),
                enabled=ui.optimizing==null&&!ui.committing&&!ui.processing&&!ui.saving,contentPadding=PaddingValues(horizontal=4.dp)){
                Text("Optimiser la tournée",fontWeight=FontWeight.Bold,maxLines=1)
            }else Button(onClick=onLaunch,modifier=Modifier.fillMaxWidth().height(48.dp).testTag("gps-fixed"),shape=RoundedCornerShape(13.dp),enabled=!ui.committing&&!ui.processing&&!ui.saving){
                Text("➤ Lancer le GPS",fontWeight=FontWeight.Bold)
            }
        }else if(stops.isNotEmpty()&&ui.returnPending&&ui.end!=null){
            Button(onClick=onLaunch,modifier=Modifier.fillMaxWidth().height(48.dp).testTag("resume-return"),enabled=!ui.processing&&!ui.saving){Text("Reprendre le retour")}
        }else if(stops.isNotEmpty())Button(onClick=onArchive,modifier=Modifier.fillMaxWidth().height(48.dp)){Text("Clôturer la tournée")}
    }
}
@Composable
internal fun MetricCell(label:String,value:String,modifier:Modifier=Modifier){
    Column(modifier.padding(horizontal=3.dp),horizontalAlignment=Alignment.CenterHorizontally){
        Text(value,fontWeight=FontWeight.Bold,fontSize=17.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        Text(label,style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1)
    }
}
@Composable
internal fun HentMenu(account:AccountUi,close:()->Unit,onAccount:()->Unit,onSettings:()->Unit,onHistory:()->Unit,onStats:()->Unit,onNew:()->Unit,onAbout:()->Unit,onUpdate:()->Unit){
    val slide=remember{Animatable(-1f)}
    val scope=rememberCoroutineScope()
    var closing by remember{mutableStateOf(false)}
    fun dismiss(action:()->Unit){
        if(closing)return
        closing=true
        scope.launch{slide.animateTo(-1f,tween(180,easing=FastOutSlowInEasing));action()}
    }
    LaunchedEffect(Unit){slide.animateTo(0f,spring(dampingRatio=.9f,stiffness=Spring.StiffnessMediumLow))}
    Dialog(onDismissRequest={dismiss(close)},properties=DialogProperties(usePlatformDefaultWidth=false)){
        Box(Modifier.fillMaxSize(),contentAlignment=Alignment.CenterStart){
            Surface(Modifier.fillMaxHeight().fillMaxWidth(.86f).graphicsLayer{translationX=size.width*slide.value},shape=RoundedCornerShape(topEnd=22.dp,bottomEnd=22.dp)){
                Column(Modifier.fillMaxSize().padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        HentIconButton("back","Retour à la carte",{dismiss(close)})
                        Spacer(Modifier.weight(1f))
                        // The original asset has a broad white margin: crop the margin
                        // inside a larger fixed logo box, without changing its aspect ratio.
                        Box(Modifier.size(78.dp).clip(RoundedCornerShape(12.dp)).testTag("drawer-brand-logo"),contentAlignment=Alignment.Center){
                            Image(painterResource(R.drawable.hent_logo),"Hent Mat",Modifier.fillMaxSize().graphicsLayer{scaleX=1.48f;scaleY=1.48f})
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(account.firstName.ifBlank{if(account.email!=null)"Mon compte"else"Hent Mat"},fontSize=24.sp,fontWeight=FontWeight.Bold)
                    Text(account.email?:"Connexion et sauvegarde",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    HorizontalDivider()
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    listOf(Triple("person","Mon compte",onAccount),Triple("settings","Paramètres",onSettings),
                        Triple("history","Historique",onHistory),Triple("stats","Statistiques",onStats),
                        Triple("download","Mise à jour",onUpdate),Triple("info","À propos",onAbout)).forEach{(icon,label,action)->
                        HentPreferenceRow(icon,label,onClick={dismiss(action)},modifier=Modifier.testTag("drawer-$icon"))
                    }
                    }
                    Button(onClick={dismiss(onNew)},modifier=Modifier.fillMaxWidth().height(48.dp),shape=RoundedCornerShape(13.dp)){Text("+  Créer une tournée")}
                }
            }
            // Outside the drawer dismisses it without changing route state.
            Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(.14f).clickable{dismiss(close)})
        }
    }
}

