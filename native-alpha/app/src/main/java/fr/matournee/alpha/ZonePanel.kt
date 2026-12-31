package fr.matournee.alpha
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight

@Composable
internal fun ZonePanel(zones:List<List<GeoPoint>>,close:()->Unit,create:()->Unit,edit:(Int)->Unit,move:(Int,Int)->Unit,remove:(Int)->Unit){
    MotionDialog(close){
        Surface(shape=RoundedCornerShape(23.dp)){
            Column(Modifier.fillMaxWidth().padding(17.dp).heightIn(max=530.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(9.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){Text("Bulles d’optimisation",Modifier.weight(1f),fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleLarge);HentIconButton("close","Fermer",close)}
                Text("Les zones sont parcourues dans cet ordre. Dessine une zone avec le doigt, puis ajuste ses sommets directement sur la carte.",style=MaterialTheme.typography.bodyMedium)
                zones.forEachIndexed{i,poly->
                    Surface(color=MaterialTheme.colorScheme.surfaceVariant,shape=RoundedCornerShape(12.dp)){
                        Column(Modifier.padding(9.dp)){
                            Row(verticalAlignment=Alignment.CenterVertically){Text("Zone ${i+1}",Modifier.weight(1f),fontWeight=FontWeight.Bold);Text("${poly.size} points")}
                            Row(horizontalArrangement=Arrangement.spacedBy(3.dp)){
                                TextButton(onClick={move(i,-1)},enabled=i>0){Text("↑")}
                                TextButton(onClick={move(i,1)},enabled=i<zones.lastIndex){Text("↓")}
                                TextButton(onClick={edit(i)}){Text("Modifier")}
                                TextButton(onClick={remove(i)}){Text("Retirer")}
                            }
                        }
                    }
                }
                Button(onClick=create,enabled=zones.size<12,modifier=Modifier.fillMaxWidth()){Text("+ Dessiner une bulle")}
                TextButton(onClick=close,modifier=Modifier.fillMaxWidth()){Text("Terminé")}
            }
        }
    }
}
