package fr.matournee.alpha

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
internal fun AccountPanel(model:PlannerViewModel,close:()->Unit,restart:()->Unit,google:()->Unit){
    val state by model.accountUi.collectAsStateWithLifecycle()
    var email by remember{mutableStateOf("")};var password by remember{mutableStateOf("")};var create by remember{mutableStateOf(false)}
    var name by remember(state.firstName){mutableStateOf(state.firstName)}
    var confirm by remember{mutableStateOf<String?>(null)}
    MotionDialog(onDismissRequest={if(!state.busy){password="";close()}}){
        Surface(shape=androidx.compose.foundation.shape.RoundedCornerShape(24.dp),color=MaterialTheme.colorScheme.surface){
            Column(Modifier.fillMaxWidth().padding(18.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text("Mon compte",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                if(state.email!=null){
                    Text(state.email.orEmpty(),style=MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(name,{name=it.take(80)},label={Text("Prénom")},enabled=!state.busy,singleLine=true,modifier=Modifier.fillMaxWidth())
                    if(name.trim()!=state.firstName)FilledTonalButton(onClick={model.setFirstName(name)},enabled=!state.busy,modifier=Modifier.fillMaxWidth()){Text("Mettre à jour le prénom")}
                    Text("Sauvegardes",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                    Text("Les données V30 sont séparées de la V29.3. Les restaurations ne remplacent pas une tournée locale modifiée.",style=MaterialTheme.typography.bodySmall)
                    Button(onClick={model.syncCloud()},enabled=!state.busy,modifier=Modifier.fillMaxWidth()){Text("Synchroniser V30")}
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Synchronisation automatique",Modifier.weight(1f).padding(top=12.dp));Switch(state.auto,{model.setAutoCloud(it)},enabled=!state.busy)}
                    OutlinedButton(onClick={confirm="legacy"},enabled=!state.busy,modifier=Modifier.fillMaxWidth()){Text("Importer ma V29.3")}
                    OutlinedButton(onClick={confirm="native"},enabled=!state.busy,modifier=Modifier.fillMaxWidth()){Text("Restaurer une sauvegarde V30")}
                    TextButton(onClick={confirm="logout"},enabled=!state.busy,modifier=Modifier.fillMaxWidth()){Text("Se déconnecter")}
                }else if(state.verifiedPending!=null){
                    Text("Vérification de ${state.verifiedPending}")
                    Text("Clique sur le lien reçu par e-mail pour autoriser l’accès à ta sauvegarde.")
                    Button(onClick={model.verifyEmail(false,restart)},enabled=!state.busy,modifier=Modifier.fillMaxWidth()){Text("J’ai vérifié mon e-mail")}
                    OutlinedButton(onClick={model.verifyEmail(true,restart)},enabled=!state.busy,modifier=Modifier.fillMaxWidth()){Text("Renvoyer le lien")}
                    TextButton(onClick=model::cancelPendingEmail,enabled=!state.busy){Text("Changer de compte")}
                }else{
                    Text("Connecte-toi avec ton compte Hent Mat. Les données de test locales restent séparées.",style=MaterialTheme.typography.bodySmall)
                    OutlinedTextField(email,{email=it.take(254)},label={Text("Adresse e-mail")},singleLine=true,enabled=!state.busy,modifier=Modifier.fillMaxWidth())
                    OutlinedTextField(password,{password=it.take(4096)},label={Text("Mot de passe")},visualTransformation=PasswordVisualTransformation(),singleLine=true,enabled=!state.busy,modifier=Modifier.fillMaxWidth())
                    Button(onClick={val secret=password;password="";model.login(email,secret,create,restart)},enabled=!state.busy&&email.contains('@')&&password.isNotBlank()&&(!create||password.length>=6),modifier=Modifier.fillMaxWidth()){Text(if(create)"Créer mon compte"else"Se connecter")}
                    OutlinedButton(onClick=google,enabled=!state.busy,modifier=Modifier.fillMaxWidth()){Text("Continuer avec Google")}
                    TextButton(onClick={create=!create;password=""},enabled=!state.busy){Text(if(create)"J’ai déjà un compte"else"Créer un compte")}
                    TextButton(onClick={model.resetPassword(email)},enabled=!state.busy&&email.contains('@')){Text("Mot de passe oublié")}
                }
                if(state.busy){LinearProgressIndicator(Modifier.fillMaxWidth());Text("Opération en cours…",style=MaterialTheme.typography.bodySmall)}
                if(state.message.isNotBlank())Surface(color=MaterialTheme.colorScheme.secondaryContainer,shape=androidx.compose.foundation.shape.RoundedCornerShape(12.dp)){Text(state.message,Modifier.padding(12.dp),style=MaterialTheme.typography.bodyMedium)}
                TextButton(onClick={password="";close()},enabled=!state.busy,modifier=Modifier.fillMaxWidth()){Text("Fermer")}
            }
        }
    }
    if(confirm!=null)AlertDialog(onDismissRequest={confirm=null},title={Text(when(confirm){"legacy"->"Importer la V29.3 ?";"logout"->"Se déconnecter ?";else->"Restaurer la V30 ?"})},text={Text(when(confirm){"legacy"->"Une copie des arrêts, de l’historique, des favoris et des réglages compatibles sera importée. Aucun changement dans la V29.3. L’import est bloqué si des données V30 existent.";"logout"->"Les données de ce compte restent dans son espace local. Elles ne seront accessibles qu’en reconnectant ce compte.";else->"La restauration est autorisée seulement si aucune modification locale non sauvegardée ne risque d’être perdue."})},confirmButton={Button(onClick={val action=confirm;confirm=null;when(action){"legacy"->model.restoreCloud(true);"native"->model.restoreCloud(false);"logout"->model.logout(restart)} }){Text("Confirmer")}},dismissButton={TextButton(onClick={confirm=null}){Text("Annuler")}})
}
