package app.geotracker.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.geotracker.Api
import app.geotracker.ApiError
import app.geotracker.App
import app.geotracker.Export
import app.geotracker.Person
import app.geotracker.Quality
import app.geotracker.Share
import app.geotracker.Sync
import app.geotracker.TrackingService
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.offline.OfflineRegion

/** Everyday choices first; numbers that need explaining sit behind "Advanced". */
@Composable
fun SettingsScreen(connecting: Boolean, setConnecting: (Boolean) -> Unit) {
    val prefs = App.prefs
    var share by remember { mutableStateOf(false) }
    // imePadding: with edge-to-edge the keyboard no longer resizes the window by itself.
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(screenPadding).widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ScreenTitle("Settings")
        when {
            prefs.connected -> Account()
            connecting -> Connect { setConnecting(false) }
            else -> Section {
                Link(Icons.Rounded.CloudSync, "Connect your server", "Back up, see named places and share with family. Everything also works without one.") { setConnecting(true) }
            }
        }
        Recording()
        if (prefs.connected) SyncSection()
        if (prefs.connected) Section("Sharing") { Link(Icons.Rounded.Share, "Share your location", "Send a private link that expires, or stop one.") { share = true } }
        MapSection()
        Data()
        val ctx = LocalContext.current
        val versionName = remember { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }
        Text("GeoTracker for Android · $versionName", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 24.dp))
    }
    if (share) ShareSheet { share = false }
}

@Composable
private fun Connect(close: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var server by rememberSaveable { mutableStateOf(App.prefs.server.ifEmpty { "https://" }) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf<String?>(null) } // null until the server asks for one
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val normalized = Api.normalizeServer(server)
    val host = normalized?.let { Uri.parse(it).host?.lowercase() }
    val insecureHost = normalized != null && normalized.startsWith("http://") && !Api.isPrivateHost(host)
    // Plain http to a public server needs an explicit once-per-host OK: the token, the password
    // and every location fix would otherwise cross the network unencrypted, warning or not.
    val allowed = host == null || !insecureHost || App.prefs.insecureHosts.contains(host)
    val ready = !busy && normalized != null && allowed && email.isNotBlank() && password.isNotEmpty()

    fun signIn() {
        val url = normalized ?: return
        focus.clearFocus()
        busy = true; error = null
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) { Api.login(url, email.trim(), password, code.orEmpty().trim(), "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(60)) }
            }.onSuccess { r ->
                // A different account must not inherit (or upload) the previous account's points.
                val owner = url + "|" + email.trim().lowercase()
                if (App.prefs.dataOwner.isNotEmpty() && App.prefs.dataOwner != owner) App.db.points().deleteAll()
                App.prefs.dataOwner = owner
                App.prefs.server = url
                App.prefs.token = r.getString("token")
                App.prefs.deviceId = r.getJSONObject("device").getLong("id")
                App.prefs.userName = r.getJSONObject("user").optString("name")
                Sync.schedule(ctx); Sync.now(ctx)
            }.onFailure {
                if (it is ApiError && it.status == Api.CODE_NEEDED && code == null) code = ""
                else error = it.message ?: "Could not reach the server"
            }
            busy = false
        }
    }

    var reveal by remember { mutableStateOf(false) }
    BackHandler(onBack = close)
    Section("Connect your server", Modifier.entrance()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Sign in with the address and account you use for GeoTracker in the browser.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Kept exactly as typed: no per-keystroke editing, so the cursor and the "//" are never touched.
            OutlinedTextField(server, { server = it }, Modifier.fillMaxWidth(), label = { Text("Server address") }, singleLine = true,
                placeholder = { Text("https://geo.example.com") },
                supportingText = if (normalized != null && normalized != server.trim()) ({ Text("Will connect to $normalized") }) else null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) }),
                shape = RoundedCornerShape(14.dp))
            if (insecureHost && !allowed) {
                Column {
                    Text("This address isn't encrypted. Passwords and your location would travel openly over the internet. Use https:// if you can.",
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    TextButton({ host?.let { App.prefs.insecureHosts = App.prefs.insecureHosts + it } }) { Text("Use this address anyway") }
                }
            } else if (insecureHost) {
                Text("This address isn't encrypted; you allowed it. Passwords and locations travel openly.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth(), label = { Text("Email") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) }),
                shape = RoundedCornerShape(14.dp))
            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true,
                visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { IconButton({ reveal = !reveal }) { Icon(if (reveal) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (reveal) "Hide password" else "Show password") } },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (ready) signIn() }),
                shape = RoundedCornerShape(14.dp))
            code?.let { value ->
                OutlinedTextField(value, { code = it }, Modifier.fillMaxWidth(), label = { Text("Code from your authenticator app") }, singleLine = true,
                    supportingText = { Text("Lost your phone? Enter a recovery code instead.") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (ready) signIn() }),
                    shape = RoundedCornerShape(14.dp))
            }
            error?.let { Note(it, error = true) }
            Button({ signIn() }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = ready, shape = RoundedCornerShape(18.dp)) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Sign in")
            }
            TextButton(close, Modifier.align(Alignment.CenterHorizontally)) { Text("Not now") }
        }
    }
}

@Composable
private fun Account() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = App.prefs
    var confirm by remember { mutableStateOf(false) }
    Section("Your server") {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text(prefs.userName.ifEmpty { "Signed in" }, style = MaterialTheme.typography.titleMedium) },
            supportingContent = { Text(prefs.server) },
            leadingContent = { IconBadge(Icons.Rounded.Person, 44) },
        )
        Row2("Last upload", Fmt.ago(prefs.lastSync))
        if (prefs.syncError.isNotEmpty()) Note(prefs.syncError, Modifier.padding(horizontal = 16.dp), error = true)
        FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({ Sync.now(ctx) }) { Icon(Icons.Rounded.Sync, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Sync now") }
            OutlinedButton({ ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(prefs.server))) }) { Text("Open web") }
            TextButton({ confirm = true }) { Text("Sign out") }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Sign out?") },
        text = { Text("This phone stops uploading and its access token is revoked on the server. If the server can't be reached, remove this phone under Settings → Devices on the web. Everything recorded stays on this phone and on your server. Signing in as a different account clears this phone's copy first.") },
        confirmButton = {
            TextButton({
                confirm = false
                scope.launch {
                    withContext(Dispatchers.IO) {
                        runCatching { Sync.flush() } // best effort: hand over anything still queued before the token goes
                        Api.signOut()
                    }
                    App.db.places().clearRemote()
                    App.prefs.signOut()
                    Sync.schedule(ctx)
                }
            }) { Text("Sign out") }
        },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
    )
}

@SuppressLint("BatteryLife")
@Composable
private fun Recording() {
    val ctx = LocalContext.current
    val prefs = App.prefs
    fun changed() = TrackingService.restartIfRunning(ctx)
    val quality = Quality.of(prefs.interval, prefs.minDistance, prefs.maxAccuracy, prefs.adaptive, prefs.stillInterval)
    var advanced by rememberSaveable { mutableStateOf(false) }
    Section("Recording") {
        Column(Modifier.selectableGroup()) {
            listOf(
                Triple(Quality.Detailed, "Detailed", "Every turn, for walks and rides. Uses the most battery."),
                Triple(Quality.Balanced, "Balanced", "A good track for everyday life."),
                Triple(Quality.Saver, "Battery saver", "Fewer points. Places are still recognised."),
            ).forEach { (q, title, body) ->
                Row(
                    Modifier.fillMaxWidth().selectable(quality == q, role = Role.RadioButton) {
                        prefs.interval = q.interval; prefs.minDistance = q.minDistance; prefs.maxAccuracy = q.maxAccuracy; prefs.stillInterval = q.stillInterval; prefs.adaptive = true
                        changed()
                    }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.bodyLarge)
                        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    RadioButton(quality == q, null)
                }
            }
        }
        val turn by animateFloatAsState(if (advanced) 180f else 0f, settle(), label = "chevron")
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = if (advanced) "Hide" else "Show", role = Role.Button) { advanced = !advanced }.heightIn(min = 52.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Advanced" + if (quality == null) " · your own settings are in use" else "", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Icon(Icons.Rounded.ExpandMore, null, Modifier.rotate(turn), tint = MaterialTheme.colorScheme.primary)
        }
        AnimatedVisibility(advanced, enter = expandVertically(settle()) + fadeIn(), exit = shrinkVertically(settle()) + fadeOut()) { Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SliderSetting("Record every", prefs.interval, 1..120, 1, { "$it s" }) { prefs.interval = it; changed() }
            SliderSetting("Skip moves shorter than", prefs.minDistance, 0..200, 5, { if (it == 0) "off" else "$it m" }) { prefs.minDistance = it; changed() }
            SliderSetting("Ignore locations vaguer than", prefs.maxAccuracy, 10..200, 5, { "$it m" }) { prefs.maxAccuracy = it; changed() }
            Toggle("Slow down in one place", "Saves battery while you stay put and speeds up as soon as you move.", prefs.adaptive) { prefs.adaptive = it; changed() }
            if (prefs.adaptive) SliderSetting("Then record every", prefs.stillInterval, 30..600, 10, { "$it s" }) { prefs.stillInterval = it; changed() }
        } }
        val pm = ctx.getSystemService(PowerManager::class.java)
        var exempt by remember { mutableStateOf(pm.isIgnoringBatteryOptimizations(ctx.packageName)) }
        val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        DisposableEffect(owner) {
            val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
                if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) exempt = pm.isIgnoringBatteryOptimizations(ctx.packageName)
            }
            owner.lifecycle.addObserver(obs)
            onDispose { owner.lifecycle.removeObserver(obs) }
        }
        if (!exempt) Link(Icons.Rounded.BatteryAlert, "Allow running in the background",
            "Some phones stop recording to save battery. Exempt GeoTracker.") {
            ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
        }
    }
}

@Composable
private fun SyncSection() {
    val ctx = LocalContext.current
    val prefs = App.prefs
    Section("Upload") {
        Column(Modifier.padding(16.dp)) {
            Choice(listOf(0 to "Instantly", 15 to "15 min", 60 to "Hourly", 360 to "6 h"), prefs.syncEvery) { prefs.syncEvery = it; Sync.schedule(ctx) }
            Spacer(Modifier.height(8.dp))
            Toggle("Only on Wi-Fi", "Until then they wait on this phone. Nothing is lost.", prefs.wifiOnly) { prefs.wifiOnly = it; Sync.schedule(ctx) }
        }
    }
}

@Composable
private fun MapSection() {
    val ctx = LocalContext.current
    val prefs = App.prefs
    var regions by remember { mutableStateOf<List<Region>>(emptyList()) }
    var delete by remember { mutableStateOf<Region?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) { Offline.list(ctx) { regions = it } }
    Section("Look and units") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Theme", style = MaterialTheme.typography.bodyLarge)
            Choice(listOf("auto" to "System", "light" to "Light", "dark" to "Dark"), prefs.theme) { prefs.theme = it }
            Text("Units", style = MaterialTheme.typography.bodyLarge)
            Choice(listOf("metric" to "Kilometers", "imperial" to "Miles"), prefs.units) { prefs.units = it }
        }
    }
    Section("Offline maps") {
        Text("Save an area with the download button on the map. Areas you've looked at are also kept for a while.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
        regions.forEach { r ->
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                headlineContent = { Text(r.name) },
                supportingContent = { Text(if (r.styleDark) "Dark map" else "Light map") },
                leadingContent = { Icon(Icons.Rounded.Map, null) },
                trailingContent = { IconButton({ delete = r }) { Icon(Icons.Rounded.Delete, "Delete ${r.name}") } },
            )
        }
    }
    delete?.let { r ->
        Confirm("Delete \"${r.name}\"?", "You can download it again whenever you're online.", "Delete area", { delete = null }) {
            r.region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                override fun onDelete() { reload++ }
                override fun onError(error: String) { Toast.makeText(ctx, "Couldn't delete the area", Toast.LENGTH_SHORT).show() }
            })
        }
    }
}

@Composable
private fun Data() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val count by App.db.points().count().collectAsState(0)
    val queued by App.db.points().unsyncedCount().collectAsState(0)
    var format by remember { mutableStateOf("gpx") }
    var message by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            message = runCatching {
                withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri)!!.use { Export.write(format, it) } }
            }.fold({ "Saved %,d locations".format(it) }, { "Export failed: ${it.message}" })
        }
    }
    Section("Your data") {
        Row2("Locations on this phone", "%,d".format(count))
        if (App.prefs.connected) Row2("Waiting to upload", "%,d".format(queued))
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Save a copy as a file", style = MaterialTheme.typography.bodyLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("gpx" to "GPX", "geojson" to "GeoJSON", "csv" to "CSV").forEach { (f, label) ->
                    OutlinedButton({ format = f; export.launch("geotracker-${java.time.LocalDate.now()}.$f") }) { Text(label) }
                }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            TextButton({ confirm = true }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Icon(Icons.Rounded.DeleteForever, null); Spacer(Modifier.width(8.dp)); Text("Delete everything on this phone")
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Delete everything recorded on this phone?") },
        text = {
            Text(if (queued > 0 && App.prefs.connected) "%,d locations have not been uploaded yet and will be lost for good.".format(queued)
            else if (App.prefs.connected) "Your server keeps its copy and it is downloaded again on the next sync."
            else "This can't be undone.")
        },
        confirmButton = {
            TextButton({
                confirm = false
                scope.launch { withContext(Dispatchers.IO) { App.db.points().delete(0, Long.MAX_VALUE); App.prefs.pulledTo = 0 } }
            }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete everything") }
        },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
    )
}

/**
 * A whole-number slider that snaps to [step], shows the value live while dragging and saves once
 * when the finger lifts (saving per tick would restart the recorder dozens of times).
 */
@Composable
private fun SliderSetting(title: String, current: Int, range: IntRange, step: Int, show: (Int) -> String, set: (Int) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val value = dragging?.let { snap(it, range, step) } ?: current
    Row {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(show(value), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
    }
    Slider(
        value.toFloat(), { dragging = it },
        valueRange = range.first.toFloat()..range.last.toFloat(),
        modifier = Modifier.semantics { contentDescription = title; stateDescription = show(value) },
        onValueChangeFinished = {
            dragging?.let { set(snap(it, range, step)) }
            dragging = null
        },
    )
}

private fun snap(v: Float, range: IntRange, step: Int): Int {
    val n = Math.round((v - range.first) / step)
    return (range.first + n * step).coerceIn(range.first, range.last)
}

@Composable
private fun Link(icon: ImageVector, title: String, body: String, onClick: () -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        headlineContent = { Text(title) }, supportingContent = { Text(body) },
        leadingContent = { IconBadge(icon, 40) }, trailingContent = { Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
    )
}
