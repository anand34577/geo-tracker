package app.geotracker.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import app.geotracker.Api
import app.geotracker.App
import app.geotracker.PlaceRow
import app.geotracker.Repo
import app.geotracker.TrackingService
import app.geotracker.change
import app.geotracker.distance
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.geometry.LatLng

/** The user opens this to name the spots they keep going to, so the timeline reads like a diary. */
@Composable
fun PlacesScreen(dark: Boolean) {
    val stored by App.db.places().all().collectAsState(null)
    val places = stored.orEmpty()
    val latest by App.db.points().latest().collectAsState(null)
    val here = TrackingService.state.collectAsState().value.last ?: latest?.fix()
    var editing by remember { mutableStateOf<PlaceRow?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    val expanded by remember { derivedStateOf { list.firstVisibleItemIndex == 0 } }
    LaunchedEffect(Unit) { Repo.refreshPlaces() }
    val add = { editing = PlaceRow(name = "", lat = 0.0, lon = 0.0) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "title") {
                ScreenTitle("Places")
                if (places.isNotEmpty()) Text("Visits near these get their name. You can also press and hold the map to add one.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (places.size > 6) OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(top = 12.dp),
                    label = { Text("Search places") }, leadingIcon = { Icon(Icons.Rounded.Search, null) }, singleLine = true, shape = RoundedCornerShape(16.dp),
                    trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Rounded.Close, "Clear search") } })
                Spacer(Modifier.height(4.dp))
            }
            val shown = places.filter { query.isBlank() || it.name.contains(query.trim(), true) }
            if (stored != null && places.isEmpty()) item {
                EmptyState(Icons.Rounded.Place, "Give your places a name", "Save home, work and your favourite café, and your timeline says \"At home\" instead of an address.", action = "Add a place", onAction = add)
            } else if (stored != null && shown.isEmpty()) item {
                EmptyState(Icons.Rounded.SearchOff, "No place called \"${query.trim()}\"", "Check the spelling or clear the search.", action = "Clear search", onAction = { query = "" })
            }
            itemsIndexed(shown, key = { _, p -> p.id }) { i, p ->
                Surface({ editing = p }, Modifier.animateItem().entrance(i).fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(placeIcon(p.icon), 44)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val away = here?.let { distance(it.lat, it.lon, p.lat, p.lon) }
                            Text(
                                listOfNotNull(
                                    away?.let { if (it <= p.radius) "You're here" else "${Fmt.dist(it)} away" },
                                    p.visits.takeIf { it > 0 }?.let { "$it ${if (it == 1) "visit" else "visits"}, ${Fmt.dur(p.totalMs)}" },
                                ).joinToString(" · ").ifEmpty { "${Fmt.dist(p.radius)} around" },
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (p.pause || p.private || (p.remoteId == null && App.prefs.connected)) FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (p.pause) Tag(Icons.Rounded.PauseCircle, "Not recorded")
                                if (p.private) Tag(Icons.Rounded.VisibilityOff, "Hidden from others")
                                if (p.remoteId == null && App.prefs.connected) Tag(Icons.Rounded.PhoneAndroid, "This phone only")
                            }
                        }
                        Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (places.isNotEmpty()) ExtendedFloatingActionButton(
            onClick = add, expanded = expanded,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp), shape = RoundedCornerShape(18.dp),
            icon = { Icon(Icons.Rounded.Add, "Add place") }, text = { Text("Add place") },
            containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
        )
    }

    editing?.let { PlaceEditor(it, dark, places) { editing = null } }
}

@Composable
private fun Tag(icon: ImageVector, text: String) = Row(
    Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Icon(icon, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.width(6.dp))
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** New (id 0, optionally with a position already chosen) or existing place. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaceEditor(initial: PlaceRow, dark: Boolean, others: List<PlaceRow>, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val here = TrackingService.state.collectAsState().value.last ?: App.db.points().latest().collectAsState(null).value?.fix()
    val isNew = initial.id == 0L
    val placed = initial.lat != 0.0 || initial.lon != 0.0
    val base = remember { if (!placed && here != null) initial.copy(lat = here.lat, lon = here.lon) else initial }
    var p by remember { mutableStateOf(base) }
    var touched by remember { mutableStateOf(false) }
    var fit by remember { mutableStateOf(if (p.lat != 0.0 || p.lon != 0.0) CameraTarget(LatLng(p.lat, p.lon)) else null) }
    // The first fix can arrive after the editor opened: a brand-new place follows it until a position is chosen.
    LaunchedEffect(here?.ts) {
        if (isNew && here != null && p.lat == 0.0 && p.lon == 0.0) {
            p = p.copy(lat = here.lat, lon = here.lon); fit = CameraTarget(here.latLng())
        }
    }
    var search by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<Triple<String, Double, Double>>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    val connected = App.prefs.connected
    val haptic = LocalHapticFeedback.current

    fun change(next: PlaceRow) { p = next; touched = true }
    fun leave() { if (touched) discard = true else close() }
    fun save(block: suspend () -> Unit) {
        busy = true
        scope.launch {
            error = runCatching { block() }.exceptionOrNull()?.let { it.message ?: "Couldn't save. Try again." }
            busy = false
            if (error == null) close()
        }
    }
    fun runSearch() {
        if (search.trim().length < 3) return
        searching = true
        scope.launch {
            error = null
            hits = withContext(Dispatchers.IO) { runCatching { Api.search(search.trim()) }.onFailure { error = it.message }.getOrDefault(emptyList()) }
            if (hits.isEmpty() && error == null) error = "No matches. Try a fuller address."
            searching = false
        }
    }

    Dialog(::leave, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // A dialog is its own window: tell it which status bar icons can be read on this background.
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                WindowCompat.getInsetsController(w, view).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
            }
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(::leave) { Icon(Icons.Rounded.Close, "Close") }
                    Text(if (isNew) "New place" else "Edit place", Modifier.weight(1f).padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                }
                BoxWithConstraints(Modifier.weight(1f)) {
                    // The form scrolls when it must; the map never disappears.
                    val form = maxHeight * 0.62f
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxWidth().weight(1f)) {
                            GeoMap(
                                MapData(places = others.filter { it.id != p.id }, pick = LatLng(p.lat, p.lon).takeIf { p.lat != 0.0 || p.lon != 0.0 }, pickRadius = p.radius, me = here),
                                Modifier.fillMaxSize(), dark = dark, fit = fit,
                                onClick = { haptic.performHapticFeedback(HapticFeedbackType.ContextClick); change(p.copy(lat = it.latitude, lon = it.longitude)) },
                            )
                            Text("Tap the map to move the place", style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp)
                                    .background(MaterialTheme.colorScheme.surface, CircleShape).padding(horizontal = 14.dp, vertical = 8.dp))
                            if (here != null) Box(Modifier.align(Alignment.TopEnd).padding(12.dp)) {
                                MapButton(Icons.Rounded.MyLocation, "Use my location") {
                                    change(p.copy(lat = here.lat, lon = here.lon)); fit = CameraTarget(here.latLng())
                                }
                            }
                        }
                        Column(Modifier.heightIn(max = form).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (connected && isNew) {
                                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), label = { Text("Find an address") },
                                    leadingIcon = { Icon(Icons.Rounded.Search, null) }, singleLine = true, shape = RoundedCornerShape(14.dp),
                                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                                    trailingIcon = {
                                        if (searching) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                        else if (search.trim().length >= 3) IconButton({ runSearch() }) { Icon(Icons.AutoMirrored.Rounded.ArrowForward, "Search") }
                                    })
                                hits.take(4).forEach { (label, lat, lon) ->
                                    Text(label, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) {
                                        change(p.copy(lat = lat, lon = lon, name = p.name.ifBlank { label.substringBefore(",") }))
                                        fit = CameraTarget(LatLng(lat, lon)); hits = emptyList()
                                    }.heightIn(min = 48.dp).wrapContentHeight().padding(horizontal = 8.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            OutlinedTextField(p.name, { change(p.copy(name = it.take(80))) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done), shape = RoundedCornerShape(14.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.selectableGroup()) {
                                items(placeIcons.entries.toList()) { (key, v) ->
                                    val on = p.icon == key
                                    val fill by animateColorAsState(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh, label = "icon")
                                    Box(
                                        Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(fill).selectable(on, role = Role.RadioButton) { change(p.copy(icon = key)) },
                                        contentAlignment = Alignment.Center,
                                    ) { Icon(v.second, v.first, tint = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant) }
                                }
                            }
                            Row {
                                Text("Size", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                Text("${Fmt.dist(p.radius)} around", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                            }
                            // A place made larger on the web keeps its size: the slider only stretches to fit it.
                            Slider(p.radius.toFloat(), { change(p.copy(radius = (it / 5).roundToInt() * 5.0)) }, valueRange = 25f..maxOf(500f, initial.radius.toFloat()),
                                modifier = Modifier.semantics { contentDescription = "Size of the place" })
                            Toggle("Don't record here", "This phone records nothing while you're inside.", p.pause) { change(p.copy(pause = it)) }
                            if (connected) Toggle("Hide from others", "Family and share links never see you here.", p.private) { change(p.copy(private = it)) }
                            if (!isNew) TextButton({ delete = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                                Icon(Icons.Rounded.Delete, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Delete place")
                            }
                        }
                    }
                }
                error?.let { Note(it, Modifier.padding(horizontal = 16.dp), error = true) }
                Button({ save { Repo.savePlace(p.copy(name = p.name.trim())) } }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).heightIn(min = 52.dp),
                    enabled = !busy && p.name.isNotBlank() && (p.lat != 0.0 || p.lon != 0.0), shape = RoundedCornerShape(18.dp)) {
                    Text(when { busy -> "Saving…"; p.name.isBlank() -> "Enter a name to save"; else -> "Save place" })
                }
            }
        }
        if (discard) Confirm("Discard your changes?", if (isNew) "This place hasn't been saved." else "\"${initial.name}\" stays as it was.", "Discard", { discard = false }, cancel = "Keep editing", run = close)
        if (delete) Confirm("Delete \"${initial.name}\"?", "Your visits stay in the timeline but lose this name.", "Delete place", { delete = false }) { save { Repo.deletePlace(initial) } }
    }
}
