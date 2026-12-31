package fr.matournee.alpha
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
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
