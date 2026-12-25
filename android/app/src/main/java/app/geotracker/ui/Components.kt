package app.geotracker.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.geotracker.Span
import app.geotracker.spans

// Building blocks shared by every screen. Motion here follows the phone's "remove animations"
// setting by itself: Compose scales all of it to zero.

val screenPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)

/** Quick to leave, slow to settle: the one curve used for everything that moves by itself. */
val Settle = CubicBezierEasing(0.2f, 0f, 0f, 1f)
fun <T> settle(ms: Int = 350) = tween<T>(ms, easing = Settle)

/** Fades and lifts an item in, [index] steps after the first. Only the first few wait: a list must not feel slow. */
@Composable
fun Modifier.entrance(index: Int = 0): Modifier {
    var seen by rememberSaveable { mutableStateOf(false) }
    val p = remember { Animatable(if (seen) 1f else 0f) }
    LaunchedEffect(Unit) {
        p.animateTo(1f, tween(320, minOf(index, 8) * 35, Settle)); seen = true
    }
    return graphicsLayer { alpha = p.value; translationY = (1 - p.value) * 20.dp.toPx() }
}

@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, style = MaterialTheme.typography.headlineMedium, modifier = modifier.padding(vertical = 8.dp).semantics { heading() })

@Composable
fun Section(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth()) {
        if (title != null) Text(
            title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp, top = 8.dp).semantics { heading() },
        )
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(vertical = 4.dp), content = content)
        }
    }
}

@Composable
fun Stat(label: String, value: String, modifier: Modifier = Modifier, accent: Color = MaterialTheme.colorScheme.onSurface) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(value, style = MaterialTheme.typography.titleMedium, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
    }
}

/** A number that counts up to its value, and from the old one to the new when it changes. */
@Composable
fun CountUp(value: Double, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified, show: (Double) -> String) {
    val p = remember { Animatable(0f) }
    LaunchedEffect(value) { p.animateTo(value.toFloat(), settle(700)) }
    // The exact text once it has settled: a Float can't hold every digit.
    Text(show(if (p.value == value.toFloat()) value else p.value.toDouble()), modifier.clearAndSetSemantics { text = AnnotatedString(show(value)) },
        style = style, color = color, maxLines = 1)
}

@Composable
fun IconBadge(icon: ImageVector, size: Int = 40, tint: Color = MaterialTheme.colorScheme.primary, container: Color = MaterialTheme.colorScheme.primaryContainer) {
    Box(Modifier.size(size.dp).background(container, CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size((size * 0.52).dp))
    }
}

@Composable
fun ModeBadge(mode: String, size: Int = 36) = IconBadge(modeIcon(mode), size, modeColor(mode), modeColor(mode).copy(alpha = 0.15f))

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Column(modifier.fillMaxWidth().entrance().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        IconBadge(icon, 64)
        Spacer(Modifier.size(4.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (action != null) Button(onAction, Modifier.padding(top = 8.dp)) { Text(action) }
    }
}

@Composable
fun Note(text: String, modifier: Modifier = Modifier, error: Boolean = false) {
    val fg = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier.fillMaxWidth().padding(bottom = 12.dp)
            .background(if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp))
            .padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (error) Icons.Rounded.ErrorOutline else Icons.Rounded.CloudOff, null, Modifier.size(18.dp), tint = fg)
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = fg)
    }
}

/** A grey block in the shape of what is loading. */
@Composable
fun Skeleton(modifier: Modifier, shape: Shape = RoundedCornerShape(8.dp)) {
    val a by rememberInfiniteTransition(label = "skeleton").animateFloat(1f, 0.45f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "skeleton")
    Box(modifier.graphicsLayer { alpha = a }.background(MaterialTheme.colorScheme.surfaceContainerHighest, shape))
}

@Composable
fun Row2(label: String, value: String) = Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).semantics(mergeDescendants = true) {}) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.width(12.dp))
    Text(value, style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun Toggle(title: String, body: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).toggleable(checked, role = Role.Switch, onValueChange = onChange).heightIn(min = 48.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            body?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked, null) // the row is the control
    }
}

/** One choice out of a few. A sliding pill marks it; labels wrap instead of being cut at large text sizes. */
@Composable
fun <T> Choice(options: List<Pair<T, String>>, selected: T, modifier: Modifier = Modifier, pick: (T) -> Unit) {
    val n = options.size
    val at by animateFloatAsState(options.indexOfFirst { it.first == selected }.coerceAtLeast(0).toFloat(), spring(0.8f, 500f), label = "choice")
    val pill = MaterialTheme.colorScheme.surface
    val edge = MaterialTheme.colorScheme.outline
    val haptic = LocalHapticFeedback.current
    Row(
        modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .drawBehind {
                val gap = 4.dp.toPx()
                val w = (size.width - 2 * gap) / n
                val r = CornerRadius(12.dp.toPx())
                drawRoundRect(pill, Offset(gap + w * at, gap), Size(w, size.height - 2 * gap), r)
                drawRoundRect(edge, Offset(gap + w * at, gap), Size(w, size.height - 2 * gap), r, Stroke(1.dp.toPx()))
            }.padding(4.dp).selectableGroup(),
    ) {
        options.forEach { (v, label) ->
            val on = v == selected
            Box(
                Modifier.weight(1f).fillMaxHeight().heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
                    .selectable(on, role = Role.RadioButton) { if (!on) { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); pick(v) } }
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                    color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// ── The day ribbon ───────────────────────────────────────────

/**
 * A day from midnight to midnight as one line: stays are thick, trips take their mode's colour, and
 * what's empty wasn't recorded. With [onScrub], a finger on it asks "where was I at that time?".
 */
@Composable
fun DayRibbon(
    spans: List<Span>, from: Long, to: Long, modifier: Modifier = Modifier,
    now: Long? = null, cursor: Long? = null, describe: String, onScrub: ((Long?) -> Unit)? = null,
) {
    val stay = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.surfaceContainerHighest
    val ink = MaterialTheme.colorScheme.onSurface
    val paper = MaterialTheme.colorScheme.surface
    val reveal = remember(from) { Animatable(0f) }
    LaunchedEffect(from, spans.isNotEmpty()) { if (spans.isNotEmpty()) reveal.animateTo(1f, settle(900)) }
    val scrub by rememberUpdatedState(onScrub)
    val haptic = LocalHapticFeedback.current
    Column(modifier.clearAndSetSemantics { contentDescription = describe }) {
        Canvas(
            Modifier.fillMaxWidth().height(if (onScrub != null) 40.dp else 14.dp).then(
                if (onScrub == null) Modifier else Modifier.pointerInput(from) {
                    fun at(x: Float) = from + ((x / size.width).coerceIn(0f, 1f) * (to - from)).toLong()
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                        down.consume(); scrub?.invoke(at(down.position.x))
                        do {
                            val c = awaitPointerEvent().changes.first()
                            if (c.pressed) scrub?.invoke(at(c.position.x))
                            c.consume()
                        } while (c.pressed)
                        scrub?.invoke(null)
                    }
                },
            ),
        ) {
            val mid = size.height / 2
            fun x(ts: Long) = ((ts - from).toFloat() / (to - from)).coerceIn(0f, 1f) * size.width
            val h = 10.dp.toPx()
            val end = size.width * reveal.value
            drawRoundRect(empty, Offset(0f, mid - h / 2), Size(size.width, h), CornerRadius(h / 2))
            clipPath(Path().apply { addRoundRect(RoundRect(0f, mid - h / 2, size.width, mid + h / 2, CornerRadius(h / 2))) }) {
                clipRect(right = end) {
                    spans.forEach { s ->
                        val a = x(s.from)
                        // Even a two-minute walk stays visible, and a hairline of paper parts neighbours.
                        val w = maxOf(x(s.to) - a, 2.dp.toPx())
                        drawRect(s.mode?.let(::modeColor) ?: stay, Offset(a, mid - h / 2), Size(w, h))
                        drawRect(paper, Offset(a + w - 0.5.dp.toPx(), mid - h / 2), Size(1.dp.toPx(), h))
                    }
                }
            }
            now?.takeIf { it in from..to }?.let { drawCircle(paper, 7.dp.toPx(), Offset(x(it), mid)); drawCircle(ink, 4.5.dp.toPx(), Offset(x(it), mid)) }
            cursor?.let {
                val r = 9.dp.toPx()
                val cx = x(it).coerceIn(r, size.width - r)
                drawCircle(paper, r + 2.dp.toPx(), Offset(cx, mid)); drawCircle(ink, r, Offset(cx, mid)); drawCircle(paper, 3.dp.toPx(), Offset(cx, mid))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
            // Quarter marks sit exactly under their time.
            listOf(0, 6, 12, 18).forEach { hour ->
                Text(Fmt.hour(hour), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

/** Opens the phone's maps app at a spot. */
fun openDirections(ctx: Context, lat: Double, lon: Double, name: String?) {
    val q = "$lat,$lon"
    val uri = Uri.parse("geo:$q?q=$q" + (name?.let { "(${Uri.encode(it)})" } ?: ""))
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        .onFailure { Toast.makeText(ctx, "No maps app on this phone", Toast.LENGTH_SHORT).show() }
}

/** Asks before something that can't be taken back. The button says what will happen. */
@Composable
fun Confirm(title: String, body: String, action: String, close: () -> Unit, danger: Boolean = true, cancel: String = "Cancel", run: () -> Unit) = AlertDialog(
    onDismissRequest = close,
    title = { Text(title) }, text = { Text(body) },
    confirmButton = {
        TextButton({ close(); run() }, colors = ButtonDefaults.textButtonColors(
            contentColor = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)) { Text(action) }
    },
    dismissButton = { TextButton(close) { Text(cancel) } },
)
