package app.geotracker.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingFlat
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.EventBusy
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.LocationCity
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.geotracker.App
import app.geotracker.Insights
import app.geotracker.PlaceRow
import app.geotracker.PlaceStat
import app.geotracker.Repo
import app.geotracker.change
import app.geotracker.distance
import app.geotracker.previousPeriod
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private enum class Period(val label: String) { Week("Week"), Month("Month"), Year("Year"), All("All") }

private fun back(p: Period): (LocalDate) -> LocalDate = when (p) {
    Period.Week -> { d -> d.minusWeeks(1) }
    Period.Month -> { d -> d.minusMonths(1) }
    else -> { d -> d.minusYears(1) }
}

/** The user opens this to see how far they got, how, and where their time went. */
@Composable
fun InsightsScreen(dark: Boolean, openDay: (LocalDate) -> Unit, openMap: () -> Unit) {
    var period by rememberSaveable { mutableStateOf(Period.Month) }
    var offset by rememberSaveable { mutableIntStateOf(0) } // 0 = current period, -1 = previous…
    var result by remember { mutableStateOf<Pair<Insights, Boolean>?>(null) }
    var before by remember { mutableStateOf<Double?>(null) }
    var naming by remember { mutableStateOf<PlaceRow?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    val today = LocalDate.now()
    val (from, to) = remember(period, offset, today) {
        when (period) {
            Period.Week -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(offset.toLong()).let { it to it.plusDays(6) }
            Period.Month -> today.withDayOfMonth(1).plusMonths(offset.toLong()).let { it to it.plusMonths(1).minusDays(1) }
            Period.Year -> today.withDayOfYear(1).plusYears(offset.toLong()).let { it to it.plusYears(1).minusDays(1) }
            Period.All -> LocalDate.of(1990, 1, 1) to today
        }
    }
    LaunchedEffect(from, to, reload) {
        result = null; before = null
        result = Repo.insights(from, minOf(to, today))
        // The comparison comes second: it must not hold up the numbers themselves.
        if (period != Period.All) before = previousPeriod(from, to, today, back(period)).let { (a, b) -> Repo.insights(a, b).first.distance }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(screenPadding).widthIn(max = 720.dp)) {
        ScreenTitle("Insights")
        Choice(Period.entries.map { it to it.label }, period) { period = it; offset = 0 }
        if (period != Period.All) Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ offset-- }) { Icon(Icons.Rounded.ChevronLeft, "Earlier") }
            Text(
                when (period) {
                    Period.Week -> "${from.format(DateTimeFormatter.ofPattern("d MMM"))} – ${to.format(DateTimeFormatter.ofPattern("d MMM yyyy"))}"
                    Period.Month -> from.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
                    else -> from.year.toString()
                }, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
            )
            IconButton({ offset++ }, enabled = offset < 0) { Icon(Icons.Rounded.ChevronRight, "Later") }
        } else Spacer(Modifier.height(12.dp))

        Crossfade(result, label = "insights") { r ->
            if (r == null) return@Crossfade InsightsSkeleton()
            val (ins, server) = r
            Column {
                if (!server && App.prefs.connected) Note("Your server can't be reached. These numbers come from this phone.")
                if (ins.daysTracked == 0 && ins.visits == 0) {
                    if (offset == 0) EmptyState(Icons.Rounded.Insights, "Nothing here yet", "Record for a day or two and your distances, places and habits show up here.", action = "Go to the map", onAction = openMap)
                    else EmptyState(Icons.Rounded.EventBusy, "Nothing recorded then", "GeoTracker wasn't recording in this period.")
                } else Content(ins, period, from, to, before, today, openDay) { naming = PlaceRow(name = "", lat = it.lat, lon = it.lon) }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
    naming?.let {
        val places by App.db.places().all().collectAsState(emptyList())
        PlaceEditor(it, dark, places) { naming = null; reload++ }
    }
}

@Composable
private fun Content(ins: Insights, period: Period, from: LocalDate, to: LocalDate, before: Double?, today: LocalDate, openDay: (LocalDate) -> Unit, name: (PlaceStat) -> Unit) {
    val gap = Modifier.padding(top = 12.dp)
    Section(modifier = Modifier.entrance(0)) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            CountUp(ins.distance, MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary, show = Fmt::dist)
            Text("in ${Fmt.dur(ins.movingMs)} on the move", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            AnimatedVisibility(before != null) {
                val pct = change(ins.distance, before ?: 0.0)
                if (pct != null) Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(when { pct > 0 -> Icons.AutoMirrored.Rounded.TrendingUp; pct < 0 -> Icons.AutoMirrored.Rounded.TrendingDown; else -> Icons.AutoMirrored.Rounded.TrendingFlat }, null,
                        Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    val then = when (period) {
                        Period.Week -> "the week before"
                        Period.Month -> from.minusMonths(1).format(DateTimeFormatter.ofPattern("MMMM"))
                        else -> "${from.year - 1}"
                    }
                    Text(when {
                        pct > 0 -> "$pct% more than "
                        pct < 0 -> "${-pct}% less than "
                        else -> "The same as "
                    } + (if (today < to) "at this point in " else "") + then, style = MaterialTheme.typography.bodyMedium)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row {
                Stat("Places", "%,d".format(ins.places), Modifier.weight(1f))
                Stat("Trips", "%,d".format(ins.trips), Modifier.weight(1f))
                Stat("Days recorded", "%,d".format(ins.daysTracked), Modifier.weight(1.2f))
            }
        }
    }

    if (ins.daily.isNotEmpty() && period != Period.All)
        Section(if (period == Period.Year) "Distance per month" else "Distance per day", gap.entrance(1)) { Bars(ins, period == Period.Year, from, to, openDay) }

    if (ins.modes.isNotEmpty()) Section("How you moved", gap.entrance(2)) {
        val total = ins.modes.sumOf { it.distance }.coerceAtLeast(1.0)
        val grow = remember(ins) { Animatable(0f) }
        LaunchedEffect(ins) { grow.animateTo(1f, settle(800)) }
        Canvas(Modifier.fillMaxWidth().padding(16.dp).height(14.dp).clip(CircleShape).clearAndSetSemantics {}) {
            var x = 0f
            ins.modes.forEach { m ->
                val w = (m.distance / total).toFloat() * size.width * grow.value
                drawRect(modeColor(m.mode), Offset(x, 0f), Size((w - 2.dp.toPx()).coerceAtLeast(1f), size.height)); x += w
            }
        }
        ins.modes.forEach { m ->
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                ModeBadge(m.mode, 40); Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(modeLabel(m.mode), style = MaterialTheme.typography.bodyLarge)
                    Text("${m.trips} ${if (m.trips == 1) "trip" else "trips"} · ${Fmt.dur(m.ms)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(Fmt.dist(m.distance), style = MaterialTheme.typography.titleSmall)
            }
        }
        Spacer(Modifier.height(6.dp))
    }

    if (ins.topPlaces.isNotEmpty()) Section("Where you spent time", gap.entrance(3)) {
        val saved by App.db.places().all().collectAsState(emptyList())
        var all by rememberSaveable { mutableStateOf(false) }
        val most = ins.topPlaces.maxOf { it.ms }.coerceAtLeast(1)
        Column(Modifier.animateContentSize(settle())) {
            ins.topPlaces.take(if (all) 10 else 5).forEach { p ->
                val icon = Repo.matchPlace(saved, p.lat, p.lon)?.icon
                Row(
                    Modifier.fillMaxWidth().then(if (p.name == null) Modifier.clickable(onClickLabel = "Name this place", role = Role.Button) { name(p) } else Modifier)
                        .padding(horizontal = 16.dp, vertical = 10.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconBadge(placeIcon(icon), 40)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Row {
                            Text(p.name ?: "Unnamed place", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(Fmt.dur(p.ms), style = MaterialTheme.typography.titleSmall)
                        }
                        LinearProgressIndicator({ p.ms.toFloat() / most }, Modifier.fillMaxWidth().padding(vertical = 6.dp).height(4.dp).clearAndSetSemantics {}, trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            gapSize = 0.dp, drawStopIndicator = {})
                        Row {
                            Text("${p.visits} ${if (p.visits == 1) "visit" else "visits"}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (p.name == null) Text("Name it", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
        if (ins.topPlaces.size > 5) TextButton({ all = !all }, Modifier.padding(horizontal = 8.dp)) { Text(if (all) "Show fewer" else "Show more") }
    }

    ins.longest?.let { t ->
        Section("Longest trip", gap.entrance(4)) {
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = "Open that day", role = Role.Button) { openDay(Instant.ofEpochMilli(t.start).atZone(Repo.zone).toLocalDate()) }
                    .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                ModeBadge(t.mode, 40); Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("${Fmt.dist(t.distance)} · ${modeLabel(t.mode).lowercase()}", style = MaterialTheme.typography.bodyLarge)
                    Text("${Fmt.dateTime(t.start)} · ${Fmt.dur(t.end - t.start)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    if (ins.countries.isNotEmpty() || ins.cities.isNotEmpty()) Section("Countries and cities", gap.entrance(5)) {
        FlowRow(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ins.countries.forEach { Area(countryName(it.name), it.visits, Icons.Rounded.Public) }
            ins.cities.forEach { Area(it.name, it.visits, Icons.Rounded.LocationCity) }
        }
    }
}

/** The server stores two-letter codes; people read names. */
private fun countryName(code: String) = if (code.length == 2) Locale.Builder().setRegion(code).build().displayCountry.ifEmpty { code } else code

@Composable
private fun Area(name: String, visits: Int, icon: ImageVector) = Row(
    Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape).padding(horizontal = 14.dp, vertical = 8.dp).semantics(mergeDescendants = true) {},
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
    Spacer(Modifier.width(8.dp))
    Text(name, style = MaterialTheme.typography.labelLarge)
    Text("  $visits ${if (visits == 1) "visit" else "visits"}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun InsightsSkeleton() = Column(Modifier.clearAndSetSemantics { contentDescription = "Loading" }, verticalArrangement = Arrangement.spacedBy(20.dp)) {
    Skeleton(Modifier.fillMaxWidth().height(190.dp), RoundedCornerShape(20.dp))
    Skeleton(Modifier.fillMaxWidth().height(230.dp), RoundedCornerShape(20.dp))
    Skeleton(Modifier.fillMaxWidth().height(180.dp), RoundedCornerShape(20.dp))
}

private data class Bar(val label: String, val axis: String, val value: Double, val day: LocalDate?)

/** Bars that grow in. Slide a finger over them to read each one. */
@Composable
private fun Bars(ins: Insights, months: Boolean, from: LocalDate, to: LocalDate, openDay: (LocalDate) -> Unit) {
    val bars = remember(ins) {
        val byDay = ins.daily.associate { it.day to it.distance }
        val days = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.toList()
        if (months) days.groupBy { it.withDayOfMonth(1) }.map { (m, ds) ->
            Bar(m.format(DateTimeFormatter.ofPattern("MMMM")), m.format(DateTimeFormatter.ofPattern("MMMMM")), ds.sumOf { byDay[it.toString()] ?: 0.0 }, null)
        } else days.map {
            Bar(it.format(DateTimeFormatter.ofPattern("EEEE d MMM")), if (days.size <= 7) it.format(DateTimeFormatter.ofPattern("EEE")) else "${it.dayOfMonth}", byDay[it.toString()] ?: 0.0, it)
        }
    }
    // One long journey would press every other day flat. Then the axis fits the rest, and the long bar is drawn cut.
    val sorted = remember(bars) { bars.map { it.value }.sortedDescending() }
    val cut = sorted.size > 2 && sorted[1] > 0 && sorted[0] > 4 * sorted[1]
    val max = (if (cut) sorted[1] * 1.35 else sorted.firstOrNull() ?: 0.0).coerceAtLeast(1.0)
    val best = bars.maxByOrNull { it.value }
    var picked by remember(bars) { mutableStateOf<Int?>(null) }
    val shown = picked?.let { bars[it] } ?: best
    val haptic = LocalHapticFeedback.current
    val grow = remember(bars) { Animatable(0f) }
    LaunchedEffect(bars) { grow.animateTo(1f, settle(700)) }
    val on = MaterialTheme.colorScheme.primary
    val off = MaterialTheme.colorScheme.surfaceContainerHighest
    val paper = MaterialTheme.colorScheme.surface
    Column(Modifier.padding(16.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                Text(Fmt.dist(shown?.value ?: 0.0), style = MaterialTheme.typography.titleLarge)
                Text((shown?.label ?: "") + if (picked == null) ", the furthest" else "", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            shown?.day?.takeIf { shown.value > 0 }?.let { d -> TextButton({ openDay(d) }) { Text("Open day") } }
        }
        Canvas(
            Modifier.fillMaxWidth().padding(top = 8.dp).height(130.dp).pointerInput(bars) {
                fun pick(x: Float) {
                    val i = (x / size.width * bars.size).toInt().coerceIn(0, bars.size - 1)
                    if (i != picked) { picked = i; haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) }
                }
                detectHorizontalDragGestures(onDragStart = { pick(it.x) }) { c, _ -> c.consume(); pick(c.position.x) }
            }.pointerInput(bars) {
                detectTapGestures { o -> (o.x / size.width * bars.size).toInt().coerceIn(0, bars.size - 1).let { picked = if (picked == it) null else it } }
            }.semantics { contentDescription = "Bar chart. Furthest: ${best?.label}, ${Fmt.dist(best?.value ?: 0.0)}." },
        ) {
            val slot = size.width / bars.size
            val bw = (slot * 0.68f).coerceIn(2f, 28.dp.toPx())
            bars.forEachIndexed { i, b ->
                val full = b.value > max
                val h = if (b.value > 0) (minOf(b.value / max, 1.0) * size.height * grow.value).toFloat().coerceAtLeast(4.dp.toPx()) else 3.dp.toPx()
                val x = i * slot + (slot - bw) / 2
                val color = when { b.value <= 0 -> off; picked == null || picked == i -> on; else -> on.copy(alpha = 0.35f) }
                drawRoundRect(color, Offset(x, size.height - h), Size(bw, h), CornerRadius(minOf(bw / 2, 6.dp.toPx())))
                if (full) { // the cut
                    val y = size.height - h + 16.dp.toPx()
                    drawLine(paper, Offset(x - 2.dp.toPx(), y + 4.dp.toPx()), Offset(x + bw + 2.dp.toPx(), y - 4.dp.toPx()), 4.dp.toPx())
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp).clearAndSetSemantics {}) {
            val every = if (bars.size > 12) 7 else 1
            bars.indices.step(every).forEach { i ->
                Text(bars[i].axis, Modifier.weight(minOf(every, bars.size - i).toFloat()), style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = if (every == 1) TextAlign.Center else TextAlign.Start)
            }
        }
        if (cut) Text("The cut bar goes on: ${best?.label}, ${Fmt.dist(best?.value ?: 0.0)}.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
    }
}
