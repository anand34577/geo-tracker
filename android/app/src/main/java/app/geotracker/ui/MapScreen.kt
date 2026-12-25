package app.geotracker.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.LocationSearching
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.geotracker.Api
import app.geotracker.App
import app.geotracker.Day
import app.geotracker.Fix
import app.geotracker.Person
import app.geotracker.PlaceRow
import app.geotracker.Repo
import app.geotracker.Share
import app.geotracker.Sync
import app.geotracker.TrackState
import app.geotracker.TrackingService
import app.geotracker.Visit
import app.geotracker.distance
import app.geotracker.spans
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap

/** The user opens this to see where they are and how today went, and to start or stop recording. */
@Composable
fun MapScreen(dark: Boolean, active: Boolean, openDay: (LocalDate) -> Unit, openSettings: () -> Unit) {
    val track by TrackingService.state.collectAsState()
    val latest by App.db.points().latest().collectAsState(null)
    val places by App.db.places().all().collectAsState(emptyList())
    val connected = App.prefs.connected
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current

    var day by remember { mutableStateOf<Day?>(null) }
    var people by remember { mutableStateOf<List<Person>>(emptyList()) }
    var following by rememberSaveable { mutableStateOf(false) }
    var follow by remember { mutableStateOf<CameraTarget?>(null) }
    var fit by remember { mutableStateOf<CameraTarget?>(null) }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var download by remember { mutableStateOf(false) }
    var share by remember { mutableStateOf(false) }
    var newPlace by remember { mutableStateOf<PlaceRow?>(null) }
    var panel by remember { mutableIntStateOf(0) } // measured, so the map knows what is covered
    var top by remember { mutableIntStateOf(0) }

    // Today from the phone's own database; re-read as fixes arrive, and when a place is named.
    LaunchedEffect(latest?.ts, places, active) { if (active) day = Repo.today() }
    // Family members' live positions, refreshed while the map is open.
    LaunchedEffect(connected, active) {
        if (!connected) people = emptyList()
        while (connected && active) {
            people = withContext(Dispatchers.IO) { runCatching { Api.family() }.getOrDefault(people) }
            delay(30_000)
        }
    }

    // Saved places carry their own label here; a stay at one doesn't need to repeat it.
    val stays = remember(day) { day?.visits.orEmpty().map { if (it.icon != null) it.copy(name = null) else it } }
    val me = track.last ?: latest?.fix()
    // First open: show where we are, once the panel's height is known.
    LaunchedEffect(me != null, panel > 0) { if (fit == null && me != null && panel > 0) fit = CameraTarget(me.latLng()) }
    var wasRunning by rememberSaveable { mutableStateOf(track.running) }
    LaunchedEffect(track.running) { if (track.running && !wasRunning) following = true; wasRunning = track.running }
    LaunchedEffect(following, me?.ts) { if (following && me != null) follow = CameraTarget(me.latLng()) }

    Box(Modifier.fillMaxSize()) {
        GeoMap(
            MapData(path = day?.path.orEmpty(), trips = day?.trips.orEmpty(), visits = stays, places = places, people = people, me = me),
            Modifier.fillMaxSize(), dark = dark, fit = fit, follow = follow, active = active,
            fitTopDp = with(density) { top.toDp().value.toInt() }, fitBottomDp = with(density) { panel.toDp().value.toInt() },
            onPan = { following = false }, onMap = { map = it },
            onLongClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                newPlace = PlaceRow(name = "", lat = it.latitude, lon = it.longitude)
            },
        )

        // Clock and battery stay readable over a busy map.
        val veil = MaterialTheme.colorScheme.background
        Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(Brush.verticalGradient(listOf(veil.copy(alpha = 0.9f), veil.copy(alpha = 0.55f)))))
        Box(Modifier.fillMaxWidth().onSizeChanged { top = it.height }.statusBarsPadding()) {
            AnimatedVisibility(people.isNotEmpty(), enter = fadeIn() + slideInVertically { -it }, exit = fadeOut()) {
                PeopleRow(people) { following = false; follow = CameraTarget(it) }
            }
        }

        Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 600.dp)) {
            Column(Modifier.align(Alignment.End).padding(end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MapButton(Icons.Rounded.DownloadForOffline, "Save this area offline") { download = true }
                AnimatedVisibility((day?.path?.size ?: 0) > 1, enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
                    MapButton(Icons.Rounded.Route, "Show all of today") {
                        following = false; fit = CameraTarget(day!!.path.map { it.latLng() })
                    }
                }
                if (me != null) MapButton(if (following) Icons.Rounded.GpsFixed else Icons.Rounded.MyLocation,
                    if (following) "Stop following me" else "Follow me", selected = following) {
                    following = !following
                }
            }
            NowPanel(
                track, day, me, places, connected, Modifier.onSizeChanged { panel = it.height },
                openToday = { openDay(LocalDate.now()) }, openSettings = openSettings, share = { share = true },
                savePlace = { newPlace = PlaceRow(name = "", lat = it.lat, lon = it.lon, radius = maxOf(50.0, it.radius)) },
            )
        }
    }

    if (share) ShareSheet { share = false }
    if (download) DownloadDialog(dark, map) { download = false }
    newPlace?.let { PlaceEditor(it, dark, places) { newPlace = null } }
}

/** Family on top of the map: who is where, one tap away. People who share nothing come last. */
@Composable
private fun PeopleRow(people: List<Person>, go: (LatLng) -> Unit) {
    LazyRow(contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(people.sortedBy { it.point == null }, key = { it.id }) { p ->
            val spot = p.point
            Surface(
                { spot?.let { go(it.latLng()) } }, enabled = spot != null, shape = CircleShape, color = MaterialTheme.colorScheme.surface, shadowElevation = 3.dp,
            ) {
                Row(Modifier.padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp).heightIn(min = 38.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp).background(if (spot != null) parseColor(p.color) else MaterialTheme.colorScheme.outline, CircleShape), contentAlignment = Alignment.Center) {
                        Text(p.name.take(1).uppercase(), color = Color.White, style = MaterialTheme.typography.titleSmall)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.widthIn(max = 180.dp)) {
                        Text(p.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(when {
                            p.paused -> "Sharing paused"
                            spot == null -> "Not sharing"
                            else -> listOfNotNull(p.place, Fmt.ago(spot.ts), spot.batt?.takeIf { it <= 20 }?.let { "$it% battery" }).joinToString(" · ")
                        }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** What the headline says: where you are, in words. */
private data class Headline(val title: String, val detail: String, val icon: ImageVector, val color: Color, val unsaved: Visit? = null)

@Composable
private fun headline(track: TrackState, day: Day?, me: Fix?): Headline {
    val teal = MaterialTheme.colorScheme.primary
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    // Re-read once a minute so "20 min" keeps counting while you sit still.
    val now by produceState(System.currentTimeMillis(), me?.ts) { while (true) { value = System.currentTimeMillis(); delay(30_000) } }
    val lastTs = day?.path?.lastOrNull()?.ts
    val stay = day?.visits?.lastOrNull()?.takeIf { it.end >= (lastTs ?: Long.MAX_VALUE) }
    val trip = day?.trips?.lastOrNull()?.takeIf { stay == null && it.end >= (lastTs ?: Long.MAX_VALUE) }
    val amber = MaterialTheme.colorScheme.onTertiaryContainer
    return when {
        !track.running -> Headline(
            "Not recording", me?.let { "Last location ${Fmt.ago(it.ts)}" + (stay?.name?.let { n -> " · $n" } ?: "") } ?: "Start to build your timeline",
            Icons.Rounded.LocationSearching, quiet)
        track.locationOff -> Headline("Waiting for location", "Your phone's location is turned off", Icons.Rounded.LocationOff, amber)
        track.paused != null -> Headline("Paused at ${track.paused}", "Nothing is recorded while you're here", Icons.Rounded.PauseCircle, amber)
        track.last == null -> Headline("Finding you…", "This can take a minute indoors", Icons.Rounded.LocationSearching, teal)
        stay != null -> Headline(
            stay.name?.let { "At $it" } ?: "Staying put", "Since ${Fmt.clock(stay.start)} · ${Fmt.dur(now - stay.start)}",
            stay.icon?.let(::placeIcon) ?: Icons.Rounded.Place, teal, stay.takeIf { it.name == null })
        trip != null -> Headline(
            if (trip.confidence >= 0.6) modeLabel(trip.mode) else "On the move",
            listOfNotNull(track.last.speed?.takeIf { it > 0.5 }?.let(Fmt::speed), Fmt.dist(trip.distance), Fmt.dur(now - trip.start)).joinToString(" · "),
            modeIcon(trip.mode), modeColor(trip.mode))
        else -> Headline("Recording", "Last location ${Fmt.ago(track.last.ts)}" + if ((track.last.acc ?: 0.0) > 40) " · weak GPS signal" else "", Icons.Rounded.Place, teal)
    }
}

@Composable
private fun NowPanel(
    track: TrackState, day: Day?, me: Fix?, places: List<PlaceRow>, connected: Boolean, modifier: Modifier,
    openToday: () -> Unit, openSettings: () -> Unit, share: () -> Unit, savePlace: (Visit) -> Unit,
) {
    val ready = rememberReadiness()
    val start = rememberStart(ready)
    val h = headline(track, day, me)
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 12.dp) {
        Column(Modifier.padding(top = 16.dp, bottom = 14.dp).animateContentSize(settle())) {
            Attention(ready, track, me != null, start)
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                AnimatedContent(h.icon to h.color, transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.7f)) togetherWith fadeOut() }, label = "state") { (icon, color) ->
                    IconBadge(icon, 44, color, color.copy(alpha = 0.14f))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                    Text(h.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(h.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                }
                if (h.unsaved != null) TextButton({ savePlace(h.unsaved) }) { Text("Name it") }
                else SyncChip(connected, openSettings)
            }
            if (day != null && (day.visits.isNotEmpty() || day.trips.isNotEmpty())) Column(
                Modifier.padding(horizontal = 8.dp).padding(top = 10.dp).clip(RoundedCornerShape(16.dp))
                    .clickable(onClickLabel = "Open today's timeline", role = Role.Button, onClick = openToday).padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                val (from, to) = remember(LocalDate.now()) { Repo.dayRange(LocalDate.now()) }
                val dist = day.trips.sumOf { it.distance }
                val stays = day.visits.size
                DayRibbon(remember(day) { spans(day.visits, day.trips, from, to) }, from, to, now = System.currentTimeMillis(), describe = "Today")
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    CountUp(dist, MaterialTheme.typography.titleSmall, show = Fmt::dist)
                    Text(" today · $stays ${if (stays == 1) "place" else "places"} · ${Fmt.dur(day.trips.sumOf { it.end - it.start })} moving",
                        Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(Modifier.padding(horizontal = 20.dp).padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RecordButton(track.running, start, Modifier.weight(1f))
                if (connected) FilledTonalIconButton(share, Modifier.size(52.dp), shape = RoundedCornerShape(18.dp)) {
                    Icon(Icons.Rounded.Share, "Share your location")
                }
            }
        }
    }
}

@Composable
private fun RecordButton(running: Boolean, start: () -> Unit, modifier: Modifier) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val fill by animateColorAsState(if (running) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.primary, settle(), label = "fill")
    val ink by animateColorAsState(if (running) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimary, settle(), label = "ink")
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, spring(0.6f, 800f), label = "press")
    Button(
        {
            haptic.performHapticFeedback(if (running) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
            if (running) TrackingService.stop(ctx) else start()
        },
        modifier.heightIn(min = 52.dp).graphicsLayer { scaleX = scale; scaleY = scale }, shape = RoundedCornerShape(18.dp), interactionSource = source,
        colors = ButtonDefaults.buttonColors(containerColor = fill, contentColor = ink),
    ) {
        AnimatedContent(running, transitionSpec = {
            (fadeIn() + slideInVertically { it / 2 }) togetherWith (fadeOut() + slideOutVertically { -it / 2 }) using SizeTransform(clip = false)
        }, label = "record") { on ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (on) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord, null, Modifier.size(20.dp), tint = if (on) MaterialTheme.colorScheme.error else ink)
                Spacer(Modifier.width(8.dp))
                Text(if (on) "Stop recording" else "Start recording", style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

/** Says something only when there is something to say: not connected and all uploaded need no words. */
@Composable
private fun SyncChip(connected: Boolean, openSettings: () -> Unit) {
    val ctx = LocalContext.current
    val queued by App.db.points().unsyncedCount().collectAsState(0)
    val failed = App.prefs.syncError.isNotEmpty()
    if (!connected) return
    val (icon, label, tint) = when {
        failed -> Triple(Icons.Rounded.CloudOff, "Upload failed. Open settings", MaterialTheme.colorScheme.error)
        queued > 0 -> Triple(Icons.Rounded.CloudUpload, "%,d locations waiting. Upload now".format(queued), MaterialTheme.colorScheme.onSurfaceVariant)
        else -> Triple(Icons.Rounded.CloudDone, "All uploaded. Check again", MaterialTheme.colorScheme.primary)
    }
    IconButton({ if (failed) openSettings() else Sync.now(ctx) }) {
        AnimatedContent(icon, transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.6f)) togetherWith fadeOut() }, label = "sync") { Icon(it, label, tint = tint) }
    }
}

@Composable
fun MapButton(icon: ImageVector, label: String, selected: Boolean = false, onClick: () -> Unit) {
    val fill by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface, label = "fill")
    Surface(
        onClick, Modifier.size(48.dp), shape = RoundedCornerShape(16.dp), color = fill, shadowElevation = 3.dp,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
    ) { Box(contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(22.dp)) } }
}

/** Starts recording, asking for whatever is missing on the way. */
@Composable
fun rememberStart(ready: Readiness): () -> Unit {
    val ctx = LocalContext.current
    var askBackground by remember { mutableStateOf(false) }
    val background = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    var denied by remember { mutableStateOf(false) }
    var locationOff by remember { mutableStateOf(false) }
    // Set while the user is in the system location settings: recording starts when they come back with it on.
    var pendingStart by remember { mutableStateOf(false) }

    fun begin() {
        when {
            // Fine location can be missing when only "approximate" was chosen; recording needs precise.
            !granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION) -> denied = true
            !TrackingService.locationOn(ctx) -> locationOff = true
            TrackingService.start(ctx) -> if (!granted(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION)) askBackground = true
            else -> denied = true
        }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { begin() }
    LaunchedEffect(ready.locationOn, pendingStart) {
        if (pendingStart && ready.locationOn) { pendingStart = false; begin() }
    }
    if (locationOff) AlertDialog(
        onDismissRequest = { locationOff = false },
        icon = { Icon(Icons.Rounded.LocationOff, null) },
        title = { Text("Location is turned off") },
        text = { Text("Turn on your phone's location so GeoTracker can record where you go. Recording starts as soon as you come back.") },
        confirmButton = {
            TextButton({
                locationOff = false; pendingStart = true
                runCatching { ctx.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }.onFailure { pendingStart = false }
            }) { Text("Turn on location") }
        },
        dismissButton = { TextButton({ locationOff = false }) { Text("Not now") } },
    )
    if (denied) AlertDialog(
        onDismissRequest = { denied = false },
        icon = { Icon(Icons.Rounded.LocationOff, null) },
        title = { Text("Precise location needed") },
        text = { Text("GeoTracker can't record without precise location. Open the app's permissions and allow \"Precise\" location.") },
        confirmButton = {
            TextButton({
                denied = false
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
            }) { Text("Open settings") }
        },
        dismissButton = { TextButton({ denied = false }) { Text("Not now") } },
    )
    if (askBackground) AlertDialog(
        onDismissRequest = { askBackground = false },
        icon = { Icon(Icons.Rounded.LocationOn, null) },
        title = { Text("Keep recording in the background") },
        text = { Text("To record your timeline while the screen is off or after a restart, choose \"Allow all the time\" on the next screen. Your locations stay on this phone and your own server.") },
        confirmButton = { TextButton({ askBackground = false; background.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }) { Text("Continue") } },
        dismissButton = { TextButton({ askBackground = false }) { Text("Not now") } },
    )
    return {
        launcher.launch(buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION); add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray())
    }
}

/** What recording needs from the phone right now. Refreshed on resume and when the location switch changes. */
data class Readiness(val permission: Boolean, val locationOn: Boolean, val background: Boolean, val notifications: Boolean = true)

@Composable
fun rememberReadiness(): Readiness {
    val ctx = LocalContext.current
    fun read() = Readiness(
        granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION), TrackingService.locationOn(ctx),
        granted(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION),
        androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled(),
    )
    var r by remember { mutableStateOf(read()) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) r = read()
        }
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context?, i: android.content.Intent?) { r = read() }
        }
        owner.lifecycle.addObserver(observer)
        ContextCompat.registerReceiver(
            ctx, receiver,
            android.content.IntentFilter(android.location.LocationManager.PROVIDERS_CHANGED_ACTION)
                .apply { addAction(android.location.LocationManager.MODE_CHANGED_ACTION) },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose { owner.lifecycle.removeObserver(observer); ctx.unregisterReceiver(receiver) }
    }
    return r
}

/** One actionable line when recording can't work (or won't survive the screen turning off). */
@Composable
private fun Attention(ready: Readiness, track: TrackState, used: Boolean, start: () -> Unit) {
    val ctx = LocalContext.current
    fun open(action: String, uri: Uri? = null) { runCatching { ctx.startActivity(Intent(action, uri)) } }
    val appSettings = { open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")) }
    val (text, action, go) = when {
        track.waiting && !track.running ->
            Triple("Android stopped recording when it restarted GeoTracker in the background.", "Resume", start)
        // Someone who never recorded hasn't lost anything: the button below asks when they start.
        !ready.permission && used -> Triple("GeoTracker isn't allowed to use your location.", "Allow", start)
        !ready.locationOn && (track.running || used) -> Triple(
            if (track.running) "Location is turned off, so nothing is being recorded." else "Your phone's location is turned off.",
            "Turn on", { open(Settings.ACTION_LOCATION_SOURCE_SETTINGS) },
        )
        track.running && !ready.background ->
            Triple("Recording may stop when the screen is off. Set location to \"Allow all the time\".", "Fix", appSettings)
        track.running && !ready.notifications ->
            Triple("Notifications are blocked, so you won't see that recording is on.", "Allow", appSettings)
        else -> return
    }
    Row(
        Modifier.padding(horizontal = 12.dp).padding(bottom = 14.dp).fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(16.dp))
            .padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f).padding(vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
        TextButton(go, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onTertiaryContainer)) { Text(action) }
    }
}

// Before Android 10 there was no separate background permission: the normal one covers it.
fun granted(ctx: Context, p: String) = (p == Manifest.permission.ACCESS_BACKGROUND_LOCATION && Build.VERSION.SDK_INT < 29) ||
    ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

fun parseColor(hex: String) = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color(0xFF0F766E))

@Composable
private fun DownloadDialog(dark: Boolean, map: MapLibreMap?, close: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf("Area ${LocalDate.now()}") }
    var progress by remember { mutableStateOf<Int?>(null) }
    var done by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (progress == null || done) close() },
        icon = { Icon(Icons.Rounded.DownloadForOffline, null) },
        title = { Text("Save this area offline") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Downloads the map you see now, down to street level, so it works without a connection.",
                    style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, enabled = progress == null)
                progress?.let {
                    LinearProgressIndicator({ it / 100f }, Modifier.fillMaxWidth())
                    Text(if (done) "Saved. Manage saved areas in Settings." else "$it%", style = MaterialTheme.typography.bodySmall)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (progress == null) TextButton({
                val m = map ?: return@TextButton
                progress = 0
                Offline.download(ctx, m.projection.visibleRegion.latLngBounds, m.cameraPosition.zoom, dark, name.trim()) { pct, complete, err ->
                    progress = pct; done = complete && err == null; error = err
                }
            }) { Text("Download") }
            else TextButton(close) { Text(if (done || error != null) "Close" else "Hide") }
        },
        dismissButton = { if (progress == null) TextButton(close) { Text("Cancel") } },
    )
}
