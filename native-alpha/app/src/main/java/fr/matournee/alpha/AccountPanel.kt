package fr.matournee.alpha

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Connected account layout; callbacks preserve the existing account and cloud policy. */
@Composable
internal fun ConnectedAccountSettings(state:AccountUi,onName:(String)->Unit,onSync:()->Unit,
    onAuto:(Boolean)->Unit,onConfirm:(String)->Unit){
    var expanded by rememberSaveable{mutableStateOf("")}
    var name by remember(state.firstName){mutableStateOf(state.firstName)}
    fun toggle(key:String){expanded=if(expanded==key)""else key}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(3.dp)){
        Surface(color=MaterialTheme.colorScheme.surfaceVariant,shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth()){
            Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Box(Modifier.size(46.dp).clip(RoundedCornerShape(13.dp)).background(MaterialTheme.colorScheme.surface),contentAlignment=Alignment.Center){
                    HentGlyph("person",Modifier.size(27.dp),MaterialTheme.colorScheme.primary)
                }
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    Text(state.firstName.ifBlank{"Mon profil"},fontWeight=FontWeight.Bold,
                        style=MaterialTheme.typography.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                    Text(state.email.orEmpty(),style=MaterialTheme.typography.bodySmall,
                        color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        HentPreferenceRow("person","Modifier mon prénom",onClick={toggle("profile")},
            enabled=!state.busy,expanded=expanded=="profile",modifier=Modifier.testTag("account-profile"))
        AnimatedVisibility(expanded=="profile"){
            Column(Modifier.padding(horizontal=8.dp,vertical=4.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                OutlinedTextField(name,{name=it.take(80)},label={Text("Prénom")},enabled=!state.busy,
                    singleLine=true,modifier=Modifier.fillMaxWidth().testTag("account-first-name"))
                if(name.trim()!=state.firstName)FilledTonalButton(onClick={onName(name);expanded=""},enabled=!state.busy,
                    modifier=Modifier.fillMaxWidth()){Text("Mettre à jour le prénom")}
            }
        }
        HentPreferenceDivider()
        HentPreferenceRow("cloud","Synchronisation",if(state.auto)"Automatique activée"else"Automatique désactivée",
            {toggle("sync")},enabled=!state.busy,expanded=expanded=="sync",modifier=Modifier.testTag("account-sync"))
        AnimatedVisibility(expanded=="sync"){
            Column(Modifier.padding(horizontal=8.dp,vertical=4.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                HentPreferenceSwitch("Synchronisation automatique",state.auto,onAuto,!state.busy)
                if(state.checkedAt>0)Text("Dernière opération cloud : "+java.text.DateFormat.getDateTimeInstance(
                    java.text.DateFormat.SHORT,java.text.DateFormat.SHORT).format(java.util.Date(state.checkedAt)),
                    style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick=onSync,enabled=!state.busy,modifier=Modifier.fillMaxWidth()){Text("Synchroniser V30")}
            }
        }
        HentPreferenceDivider()
        HentPreferenceRow("backup","Sauvegardes","Restaurer ou importer",{toggle("backup")},
            enabled=!state.busy,expanded=expanded=="backup",modifier=Modifier.testTag("account-backups"))
        AnimatedVisibility(expanded=="backup"){
            Column(Modifier.padding(horizontal=8.dp,vertical=5.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text("Les données V30 sont séparées de la V29.3. Les restaurations ne remplacent pas une tournée locale modifiée.",
                    style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick={onConfirm("native")},enabled=!state.busy,modifier=Modifier.fillMaxWidth()){Text("Restaurer une sauvegarde V30")}
                OutlinedButton(onClick={onConfirm("legacy")},enabled=!state.busy,modifier=Modifier.fillMaxWidth()){Text("Importer ma V29.3")}
            }
        }
        HentPreferenceDivider()
        HentPreferenceRow("logout","Se déconnecter",onClick={onConfirm("logout")},enabled=!state.busy,destructive=true)
    }
}

@Composable
internal fun AccountPanel(model:PlannerViewModel,close:()->Unit,restart:()->Unit,google:()->Unit){
    val state by model.accountUi.collectAsStateWithLifecycle()
    var email by remember{mutableStateOf("")};var password by remember{mutableStateOf("")};var create by remember{mutableStateOf(false)}
    var confirm by remember{mutableStateOf<String?>(null)}
    val context=LocalContext.current
    var externalError by remember{mutableStateOf(false)}
    fun openSite(page:String){externalError=!runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://nexyum29.github.io/Ma-tourn-e-/play-store/site/"+page)));true}.getOrDefault(false)}
    fun dismiss(){if(!state.busy){password="";close()}}
    MotionDialog(onDismissRequest={dismiss()}){
        Surface(shape=RoundedCornerShape(24.dp),color=MaterialTheme.colorScheme.surface){
            Column(Modifier.fillMaxWidth().heightIn(max=600.dp).padding(horizontal=14.dp,vertical=12.dp),
                verticalArrangement=Arrangement.spacedBy(8.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text("Mon compte",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                    HentIconButton("close","Fermer mon compte",{dismiss()},enabled=!state.busy)
                }
                Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()).testTag("account-scroll"),
                    verticalArrangement=Arrangement.spacedBy(8.dp)){
                    if(state.email!=null){
                        ConnectedAccountSettings(state,model::setFirstName,{model.syncCloud()},model::setAutoCloud,{confirm=it})
                        if(BuildConfig.PLAY_BUILD){
                            HentPreferenceDivider()
                            HentPreferenceRow("person","Supprimer mon compte","Suppression définitive en ligne",{openSite("delete.html")},enabled=!state.busy,destructive=true)
                        }
                    }else if(state.verifiedPending!=null){
                        Text("Vérification de ${state.verifiedPending}",fontWeight=FontWeight.SemiBold)
                        Text("Clique sur le lien reçu par e-mail pour autoriser l’accès à ta sauvegarde.",style=MaterialTheme.typography.bodySmall)
                        Button(onClick={model.verifyEmail(false,restart)},enabled=!state.busy,modifier=Modifier.fillMaxWidth()){Text("J’ai vérifié mon e-mail")}
                        OutlinedButton(onClick={model.verifyEmail(true,restart)},enabled=!state.busy,modifier=Modifier.fillMaxWidth()){Text("Renvoyer le lien")}
                        TextButton(onClick=model::cancelPendingEmail,enabled=!state.busy){Text("Changer de compte")}
                    }else{
                        Text("Connecte-toi avec ton compte Hent Mat. Les données de test locales restent séparées.",style=MaterialTheme.typography.bodySmall)
                        OutlinedTextField(email,{email=it.take(254)},label={Text("Adresse e-mail")},singleLine=true,enabled=!state.busy,modifier=Modifier.fillMaxWidth())
                        OutlinedTextField(password,{password=it.take(4096)},label={Text("Mot de passe")},visualTransformation=PasswordVisualTransformation(),singleLine=true,enabled=!state.busy,modifier=Modifier.fillMaxWidth())
                        Button(onClick={val secret=password;password="";model.login(email,secret,create,restart)},enabled=!state.busy&&email.contains('@')&&password.isNotBlank()&&(!create||password.length>=6),modifier=Modifier.fillMaxWidth()){Text(if(create)"Créer mon compte"else"Se connecter")}
                        OutlinedButton(onClick=google,enabled=!state.busy,modifier=Modifier.fillMaxWidth()){Text("Continuer avec Google")}
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                            TextButton(onClick={create=!create;password=""},enabled=!state.busy,modifier=Modifier.weight(1f)){Text(if(create)"J’ai déjà un compte"else"Créer un compte")}
                            TextButton(onClick={model.resetPassword(email)},enabled=!state.busy&&email.contains('@'),modifier=Modifier.weight(1f)){Text("Mot de passe oublié")}
                        }
                    }
                    if(BuildConfig.PLAY_BUILD){TextButton(onClick={openSite("privacy.html")}){Text("Confidentialité")};if(externalError)Text("Impossible d’ouvrir la page.",color=MaterialTheme.colorScheme.error)}
                    if(state.busy){LinearProgressIndicator(Modifier.fillMaxWidth());Text("Opération en cours…",style=MaterialTheme.typography.bodySmall)}
                    if(state.message.isNotBlank())Surface(color=MaterialTheme.colorScheme.secondaryContainer,shape=RoundedCornerShape(12.dp)){
                        Text(state.message,Modifier.padding(12.dp),style=MaterialTheme.typography.bodyMedium)
                    }
                }
                Button(onClick={dismiss()},enabled=!state.busy,modifier=Modifier.fillMaxWidth().height(46.dp)){Text("Fermer")}
            }
        }
    }
    if(confirm!=null)AlertDialog(onDismissRequest={confirm=null},title={Text(when(confirm){"legacy"->"Importer la V29.3 ?";"logout"->"Se déconnecter ?";else->"Restaurer la V30 ?"})},text={Text(when(confirm){"legacy"->"Une copie des arrêts, de l’historique, des favoris et des réglages compatibles sera importée. Aucun changement dans la V29.3. L’import est bloqué si des données V30 existent.";"logout"->"Les données de ce compte restent dans son espace local. Elles ne seront accessibles qu’en reconnectant ce compte.";else->"La restauration est autorisée seulement si aucune modification locale non sauvegardée ne risque d’être perdue."})},confirmButton={Button(onClick={val action=confirm;confirm=null;when(action){"legacy"->model.restoreCloud(true);"native"->model.restoreCloud(false);"logout"->model.logout(restart)} }){Text("Confirmer")}},dismissButton={TextButton(onClick={confirm=null}){Text("Annuler")}})
}
