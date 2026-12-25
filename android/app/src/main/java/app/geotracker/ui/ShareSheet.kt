package app.geotracker.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.geotracker.Api
import app.geotracker.Share
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A private link that shows where you are, made and handed to another app in two taps. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareSheet(close: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var shares by remember { mutableStateOf<List<Share>>(emptyList()) }
    var hours by rememberSaveable { mutableIntStateOf(1) }
    var approx by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) { shares = withContext(Dispatchers.IO) { runCatching { Api.shares() }.getOrDefault(shares) } }

    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Share your location", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            Text("Anyone with the link sees where you are until it expires. No account needed.", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Choice(listOf(1 to "1 hour", 8 to "8 hours", 24 to "1 day", 168 to "1 week"), hours) { hours = it }
            Toggle("Only roughly where", "Within about 1 km, no exact address.", approx) { approx = it }
            error?.let { Note(it, error = true) }
            Button({
                busy = true; error = null
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { Api.createShare("Live location", hours, approx) } }
                        .onSuccess { url ->
                            reload++
                            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), "Send the link"))
                        }.onFailure { error = it.message ?: "Couldn't create the link" }
                    busy = false
                }
            }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !busy, shape = RoundedCornerShape(18.dp)) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else { Icon(Icons.Rounded.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Create and send link") }
            }
            val active = shares.filter { it.expiresAt > System.currentTimeMillis() }
            if (active.isNotEmpty()) Text("Active links", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp).semantics { heading() })
            active.forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull("Until ${Fmt.dateTime(s.expiresAt)}", if (s.views == 1) "1 view" else "${s.views} views", "rough location".takeIf { s.precision == "approx" }).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton({
                        scope.launch {
                            error = withContext(Dispatchers.IO) { runCatching { Api.deleteShare(s.id) } }.exceptionOrNull()?.message
                            reload++
                        }
                    }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Stop") }
                }
            }
        }
    }
}
