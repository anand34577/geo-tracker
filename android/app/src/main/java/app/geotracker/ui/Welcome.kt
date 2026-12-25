package app.geotracker.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** First launch: what this is, what happens to the data, and one button that starts it. */
@Composable
fun Welcome(start: () -> Unit, connect: () -> Unit, later: () -> Unit) {
    val draw = remember { Animatable(0f) }
    LaunchedEffect(Unit) { draw.animateTo(1f, tween(1800, 200, FastOutSlowInEasing)) }
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val paper = MaterialTheme.colorScheme.background
    Surface(Modifier.fillMaxSize(), color = paper) {
        Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 20.dp)) {
            // A day drawing itself: home, work, a detour, home.
            Canvas(Modifier.fillMaxWidth().height(250.dp).clearAndSetSemantics {}) {
                val step = 38.dp.toPx()
                var g = step / 2
                while (g < size.width) { drawLine(grid, Offset(g, 0f), Offset(g, size.height), 1.dp.toPx()); g += step }
                g = step / 2
                while (g < size.height) { drawLine(grid, Offset(0f, g), Offset(size.width, g), 1.dp.toPx()); g += step }
                fun p(x: Float, y: Float) = Offset(size.width * x, size.height * y)
                val stops = listOf(p(.12f, .78f) to 0f, p(.55f, .20f) to .45f, p(.88f, .62f) to 1f)
                val road = Path().apply {
                    moveTo(stops[0].first.x, stops[0].first.y)
                    cubicTo(size.width * .30f, size.height * .80f, size.width * .22f, size.height * .22f, stops[1].first.x, stops[1].first.y)
                    cubicTo(size.width * .82f, size.height * .18f, size.width * .62f, size.height * .72f, stops[2].first.x, stops[2].first.y)
                }
                val m = PathMeasure().apply { setPath(road, false) }
                val seen = Path().also { m.getSegment(0f, m.length * draw.value, it, true) }
                drawPath(seen, paper, style = Stroke(14.dp.toPx(), cap = StrokeCap.Round))
                drawPath(seen, line, style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
                stops.forEach { (at, when_) ->
                    val grow = ((draw.value - when_ * 0.92f) / 0.08f).coerceIn(0f, 1f)
                    drawCircle(line.copy(alpha = 0.15f), 26.dp.toPx() * grow, at)
                    drawCircle(paper, 12.dp.toPx() * grow, at)
                    drawCircle(line, 8.dp.toPx() * grow, at)
                }
            }
            Text("Remember where you've been", style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(top = 20.dp).entrance(1).semantics { heading() })
            Text("GeoTracker turns your phone's location into a private diary of places and trips.", style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp).entrance(2))
            Column(Modifier.padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Point(3, Icons.Rounded.Timeline, "Your day, written for you", "Stays and trips are recognised by themselves.")
                Point(4, Icons.Rounded.Lock, "Yours alone", "Everything stays on this phone, unless you connect your own server.")
                Point(5, Icons.Rounded.BatterySaver, "Easy on the battery", "It slows down while you stay in one place.")
            }
            Spacer(Modifier.weight(1f))
            Button(start, Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = RoundedCornerShape(18.dp)) { Text("Start recording", style = MaterialTheme.typography.titleSmall) }
            OutlinedButton(connect, Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(18.dp)) { Text("I have a GeoTracker server") }
            TextButton(later, Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp)) { Text("Look around first") }
        }
    }
}

@Composable
private fun Point(index: Int, icon: ImageVector, title: String, body: String) = Row(Modifier.entrance(index), verticalAlignment = Alignment.CenterVertically) {
    IconBadge(icon, 44)
    Spacer(Modifier.width(16.dp))
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
