package fr.matournee.alpha

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

internal data class NativeUpdate(val build:Int,val title:String,val apk:String)
internal object NativeUpdates{
    private const val REPO="Nexyum29/Ma-tourn-e-"
    private const val TAG="native-v30-build"
    private const val ASSET="HentMat-Native.apk"
    fun parse(raw:String,current:Int):NativeUpdate?{
        val releases=JSONArray(raw)
        return (0 until releases.length()).mapNotNull{i->
            val row=releases.optJSONObject(i)?:return@mapNotNull null
            val tag=row.optString("tag_name")
            if(row.optBoolean("draft")||!tag.startsWith(TAG))return@mapNotNull null
            val build=tag.removePrefix(TAG).toIntOrNull()?.takeIf{it>current}?:return@mapNotNull null
            val assets=row.optJSONArray("assets")?:return@mapNotNull null
            val expected="https://github.com/$REPO/releases/download/$tag/$ASSET"
            val asset=(0 until assets.length()).mapNotNull{assets.optJSONObject(it)}.firstOrNull{it.optString("name")==ASSET&&it.optString("browser_download_url")==expected}?:return@mapNotNull null
            NativeUpdate(build,row.optString("name").take(100),asset.getString("browser_download_url"))
        }.maxByOrNull{it.build}
    }
    suspend fun check(current:Int):NativeUpdate?=withContext(Dispatchers.IO){
        check(!BuildConfig.PLAY_BUILD){"Les mises à jour sont gérées par Google Play"}
        val con=URL("https://api.github.com/repos/$REPO/releases?per_page=50").openConnection() as HttpURLConnection
        try{
            con.connectTimeout=6000;con.readTimeout=7000;con.instanceFollowRedirects=false
            con.setRequestProperty("Accept","application/vnd.github+json");con.setRequestProperty("User-Agent","HentMat-Android/30.0-rc8.1")
            if(con.responseCode!=200)error("Vérification indisponible")
            val raw=con.inputStream.bufferedReader().use{r->val b=StringBuilder();val buff=CharArray(8192);while(true){val n=r.read(buff);if(n<0)break;if(b.length+n>2_000_000)error("Réponse trop grande");b.append(buff,0,n)};b.toString()}
            parse(raw,current)
        }finally{con.disconnect()}
    }
    fun openPlay(context:Context):Boolean=runCatching{
        context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("market://details?id="+context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));true
    }.getOrElse{runCatching{
        context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://play.google.com/store/apps/details?id="+context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));true
    }.getOrDefault(false)}
    fun displayVersion(context:Context):String{
        val raw=context.packageManager.getPackageInfo(context.packageName,0).versionName.orEmpty()
        val match=Regex("""^(\d+)\.0-rc([\d.]+)$""",RegexOption.IGNORE_CASE).matchEntire(raw)
        return match?.let{"v${it.groupValues[1]} RC${it.groupValues[2]}"}?:raw
    }
    fun build(context:Context):Int{
        val info=context.packageManager.getPackageInfo(context.packageName,0)
        return if(android.os.Build.VERSION.SDK_INT>=28)info.longVersionCode.toInt()else @Suppress("DEPRECATION") info.versionCode
    }
    fun open(context:Context,update:NativeUpdate):Boolean=runCatching{
        context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(update.apk)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));true
    }.getOrDefault(false)
}
@Composable
internal fun UpdatePanel(update:NativeUpdate?,message:String,checking:Boolean,check:()->Unit,close:()->Unit){
    val context=LocalContext.current
    var launchError by remember{mutableStateOf(false)}
    AlertDialog(onDismissRequest=close,title={Text("Mise à jour de Hent Mat")},text={
        androidx.compose.foundation.layout.Column{
            if(checking)LinearProgressIndicator()
            Text(if(update!=null)"${update.title.ifBlank{"Nouvelle version"}} est disponible. L’installation Android conserve normalement tes données et requiert ta validation."else message)
            if(launchError)Text("Impossible d’ouvrir le téléchargement.",color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={
        if(update!=null)Button(onClick={launchError=!NativeUpdates.open(context,update)}){Text("Télécharger l’APK")}
        else TextButton(check,enabled=!checking){Text("Rechercher")}
    },dismissButton={TextButton(close){Text("Fermer")}})
}

