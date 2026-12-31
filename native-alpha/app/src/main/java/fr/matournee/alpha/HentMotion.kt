package fr.matournee.alpha

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlin.math.*

/** Original Hent Mat orbit, rendered using the native Compose frame clock. */
@Composable
internal fun HentOrbit(modifier:Modifier=Modifier.size(128.dp),color:Color=MaterialTheme.colorScheme.primary){
    val orbit=rememberInfiniteTransition(label="orbite Hent Mat")
    val angle by orbit.animateFloat(0f,360f,infiniteRepeatable(tween(2800,easing=LinearEasing)),label="rotation")
    Box(modifier,contentAlignment=Alignment.Center){
        Canvas(Modifier.fillMaxSize()){
            val radius=size.minDimension*.42f
            drawCircle(color.copy(alpha=.18f),radius,style=Stroke(2.dp.toPx()))
            drawArc(color.copy(alpha=.6f),angle-50f,50f,false,Offset(center.x-radius,center.y-radius),
                androidx.compose.ui.geometry.Size(radius*2,radius*2),style=Stroke(3.dp.toPx(),cap=StrokeCap.Round))
            for(i in 0..3){
                val a=(angle-i*90)*PI/180
                drawCircle(color.copy(alpha=1f-i*.18f),5.5.dp.toPx(),Offset(center.x+radius*cos(a).toFloat(),center.y+radius*sin(a).toFloat()))
            }
        }
        Image(painterResource(R.drawable.hent_logo),null,Modifier.fillMaxSize(.57f).clip(RoundedCornerShape(22.dp)))
    }
}
@Composable
internal fun StartupVeil(ready:Boolean,error:Boolean,modifier:Modifier=Modifier){
    var minimum by remember{mutableStateOf(false)}
    var timedOut by remember{mutableStateOf(false)}
    var finished by remember{mutableStateOf(false)}
    LaunchedEffect(Unit){delay(650);minimum=true;delay(5350);timedOut=true}
    LaunchedEffect(minimum,ready,error,timedOut){if(minimum&&(ready||error||timedOut))finished=true}
    AnimatedVisibility(visible=!finished,modifier=modifier,
        enter=fadeIn(tween(180)),exit=fadeOut(tween(380))+scaleOut(tween(380),targetScale=1.025f)){
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
            Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally){
                HentOrbit(Modifier.size(142.dp))
                Spacer(Modifier.height(20.dp))
                Text("Hent Mat",fontSize=35.sp,fontWeight=FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("Préparation de ton espace",color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
@Composable
internal fun RoutingAnimation(message:String,remaining:Int,canCancel:Boolean,cancel:()->Unit){
    Dialog(onDismissRequest={if(canCancel)cancel()},properties=DialogProperties(dismissOnBackPress=canCancel,dismissOnClickOutside=false)){
        Surface(Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.inverseSurface,
            contentColor=MaterialTheme.colorScheme.inverseOnSurface,shape=RoundedCornerShape(25.dp),shadowElevation=8.dp){
            Column(Modifier.fillMaxWidth().padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)){
                HentOrbit(color=MaterialTheme.colorScheme.inversePrimary)
                Text("Optimisation de la tournée",fontSize=23.sp,fontWeight=FontWeight.Bold)
                Crossfade(message,animationSpec=tween(220),label="étape calcul"){phase->
                    Text(phase,fontSize=14.sp,modifier=Modifier.heightIn(min=38.dp))
                }
                // Provider portions are real; other phases remain indeterminate.
                val portions=Regex("([0-9]+)/([0-9]+) portions").find(message)
                val a=portions?.groupValues?.get(1)?.toFloatOrNull();val b=portions?.groupValues?.get(2)?.toFloatOrNull()
                if(a!=null&&b!=null&&b>0){
                    val value by animateFloatAsState((a/b).coerceIn(0f,1f),tween(250),label="portions")
                    LinearProgressIndicator(progress={value},modifier=Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.inversePrimary)
                }else LinearProgressIndicator(Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.inversePrimary)
                Text("$remaining arrêts",style=MaterialTheme.typography.labelLarge)
                TextButton(onClick=cancel,enabled=canCancel,colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.inverseOnSurface)){Text("Annuler")}
            }
        }
    }
}
/** Shared entry transition for native dialog surfaces. No animation delays the
 * actual action; the map stays mounted independently of these surfaces. */
@Composable
internal fun MotionDialog(onDismissRequest:()->Unit,properties:DialogProperties=DialogProperties(),content:@Composable ()->Unit){
    val progress=remember{Animatable(0f)}
    LaunchedEffect(Unit){progress.animateTo(1f,spring(dampingRatio=.86f,stiffness=Spring.StiffnessMediumLow))}
    Dialog(onDismissRequest=onDismissRequest,properties=properties){
        Box(Modifier.graphicsLayer{alpha=progress.value.coerceIn(0f,1f);scaleX=.95f+.05f*progress.value;scaleY=scaleX;translationY=(1f-progress.value)*18.dp.toPx()}){content()}
    }
}
@Composable
internal fun NavigationLaunchVeil(session:String?,busy:Boolean,modifier:Modifier=Modifier){
    var elapsed by remember(session){mutableStateOf(false)}
    LaunchedEffect(session){if(session!=null){delay(650);elapsed=true}}
    AnimatedVisibility(visible=session!=null&&!elapsed,modifier=modifier,
        enter=fadeIn(tween(150)),exit=fadeOut(tween(280))+scaleOut(tween(280),targetScale=1.08f)){
        Surface(shape=RoundedCornerShape(22.dp),color=MaterialTheme.colorScheme.inverseSurface,
            contentColor=MaterialTheme.colorScheme.inverseOnSurface,shadowElevation=8.dp){
            Column(Modifier.padding(22.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
                HentOrbit(Modifier.size(82.dp),MaterialTheme.colorScheme.inversePrimary)
                Text(if(busy)"Lancement du GPS"else"GPS prêt",fontWeight=FontWeight.Bold)
            }
        }
    }
}
