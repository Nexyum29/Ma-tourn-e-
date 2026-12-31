package fr.matournee.alpha

import android.graphics.Color.parseColor
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    model: PlannerViewModel, map: PlannerMap, location: PlannerLocation, recenter: () -> Unit,restart:()->Unit,google:()->Unit
) {
    val account by model.accountUi.collectAsStateWithLifecycle()
    val appearance by model.appearance.collectAsStateWithLifecycle()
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
    var accountOpen by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var appearanceOpen by rememberSaveable { mutableStateOf(false) }
    var historyOpen by rememberSaveable { mutableStateOf(false) }
    var archiveOpen by rememberSaveable { mutableStateOf(false) }
    var constraintId by rememberSaveable { mutableStateOf<Long?>(null) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var infoOpen by rememberSaveable { mutableStateOf(false) }
    var deleteId by rememberSaveable { mutableStateOf<Long?>(null) }

    BackHandler(enabled = selected != null || expanded || guidance!=null || ui.picking!="stop" || ui.drawing!=null) {
        if(ui.drawing!=null)model.cancelZone() else if(guidance!=null)model.stopNavigation() else if(ui.picking!="stop")model.choosePoint("stop") else if (selected != null) model.select(null) else expanded = false
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.hent_logo), "Hent Mat", Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Hent Mat", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("V30 RC1", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { accountOpen = true },enabled=guidance==null&&ui.optimizing==null,modifier=Modifier.semantics{contentDescription="Mon compte"},contentPadding=PaddingValues(horizontal=6.dp)) { Text(if(account.email==null)"Compte"else"☁",fontSize=if(account.email==null)13.sp else 23.sp) }
                TextButton(onClick = { historyOpen = true },contentPadding=PaddingValues(horizontal=6.dp)) { Text("Historique") }
                MapButton("⚙","Paramètres",onClick={settingsOpen=true},compact=true)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(factory = { map.view }, modifier = Modifier.fillMaxSize(), update = {
                    map.setStops(stops, selected?.id)
                    map.setPreview(ui.pending?.candidate?.point)
                    map.setFix(fix,guidance)
                    map.setRoutes(ui.plan,guidance,ui.departure?.point,ui.end?.point)
                    map.setZones(ui.zones,ui.drawing)
                    map.followFix(fix,guidance)
                })
                if(guidance!=null) {
                    GuidanceBanner(guidance,ui.muted,model::toggleMute,palette,Modifier.align(Alignment.TopCenter).padding(10.dp))
                } else if(ui.drawing!=null) {
                    Surface(Modifier.align(Alignment.TopCenter).padding(10.dp),shape=RoundedCornerShape(15.dp),color=MaterialTheme.colorScheme.primaryContainer) {
                        Column(Modifier.padding(10.dp)){
                            Text("Zone ${ui.zones.size+1} · touche la carte",fontWeight=FontWeight.Bold)
                            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                                TextButton(onClick=model::undoVertex){Text("Retirer")}
                                TextButton(onClick=model::cancelZone){Text("Annuler")}
                                Button(onClick=model::finishZone,enabled=ui.drawing!!.size>=3){Text("Valider")}
                            }
                        }
                    }
                } else if(ui.picking!="stop") {
                    Surface(Modifier.align(Alignment.TopCenter).padding(10.dp),shape=RoundedCornerShape(15.dp),color=MaterialTheme.colorScheme.primaryContainer) {
                        Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text(if(ui.picking=="departure")"Appui long : point de départ" else "Appui long : point d’arrivée",Modifier.weight(1f))
                            TextButton(onClick={model.choosePoint("stop")}){Text("Annuler")}
                        }
                    }
                } else Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp, modifier = Modifier.align(Alignment.TopStart).padding(10.dp)) {
                    Text(gpsText, Modifier.padding(horizontal = 10.dp, vertical = 7.dp), style = MaterialTheme.typography.labelMedium)
                }
                Column(Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 54.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    if(guidance==null&&ui.drawing==null)MapButton("✎","Zone d’optimisation",enabled=ui.zones.size<12,onClick=model::startZone)
                    MapButton(if(satellite)"▧"else"▱","Vue satellite",onClick=map::toggleSatellite)
                    if(guidance!=null)MapButton(if(flat)"3D"else"2D","Inclinaison de la carte",onClick=map::toggleFlat)
                    MapButton("⛶", "Vue d’ensemble", enabled = stops.isNotEmpty(), onClick = { model.setFollow(false); map.overview() })
                    MapButton("⌖", "Ma position", onClick = recenter)
                }
                Surface(Modifier.align(Alignment.BottomCenter).padding(start = 36.dp, end = 36.dp, bottom = 5.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = .94f),
                    shape = RoundedCornerShape(5.dp)) {
                    Text(if(satellite)"© IGN · Orthophotographies"else"© OpenFreeMap · © OpenMapTiles · © OpenStreetMap", Modifier.padding(4.dp), fontSize = 9.sp)
                }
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
            Surface(shape = RoundedCornerShape(topStart = 25.dp, topEnd = 25.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 4.dp) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp)) {
                    Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom=7.dp).size(34.dp,4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outline))
                    if(guidance!=null){
                        NavigationPanel(guidance,stops,fix,ui,model,
                            add={model.choosePoint("stop");searchOpen=true},
                            optimize={if(location.fresh()==null)recenter();model.optimize(location.fresh(),true)})
                    } else if (selected != null) {
                        Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                            DetailPanel(selected, stops.indexOf(selected) + 1, model, ui.favorites.any{LocalPlaces.same(it,Candidate(selected.point,selected.label))},
                                close = { model.select(null) }, remove = { deleteId = selected.id }, constraints={constraintId=selected.id})
                        }
                    } else {
                        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = !expanded },
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Ma tournée", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text("${stops.size} arrêt${if (stops.size != 1) "s" else ""} · $remaining restant${if(remaining!=1)"s"else""}", color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                            Text(if (expanded) "⌄" else "⌃", Modifier.padding(10.dp), style = MaterialTheme.typography.titleLarge)
                        }
                        Spacer(Modifier.height(9.dp))
                        Button(onClick = { model.choosePoint("stop"); searchOpen = true }, enabled=!ui.committing, modifier = Modifier.fillMaxWidth().height(49.dp),
                            shape = RoundedCornerShape(15.dp)) {
                            Text("+  Ajouter une adresse", fontWeight = FontWeight.SemiBold)
                        }
                        if(ui.plan!=null){
                            val p=ui.plan!!
                            if(p.estimatedOrder)Text("Ordre estimé · horaires calculés sur la route IGN",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(Modifier.fillMaxWidth().padding(vertical=6.dp),horizontalArrangement=Arrangement.SpaceBetween){
                                Text(formatKm(p.route.distance),fontWeight=FontWeight.Bold)
                                Text(formatDuration(p.route.seconds),fontWeight=FontWeight.Bold)
                                Text("Fin ${formatClock(p.schedule.end)}",fontWeight=FontWeight.Bold)
                            }
                            if(p.schedule.lateCount>0)Text("${p.schedule.lateCount} contrainte(s) horaire(s) non respectée(s)",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
                        }
                        if(remaining>0){
                            Row(Modifier.fillMaxWidth().padding(top=7.dp),horizontalArrangement=Arrangement.spacedBy(7.dp)){
                                FilledTonalButton(onClick={if(ui.departure==null&&location.fresh()==null)recenter();model.optimize(location.fresh())},enabled=ui.optimizing==null,modifier=Modifier.weight(1f)){Text(if(ui.plan==null)"Optimiser"else"Réoptimiser")}
                                Button(onClick={model.startNavigation(location.fresh())},enabled=ui.optimizing==null,modifier=Modifier.weight(1f)){Text("Lancer GPS")}
                            }
                        } else if(stops.isNotEmpty())Button(onClick={archiveOpen=true},modifier=Modifier.fillMaxWidth().padding(top=6.dp)){Text("Archiver la tournée")}
                        AnimatedVisibility(expanded) {
                            if (stops.isEmpty()) {
                                Text("Appui long sur la carte ou recherche une adresse.", Modifier.padding(vertical = 18.dp),
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 216.dp).padding(top = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    itemsIndexed(stops, key = { _, stop -> stop.id }) { index, stop ->
                                        StopRow(index + 1, stop) { model.select(stop.id) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (ui.pending != null) {
        val p = ui.pending!!
        AlertDialog(onDismissRequest = model::cancelPoint, title = { Text(when(p.purpose){"departure"->"Définir le départ ?";"end"->"Définir l’arrivée ?";else->"Ajouter ce point ?"}) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(p.candidate.name, fontWeight = FontWeight.SemiBold)
                if (p.loadingAddress) Text("Recherche de l’adresse…", style = MaterialTheme.typography.bodySmall)
                if(p.candidate.approximate)Text("Position indicative : à vérifier sur la carte.",color=MaterialTheme.colorScheme.error)
                Text(p.candidate.point.label(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } },
            confirmButton = { Button(onClick = model::confirmPoint, enabled = !ui.saving) { Text(if (ui.saving) "Ajout…" else if(p.purpose=="stop")"Ajouter à la tournée"else"Valider") } },
            dismissButton = { TextButton(onClick = model::cancelPoint, enabled = !ui.saving) { Text("Annuler") } })
    }
    if (searchOpen) SearchDialog(model, ui, center = map::camera, close = { searchOpen = false; model.closeSearch() },
        select = { result -> searchOpen = false; model.closeSearch(); map.center(result.point); model.preview(result) })
    ui.planningOrigin?.let{origin->
        AlertDialog(
            onDismissRequest=model::cancelPlanningOrigin,
            title={Text("Position de départ approximative")},
            text={Text("Précision GPS ±${origin.accuracy.toInt()} m. Tu peux préparer la tournée depuis cette position ou choisir un départ exact sur la carte. Pour le guidage, une meilleure précision sera nécessaire.")},
            confirmButton={Button(onClick=model::confirmPlanningOrigin){Text("Utiliser ce départ")}},
            dismissButton={TextButton(onClick={model.cancelPlanningOrigin();model.choosePoint("departure")}){Text("Choisir sur la carte")}}
        )
    }
    if (ui.optimizing!=null) AlertDialog(onDismissRequest={if(!ui.committing)model.cancelOptimization()},
        title={Text("Préparation de la tournée")},text={Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
            CircularProgressIndicator(Modifier.size(82.dp),strokeWidth=7.dp)
            Text(ui.optimizing.orEmpty(),fontWeight=FontWeight.Medium)
            Text("$remaining arrêts",style=MaterialTheme.typography.bodySmall)
        }},confirmButton={TextButton(onClick=model::cancelOptimization,enabled=!ui.committing){Text("Annuler")}})
    if(accountOpen)AccountPanel(model,close={accountOpen=false},restart=restart,google=google)
    if(settingsOpen) SettingsPanel(ui,model,close={settingsOpen=false},pick={purpose->model.choosePoint(purpose);settingsOpen=false},
        archive={settingsOpen=false;archiveOpen=true},info={settingsOpen=false;infoOpen=true},appearance={settingsOpen=false;appearanceOpen=true})
    if(appearanceOpen) AppearancePanel(appearance,onTheme={model.appearance(it)},close={appearanceOpen=false})
    if(historyOpen) HistoryPanel(history,close={historyOpen=false})
    if(archiveOpen)AlertDialog(onDismissRequest={archiveOpen=false},title={Text("Archiver la tournée ?")},
        text={Text("La tournée sera conservée dans l’historique local, y compris les arrêts non traités.")},
        confirmButton={Button(onClick={archiveOpen=false;model.archive()}){Text("Archiver")}},
        dismissButton={TextButton(onClick={archiveOpen=false}){Text("Annuler")}})
    val editing=stops.firstOrNull{it.id==constraintId}
    if(editing!=null)ConstraintDialog(editing,model,close={constraintId=null})
    if (infoOpen) AlertDialog(onDismissRequest = { infoOpen = false },
        title = { Text("Hent Mat Native") },
        text = { Text("V30 RC1 : thèmes Hent Mat, recherche IGN renforcée, guidage routier IGN et ordre estimé vérifié sur route, notification et GPS de navigation en arrière-plan. Comptes et sauvegardes V30 indépendants, import V29.3 en lecture seule. Ne pas utiliser pour une tournée réelle avant validation.") },
        confirmButton = { TextButton(onClick = { infoOpen = false }) { Text("Fermer") } })
    if (deleteId != null) AlertDialog(onDismissRequest = { deleteId = null }, title = { Text("Supprimer cet arrêt ?") },
        text = { Text("Cet arrêt sera retiré de la tournée de test.") },
        confirmButton = { TextButton(onClick = { deleteId?.let(model::delete); deleteId = null }) { Text("Supprimer", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { deleteId = null }) { Text("Annuler") } })
    if (ui.notice != null) AlertDialog(onDismissRequest = model::clearNotice, title = { Text("Hent Mat") },
        text = { Text(ui.notice.orEmpty()) }, confirmButton = { TextButton(onClick = model::clearNotice) { Text("OK") } })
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
private fun DetailPanel(stop: StopEntity, index: Int, model: PlannerViewModel, favorite:Boolean, close: () -> Unit, remove: () -> Unit,constraints:()->Unit) {
    // All field updates are direct, targeted Room writes; there is no save button.
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Fiche de l’arrêt", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        TextButton(onClick = {model.toggleFavorite(stop)}) { Text(if(favorite)"★ Favori"else"☆ Favori") }
        TextButton(onClick = close) { Text("Fermer") }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(stopDisplayColor(stop)), contentAlignment = Alignment.Center) {
            Text(index.toString(), color = Color.White, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(8.dp))
        Text(stop.label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = stop.kind == "delivery", onClick = { model.kind(stop.id, "delivery") }, label = { Text("Livraison") }, modifier = Modifier.weight(1f))
        FilterChip(selected = stop.kind == "pickup", onClick = { model.kind(stop.id, "pickup") }, label = { Text("Ramasse") }, modifier = Modifier.weight(1f))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        listOf("first" to "Premier", "auto" to "Auto", "last" to "Dernier").forEach { (key, label) ->
            FilterChip(selected = stop.priority == key, onClick = { model.priority(stop.id, key) }, label = { Text(label) }, modifier = Modifier.weight(1f))
        }
    }
    if (stop.kind == "delivery") {
        STOP_COLORS.chunked(6).forEach { colors ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                colors.forEach { color ->
                    val chosen = stop.color == color
                    val names = listOf("Bleu","Vert","Orange","Violet","Rouge","Sarcelle","Gris","Rose","Indigo","Brun","Olive","Cyan")
                    val name = names[STOP_COLORS.indexOf(color)]
                    Box(Modifier.size(39.dp).clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(if (chosen) 2.dp else 0.dp, if (chosen) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(9.dp))
                        .semantics { contentDescription = name + if (chosen) ", sélectionnée" else "" }
                        .clickable(role = Role.Button) { model.color(stop.id, color) }, contentAlignment = Alignment.Center) {
                        Box(Modifier.size(24.dp).clip(RoundedCornerShape(6.dp)).background(Color(parseColor(color))), contentAlignment = Alignment.Center) {
                            if (chosen) Text("✓", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    } else {
        Text("Couleur ramasse : dorée", Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    FilledTonalButton(onClick=constraints,modifier=Modifier.fillMaxWidth()){Text("Horaires et durée  ›")}
    if(stop.status=="pending"){
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            OutlinedButton(onClick={model.moveStop(stop.id,-1)},modifier=Modifier.weight(1f)){Text("↑ Monter")}
            OutlinedButton(onClick={model.moveStop(stop.id,1)},modifier=Modifier.weight(1f)){Text("↓ Descendre")}
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            FilledTonalButton(onClick={model.changeStopStatus(stop.id,"absent");close()},modifier=Modifier.weight(1f)){Text("Absent")}
            Button(onClick={model.changeStopStatus(stop.id,"delivered");close()},modifier=Modifier.weight(1f)){Text("✓ Effectué")}
        }
    }else Button(onClick={model.changeStopStatus(stop.id,"pending");close()},modifier=Modifier.fillMaxWidth()){Text("Rouvrir l’arrêt")}

    TextButton(onClick = remove, modifier = Modifier.fillMaxWidth()) { Text("Supprimer l’arrêt", color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun SearchDialog(model: PlannerViewModel, ui: PlannerUi, center: () -> GeoPoint?, close: () -> Unit, select: (Candidate) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableStateOf("all") }
    var extendZone by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(query, mode, extendZone) { model.search(query, mode, center(),extendZone) }
    Dialog(onDismissRequest = close) {
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Ajouter des arrêts", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    TextButton(onClick = close) { Text("×") }
                }
                OutlinedTextField(value = query, onValueChange = { query = it.take(160) }, label = { Text("Adresse ou professionnel") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = mode=="all", onClick = { mode="all" }, label = { Text("Tout") })
                    FilterChip(selected = mode=="address", onClick = { mode="address" }, label = { Text("Adresses") })
                    FilterChip(selected = mode=="poi", onClick = { mode="poi" }, label = { Text("Pros") })
                }
                if(ui.postcodeFilter.isNotBlank()){
                    TextButton(onClick={extendZone=!extendZone},contentPadding=PaddingValues(horizontal=4.dp)){
                        Text(if(extendZone)"France entière · Revenir à ma zone"else"Zone limitée · Étendre à toute la France")
                    }
                }
                if (ui.searching) LinearProgressIndicator(Modifier.fillMaxWidth())
                ui.searchError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (!ui.searching && ui.searchError == null && query.length >= 3 && ui.results.isEmpty()) Text("Aucun résultat")
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 285.dp)) {
                    itemsIndexed(ui.results) { _, result ->
                        Surface(Modifier.fillMaxWidth().clickable(role = Role.Button) { select(result) }, color = MaterialTheme.colorScheme.surface) {
                            Column(Modifier.padding(vertical=12.dp)){
                                Text(result.name, style = MaterialTheme.typography.bodyMedium)
                                if(result.localLabel.isNotEmpty())Text(result.localLabel,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary)
                                else if(result.isPro||result.approximate)Text((if(result.isPro)"Professionnel"else"Adresse")+(if(result.approximate)" · position indicative"else""),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    }
                }
            }
        }
    }
}

private fun formatKm(meters:Double):String= String.format(Locale.FRANCE,"%.1f km",meters/1000)
private fun formatDuration(seconds:Double):String {
    val min=ceil(seconds/60.0).toInt().coerceAtLeast(0)
    return if(min>=60)"${min/60} h ${(min%60).toString().padStart(2,'0')}" else "$min min"
}
private fun formatClock(minute:Double):String{
    val m=minute.toInt().coerceAtLeast(0)%1440
    return String.format(Locale.FRANCE,"%02d:%02d",m/60,m%60)
}
@Composable
private fun GuidanceBanner(g:Guidance,muted:Boolean,toggleMute:()->Unit,palette:HentPalette,modifier:Modifier=Modifier){
    Surface(modifier.fillMaxWidth(),color=Color(palette.command),contentColor=Color(palette.commandInk),shape=RoundedCornerShape(18.dp),shadowElevation=4.dp){
        Column(Modifier.padding(13.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
            val p=g.progress
            if(g.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(p!=null){
                Text(if(p.toNext<1000)"${(p.toNext/10).roundToInt()*10} m"else formatKm(p.toNext),fontSize=28.sp,fontWeight=FontWeight.Bold)
                Text(instruction(p.next),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                p.next?.road?.takeIf{it.isNotBlank()}?.let{Text(it,style=MaterialTheme.typography.bodyMedium)}
            }else Text(g.message,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
            Row(verticalAlignment=Alignment.CenterVertically){Text("Carte native · ${g.message}",Modifier.weight(1f),style=MaterialTheme.typography.labelSmall)
                TextButton(onClick=toggleMute,colors=ButtonDefaults.textButtonColors(contentColor=Color(palette.commandInk))){Text(if(muted)"Son coupé"else"Son actif")}}
        }
    }
}
@Composable
private fun NavigationPanel(g:Guidance,stops:List<StopEntity>,fix:GpsFix?,ui:PlannerUi,model:PlannerViewModel,add:()->Unit,optimize:()->Unit){
    val target=stops.firstOrNull{it.id==g.targetId}
    val remaining=stops.count{it.status=="pending"}
    val delivered=stops.count{it.status=="delivered"};val absent=stops.count{it.status=="absent"}
    val p=g.progress;val r=g.route
    Text("$delivered effectués · $remaining restants · $absent absents",style=MaterialTheme.typography.labelMedium)
    LinearProgressIndicator(progress={if(stops.isEmpty())0f else (stops.size-remaining).toFloat()/stops.size},modifier=Modifier.fillMaxWidth().padding(vertical=6.dp))
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
        Text(fix?.speed?.let{"${(it*3.6).roundToInt()} km/h"}?:"— km/h",fontWeight=FontWeight.Bold)
        Text(p?.let{formatKm(it.remaining)}?:"— km",fontWeight=FontWeight.Bold)
        Text(if(p!=null&&r!=null&&r.distance>0)formatDuration(r.seconds*(p.remaining/r.distance).coerceIn(0.0,1.0))else"— min",fontWeight=FontWeight.Bold)
    }
    Text("PROCHAIN ARRÊT",style=MaterialTheme.typography.labelSmall,modifier=Modifier.padding(top=6.dp))
    Text(target?.label?:"Actualisation…",fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
    if(g.routes.size>1) Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
        g.routes.forEachIndexed{i,r2->
            val delta=((r2.seconds-g.routes.first().seconds)/60).roundToInt()
            FilterChip(selected=g.selected==i,onClick={model.selectAlternative(i)},label={Text(if(i==0)"Rapide"else if(delta>=0)"+$delta min"else"$delta min")})
        }
    } else if(!g.busy&&g.route==null)TextButton(onClick=model::retryNavigation){Text("Réessayer l’itinéraire")}
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        FilledTonalButton(onClick={model.mark("absent")},enabled=!ui.processing&&!ui.committing&&target!=null,modifier=Modifier.weight(1f)){Text("Absent")}
        Button(onClick={model.mark("delivered")},enabled=!ui.processing&&!ui.committing&&target!=null,modifier=Modifier.weight(2f)){Text("✓ Effectué")}
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
        TextButton(onClick=add,modifier=Modifier.weight(1f)){Text("+ Adresse")}
        TextButton(onClick=optimize,enabled=ui.optimizing==null,modifier=Modifier.weight(1.25f)){Text("Réoptimiser")}
        TextButton(onClick=model::stopNavigation,modifier=Modifier.weight(1f)){Text("Quitter")}
    }
    if(ui.lastMark!=null)TextButton(onClick=model::undo,enabled=!ui.processing,modifier=Modifier.fillMaxWidth()){Text("Annuler le dernier statut")}
}
@Composable
private fun SettingsPanel(ui:PlannerUi,model:PlannerViewModel,close:()->Unit,pick:(String)->Unit,archive:()->Unit,info:()->Unit,appearance:()->Unit){
    var service by rememberSaveable{mutableStateOf(ui.defaultService.toString())}
    var codes by rememberSaveable{mutableStateOf(ui.postcodeFilter)}
    Dialog(onDismissRequest=close){
        Surface(shape=RoundedCornerShape(22.dp)){
            Column(Modifier.padding(17.dp).heightIn(max=530.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("Paramètres",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                FilledTonalButton(onClick=appearance,modifier=Modifier.fillMaxWidth()){Text("Apparence et thèmes  ›")}
                Text("Départ",fontWeight=FontWeight.SemiBold)
                Text(ui.departure?.name?:"Ma position GPS",maxLines=2,overflow=TextOverflow.Ellipsis)
                Row{TextButton(onClick={pick("departure")}){Text("Choisir sur la carte")};TextButton(onClick={model.clearPoint("departure")}){Text("GPS")}}
                Text("Arrivée",fontWeight=FontWeight.SemiBold)
                Text(ui.end?.name?:"Fin libre",maxLines=2,overflow=TextOverflow.Ellipsis)
                Row{TextButton(onClick={pick("end")}){Text("Choisir sur la carte")};TextButton(onClick={model.clearPoint("end")}){Text("Fin libre")}}
                OutlinedTextField(value=service,onValueChange={service=it.filter(Char::isDigit).take(3)},label={Text("Durée par défaut (min)")},singleLine=true)
                OutlinedTextField(value=codes,onValueChange={codes=it.take(1200)},label={Text("Codes postaux (facultatif)")},supportingText={Text("Ex. 29600, 29410")},maxLines=2)
                Button(onClick={model.settings(service.toIntOrNull()?:2,codes);close()},enabled=(service.toIntOrNull()?:-1) in 0..180,modifier=Modifier.fillMaxWidth()){Text("Appliquer")}
                if(ui.zones.isNotEmpty()){
                    Text("${ui.zones.size} zone(s) de passage",fontWeight=FontWeight.SemiBold)
                    Row{TextButton(onClick=model::removeLastZone){Text("Retirer la dernière")};TextButton(onClick=model::clearZones){Text("Effacer")}}
                }
                TextButton(onClick=archive,modifier=Modifier.fillMaxWidth()){Text("Archiver la tournée")}
                TextButton(onClick=info,modifier=Modifier.fillMaxWidth()){Text("À propos de la Bêta")}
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
private fun HistoryPanel(history:List<TourArchive>,close:()->Unit){
    var selected by rememberSaveable{mutableStateOf<Long?>(null)}
    val detail=history.firstOrNull{it.id==selected}
    Dialog(onDismissRequest=close){
        Surface(shape=RoundedCornerShape(22.dp)){
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("Historique local",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                if(history.isEmpty())Text("Aucune tournée archivée")
                if(detail==null){
                    LazyColumn(Modifier.heightIn(max=350.dp)){
                        itemsIndexed(history,key={_,h->h.id}){_,h->
                            Column(Modifier.fillMaxWidth().clickable{selected=h.id}.padding(vertical=12.dp)){
                                Text(SimpleDateFormat("dd MMM yyyy · HH:mm",Locale.FRANCE).format(Date(h.createdAt)),fontWeight=FontWeight.Bold)
                                Text("${h.delivered} effectués · ${h.absent} absents · ${h.remaining} restants")
                            };HorizontalDivider()
                        }
                    }
                }else{
                    val rows=remember(detail.id){runCatching{val a=org.json.JSONArray(detail.details);(0 until a.length()).map{a.getJSONObject(it)}}.getOrDefault(emptyList())}
                    LazyColumn(Modifier.heightIn(max=360.dp)){itemsIndexed(rows){_,row->Text(row.optString("label")+" · "+when(row.optString("status")){"delivered"->"Effectué";"absent"->"Absent";else->"Non traité"},Modifier.padding(vertical=8.dp));HorizontalDivider()}}
                    TextButton(onClick={selected=null}){Text("Retour")}
                }
                TextButton(onClick=close,modifier=Modifier.fillMaxWidth()){Text("Fermer")}
            }
        }
    }
}

@Composable
private fun AppearancePanel(selected:String,onTheme:(String)->Unit,close:()->Unit){
    Dialog(onDismissRequest=close){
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
