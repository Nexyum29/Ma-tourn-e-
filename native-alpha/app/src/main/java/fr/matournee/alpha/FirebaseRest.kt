package fr.matournee.alpha

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal fun sha256(value:String):String=MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it)}
internal fun enc(s:String)=URLEncoder.encode(s,"UTF-8")
internal class CloudFailure(val code:String,val http:Int=0):Exception(code)
internal fun cloudMessage(e:Throwable):String=when((e as? CloudFailure)?.code){
    "INVALID_LOGIN_CREDENTIALS","INVALID_PASSWORD","EMAIL_NOT_FOUND","USER_DISABLED"->"Identifiants incorrects ou compte indisponible."
    "EMAIL_EXISTS"->"Cette adresse est déjà utilisée. Connecte-toi au compte existant."
    "WEAK_PASSWORD"->"Le mot de passe doit respecter les exigences de Firebase (au moins 6 caractères)."
    "INVALID_EMAIL"->"Adresse e-mail invalide."
    "TOO_MANY_ATTEMPTS_TRY_LATER","TOO_MANY_REQUESTS","RESOURCE_EXHAUSTED"->"Trop de tentatives. Réessaie plus tard."
    "EMAIL_NOT_VERIFIED"->"Confirme ton adresse e-mail avant de récupérer tes données."
    "DELETE_PENDING"->"La suppression de ce compte est en cours. Aucun transfert effectué."
    "CONFLICT","FAILED_PRECONDITION","ABORTED","ALREADY_EXISTS"->"Conflit de sauvegardes. Aucune donnée distante n’a été écrasée."
    "INVALID_REFRESH_TOKEN","TOKEN_EXPIRED","USER_NOT_FOUND","UNAUTHENTICATED"->"Session expirée. Déconnecte-toi puis reconnecte-toi au même compte."
    "PERMISSION_DENIED","OPERATION_NOT_ALLOWED"->"Accès Firebase refusé. Vérifie la configuration du projet et le compte."
    "ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL","EMAIL_EXISTS_WITH_DIFFERENT_CREDENTIAL","NEED_CONFIRMATION"->"Compte déjà utilisé avec un autre mode de connexion. Connecte-toi avec ce mode."
    "NATIVE_EXISTS"->"Une sauvegarde V30 existe déjà. Récupère-la séparément de la V29.3."
    "LEGACY_EXISTS"->"Une sauvegarde V29.3 existe. Importe-la avant de créer la sauvegarde V30."
    "LOCAL_DIRTY"->"Des données locales V30 existent. Restauration bloquée pour éviter de les perdre."
    "NO_LEGACY"->"Aucune sauvegarde V29.3 disponible sur ce compte."
    "NO_NATIVE"->"Aucune sauvegarde V30 disponible."
    "BAD_DATA"->"Sauvegarde incompatible ou incomplète. Aucune donnée écrasée."
    "TOO_LARGE"->"Sauvegarde trop volumineuse. Les données restent conservées localement."
    "KEYSTORE"->"Impossible de protéger la session sur cet appareil."
    else->"Connexion ou transfert indisponible. Réessaie avec Internet."
}
internal object CloudHttp {
    suspend fun request(url:String,method:String="GET",body:String?=null,token:String?=null,form:Boolean=false,limit:Int=2_000_000):JSONObject=withContext(Dispatchers.IO){
        val c=URL(url).openConnection() as HttpURLConnection
        try{
            c.requestMethod=method;c.connectTimeout=10000;c.readTimeout=16000;c.instanceFollowRedirects=false;c.useCaches=false
            c.setRequestProperty("Accept","application/json")
            if(token!=null)c.setRequestProperty("Authorization","Bearer $token")
            if(body!=null){c.doOutput=true;c.setRequestProperty("Content-Type",if(form)"application/x-www-form-urlencoded"else"application/json");c.outputStream.use{it.write(body.toByteArray(Charsets.UTF_8))}}
            val status=c.responseCode
            val stream=if(status in 200..299)c.inputStream else c.errorStream
            val raw=stream?.bufferedReader(Charsets.UTF_8)?.use{r->val b=CharArray(8192);val out=StringBuilder();while(true){val n=r.read(b);if(n<0)break;if(out.length+n>limit)throw CloudFailure("TOO_LARGE");out.append(b,0,n)};out.toString()}.orEmpty()
            val j=runCatching{JSONObject(raw)}.getOrDefault(JSONObject())
            if(status !in 200..299){val err=j.optJSONObject("error");val msg=err?.optString("message").orEmpty().substringBefore(" :");val code=if(msg.matches(Regex("[A-Z_]{3,70}")))msg else err?.optString("status").orEmpty().ifBlank{"HTTP_ERROR"};throw CloudFailure(code,status)}
            j
        }finally{c.disconnect()}
    }
}
internal data class NativeSession(val uid:String,val email:String,val refresh:String,val verified:Boolean,val idToken:String="",val expiresAt:Long=0)
internal object FirebaseAuthRest {
    private const val BASE="https://identitytoolkit.googleapis.com/v1/accounts:"
    private fun endpoint(op:String)=BASE+op+"?key="+FirebaseConfig.API_KEY
    private suspend fun call(op:String,body:JSONObject)=CloudHttp.request(endpoint(op),"POST",body.toString())
    private fun session(j:JSONObject,previous:NativeSession?=null):NativeSession{
        val uid=j.optString("localId").ifBlank{j.optString("user_id")};val token=j.optString("idToken").ifBlank{j.optString("id_token")};val refresh=j.optString("refreshToken").ifBlank{j.optString("refresh_token")}
        require(uid.isNotBlank()&&uid.length<=128&&!uid.contains('/')&&token.isNotBlank()&&refresh.isNotBlank())
        if(previous!=null&&uid!=previous.uid)throw CloudFailure("BAD_DATA")
        val secs=j.optLong("expiresIn",j.optLong("expires_in",3600)).coerceIn(1,3600)
        return NativeSession(uid,j.optString("email").ifBlank{previous?.email.orEmpty()},refresh,false,token,System.currentTimeMillis()+secs*1000)
    }
    suspend fun signIn(email:String,password:String,create:Boolean):NativeSession=lookup(session(call(if(create)"signUp"else"signInWithPassword",JSONObject().put("email",email.trim()).put("password",password).put("returnSecureToken",true))))
    suspend fun google(idToken:String):NativeSession{
        val j=call("signInWithIdp",JSONObject().put("postBody","id_token=${enc(idToken)}&providerId=google.com").put("requestUri","https://${FirebaseConfig.AUTH_DOMAIN}/__/auth/handler").put("returnSecureToken",true).put("returnIdpCredential",true))
        if(j.optBoolean("needConfirmation"))throw CloudFailure("NEED_CONFIRMATION")
        return lookup(session(j))
    }
    suspend fun lookup(s:NativeSession):NativeSession{
        val u=call("lookup",JSONObject().put("idToken",s.idToken)).optJSONArray("users")?.optJSONObject(0)?:throw CloudFailure("USER_NOT_FOUND")
        if(u.optString("localId")!=s.uid)throw CloudFailure("BAD_DATA")
        return s.copy(email=u.optString("email",s.email),verified=u.optBoolean("emailVerified",false))
    }
    suspend fun refresh(s:NativeSession):NativeSession{
        val j=CloudHttp.request("https://securetoken.googleapis.com/v1/token?key=${FirebaseConfig.API_KEY}","POST","grant_type=refresh_token&refresh_token=${enc(s.refresh)}",form=true)
        return lookup(session(j,s))
    }
    suspend fun verify(s:NativeSession){call("sendOobCode",JSONObject().put("requestType","VERIFY_EMAIL").put("idToken",s.idToken))}
    suspend fun reset(email:String){call("sendOobCode",JSONObject().put("requestType","PASSWORD_RESET").put("email",email.trim()))}
}
/** Only the refresh token and identity are encrypted with an Android Keystore key.
 * No password, ID token, or service credentials are ever written to disk. */
internal object SessionVault {
    private const val ALIAS="hent-mat-native-auth-v1"
    private fun file(c:Context)=AtomicFile(File(c.noBackupFilesDir,"native-auth-session"))
    private fun key():SecretKey {
        val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (store.getKey(ALIAS,null) as? SecretKey)?.let{return it}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())}.generateKey()
    }
    @Synchronized fun save(c:Context,s:NativeSession){
        if(!s.verified)throw CloudFailure("EMAIL_NOT_VERIFIED")
        val clear=JSONObject().put("uid",s.uid).put("email",s.email).put("refresh",s.refresh).toString().toByteArray(Charsets.UTF_8)
        try{
            val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key())
            val body=JSONObject().put("iv",Base64.encodeToString(cipher.iv,Base64.NO_WRAP)).put("data",Base64.encodeToString(cipher.doFinal(clear),Base64.NO_WRAP)).toString().toByteArray(Charsets.UTF_8)
            val f=file(c);val stream=f.startWrite();try{stream.write(body);f.finishWrite(stream)}catch(e:Exception){f.failWrite(stream);throw e}
        }catch(_:Exception){throw CloudFailure("KEYSTORE")}finally{clear.fill(0)}
    }
    @Synchronized fun read(c:Context):NativeSession?=runCatching{
        val f=file(c);if(!f.baseFile.exists())return null
        val j=JSONObject(String(f.readFully(),Charsets.UTF_8));val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,Base64.decode(j.getString("iv"),Base64.NO_WRAP)))
        val bytes=cipher.doFinal(Base64.decode(j.getString("data"),Base64.NO_WRAP));try{val p=JSONObject(String(bytes,Charsets.UTF_8));val uid=p.getString("uid");require(uid.isNotBlank()&&!uid.contains('/')&&uid.length<=128);NativeSession(uid,p.getString("email"),p.getString("refresh"),true)}finally{bytes.fill(0)}
    }.getOrNull()
    @Synchronized fun clear(c:Context){file(c).delete()}
}
internal object NativeAccount {
    private val lock=Mutex()
    private var memory:NativeSession?=null
    fun saved(c:Context)=SessionVault.read(c)
    fun scope(c:Context)=saved(c)?.let{sha256(it.uid)}?:"guest"
    suspend fun activate(c:Context,s:NativeSession)=lock.withLock{withContext(Dispatchers.IO){SessionVault.save(c,s)};memory=s}
    suspend fun token(c:Context,expectedUid:String,forceRefresh:Boolean=false):NativeSession=lock.withLock{
        val saved=withContext(Dispatchers.IO){SessionVault.read(c)}?:throw CloudFailure("UNAUTHENTICATED")
        if(saved.uid!=expectedUid)throw CloudFailure("UNAUTHENTICATED")
        val old=memory?.takeIf{it.uid==expectedUid&&it.expiresAt>System.currentTimeMillis()+90000&&it.verified}
        if(old!=null&&!forceRefresh)return@withLock old
        val next=FirebaseAuthRest.refresh(saved);if(!next.verified)throw CloudFailure("EMAIL_NOT_VERIFIED")
        withContext(Dispatchers.IO){SessionVault.save(c,next)};memory=next;next
    }
    suspend fun signOut(c:Context)=lock.withLock{withContext(Dispatchers.IO){SessionVault.clear(c)};memory=null}
}
