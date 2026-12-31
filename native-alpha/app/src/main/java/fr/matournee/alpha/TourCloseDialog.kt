package fr.matournee.alpha
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.animation.core.*
import androidx.compose.animation.*
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun TourCloseDialog(stops:List<StopEntity>,close:()->Unit,confirm:()->Unit){
    val done=stops.count{it.status=="delivered"};val absent=stops.count{it.status=="absent"};val pending=stops.count{it.status=="pending"}
    MotionDialog(close){
        Surface(shape=RoundedCornerShape(25.dp),color=MaterialTheme.colorScheme.surface){
            Column(Modifier.fillMaxWidth().padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
                Box(Modifier.size(62.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),contentAlignment=Alignment.Center){
                    Text(if(pending==0)"✓"else"↗",fontSize=34.sp,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)
                }
                Text(if(pending==0)"Tournée terminée !"else"Clôturer la tournée ?",fontSize=24.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
                Text(if(pending==0)"Retrouve cette tournée dans ton historique."else"Les arrêts non traités resteront dans l’historique.",textAlign=TextAlign.Center,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                Surface(shape=RoundedCornerShape(14.dp),color=MaterialTheme.colorScheme.surfaceVariant){
                    Row(Modifier.fillMaxWidth().padding(vertical=11.dp)){
                        MetricCell("Effectués",done.toString(),Modifier.weight(1f));MetricCell("Absents",absent.toString(),Modifier.weight(1f));MetricCell("Restants",pending.toString(),Modifier.weight(1f))
                    }
                }
                LinearProgressIndicator(progress={if(stops.isEmpty())0f else (done+absent).toFloat()/stops.size},modifier=Modifier.fillMaxWidth().height(7.dp).clip(CircleShape))
                Button(onClick=confirm,modifier=Modifier.fillMaxWidth().height(48.dp),shape=RoundedCornerShape(13.dp)){Text("Clôturer et archiver",fontWeight=FontWeight.Bold)}
                TextButton(onClick=close,modifier=Modifier.fillMaxWidth()){Text("Continuer ma tournée")}
            }
        }
    }
}


@Composable
internal fun ArrivalVeil(visible:Boolean,modifier:Modifier=Modifier){
    AnimatedVisibility(visible,modifier,enter=fadeIn()+scaleIn(initialScale=.8f),exit=fadeOut()+scaleOut(targetScale=.95f)){
        Surface(color=MaterialTheme.colorScheme.primary,shape=RoundedCornerShape(22.dp),shadowElevation=8.dp){
            Row(Modifier.padding(horizontal=18.dp,vertical=13.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Text("✓",fontSize=28.sp,color=MaterialTheme.colorScheme.onPrimary,fontWeight=FontWeight.Bold)
                Column{Text("Tu es arrivé !",fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.onPrimary);Text("Vérifie l’adresse du client",color=MaterialTheme.colorScheme.onPrimary,style=MaterialTheme.typography.labelMedium)}
            }
        }
    }
}

@Composable
internal fun TourFinishedDialog(stops:List<StopEntity>,firstName:String,review:()->Unit,archive:()->Unit){
    val done=stops.count{it.status=="delivered"};val absent=stops.count{it.status=="absent"}
    val animation=remember{Animatable(0f)}
    LaunchedEffect(Unit){animation.animateTo(1f,tween(1800,easing=LinearOutSlowInEasing))}
    val colors=listOf(Color(0xff008457),Color(0xffe6ae45),Color(0xff236ec3),Color(0xffde75a6),Color(0xff86bf98))
    MotionDialog(review){
        Surface(shape=RoundedCornerShape(26.dp),color=MaterialTheme.colorScheme.surface){
            Column(Modifier.fillMaxWidth().padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
                Box(Modifier.fillMaxWidth().height(100.dp),contentAlignment=Alignment.Center){
                    Canvas(Modifier.matchParentSize()){
                        val t=animation.value
                        repeat(38){i->
                            val x=size.width*(.08f+((i*37)%85)/100f)
                            val y=size.height*((i*23%100)/100f*.75f+t*.3f)
                            drawCircle(colors[i%colors.size].copy(alpha=(1f-t*.65f).coerceIn(0f,1f)),(3+i%3).dp.toPx(),Offset(x,y))
                        }
                    }
                    val scale=animateFloatAsState(if(animation.value>.1f)1f else .7f,spring(dampingRatio=.48f),label="celebration").value
                    Box(Modifier.size((76*scale).dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),contentAlignment=Alignment.Center){
                        Text("✓",fontSize=42.sp,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)
                    }
                }
                Text(if(firstName.isBlank())"Bravo !"else"Bravo, $firstName !",fontSize=27.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
                Text("Tournée terminée",fontSize=21.sp,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center)
                Text("${done+absent} / ${stops.size} arrêts traités",color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold)
                LinearProgressIndicator(progress={1f},modifier=Modifier.fillMaxWidth().height(8.dp).clip(CircleShape))
                Surface(color=MaterialTheme.colorScheme.surfaceVariant,shape=RoundedCornerShape(14.dp)){
                    Row(Modifier.fillMaxWidth().padding(12.dp)){
                        MetricCell("Effectués",done.toString(),Modifier.weight(1f));MetricCell("Absents",absent.toString(),Modifier.weight(1f))
                    }
                }
                Text("Belle journée de travail. Bonne fin de journée !",textAlign=TextAlign.Center,color=MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick=archive,modifier=Modifier.fillMaxWidth().height(49.dp),shape=RoundedCornerShape(13.dp)){Text("Archiver ma tournée",fontWeight=FontWeight.Bold)}
                TextButton(onClick=review,modifier=Modifier.fillMaxWidth()){Text("Voir le récapitulatif")}
            }
        }
    }
}
