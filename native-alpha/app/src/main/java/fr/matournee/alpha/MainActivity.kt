package fr.matournee.alpha

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.core.view.WindowCompat
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.*
import java.util.Locale

class MainActivity : ComponentActivity() {
    private lateinit var model: PlannerViewModel
    private lateinit var planner: PlannerMap
    private lateinit var locator: PlannerLocation
    private val handler=Handler(Looper.getMainLooper())
    private var waitingCenter=false
    private val expireCenter=Runnable{waitingCenter=false}
    private var visible=false
    private val serviceOwner=Any()
    private var requestedNotification=false
    private val notificationsAllowed=MutableStateFlow(false)
    private fun refreshNotifications(){notificationsAllowed.value=NativeGuidanceService.notificationsEnabled(this)}
    private var googleBusy=false
    private var tts:TextToSpeech?=null
    private var ttsReady=false
    private val spokenKeys=LinkedHashSet<String>()
    private val notificationPermission=registerForActivityResult(ActivityResultContracts.RequestPermission()){granted->refreshNotifications();if(granted&&::model.isInitialized)model.ui.value.guidance?.let(::updateService)}
    private val permission=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        if(locator.permitted()){
            waitingCenter=true;handler.removeCallbacks(expireCenter);handler.postDelayed(expireCenter,10000L);locator.start()
        }else waitingCenter=false
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState);enableEdgeToEdge()
        model=ViewModelProvider(this)[PlannerViewModel::class.java]
        planner=PlannerMap(this,savedInstanceState,{model.preview(it)},{model.select(it)},{waitingCenter=false;model.setFollow(false)},{model.selectAlternative(it)},{model.zoneVertex(it)},onZoneMove=model::zoneMove)
        locator=PlannerLocation(this)
        locator.onFreshFix={fix->
            model.onFix(fix)
            if(waitingCenter){waitingCenter=false;handler.removeCallbacks(expireCenter);if(model.ui.value.guidance!=null)planner.resumeFollow()else planner.center(fix.point)}
        }
        tts=TextToSpeech(this){result->if(result==TextToSpeech.SUCCESS){val language=tts?.setLanguage(Locale.FRANCE);ttsReady=language!=null&&language!=TextToSpeech.LANG_NOT_SUPPORTED&&language!=TextToSpeech.LANG_MISSING_DATA}}
        NativeGuidanceService.channel(this);refreshNotifications()
        lifecycleScope.launch{
            model.ui.map{it.guidance?.let{g->g.targetId to g.session}}.distinctUntilChanged().collect{
                val g=model.ui.value.guidance
                locator.setNavigation(g!=null)
                if(g==null){endService();spokenKeys.clear()}
                else if(visible||NativeGuidanceService.running)updateService(g)
            }
        }
        lifecycleScope.launch{
            model.ui.collect{state->
                if(state.muted||state.guidance==null){if(tts?.isSpeaking==true)tts?.stop();if(state.guidance==null)spokenKeys.clear()}
                else speak(state.guidance)
            }
        }
        lifecycleScope.launch{locator.fix.collect{if(it==null)model.gpsUnavailable()}}
        setContent{
            val appearance by model.appearance.collectAsStateWithLifecycle()
            val palette=HentPalette.resolve(appearance,isSystemInDarkTheme())
            SideEffect{
                planner.setPalette(palette)
                WindowCompat.getInsetsController(window,window.decorView).apply{
                    isAppearanceLightStatusBars=!palette.dark
                    isAppearanceLightNavigationBars=!palette.dark
                }
            }
            HentTheme(palette){
            val account by model.accountUi.collectAsStateWithLifecycle()
            val mapStatus by planner.status.collectAsStateWithLifecycle()
            val notifications by notificationsAllowed.collectAsStateWithLifecycle()
            Box(Modifier.fillMaxSize()){
            if(account.ready)PlannerScreen(model,planner,locator,::recenter,::restartStore,::googleSignIn,notifications)
            else Surface(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize().padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                if(account.message.isBlank())CircularProgressIndicator()else{Text(account.message);Button(onClick=::restartStore){Text("Redémarrer Hent Mat")}}
            } }
            StartupVeil(account.ready&&mapStatus==MapStatus.READY,account.message.isNotBlank()||mapStatus==MapStatus.FAILED,Modifier.matchParentSize())
            }
        }}
        consume(intent)
    }
    private fun restartStore(){
        model.stopNavigation();endService()
        startActivity(Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }
    private fun googleSignIn(){
        if(googleBusy||model.accountUi.value.busy)return;googleBusy=true
        lifecycleScope.launch{try{
            val request=GetCredentialRequest.Builder().addCredentialOption(GetSignInWithGoogleOption.Builder(FirebaseConfig.GOOGLE_CLIENT).build()).build()
            val credential=CredentialManager.create(this@MainActivity).getCredential(this@MainActivity,request).credential
            if(credential is CustomCredential&&credential.type==GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)model.googleLogin(GoogleIdTokenCredential.createFrom(credential.data).idToken,::restartStore)
            else model.googleFailure()
        }catch(_:GetCredentialCancellationException){}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){model.googleFailure()}finally{googleBusy=false}}
    }
    private fun consume(value:Intent?){
        if(value?.action!=DeliveryAction.ACTION)return
        model.notificationAction(value.getLongExtra(DeliveryAction.KEY_TARGET,-1),value.getStringExtra(DeliveryAction.KEY_SESSION),value.getStringExtra(DeliveryAction.KEY_STATUS))
        value.action=null
    }
    override fun onNewIntent(intent:Intent){super.onNewIntent(intent);setIntent(intent);consume(intent)}
    private fun speak(g:Guidance){
        val p=g.progress?:return;val m=p.next?:return
        if(!ttsReady||p.toNext>240||p.toNext<0)return
        val stage=if(p.toNext<65)"now"else"soon"
        val key="${g.session}:${g.selected}:${m.type}:${m.atMeters.toInt()}:$stage"
        if(!visible&&!NativeGuidanceService.running)return
        if(!spokenKeys.add(key))return
        if(spokenKeys.size>200)spokenKeys.remove(spokenKeys.first())
        val distance=(p.toNext/10).toInt()*10
        val msg=if(m.type=="arrive"&&distance<40){if(g.isReturn)"Vous arrivez au point de retour"else"Vous arrivez au prochain arrêt"} else "Dans $distance mètres, ${instruction(m).lowercase(Locale.FRANCE)}"
        tts?.speak(msg,TextToSpeech.QUEUE_FLUSH,null,key)
    }
    private fun updateService(g:Guidance){
        if(!locator.permitted())return
        NativeGuidanceService.owner=serviceOwner
        NativeGuidanceService.onStopped={if(!visible){locator.stop();model.gpsUnavailable()}}
        NativeGuidanceService.onStarted={if(!visible&&model.ui.value.guidance!=null&&!locator.active)locator.start()}
        try{
            val i=NativeGuidanceService.intent(this,g)
            if(NativeGuidanceService.running)startService(i)else if(visible)startForegroundService(i)
            if(visible&&Build.VERSION.SDK_INT>=33&&!requestedNotification&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
                requestedNotification=true
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }catch(_:Exception){NativeGuidanceService.detach(serviceOwner)}
    }
    private fun endService(){
        if(NativeGuidanceService.owner===serviceOwner){
            NativeGuidanceService.detach(serviceOwner)
            runCatching{stopService(Intent(this,NativeGuidanceService::class.java))}
            if(!visible){locator.stop();model.gpsUnavailable()}
        }
    }
    private fun recenter(){
        model.setFollow(true)
        if(!locator.permitted()){permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION));return}
        val fix=locator.fresh()
        if(fix!=null){if(model.ui.value.guidance!=null)planner.resumeFollow()else planner.center(fix.point);return}
        waitingCenter=true;handler.removeCallbacks(expireCenter);handler.postDelayed(expireCenter,10000L);locator.start()
    }
    override fun onStart(){super.onStart();visible=true;planner.start();locator.setNavigation(model.ui.value.guidance!=null);if(locator.permitted()&&!locator.active)locator.start();model.ui.value.guidance?.let(::updateService)}
    override fun onResume(){super.onResume();planner.resume();model.plannerVisible(true);refreshNotifications();if(!NativeGuidanceService.running)model.ui.value.guidance?.let(::updateService)}
    override fun onPause(){model.plannerVisible(false);planner.pause();super.onPause()}
    override fun onStop(){visible=false;waitingCenter=false;handler.removeCallbacks(expireCenter);if(!NativeGuidanceService.running||model.ui.value.guidance==null){locator.stop();model.gpsUnavailable()};planner.stop();super.onStop()}
    override fun onLowMemory(){super.onLowMemory();planner.lowMemory()}
    override fun onSaveInstanceState(outState:Bundle){planner.save(outState);super.onSaveInstanceState(outState)}
    override fun onDestroy(){handler.removeCallbacksAndMessages(null);endService();locator.stop();tts?.stop();tts?.shutdown();tts=null;planner.destroy();super.onDestroy()}
}

