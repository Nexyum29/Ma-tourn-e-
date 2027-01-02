package fr.matournee.alpha

import android.graphics.Color.parseColor
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.*

@Composable
internal fun PlannerScreen(
    model: PlannerViewModel, map: PlannerMap, location: PlannerLocation, recenter: () -> Unit,restart:()->Unit,google:()->Unit,notificationsAllowed:Boolean=true
) {
    val account by model.accountUi.collectAsStateWithLifecycle()
    val appearance by model.appearance.collectAsStateWithLifecycle()
    val display by model.display.collectAsStateWithLifecycle()
    val palette=HentPalette.resolve(appearance,isSystemInDarkTheme())
    val stops by model.stops.collectAsStateWithLifecycle()
    val ui by model.ui.collectAsStateWithLifecycle()
    val status by map.status.collectAsStateWithLifecycle()
    val fix by location.fix.collectAsStateWithLifecycle()
    val gpsText by location.message.collectAsStateWithLifecycle()
    val satellite by map.satellite.collectAsStateWithLifecycle()
    val flat by map.flat.collectAsStateWithLifecycle()
    val selected = stops.firstOrNull { it.id == ui.selectedId }
    val history by model.history.collectAsStateWithLifecycle()
    val remaining = stops.count { it.status == "pending" }
    val guidance=ui.guidance
    var arrivedSession by rememberSaveable{mutableStateOf("")}
    var arrivalVisible by remember{mutableStateOf(false)}
    val arrivalTarget=stops.firstOrNull{it.id==guidance?.targetId}
    val arrivalAge=fix?.let{(android.os.SystemClock.elapsedRealtimeNanos()-it.elapsedNanos)/1_000_000L}?:Long.MAX_VALUE
    val nearArrival=display.arrivalMode&&guidance!=null&&!guidance.busy&&ArrivalPolicy.near(fix,arrivalTarget?.point,guidance.progress,arrivalAge)
    val entranceReady=nearArrival&&(arrivalTarget?.let{target->fix?.let{sample->EntranceMemory.canRemember(sample,target.point,arrivalAge)}}==true)
    LaunchedEffect(guidance?.session,nearArrival){
        if(guidance==null||!nearArrival){arrivalVisible=false}
        else if(arrivedSession!=guidance.session){
            arrivedSession=guidance.session;arrivalVisible=true
            kotlinx.coroutines.delay(4000);arrivalVisible=false
        }
    }
    var accountOpen by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var tourSettings by rememberSaveable{mutableStateOf(false)}
    var appearanceOpen by rememberSaveable { mutableStateOf(false) }
    var historyOpen by rememberSaveable { mutableStateOf(false) }
    var archiveOpen by rememberSaveable { mutableStateOf(false) }
    var constraintId by rememberSaveable { mutableStateOf<Long?>(null) }
    var sheetLevel by rememberSaveable { mutableIntStateOf(0) }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    var statsOpen by rememberSaveable { mutableStateOf(false) }
    var navLevel by rememberSaveable { mutableIntStateOf(0) }
    var jumpId by rememberSaveable { mutableStateOf<Long?>(null) }
    var reuseId by rememberSaveable { mutableStateOf<Long?>(null) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchMode by rememberSaveable { mutableStateOf("all") }
    var searchFrance by rememberSaveable { mutableStateOf(false) }
    var infoOpen by rememberSaveable { mutableStateOf(false) }
    var deleteId by rememberSaveable { mutableStateOf<Long?>(null) }
    var zoneOpen by rememberSaveable{mutableStateOf(false)}
    var postalOpen by rememberSaveable{mutableStateOf(false)}
    var updateOpen by rememberSaveable{mutableStateOf(false)}
    var update by remember{mutableStateOf<NativeUpdate?>(null)}
    var updateMessage by remember{mutableStateOf("Vérifie si une version native plus récente est disponible.")}
    var updateChecking by remember{mutableStateOf(false)}
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    suspend fun checkUpdate(auto:Boolean){
        if(updateChecking)return
        updateChecking=true
        try{update=NativeUpdates.check(NativeUpdates.build(context));updateMessage=if(update==null)"Hent Mat est à jour."else "";if(auto&&update!=null&&model.ui.value.guidance==null)updateOpen=true}
        catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){updateMessage="Vérification indisponible. Réessaie avec Internet."}
        finally{updateChecking=false}
    }
    LaunchedEffect(Unit){
        if(BuildConfig.PLAY_BUILD)return@LaunchedEffect
        val prefs=context.getSharedPreferences("hent-update-check",0)
        val now=System.currentTimeMillis()
        if(now-prefs.getLong("last",0)>12*60*60*1000L){kotlinx.coroutines.delay(1800);prefs.edit().putLong("last",now).apply();checkUpdate(true)}
    }

    val keyboard=LocalSoftwareKeyboardController.current
    val focusManager=LocalFocusManager.current
    fun openSearch(){model.choosePoint("stop");searchOpen=true;sheetLevel=2;navLevel=2}
    fun closeSearch(){searchOpen=false;searchFrance=false;model.closeSearch();focusManager.clearFocus();keyboard?.hide();if(sheetLevel==2)sheetLevel=1;if(navLevel==2)navLevel=0}
    LaunchedEffect(display.flat){map.setFlat(display.flat)}
    BackHandler(enabled = searchOpen || selected != null || sheetLevel>0 || guidance!=null || ui.picking!="stop" || ui.drawing!=null) {
        if(searchOpen)closeSearch() else if(ui.drawing!=null)model.cancelZone() else if(selected!=null)model.select(null) else if(guidance!=null){if(navLevel>0)navLevel=0 else model.stopNavigation()}
        else if(ui.picking!="stop")model.choosePoint("stop") else sheetLevel=0
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
          val budget=maxHeight
          val density=LocalDensity.current
          // Never let an expanded navigation panel cut through the maneuver banner.
          val maxPanel=(budget-(if(guidance!=null)136.dp else 86.dp)).coerceAtLeast(120.dp)
          val basePanel=((when{ui.plan!=null->290.dp;stops.isNotEmpty()->220.dp;else->158.dp})+
              (if(ui.plan?.let{(it.comparisonMeters?:0.0)>=100||(it.comparisonMinutes?:0.0)>=1}==true)22.dp else 0.dp)).coerceAtMost(maxPanel)
          val middlePanel=(basePanel+200.dp).coerceAtMost(maxPanel)
          val navBase=((if(guidance?.route==null||density.fontScale>1.15f)318.dp else 300.dp)+
              (if(guidance!=null&&!notificationsAllowed)42.dp else 0.dp)+(if(nearArrival)24.dp else 0.dp)+(if(entranceReady)38.dp else 0.dp)).coerceAtMost(maxPanel)
          val detailHeight=if(guidance!=null)240.dp else 384.dp
          val anchor=if(selected!=null&&!searchOpen)minOf(detailHeight,maxPanel)else if(searchOpen)maxPanel
            else if(guidance!=null)when(navLevel){0->navBase;1->minOf(navBase+160.dp,maxPanel);else->maxPanel}
            else when(sheetLevel){0->basePanel;1->middlePanel;else->maxPanel}
          val minPanel=if(guidance!=null)navBase else basePanel
          var dragHeight by remember{mutableStateOf<androidx.compose.ui.unit.Dp?>(null)}
          var dragBase by remember{mutableStateOf(0.dp)}
          var detailOffset by remember(selected?.id){mutableFloatStateOf(0f)}
          var detailSettling by remember(selected?.id){mutableStateOf(false)}
          var detailClosing by remember(selected?.id){mutableStateOf(false)}
          val showingDetail=selected!=null&&!searchOpen
          val panelHeight by animateDpAsState(if(showingDetail)anchor else (dragHeight?:anchor).coerceIn(minPanel,maxPanel),
              animationSpec=if(dragHeight!=null)snap()else tween(210,easing=FastOutSlowInEasing),label="panneau unique")
          val translated by animateFloatAsState(detailOffset,animationSpec=if(detailSettling)tween(190,easing=FastOutSlowInEasing)else snap(),label="fiche")
          fun dismissDetail(){
              if(showingDetail&&!detailClosing){detailClosing=true;detailSettling=true;detailOffset=with(density){panelHeight.toPx()}}
          }
          LaunchedEffect(selected?.id,detailClosing){if(detailClosing){kotlinx.coroutines.delay(195);model.select(null)}}
          val drag:(Float?)->Unit={dy->
              if(showingDetail){
                  if(!detailClosing){if(dy==null){detailSettling=true;detailOffset=0f}else{detailSettling=false;detailOffset=dy.coerceAtLeast(0f)}}
              }else if(dy==null)dragHeight=null else{
                  if(dragHeight==null)dragBase=panelHeight
                  dragHeight=(dragBase-with(density){dy.toDp()}).coerceIn(minPanel,maxPanel)
              }
          }
          val release:(Float)->Unit={distance->
              val delta=with(density){distance.toDp()}
              if(showingDetail){if(delta>42.dp)dismissDetail()}
              else if(kotlin.math.abs(delta.value)>24f){
                  if(searchOpen&&delta>24.dp)closeSearch()
                  else if(guidance!=null)navLevel=(navLevel+if(delta<0.dp)1 else -1).coerceIn(0,2)
                  else sheetLevel=(sheetLevel+if(delta<0.dp)1 else -1).coerceIn(0,2)
              }
          }
          // MapLibre retains one stable full-size texture. Moving the sheet
          // only moves the overlay; it does not remeasure the native renderer.
          AndroidView(factory = { map.view }, modifier = Modifier.fillMaxSize(), update = {
                    map.setStops(stops, selected?.id,display.showProcessed,display.labels)
                    map.setPreview(ui.pending?.candidate?.point)
                    map.setFix(fix,guidance)
                    map.setRoutes(ui.plan,guidance,ui.departure?.point,ui.end?.point)
                    map.setZones(ui.zones,ui.drawing)
                    map.followFix(fix,guidance)
                })
          LaunchedEffect(anchor,dragHeight==null){
              if(dragHeight==null){kotlinx.coroutines.delay(240);map.setViewportPadding(with(density){anchor.roundToPx()})}
          }
          BoxWithConstraints(Modifier.fillMaxWidth().height((budget-panelHeight).coerceAtLeast(70.dp))) {
                val routeBadgeHeight=with(density){maxHeight.roundToPx()}
                SideEffect{map.setRouteBadgeHeight(routeBadgeHeight)}
                androidx.compose.animation.AnimatedVisibility(guidance==null,Modifier.align(Alignment.TopCenter),enter=fadeIn()+slideInVertically{ -it/3 },exit=fadeOut()+slideOutVertically{ -it/3 }){
                    HomeHeader(account,{menuOpen=true},{accountOpen=true})
                }
                if(guidance!=null) {
                    GuidanceBanner(guidance,ui.muted,model::toggleMute,palette,Modifier.align(Alignment.TopCenter).padding(10.dp))
                    NavigationLaunchVeil("navigation",guidance.busy,Modifier.align(Alignment.Center))
                    if(!guidance.busy)ArrivalVeil(arrivalVisible,Modifier.align(Alignment.Center))
                } else if(ui.drawing!=null) {
                    Surface(Modifier.align(Alignment.TopCenter).padding(top=64.dp,start=10.dp,end=10.dp),shape=RoundedCornerShape(15.dp),color=MaterialTheme.colorScheme.primaryContainer) {
                        Column(Modifier.padding(10.dp)){
                            Text("Zone ${(ui.editingZone?:ui.zones.size)+1} · dessine ou déplace les points",fontWeight=FontWeight.Bold)
                            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                                TextButton(onClick=model::undoVertex){Text("Retirer")}
                                TextButton(onClick=model::cancelZone){Text("Annuler")}
                                Button(onClick=model::finishZone,enabled=ui.drawing!!.size>=3){Text("Valider")}
                            }
                        }
                    }
                } else if(ui.picking!="stop") {
                    Surface(Modifier.align(Alignment.TopCenter).padding(top=64.dp,start=10.dp,end=10.dp),shape=RoundedCornerShape(15.dp),color=MaterialTheme.colorScheme.primaryContainer) {
                        Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text(if(ui.picking=="departure")"Appui long : point de départ" else "Appui long : point d’arrivée",Modifier.weight(1f))
                            TextButton(onClick={model.choosePoint("stop")}){Text("Annuler")}
                        }
                    }
                } else if(maxHeight>116.dp) Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp, modifier = Modifier.align(Alignment.TopStart).padding(top=64.dp,start=10.dp)) {
                    Text(ui.plan?.takeIf{guidance==null}?.let{"$gpsText  ·  ${formatKm(it.route.distance)}"}?:gpsText,
                        Modifier.padding(horizontal = 10.dp, vertical = 7.dp), style = MaterialTheme.typography.labelMedium)
                }
                // As in V29.3, map controls float over the map, not the surrounding app bar.
                if(maxHeight>315.dp)Column(Modifier.align(Alignment.BottomEnd).padding(end=11.dp,bottom=28.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
                    HentIconButton("satellite","Vue satellite",map::toggleSatellite,active=satellite)
                    if(guidance==null&&ui.drawing==null)HentIconButton("bubble","Bulles d’optimisation",{zoneOpen=true},enabled=!ui.committing)
                    if(guidance!=null)MapButton(if(flat)"3D"else"2D","Inclinaison de la carte",onClick={model.display(display.copy(flat=!flat));map.setFlat(!flat)},compact=true)
                    HentIconButton("overview","Vue d’ensemble",{model.setFollow(false);map.overview()},enabled=stops.isNotEmpty())
                    HentIconButton("locate","Ma position",recenter)
                }else if(maxHeight>144.dp&&guidance==null){
                    Row(Modifier.align(Alignment.BottomEnd).padding(end=10.dp,bottom=28.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        HentIconButton("satellite","Vue satellite",map::toggleSatellite,active=satellite)
                        HentIconButton("overview","Vue d’ensemble",{model.setFollow(false);map.overview()},enabled=stops.isNotEmpty())
                        HentIconButton("locate","Ma position",recenter)
                    }
                }else if(maxHeight>90.dp)HentIconButton("locate","Ma position",recenter,Modifier.align(Alignment.BottomEnd).padding(bottom=26.dp,end=8.dp))
                if(guidance!=null&&maxHeight>180.dp)Surface(Modifier.align(Alignment.BottomStart).padding(start=12.dp,bottom=29.dp),
                    shape=RoundedCornerShape(15.dp),color=MaterialTheme.colorScheme.surface,shadowElevation=4.dp){
                    Row(Modifier.padding(horizontal=9.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Column(horizontalAlignment=Alignment.CenterHorizontally){
                            Text(fix?.speed?.let{(it*3.6).roundToInt().toString()}?:"—",fontWeight=FontWeight.Bold,fontSize=25.sp)
                            Text("km/h",fontSize=10.sp)
                        }
                        if(display.speedLimit){
                            val limit=guidance.speedLimit
                            Column(horizontalAlignment=Alignment.CenterHorizontally){
                                Box(Modifier.size(37.dp).clip(CircleShape).background(Color.White)
                                    .border(3.dp,if(limit==null)Color(0xFF89949A)else Color(0xFFD52B31),CircleShape),contentAlignment=Alignment.Center){
                                    Text(limit?.toString()?:"—",color=Color(0xFF20252B),fontWeight=FontWeight.Bold,fontSize=16.sp)
                                }
                                Text(if(guidance.route?.engine=="tomtom")"TomTom · indic."else"OSM · indic.",fontSize=8.sp)
                            }
                        }
                    }
                }
                if(maxHeight>95.dp)MapCredits(satellite,Modifier.align(Alignment.BottomCenter).padding(bottom=4.dp))
                if (status != MapStatus.READY) {
                    Surface(Modifier.align(Alignment.Center).padding(20.dp), shape = RoundedCornerShape(22.dp),
                        tonalElevation = 4.dp, shadowElevation = 2.dp) {
                        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            if (status == MapStatus.LOADING) {
                                CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp)
                                Text("Chargement de la carte")
                            } else {
                                Text("Carte indisponible", fontWeight = FontWeight.Bold)
                                Text("Vérifie la connexion Internet.")
                                Button(onClick = map::retry) { Text("Réessayer") }
                            }
                        }
                    }
                }
            }
            Surface(shape=RoundedCornerShape(topStart=24.dp,topEnd=24.dp),color=MaterialTheme.colorScheme.surface,shadowElevation=6.dp,
                modifier=Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(panelHeight)
                    .offset{IntOffset(0,if(showingDetail)translated.roundToInt()else 0)}.panelDrag(drag,release)){
                if(showingDetail&&selected!=null){
                    Column(Modifier.fillMaxSize().padding(horizontal=14.dp).padding(bottom=6.dp)
                        .then(if(panelHeight<detailHeight||density.fontScale>1.2f)Modifier.verticalScroll(rememberScrollState())else Modifier),
                        verticalArrangement=Arrangement.spacedBy(4.dp)){
                        DetailPanel(selected,stops.indexOf(selected)+1,model,ui.favorites.any{LocalPlaces.same(it,Candidate(selected.point,selected.label))},
                            close=::dismissDetail,remove={deleteId=selected.id},constraints={constraintId=selected.id},jump={jumpId=selected.id},
                            guidance=guidance,processing=ui.processing||ui.committing)
                    }
                }else if(guidance!=null){
                    Column(Modifier.fillMaxSize().padding(horizontal=14.dp).padding(bottom=7.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                        SheetGrip(navLevel,{navLevel=it})
                        if(searchOpen)InlineAddressSearch(model,ui,searchOpen,searchMode,{searchMode=it},searchFrance,{searchFrance=it},map::camera,::openSearch,::closeSearch,
                            resultHeight=(panelHeight-180.dp).coerceIn(65.dp,350.dp))
                        else {
                            NavigationPanel(guidance,stops,fix,ui,model,nearArrival,notificationsAllowed,entranceReady,add=::openSearch,
                                optimize={if(location.fresh()==null)recenter();model.optimize(location.fresh(),true)})
                            if(navLevel>0&&!guidance.isReturn){
                                val now=java.time.LocalTime.now().let{it.hour*60.0+it.minute+it.second/60.0}
                                val arrivals=NavigationArrivals.predict(stops,guidance.targetId,NavigationArrivals.remaining(guidance),now,ui.defaultService,ui.navigationForecast)
                                StopList(stops.filter{it.status=="pending"},{model.select(it.id)},active=guidance.targetId,
                                    modifier=Modifier.weight(1f),numberedStops=stops,liveArrivals=arrivals)
                            }else Spacer(Modifier.weight(1f))
                        }
                    }
                }else HomeTourSheet(stops,ui,sheetLevel,{sheetLevel=it},
                    onConfig={closeSearch();tourSettings=true;settingsOpen=true},onHistory={historyOpen=true},
                    onOptimize={if(ui.departure==null&&location.fresh()==null)recenter();model.optimize(location.fresh())},
                    onLaunch={if(location.fresh()==null)recenter();model.startNavigation(location.fresh())},
                    onArchive={archiveOpen=true},onSelect={closeSearch();model.select(it.id);map.center(it.point)},onMove=model::moveStopTo,
                    addressEntry={
                        InlineAddressSearch(model,ui,searchOpen,searchMode,{searchMode=it},searchFrance,{searchFrance=it},map::camera,::openSearch,::closeSearch,
                            resultHeight=(panelHeight-245.dp).coerceIn(65.dp,380.dp))
                    },searching=searchOpen)
            }
        }
    }
    if (ui.pending != null) {
        val p = ui.pending!!
        AlertDialog(onDismissRequest = model::cancelPoint, title = { Text(when(p.purpose){"departure"->"Définir le départ ?";"end"->"Définir l’arrivée ?";else->"Ajouter ce point ?"}) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(p.candidate.name,fontWeight=FontWeight.SemiBold)
                if(p.purpose=="stop"&&stops.any{it.status=="pending"&&LocalPlaces.same(Candidate(it.point,it.label),p.candidate)})
                    Text("Cette adresse est déjà dans la tournée. Ajouter un autre arrêt ?",color=MaterialTheme.colorScheme.error)
                if (p.loadingAddress) Text("Recherche de l’adresse…", style = MaterialTheme.typography.bodySmall)
                if(p.candidate.approximate)Text("Position indicative : à vérifier sur la carte.",color=MaterialTheme.colorScheme.error)
                Text(p.candidate.point.label(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } },
            confirmButton = { Button(onClick = model::confirmPoint, enabled = !ui.saving) { Text(if (ui.saving) "Ajout…" else if(p.purpose=="stop")"Ajouter à la tournée"else"Valider") } },
            dismissButton = { TextButton(onClick = model::cancelPoint, enabled = !ui.saving) { Text("Annuler") } })
    }
    ui.planningOrigin?.let{origin->
        AlertDialog(
            onDismissRequest=model::cancelPlanningOrigin,
            title={Text("Position de départ approximative")},
            text={Text("Précision GPS ±${origin.accuracy.toInt()} m. Tu peux préparer la tournée depuis cette position ou choisir un départ exact sur la carte. Pour le guidage, une meilleure précision sera nécessaire.")},
            confirmButton={Button(onClick=model::confirmPlanningOrigin){Text("Utiliser ce départ")}},
            dismissButton={TextButton(onClick={model.cancelPlanningOrigin();model.choosePoint("departure")}){Text("Choisir sur la carte")}}
        )
    }
    ui.optimizing?.let{RoutingAnimation(it,remaining,!ui.committing,model::cancelOptimization)}
    if(menuOpen)HentMenu(account,close={menuOpen=false},onAccount={menuOpen=false;accountOpen=true},onSettings={menuOpen=false;tourSettings=false;settingsOpen=true},
        onHistory={menuOpen=false;historyOpen=true},onStats={menuOpen=false;statsOpen=true},onNew={menuOpen=false;if(stops.isEmpty())openSearch() else archiveOpen=true},
        onAbout={menuOpen=false;infoOpen=true},onUpdate={menuOpen=false;if(BuildConfig.PLAY_BUILD){if(!NativeUpdates.openPlay(context)){updateMessage="Ouvre Google Play pour consulter les mises à jour.";updateOpen=true}}else{updateOpen=true;scope.launch{checkUpdate(false)}}})
    if(updateOpen){if(BuildConfig.PLAY_BUILD)AlertDialog(onDismissRequest={updateOpen=false},title={Text("Mise à jour")},text={Text(updateMessage)},confirmButton={TextButton(onClick={updateOpen=false}){Text("Fermer")}})else UpdatePanel(update,updateMessage,updateChecking,{scope.launch{checkUpdate(false)}},{updateOpen=false})}
    if(statsOpen)StatsPanel(history,close={statsOpen=false})
    jumpId?.let{id->
        val stop=stops.firstOrNull{it.id==id&&it.status=="pending"}
        if(stop!=null)AlertDialog(onDismissRequest={jumpId=null},title={Text("Aller maintenant ?")},text={Text(stop.label)},
            confirmButton={Button(onClick={jumpId=null;if(location.fresh()==null)recenter();model.goNow(id,location.fresh())}){Text(if(guidance!=null)"Aller maintenant"else"Lancer GPS")}},
            dismissButton={TextButton(onClick={jumpId=null}){Text("Annuler")}})
    }
    reuseId?.let{id->AlertDialog(onDismissRequest={reuseId=null},title={Text("Reprendre cette tournée ?")},
        text={Text(if(stops.isEmpty())"Les adresses seront copiées dans une nouvelle tournée. L’historique d’origine reste intact."else"La tournée en cours sera d’abord archivée, puis les adresses de la tournée choisie seront copiées. Rien ne sera supprimé.")},
        confirmButton={Button(onClick={reuseId=null;historyOpen=false;model.reuseArchive(id,archiveCurrent=stops.isNotEmpty());sheetLevel=1}){Text("Reprendre")}},
        dismissButton={TextButton(onClick={reuseId=null}){Text("Annuler")}})}
    if(accountOpen)AccountPanel(model,close={accountOpen=false},restart=restart,google=google)
    if(settingsOpen) SettingsPanel(ui,model,display,tourSettings,close={settingsOpen=false},pick={purpose->model.choosePoint(purpose);settingsOpen=false},
        archive={settingsOpen=false;archiveOpen=true},info={settingsOpen=false;infoOpen=true},appearance={settingsOpen=false;appearanceOpen=true},postal={settingsOpen=false;postalOpen=true},zones={settingsOpen=false;zoneOpen=true})
    if(postalOpen) PostalSectorPanel(ui.postcodeFilter,close={postalOpen=false},save={model.settings(ui.defaultService,it);postalOpen=false},palette=palette)
    if(zoneOpen) ZonePanel(ui.zones,close={zoneOpen=false},create={zoneOpen=false;model.startZone()},edit={zoneOpen=false;model.editZone(it)},move=model::reorderZone,remove=model::deleteZone)
    if(appearanceOpen) AppearancePanel(appearance,onTheme={model.appearance(it)},close={appearanceOpen=false;tourSettings=false;settingsOpen=true})
    if(historyOpen) HistoryPanel(history,close={historyOpen=false},canReuse=stops.isEmpty(),reuse={reuseId=it},palette=palette)
    if(archiveOpen) TourCloseDialog(stops,close={archiveOpen=false},confirm={archiveOpen=false;closeSearch();model.archive();sheetLevel=0})
    val editing=stops.firstOrNull{it.id==constraintId}
    if(editing!=null)ConstraintDialog(editing,model,close={constraintId=null})
    if (infoOpen) AlertDialog(onDismissRequest = { infoOpen = false },
        title = { Text("Hent Mat Native") },
        text = { Text(if(BuildConfig.PLAY_BUILD)"Hent Mat ${NativeUpdates.displayVersion(context)} · version de validation Play Store. Les sauvegardes V30 peuvent être restaurées depuis ton compte. Ne désinstalle pas ta version de test avant vérification."else"V30 RC17 : compte et paramètres repensés, logo du menu agrandi. Comptes et sauvegardes V30 indépendants, import V29.3 en lecture seule. Ne pas utiliser pour une tournée réelle avant validation.") },
        confirmButton = { TextButton(onClick = { infoOpen = false }) { Text("Fermer") } })
    if (deleteId != null) AlertDialog(onDismissRequest = { deleteId = null }, title = { Text("Supprimer cet arrêt ?") },
        text = { Text("Cet arrêt sera retiré de la tournée de test.") },
        confirmButton = { TextButton(onClick = { deleteId?.let(model::delete); deleteId = null }) { Text("Supprimer", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { deleteId = null }) { Text("Annuler") } })
    if(ui.completedTour&&stops.isNotEmpty()&&remaining==0)TourFinishedDialog(stops,account.firstName,review={model.closeCompletion();sheetLevel=2},archive={model.closeCompletion();model.archive();sheetLevel=1})
    if (ui.notice != null) AlertDialog(onDismissRequest = model::clearNotice, title = { Text("Hent Mat") },
        text = { Text(ui.notice.orEmpty()) }, confirmButton = { TextButton(onClick = model::clearNotice) { Text("OK") } })
}
@Composable
internal fun MapCredits(satellite:Boolean,modifier:Modifier=Modifier){
    var expanded by remember(satellite){mutableStateOf(true)}
    var dialog by remember{mutableStateOf(false)}
    val uri=LocalUriHandler.current
    LaunchedEffect(satellite){if(!satellite){kotlinx.coroutines.delay(5000);expanded=false}}
    Surface(onClick={dialog=true},modifier=modifier,shape=RoundedCornerShape(8.dp),color=MaterialTheme.colorScheme.surface.copy(alpha=.94f)){
        Text(if(satellite)"© IGN · Orthophotographies"else if(expanded)"© OpenFreeMap · © OpenMapTiles · © OpenStreetMap"else"ⓘ",Modifier.padding(horizontal=7.dp,vertical=4.dp),fontSize=if(expanded||satellite)9.sp else 15.sp)
    }
    if(dialog)AlertDialog(onDismissRequest={dialog=false},title={Text("Crédits cartographiques")},text={Column{
        if(satellite)Text("© IGN · Orthophotographies")
        else{
            TextButton(onClick={uri.openUri("https://openfreemap.org/")}){Text("OpenFreeMap")}
            TextButton(onClick={uri.openUri("https://openmaptiles.org/")}){Text("© OpenMapTiles")}
            TextButton(onClick={uri.openUri("https://www.openstreetmap.org/copyright")}){Text("© OpenStreetMap · licence ODbL")}
        }
    }},confirmButton={TextButton(onClick={dialog=false}){Text("Fermer")}})
}
@Composable
private fun MapButton(symbol: String, description: String, enabled: Boolean = true, onClick: () -> Unit,compact:Boolean=false) {
    FilledTonalButton(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(14.dp),
        modifier = Modifier.size(if(compact)44.dp else 49.dp).semantics { contentDescription = description },
        colors=ButtonDefaults.filledTonalButtonColors(containerColor=MaterialTheme.colorScheme.surface,contentColor=MaterialTheme.colorScheme.onSurface),
        elevation=ButtonDefaults.filledTonalButtonElevation(defaultElevation=2.dp),
        contentPadding = PaddingValues(0.dp)) { Text(symbol, fontSize = if(compact)21.sp else 24.sp) }
}
private fun stopDisplayColor(stop:StopEntity)=if(stop.status=="pending")Color(parseColor(stop.mapColor))else Color(0xFF818B93)
@Composable
private fun StopRow(index: Int, stop: StopEntity, onClick: () -> Unit) {
    Surface(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick),
        color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(12.dp)) {
        Row(Modifier.padding(horizontal=10.dp,vertical=7.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(stopDisplayColor(stop)), contentAlignment = Alignment.Center) {
                Text(index.toString(), color = Color.White, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)){
                Text(stop.label,maxLines=2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Medium)
                Text(when(stop.status){"delivered"->"Effectué";"absent"->"Absent";else->if(stop.kind=="pickup")"Ramasse" else when(stop.priority){"first"->"Premier";"last"->"Dernier";else->"Livraison"}},
                    style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", style = MaterialTheme.typography.titleLarge)
        }
    }
}
@Composable
private fun DetailPanel(stop:StopEntity,index:Int,model:PlannerViewModel,favorite:Boolean,close:()->Unit,remove:()->Unit,constraints:()->Unit,jump:()->Unit,
                        guidance:Guidance?,processing:Boolean){
    Box(Modifier.fillMaxWidth().height(22.dp),contentAlignment=Alignment.Center){
        Box(Modifier.size(42.dp,5.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outline))
    }
    Row(Modifier.fillMaxWidth().testTag("stop-header"),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(stopDisplayColor(stop)),contentAlignment=Alignment.Center){
            Text(index.toString(),color=Color.White,fontWeight=FontWeight.Bold)
        }
        Column(Modifier.weight(1f)){
            Text("Arrêt $index",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stop.label,fontWeight=FontWeight.Bold,fontSize=14.sp,maxLines=3,overflow=TextOverflow.Ellipsis)
        }
        TextButton(onClick={model.toggleFavorite(stop)},modifier=Modifier.width(38.dp).semantics{contentDescription=if(favorite)"Retirer des favoris"else"Ajouter aux favoris"},contentPadding=PaddingValues(0.dp)){
            Text(if(favorite)"★"else"☆",fontSize=24.sp)
        }
        HentIconButton("close","Fermer la fiche",close,modifier=Modifier.size(40.dp))
    }
    if(guidance!=null){
        Text(when{stop.status=="delivered"->"Effectué";stop.status=="absent"->"Absent";guidance.targetId==stop.id->"Destination actuelle";else->"Arrêt à traiter"},style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
        if(stop.status=="pending"){
            if(guidance.targetId!=stop.id)Button(onClick=jump,enabled=!processing,modifier=Modifier.fillMaxWidth().height(48.dp),shape=RoundedCornerShape(13.dp)){Text("➤ Aller maintenant")}
            else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                FilledTonalButton(onClick={model.select(null);model.mark("absent")},enabled=!processing,modifier=Modifier.weight(1f).height(48.dp)){Text("Absent")}
                Button(onClick={model.select(null);model.mark("delivered")},enabled=!processing,modifier=Modifier.weight(1.6f).height(48.dp)){Text(if(stop.kind=="pickup")"✓ Ramassé"else"✓ Effectué")}
            }
        }
        return
    }
    Surface(color=MaterialTheme.colorScheme.surfaceVariant,shape=RoundedCornerShape(13.dp)){
        Column(Modifier.padding(8.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                FilterChip(selected=stop.kind=="delivery",onClick={model.kind(stop.id,"delivery")},label={Text("Livraison")},modifier=Modifier.weight(1f),colors=FilterChipDefaults.filterChipColors(selectedContainerColor=MaterialTheme.colorScheme.primary,selectedLabelColor=MaterialTheme.colorScheme.onPrimary))
                FilterChip(selected=stop.kind=="pickup",onClick={model.kind(stop.id,"pickup")},label={Text("Ramasse")},modifier=Modifier.weight(1f),colors=FilterChipDefaults.filterChipColors(selectedContainerColor=MaterialTheme.colorScheme.primary,selectedLabelColor=MaterialTheme.colorScheme.onPrimary))
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                listOf("first" to "Premier","auto" to "Auto","last" to "Dernier").forEach{(key,label)->
                    FilterChip(selected=stop.priority==key,onClick={model.priority(stop.id,key)},label={Text(label)},modifier=Modifier.weight(1f),colors=FilterChipDefaults.filterChipColors(selectedContainerColor=MaterialTheme.colorScheme.primary,selectedLabelColor=MaterialTheme.colorScheme.onPrimary))
                }
            }
            HorizontalDivider(Modifier.padding(vertical=3.dp))
            ColorStrip(stop.color,if(stop.kind=="pickup"&&stop.color==PICKUP_COLOR)STOP_COLORS+PICKUP_COLOR else STOP_COLORS){model.color(stop.id,it)}
            Row(Modifier.fillMaxWidth().height(40.dp).clickable(onClick=constraints),verticalAlignment=Alignment.CenterVertically){
                Text("Horaires et durée",Modifier.weight(1f),fontWeight=FontWeight.SemiBold,fontSize=14.sp);HentGlyph("chevron",Modifier.size(19.dp))
            }
            if(stop.status=="pending"){
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().height(40.dp).clickable{model.putFirst(stop.id);close()},verticalAlignment=Alignment.CenterVertically){
                    Text("Mettre en premier",Modifier.weight(1f),fontWeight=FontWeight.SemiBold,fontSize=14.sp);HentGlyph("chevron",Modifier.size(19.dp))
                }
            }
        }
    }
    if(stop.status!="pending")TextButton(onClick={model.changeStopStatus(stop.id,"pending");close()},modifier=Modifier.fillMaxWidth()){Text("Rouvrir l’arrêt")}
    TextButton(onClick=remove,modifier=Modifier.fillMaxWidth().height(36.dp),contentPadding=PaddingValues(0.dp)){Text("Supprimer l’arrêt",color=MaterialTheme.colorScheme.error)}
}
@Composable
private fun InlineAddressSearch(model:PlannerViewModel,ui:PlannerUi,active:Boolean,mode:String,onMode:(String)->Unit,
                         extendZone:Boolean,onZone:(Boolean)->Unit,center:()->GeoPoint?,open:()->Unit,close:()->Unit,resultHeight:androidx.compose.ui.unit.Dp){
    var query by rememberSaveable{mutableStateOf("")}
    val focus=remember{FocusRequester()}
    val focusManager=LocalFocusManager.current
    val keyboard=LocalSoftwareKeyboardController.current
    LaunchedEffect(active,query,mode,extendZone){if(active)model.search(query,mode,center(),extendZone)}
    LaunchedEffect(active){if(active){kotlinx.coroutines.delay(80);runCatching{focus.requestFocus()}}else if(query.isNotEmpty())query=""}
    fun select(result:Candidate){
        if(ui.saving||ui.committing)return
        model.closeSearch();model.preview(result)
        val duplicate=model.stops.value.any{it.status=="pending"&&LocalPlaces.same(Candidate(it.point,it.label),result)}
        if(!result.approximate&&!duplicate)model.confirmPoint()
        query=""
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(5.dp)){
        OutlinedTextField(query,{query=it.take(160);if(!active)open()},placeholder={Text("Ajouter une adresse",fontSize=14.sp)},
            singleLine=true,modifier=Modifier.fillMaxWidth().testTag("inline-address").focusRequester(focus).onFocusChanged{if(it.isFocused&&!active)open()},
            enabled=!ui.committing,leadingIcon={HentGlyph("search",Modifier.size(21.dp))},
            trailingIcon={if(active)IconButton(onClick={query="";focusManager.clearFocus();keyboard?.hide();close()},modifier=Modifier.semantics{contentDescription="Fermer la recherche"}){HentGlyph("close")}},
            keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),shape=RoundedCornerShape(13.dp))
        if(active){
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(3.dp),
                    horizontalArrangement=Arrangement.spacedBy(3.dp)){
                    listOf("all" to "Tout","address" to "Adresses","poi" to "Professionnels").forEach{(key,label)->
                        Surface(onClick={onMode(key)},modifier=Modifier.weight(if(key=="poi")1.45f else 1f).height(36.dp),
                            shape=RoundedCornerShape(8.dp),color=if(mode==key)MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant){
                            Box(contentAlignment=Alignment.Center){Text(label,fontSize=12.sp,fontWeight=if(mode==key)FontWeight.Bold else FontWeight.Medium,maxLines=1)}
                        }
                    }
                }
                TextButton(onClick={onZone(!extendZone)},contentPadding=PaddingValues(horizontal=4.dp,vertical=0.dp),
                    modifier=Modifier.heightIn(min=37.dp)){
                    Text(if(extendZone)"France entière · Revenir à ma zone"else(if(ui.postcodeFilter.isBlank())"Bretagne"else"Mon secteur")+" · Étendre à toute la France",fontSize=12.sp)
                }
                if(ui.results.any{it.osmSource})Text("Sources locales : © OpenStreetMap · ODbL",fontSize=10.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                if(ui.searching)LinearProgressIndicator(Modifier.fillMaxWidth())
                ui.searchError?.let{Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)}
                if(!ui.searching&&ui.searchError==null&&query.length>=3&&ui.results.isEmpty())Text("Aucun résultat",style=MaterialTheme.typography.bodySmall)
                if(query.isBlank()&&ui.results.isNotEmpty())Text("Favoris et adresses habituelles",fontWeight=FontWeight.SemiBold,fontSize=13.sp)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max=resultHeight),verticalArrangement=Arrangement.spacedBy(5.dp)){
                    itemsIndexed(ui.results){_,result->
                        Surface(shape=RoundedCornerShape(11.dp),color=MaterialTheme.colorScheme.surfaceVariant){
                            Row(Modifier.fillMaxWidth().padding(horizontal=5.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
                                Row(Modifier.weight(1f).clickable{select(result)}.padding(7.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    Box(Modifier.size(31.dp).clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.surface),contentAlignment=Alignment.Center){
                                        Text(if(result.localLabel.startsWith("Favori"))"★"else if(result.isPro)"P"else"⌖",color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold)
                                    }
                                    Column(Modifier.weight(1f)){
                                        Text(result.name,fontWeight=FontWeight.SemiBold,fontSize=14.sp,maxLines=3,overflow=TextOverflow.Ellipsis)
                                        val subtitle=result.localLabel.ifBlank{if(result.isPro)"Professionnel"else"Adresse"}
                                        Text(subtitle+(if(result.approximate)" · Position indicative"else""),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                HentIconButton("plus","Ajouter ${result.name}",{select(result)},modifier=Modifier.size(40.dp),enabled=!ui.saving)
                            }
                        }
                    }
                }
                if(ui.results.isEmpty()&&query.isBlank())Text("Saisis une adresse ou le nom d’une entreprise.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

internal fun formatKm(meters:Double):String= String.format(Locale.FRANCE,"%.1f km",meters/1000)
internal fun formatDuration(seconds:Double):String {
    val min=ceil(seconds/60.0).toInt().coerceAtLeast(0)
    return if(min>=60)"${min/60} h ${(min%60).toString().padStart(2,'0')}" else "$min min"
}
internal fun formatClock(minute:Double):String{
    val m=minute.toInt().coerceAtLeast(0)%1440
    return String.format(Locale.FRANCE,"%02d:%02d",m/60,m%60)
}
@Composable
private fun GuidanceBanner(g:Guidance,muted:Boolean,toggleMute:()->Unit,palette:HentPalette,modifier:Modifier=Modifier){
    val p=g.progress
    val next=p?.next
    val cruise=p!=null&&p.toNext>600&&p.currentRoad.isNotBlank()
    Surface(modifier.fillMaxWidth(),color=Color(palette.command),contentColor=Color(palette.commandInk),shape=RoundedCornerShape(18.dp),shadowElevation=4.dp){
        Column(Modifier.padding(horizontal=12.dp,vertical=9.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                val symbol=when{
                    next?.type=="arrive"->"⚑"
                    next?.type?.contains("roundabout")==true||next?.type=="rotary"->"⟳"
                    next?.modifier=="uturn"->"↶"
                    next?.modifier?.contains("left")==true->"↰"
                    next?.modifier?.contains("right")==true->"↱"
                    else->"↑"
                }
                Text(if(cruise)"↑"else symbol,fontSize=38.sp,fontWeight=FontWeight.Bold)
                Column(Modifier.weight(1f)){
                    if(p!=null){
                        val distance=if(p.toNext<1000)"${(p.toNext/10).roundToInt()*10} m"else formatKm(p.toNext)
                        if(cruise){
                            Text("Sur ${p.currentRoad}",fontSize=22.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                            Text("$symbol Dans $distance · ${instruction(next)}",fontWeight=FontWeight.SemiBold,fontSize=14.sp,maxLines=2)
                        }else{
                            Text("$distance · ${instruction(next)}",fontSize=20.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                            val road=next?.road?.takeIf{it.isNotBlank()}?:p.currentRoad
                            if(road.isNotBlank())Text(road,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }else Text(g.message,fontWeight=FontWeight.SemiBold,fontSize=17.sp,maxLines=2)
                }
                TextButton(onClick=toggleMute,colors=ButtonDefaults.textButtonColors(contentColor=Color(palette.commandInk)),
                    modifier=Modifier.height(36.dp),contentPadding=PaddingValues(horizontal=4.dp,vertical=0.dp)){
                    Text(if(muted)"Son coupé"else"Son actif",fontSize=11.sp)
                }
            }
            if(g.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(!cruise&&p!=null&&p.currentRoad.isNotBlank()&&p.currentRoad!=next?.road)
                Text("Route actuelle : ${p.currentRoad}",fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
    }
}
@Composable
private fun NavigationPanel(g:Guidance,stops:List<StopEntity>,fix:GpsFix?,ui:PlannerUi,model:PlannerViewModel,nearArrival:Boolean,notificationsAllowed:Boolean,entranceReady:Boolean,add:()->Unit,optimize:()->Unit){
    val target=stops.firstOrNull{it.id==g.targetId}
    val remaining=stops.count{it.status=="pending"};val done=stops.size-remaining
    val p=g.progress;val r=g.route
    val seconds=NavigationArrivals.remaining(g)
    val arrival=seconds?.let{delay->java.time.LocalTime.now().plusSeconds(delay.toLong()).let{formatClock(it.hour*60.0+it.minute)}}
    Row(verticalAlignment=Alignment.CenterVertically){
        Text("$done / ${stops.size} arrêts traités",Modifier.weight(1f),style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.SemiBold)
        Text(if(stops.isEmpty())"0 %"else"${(done*100/stops.size)} %",fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary,fontSize=13.sp)
        if(ui.lastMark!=null)TextButton(onClick=model::undo,enabled=!ui.processing,modifier=Modifier.height(33.dp),contentPadding=PaddingValues(horizontal=5.dp)){Text("↶ Annuler",fontSize=12.sp)}
    }
    LinearProgressIndicator(progress={if(stops.isEmpty())0f else done.toFloat()/stops.size},modifier=Modifier.fillMaxWidth().padding(vertical=4.dp))
    Surface(color=MaterialTheme.colorScheme.surfaceVariant,shape=RoundedCornerShape(12.dp)){
        Row(Modifier.fillMaxWidth().padding(vertical=5.dp)){
            MetricCell("Temps estimé",seconds?.let(::formatDuration)?:"—",Modifier.weight(1f))
            MetricCell("Distance",p?.let{formatKm(it.remaining)}?:"—",Modifier.weight(1f))
            MetricCell("Arrivée",arrival?:"—",Modifier.weight(1f))
        }
    }
    if(r?.engine=="tomtom")Text(
        when{r.trafficDelaySeconds==null->"TomTom · trafic non renseigné";r.trafficDelaySeconds>0->"Trafic TomTom · +${formatDuration(r.trafficDelaySeconds.toDouble())} inclus";else->"Trafic TomTom · actualisé"},
        color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=10.sp)
    else if(r!=null)Text("IGN · TomTom : "+(r.relayState?.caption?:"non actif"),color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=10.sp)
    Spacer(Modifier.height(2.dp))
    Row(Modifier.fillMaxWidth().padding(vertical=2.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(11.dp)).background(target?.let{Color(parseColor(it.mapColor))}?:MaterialTheme.colorScheme.primary),contentAlignment=Alignment.Center){
            Text(if(g.isReturn)"↩"else (stops.indexOfFirst{it.id==g.targetId}+1).takeIf{it>0}?.toString()?:"—",color=Color.White,fontWeight=FontWeight.Bold,fontSize=20.sp)
        }
        Column(Modifier.weight(1f)){
            Text(if(g.isReturn)"Retour au point d’arrivée"else if(target?.kind=="pickup")"Prochaine ramasse"else"Prochain arrêt",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Text(g.returnDestination?.name?:target?.label?:"Actualisation…",fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
        }
    }
    if(nearArrival)Text("✓ Arrivée proche · vérifie l’adresse",color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.SemiBold,fontSize=12.sp)
    if(entranceReady)TextButton(onClick=model::rememberEntrance,enabled=ui.rememberedEntranceId!=g.targetId,
        modifier=Modifier.heightIn(min=36.dp),contentPadding=PaddingValues(horizontal=2.dp)){
        Text(if(ui.rememberedEntranceId==g.targetId)"✓ Entrée mémorisée"else"Mémoriser l’entrée ici",fontSize=12.sp)
    }
    if(!notificationsAllowed){
        val context=LocalContext.current
        TextButton(onClick={runCatching{context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,context.packageName))}},
            modifier=Modifier.heightIn(min=32.dp),contentPadding=PaddingValues(horizontal=2.dp)){Text("Activer les notifications GPS",fontSize=12.sp)}
    }
    if(!g.busy&&g.route==null)TextButton(onClick=model::retryNavigation){Text("Réessayer l’itinéraire")}
    if(!g.isReturn)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)){
        FilledTonalButton(onClick={model.mark("absent")},enabled=!ui.processing&&!ui.committing&&target!=null,modifier=Modifier.weight(1f).height(44.dp),shape=RoundedCornerShape(12.dp)){Text("Absent")}
        Button(onClick={model.mark("delivered")},enabled=!ui.processing&&!ui.committing&&target!=null,modifier=Modifier.weight(2f).height(44.dp),shape=RoundedCornerShape(12.dp)){Text(if(target?.kind=="pickup")"✓ Ramassé"else"✓ Livré")}
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(3.dp)){
        if(!g.isReturn){
            TextButton(onClick=add,modifier=Modifier.weight(1f),contentPadding=PaddingValues(horizontal=2.dp)){Text("+ Adresse",fontSize=12.sp)}
            TextButton(onClick=optimize,enabled=ui.optimizing==null,modifier=Modifier.weight(1.25f),contentPadding=PaddingValues(horizontal=2.dp)){Text("↻ Réoptimiser",fontSize=12.sp)}
        }
        TextButton(onClick=model::stopNavigation,modifier=Modifier.weight(1f),contentPadding=PaddingValues(horizontal=2.dp)){Text(if(g.isReturn)"Mettre le retour en pause"else"Quitter",fontSize=12.sp)}
    }
}
@Composable
private fun TourSettingRow(icon:String,label:String,value:String,onClick:()->Unit,modifier:Modifier=Modifier){
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role=Role.Button,onClick=onClick)
        .padding(horizontal=10.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment=Alignment.Center){HentGlyph(icon,Modifier.size(20.dp),MaterialTheme.colorScheme.primary)}
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
            Text(label,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value,style=MaterialTheme.typography.bodyMedium,fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
        }
        HentGlyph("chevron",Modifier.size(17.dp),MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable
private fun TourSettingsPanel(ui:PlannerUi,model:PlannerViewModel,display:DeliveryPrefs,close:()->Unit,pick:(String)->Unit,archive:()->Unit,postal:()->Unit,zones:()->Unit){
    var service by rememberSaveable{mutableStateOf(ui.defaultService.toString())}
    var codes by rememberSaveable{mutableStateOf(ui.postcodeFilter)}
    var expanded by rememberSaveable{mutableStateOf("")}
    var advanced by rememberSaveable{mutableStateOf(false)}
    var editCodes by rememberSaveable{mutableStateOf(false)}
    val duration=service.toIntOrNull()
    val valid=duration!=null&&duration in 0..180
    val codeCount=Regex("\\b\\d{5}\\b").findAll(codes).map{it.value}.distinct().count()
    fun toggle(key:String){expanded=if(expanded==key)""else key}
    // Preserve edited duration and sector when opening another tour tool.
    fun open(action:()->Unit){if(valid){if(duration!=ui.defaultService||codes!=ui.postcodeFilter)model.settings(duration!!,codes);action()}}
    MotionDialog(onDismissRequest=close){
        Surface(shape=RoundedCornerShape(24.dp),color=MaterialTheme.colorScheme.surface){
            Column(Modifier.fillMaxWidth().heightIn(max=600.dp).padding(horizontal=14.dp,vertical=12.dp),
                verticalArrangement=Arrangement.spacedBy(8.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text("Paramètres de la tournée",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                    HentIconButton("close","Fermer les paramètres",close)
                }
                Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()).testTag("tour-settings-scroll")){
                    TourSettingRow("route","Départ",ui.departure?.name?:"Ma position GPS",{toggle("departure")})
                    AnimatedVisibility(expanded=="departure"){
                        Row(Modifier.fillMaxWidth().padding(start=48.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                            TextButton(onClick={open{pick("departure")}},enabled=valid,contentPadding=PaddingValues(horizontal=6.dp)){Text("Choisir sur la carte",fontSize=12.sp)}
                            TextButton(onClick={if(ui.departure!=null)model.clearPoint("departure");expanded=""},contentPadding=PaddingValues(horizontal=6.dp)){Text("GPS",fontSize=12.sp)}
                        }
                    }
                    HorizontalDivider(color=MaterialTheme.colorScheme.outline.copy(alpha=.45f))
                    TourSettingRow("locate","Arrivée",ui.end?.name?:"Fin libre",{toggle("end")})
                    AnimatedVisibility(expanded=="end"){
                        Row(Modifier.fillMaxWidth().padding(start=48.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                            TextButton(onClick={open{pick("end")}},enabled=valid,contentPadding=PaddingValues(horizontal=6.dp)){Text("Choisir sur la carte",fontSize=12.sp)}
                            TextButton(onClick={if(ui.end!=null)model.clearPoint("end");expanded=""},contentPadding=PaddingValues(horizontal=6.dp)){Text("Fin libre",fontSize=12.sp)}
                        }
                    }
                    HorizontalDivider(color=MaterialTheme.colorScheme.outline.copy(alpha=.45f))
                    Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Box(Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(MaterialTheme.colorScheme.surfaceVariant),contentAlignment=Alignment.Center){
                            HentGlyph("clock",Modifier.size(20.dp),MaterialTheme.colorScheme.primary)
                        }
                        Column(Modifier.weight(1f)){
                            Text("Durée par arrêt",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${duration?:0} min",fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.bodyMedium)
                        }
                        Surface(onClick={service=((duration?:0)-1).coerceIn(0,180).toString()},enabled=(duration?:0)>0,
                            shape=RoundedCornerShape(10.dp),color=MaterialTheme.colorScheme.surfaceVariant,
                            modifier=Modifier.size(40.dp).semantics{contentDescription="Réduire la durée"}){
                            Box(contentAlignment=Alignment.Center){Text("−",fontSize=22.sp)}
                        }
                        Surface(onClick={service=((duration?:0)+1).coerceIn(0,180).toString()},enabled=(duration?:0)<180,
                            shape=RoundedCornerShape(10.dp),color=MaterialTheme.colorScheme.surfaceVariant,
                            modifier=Modifier.size(40.dp).semantics{contentDescription="Augmenter la durée"}){
                            Box(contentAlignment=Alignment.Center){HentGlyph("plus",Modifier.size(18.dp))}
                        }
                    }
                    HorizontalDivider(color=MaterialTheme.colorScheme.outline.copy(alpha=.45f))
                    TourSettingRow("overview","Zone de recherche",if(codeCount==0)"Bretagne entière"else"$codeCount codes postaux sélectionnés",
                        {open(postal)},Modifier.testTag("tour-sector"))
                    HorizontalDivider(color=MaterialTheme.colorScheme.outline.copy(alpha=.45f))
                    TourSettingRow("settings","Autres réglages",if(advanced)"Masquer les options"else"Couleurs, zones et archivage",{advanced=!advanced},
                        Modifier.testTag("tour-advanced"))
                    AnimatedVisibility(advanced){
                        Column(Modifier.padding(horizontal=10.dp,vertical=6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                            OutlinedTextField(service,{service=it.filter(Char::isDigit).take(3)},label={Text("Durée exacte (min)")},
                                keyboardOptions=KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Number),
                                singleLine=true,isError=!valid,modifier=Modifier.fillMaxWidth())
                            Text("Couleur des nouveaux arrêts",style=MaterialTheme.typography.labelMedium)
                            ColorStrip(display.defaultColor){model.display(display.copy(defaultColor=it))}
                            TextButton(onClick={editCodes=!editCodes},modifier=Modifier.fillMaxWidth()){Text(if(editCodes)"Masquer les codes"else"Voir ou modifier les codes")}
                            if(editCodes)OutlinedTextField(codes,{codes=it.take(25000)},label={Text("Codes postaux")},supportingText={Text("Vide : Bretagne")},maxLines=4,modifier=Modifier.fillMaxWidth())
                            TextButton(onClick={open(zones)},enabled=valid,modifier=Modifier.fillMaxWidth()){Text("Gérer les bulles d’optimisation")}
                            if(ui.zones.isNotEmpty()){
                                Text("${ui.zones.size} zone(s) de passage",style=MaterialTheme.typography.labelMedium)
                                Row{TextButton(onClick=model::removeLastZone){Text("Retirer la dernière")};TextButton(onClick=model::clearZones){Text("Effacer")}}
                            }
                            TextButton(onClick={open(archive)},enabled=valid,modifier=Modifier.fillMaxWidth()){Text("Archiver la tournée")}
                        }
                    }
                }
                Button(onClick={if(valid){if(duration!=ui.defaultService||codes!=ui.postcodeFilter)model.settings(duration!!,codes);close()}},
                    enabled=valid,modifier=Modifier.fillMaxWidth().height(46.dp)){Text("Appliquer")}
            }
        }
    }
}
@Composable
private fun SettingsPanel(ui:PlannerUi,model:PlannerViewModel,display:DeliveryPrefs,tourOnly:Boolean,close:()->Unit,pick:(String)->Unit,archive:()->Unit,info:()->Unit,appearance:()->Unit,postal:()->Unit,zones:()->Unit){
    if(tourOnly){
        TourSettingsPanel(ui,model,display,close,pick,archive,postal,zones)
        return
    }
    val context=LocalContext.current
    val currentTheme by model.appearance.collectAsStateWithLifecycle()
    var expanded by rememberSaveable{mutableStateOf("")}
    fun toggle(section:String){expanded=if(expanded==section)""else section}
    val labelOptions=listOf("auto" to "Automatique · au zoom","names" to "Adresses plus tôt","numbers-only" to "Hermines seules")
    val themeName=if(currentTheme=="auto")"Automatique"else HentPalette.entries.firstOrNull{it.key==currentTheme}?.title?:"Personnalisé"
    MotionDialog(onDismissRequest=close){
        Surface(shape=RoundedCornerShape(24.dp),color=MaterialTheme.colorScheme.surface){
            Column(Modifier.fillMaxWidth().heightIn(max=600.dp).padding(horizontal=14.dp,vertical=12.dp),
                verticalArrangement=Arrangement.spacedBy(8.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text("Paramètres",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                    HentIconButton("close","Fermer les paramètres",close)
                }
                Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()).testTag("app-settings-scroll")){
                    HentPreferenceRow("theme","Apparence et thèmes",themeName,appearance)
                    HentPreferenceDivider()
                    HentPreferenceRow("map","Carte",labelOptions.firstOrNull{it.first==display.labels}?.second.orEmpty(),
                        {toggle("map")},expanded=expanded=="map",modifier=Modifier.testTag("settings-map"))
                    AnimatedVisibility(expanded=="map"){
                        Column(Modifier.padding(horizontal=8.dp,vertical=4.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
                            HentPreferenceSwitch("Afficher les points traités",display.showProcessed,{model.display(display.copy(showProcessed=it))})
                            Text("Libellés des arrêts",Modifier.padding(start=8.dp,top=6.dp),style=MaterialTheme.typography.labelMedium,
                                color=MaterialTheme.colorScheme.onSurfaceVariant)
                            labelOptions.forEach{(key,label)->
                                Row(Modifier.fillMaxWidth().heightIn(min=44.dp).clip(RoundedCornerShape(10.dp))
                                    .clickable(role=Role.RadioButton){model.display(display.copy(labels=key))},
                                    verticalAlignment=Alignment.CenterVertically){
                                    RadioButton(selected=display.labels==key,onClick={model.display(display.copy(labels=key))})
                                    Text(label,style=MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                    HentPreferenceDivider()
                    HentPreferenceRow("route","Navigation",if(ui.muted)"Son coupé"else"Guidage vocal actif",
                        {toggle("navigation")},expanded=expanded=="navigation",modifier=Modifier.testTag("settings-navigation"))
                    AnimatedVisibility(expanded=="navigation"){
                        Column(Modifier.padding(horizontal=8.dp,vertical=4.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
                            HentPreferenceSwitch("Guidage vocal",!ui.muted,{model.toggleMute()})
                            HentPreferenceSwitch("Vue 2D par défaut",display.flat,{model.display(display.copy(flat=it))})
                            HentPreferenceSwitch("Limitations de vitesse (OSM)",display.speedLimit,{model.display(display.copy(speedLimit=it))})
                            Text("Si activé, un secteur approximatif est envoyé à OpenStreetMap pendant le guidage. Indication non garantie : respecte la signalisation.",
                                Modifier.padding(horizontal=8.dp,vertical=2.dp),style=MaterialTheme.typography.labelSmall,
                                color=MaterialTheme.colorScheme.onSurfaceVariant)
                            HentPreferenceSwitch("Mode arrivée",display.arrivalMode,{model.display(display.copy(arrivalMode=it))})
                        }
                    }
                    HentPreferenceDivider()
                    HentPreferenceRow("bell","Notifications GPS","Réglages Android",{
                        runCatching{context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,context.packageName))}
                    })
                    HentPreferenceDivider()
                    HentPreferenceRow("info","À propos de la Bêta",NativeUpdates.displayVersion(context),info)
                }
                Button(onClick=close,modifier=Modifier.fillMaxWidth().height(46.dp)){Text("Fermer")}
            }
        }
    }
}
private fun parseTime(value:String):Int?{
    if(!value.matches(Regex("([01]\\d|2[0-3]):[0-5]\\d")))return null
    return value.substring(0,2).toInt()*60+value.substring(3).toInt()
}
@Composable
private fun ConstraintDialog(stop:StopEntity,model:PlannerViewModel,close:()->Unit){
    var from by rememberSaveable(stop.id){mutableStateOf(stop.fromMinute?.let{formatClock(it.toDouble())}.orEmpty())}
    var to by rememberSaveable(stop.id){mutableStateOf(stop.toMinute?.let{formatClock(it.toDouble())}.orEmpty())}
    var service by rememberSaveable(stop.id){mutableStateOf(stop.serviceMinutes?.toString().orEmpty())}
    var lunch by rememberSaveable(stop.id){mutableStateOf(stop.lunchClosed)}
    val a=parseTime(from);val b=parseTime(to);val duration=service.toIntOrNull()
    val valid=(from.isBlank()||a!=null)&&(to.isBlank()||b!=null)&&(a==null||b==null||a<=b)&&(service.isBlank()||duration!=null&&duration in 0..180)
    AlertDialog(onDismissRequest=close,title={Text("Horaires et durée")},text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
        OutlinedTextField(from,{from=it.take(5)},label={Text("Pas avant (HH:mm)")},singleLine=true)
        OutlinedTextField(to,{to=it.take(5)},label={Text("Au plus tard (HH:mm)")},singleLine=true)
        OutlinedTextField(service,{service=it.filter(Char::isDigit).take(3)},label={Text("Durée sur place (min)")},singleLine=true)
        Row(verticalAlignment=Alignment.CenterVertically){Checkbox(lunch,{lunch=it});Text("Fermé de 12 h à 14 h")}
    }},confirmButton={Button(onClick={model.constraints(stop.id,a,b,duration,lunch);close()},enabled=valid){Text("Appliquer")}},dismissButton={TextButton(onClick=close){Text("Annuler")}})
}
@Composable
private fun AppearancePanel(selected:String,onTheme:(String)->Unit,close:()->Unit){
    MotionDialog(onDismissRequest=close){
        Surface(shape=RoundedCornerShape(24.dp),color=MaterialTheme.colorScheme.surface){
            Column(Modifier.fillMaxWidth().padding(16.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text("Apparence",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                Surface(Modifier.fillMaxWidth().clickable(role=Role.RadioButton){onTheme("auto")},
                    shape=RoundedCornerShape(14.dp),color=MaterialTheme.colorScheme.surfaceVariant){
                    Row(Modifier.padding(horizontal=9.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
                        RadioButton(selected=selected=="auto",onClick={onTheme("auto")})
                        Column{Text("Automatique",fontWeight=FontWeight.SemiBold);Text("Selon le téléphone",style=MaterialTheme.typography.labelSmall)}
                    }
                }
                HentPalette.entries.chunked(2).forEach{row->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)){
                        row.forEach{p->ThemePreview(p,selected==p.key,{onTheme(p.key)},Modifier.weight(1f))}
                        if(row.size==1)Spacer(Modifier.weight(1f))
                    }
                }
                Button(onClick=close,modifier=Modifier.fillMaxWidth()){Text("Terminé")}
            }
        }
    }
}
@Composable
private fun ThemePreview(p:HentPalette,selected:Boolean,onClick:()->Unit,modifier:Modifier=Modifier){
    val shape=RoundedCornerShape(13.dp)
    Column(modifier.clip(shape).background(Color(p.background))
        .border(if(selected)2.dp else 1.dp,if(selected)Color(p.accent)else Color(p.line),shape)
        .clickable(role=Role.RadioButton,onClick=onClick)
        .semantics{contentDescription=p.title+if(selected)", sélectionné"else""}
        .padding(9.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
        Row(verticalAlignment=Alignment.CenterVertically){
            Text(p.title,Modifier.weight(1f),style=MaterialTheme.typography.labelMedium,color=Color(p.ink),fontWeight=FontWeight.Bold,maxLines=1)
            if(selected)Text("✓",color=Color(p.accent),fontWeight=FontWeight.Bold)
        }
        Box(Modifier.fillMaxWidth().height(39.dp).clip(RoundedCornerShape(6.dp)).background(Color(parseColor(p.land)))){
            Box(Modifier.align(Alignment.Center).fillMaxWidth().height(6.dp).background(Color(parseColor(p.minor))))
            Box(Modifier.align(Alignment.Center).size(12.dp).clip(CircleShape).background(Color(p.accent)))
            Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(14.dp,9.dp).background(Color(parseColor(p.building))))
        }
        Box(Modifier.fillMaxWidth().height(18.dp).clip(RoundedCornerShape(6.dp)).background(Color(p.accent)),contentAlignment=Alignment.Center){
            Text("Itinéraire",fontSize=9.sp,color=Color(p.accentInk),fontWeight=FontWeight.Bold)
        }
    }
}

