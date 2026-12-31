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

private val Light = lightColorScheme(
    primary = Color(0xFF008753), onPrimary = Color.White, primaryContainer = Color(0xFFDCEEE4),
    onPrimaryContainer = Color(0xFF103C2D), background = Color(0xFFF5F9F6),
    surface = Color(0xFFF5F9F6), onSurface = Color(0xFF11392D),
    surfaceVariant = Color(0xFFE5EEE8), onSurfaceVariant = Color(0xFF58766B),
    outline = Color(0xFFD4E3D9), error = Color(0xFFAF3735)
)
private val Dark = darkColorScheme(
    primary = Color(0xFF7BDCB0), onPrimary = Color(0xFF003821), primaryContainer = Color(0xFF1E4F3B),
    onPrimaryContainer = Color(0xFFC9F2DE), background = Color(0xFF10251D),
    surface = Color(0xFF152C23), onSurface = Color(0xFFE0F0E7),
    surfaceVariant = Color(0xFF233F32), onSurfaceVariant = Color(0xFFABC7B8),
    outline = Color(0xFF38564A), error = Color(0xFFFFB4AB)
)
@Composable
internal fun HentTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}

@Composable
internal fun PlannerScreen(
    model: PlannerViewModel, map: PlannerMap, location: PlannerLocation, recenter: () -> Unit
) {
    val stops by model.stops.collectAsStateWithLifecycle()
    val ui by model.ui.collectAsStateWithLifecycle()
    val status by map.status.collectAsStateWithLifecycle()
    val fix by location.fix.collectAsStateWithLifecycle()
    val gpsText by location.message.collectAsStateWithLifecycle()
    val selected = stops.firstOrNull { it.id == ui.selectedId }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var infoOpen by rememberSaveable { mutableStateOf(false) }
    var deleteId by rememberSaveable { mutableStateOf<Long?>(null) }

    BackHandler(enabled = selected != null || expanded) {
        if (selected != null) model.select(null) else expanded = false
    }
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.hent_logo), "Hent Mat", Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Hent Mat", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("V30 Alpha 1 · test indépendant", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { infoOpen = true }) { Text("À propos") }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(factory = { map.view }, modifier = Modifier.fillMaxSize(), update = {
                    map.setStops(stops, selected?.id)
                    map.setPreview(ui.pending?.candidate?.point)
                    map.setFix(fix)
                })
                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp, modifier = Modifier.align(Alignment.TopStart).padding(10.dp)) {
                    Text(gpsText, Modifier.padding(horizontal = 10.dp, vertical = 7.dp), style = MaterialTheme.typography.labelMedium)
                }
                Column(Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 54.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    MapButton("⛶", "Vue d’ensemble", enabled = stops.isNotEmpty(), onClick = map::overview)
                    MapButton("⌖", "Ma position", onClick = recenter)
                }
                Surface(Modifier.align(Alignment.BottomCenter).padding(start = 36.dp, end = 36.dp, bottom = 5.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = .94f),
                    shape = RoundedCornerShape(5.dp)) {
                    Text("© OpenFreeMap · © OpenMapTiles · © OpenStreetMap", Modifier.padding(4.dp), fontSize = 9.sp)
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
                    if (selected != null) {
                        Column(Modifier.heightIn(max = 330.dp).verticalScroll(rememberScrollState())) {
                            DetailPanel(selected, stops.indexOf(selected) + 1, model,
                                close = { model.select(null) }, remove = { deleteId = selected.id })
                        }
                    } else {
                        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = !expanded },
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Ma tournée", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text("${stops.size} arrêt${if (stops.size != 1) "s" else ""}", color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                            Text(if (expanded) "⌄" else "⌃", Modifier.padding(10.dp), style = MaterialTheme.typography.titleLarge)
                        }
                        Spacer(Modifier.height(9.dp))
                        Button(onClick = { searchOpen = true }, modifier = Modifier.fillMaxWidth().height(52.dp),
                            shape = RoundedCornerShape(15.dp)) {
                            Text("+  Ajouter une adresse", fontWeight = FontWeight.SemiBold)
                        }
                        AnimatedVisibility(expanded) {
                            if (stops.isEmpty()) {
                                Text("Appui long sur la carte ou recherche une adresse.", Modifier.padding(vertical = 18.dp),
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 210.dp).padding(top = 8.dp),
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
        AlertDialog(onDismissRequest = model::cancelPoint, title = { Text("Ajouter ce point ?") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(p.candidate.name, fontWeight = FontWeight.SemiBold)
                if (p.loadingAddress) Text("Recherche de l’adresse…", style = MaterialTheme.typography.bodySmall)
                Text(p.candidate.point.label(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } },
            confirmButton = { Button(onClick = model::confirmPoint, enabled = !ui.saving) { Text(if (ui.saving) "Ajout…" else "Ajouter à la tournée") } },
            dismissButton = { TextButton(onClick = model::cancelPoint, enabled = !ui.saving) { Text("Annuler") } })
    }
    if (searchOpen) SearchDialog(model, ui, center = map::camera, close = { searchOpen = false; model.closeSearch() },
        select = { result -> searchOpen = false; model.closeSearch(); map.center(result.point); model.preview(result) })
    if (infoOpen) AlertDialog(onDismissRequest = { infoOpen = false },
        title = { Text("Hent Mat Native") },
        text = { Text("Alpha 1 : carte et préparation de tournée natives. Les arrêts de test sont stockés uniquement dans cette application. Les comptes, la synchronisation, l’optimisation et la navigation restent dans Hent Mat V29.3.") },
        confirmButton = { TextButton(onClick = { infoOpen = false }) { Text("Fermer") } })
    if (deleteId != null) AlertDialog(onDismissRequest = { deleteId = null }, title = { Text("Supprimer cet arrêt ?") },
        text = { Text("Cet arrêt sera retiré de la tournée de test.") },
        confirmButton = { TextButton(onClick = { deleteId?.let(model::delete); deleteId = null }) { Text("Supprimer", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { deleteId = null }) { Text("Annuler") } })
    if (ui.notice != null) AlertDialog(onDismissRequest = model::clearNotice, title = { Text("Hent Mat") },
        text = { Text(ui.notice.orEmpty()) }, confirmButton = { TextButton(onClick = model::clearNotice) { Text("OK") } })
}
@Composable
private fun MapButton(symbol: String, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(17.dp),
        modifier = Modifier.size(52.dp).semantics { contentDescription = description },
        contentPadding = PaddingValues(0.dp)) { Text(symbol, fontSize = 26.sp) }
}
@Composable
private fun StopRow(index: Int, stop: StopEntity, onClick: () -> Unit) {
    Surface(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick),
        color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(13.dp)) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(Color(parseColor(stop.mapColor))), contentAlignment = Alignment.Center) {
                Text(index.toString(), color = Color.White, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(10.dp))
            Text(stop.label, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            Text("›", style = MaterialTheme.typography.titleLarge)
        }
    }
}
@Composable
private fun DetailPanel(stop: StopEntity, index: Int, model: PlannerViewModel, close: () -> Unit, remove: () -> Unit) {
    // All field updates are direct, targeted Room writes; there is no save button.
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Fiche de l’arrêt", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        TextButton(onClick = close) { Text("Fermer") }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(Color(parseColor(stop.mapColor))), contentAlignment = Alignment.Center) {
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
    TextButton(onClick = remove, modifier = Modifier.fillMaxWidth()) { Text("Supprimer l’arrêt", color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun SearchDialog(model: PlannerViewModel, ui: PlannerUi, center: () -> GeoPoint?, close: () -> Unit, select: (Candidate) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var pro by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(query, pro) { model.search(query, pro, center()) }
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
                    FilterChip(selected = !pro, onClick = { pro = false }, label = { Text("Adresses") })
                    FilterChip(selected = pro, onClick = { pro = true }, label = { Text("Professionnels") })
                }
                if (ui.searching) LinearProgressIndicator(Modifier.fillMaxWidth())
                ui.searchError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (!ui.searching && ui.searchError == null && query.length >= 3 && ui.results.isEmpty()) Text("Aucun résultat")
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 285.dp)) {
                    itemsIndexed(ui.results) { _, result ->
                        Surface(Modifier.fillMaxWidth().clickable(role = Role.Button) { select(result) }, color = MaterialTheme.colorScheme.surface) {
                            Text(result.name, Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    }
                }
            }
        }
    }
}
