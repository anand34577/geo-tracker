package app.geotracker.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EventBusy
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.geotracker.App
import app.geotracker.Day
import app.geotracker.Fix
import app.geotracker.PlaceRow
import app.geotracker.Replay
import app.geotracker.Repo
import app.geotracker.Trip
import app.geotracker.Visit
import app.geotracker.distance
import app.geotracker.positionAt
import app.geotracker.spans
import app.geotracker.topSpeed
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maplibre.android.geometry.LatLng

private sealed interface Item {
    val start: Long
    val end: Long
    val key get() = (if (this is V) "v" else "t") + start
    data class V(val v: Visit) : Item { override val start get() = v.start; override val end get() = v.end }
    data class T(val t: Trip) : Item { override val start get() = t.start; override val end get() = t.end }
}

private val Epoch: LocalDate = LocalDate.of(2000, 1, 3) // a Monday, so weeks line up too
private fun page(d: LocalDate) = ChronoUnit.DAYS.between(Epoch, d).toInt()

/** The user opens this to see (or correct) where they were on a day. Swipe sideways for the days around it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineScreen(dark: Boolean, day: LocalDate, setDay: (LocalDate) -> Unit) {
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    // Days already seen come back at once and are refreshed behind the scenes.
    val days = remember { mutableStateMapOf<LocalDate, Day>() }
    var reload by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<Item?>(null) }
    var editing by remember { mutableStateOf<Item?>(null) }
    var picking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var cursor by remember { mutableStateOf<Fix?>(null) }
    var playing by remember { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    val pager = rememberPagerState(page(day)) { page(today) + 1 }

    // The date above and the page below are one thing: whichever moves, the other follows.
    LaunchedEffect(day) {
        val p = page(day)
        if (p != pager.currentPage) { if (abs(p - pager.currentPage) <= 1) pager.animateScrollToPage(p) else pager.scrollToPage(p) }
    }
    LaunchedEffect(pager.settledPage) {
        val d = Epoch.plusDays(pager.settledPage.toLong())
        selected = null; cursor = null; playing = false; error = null
        if (d != day) setDay(d)
    }

    val d = days[day]
    val highlight = remember(selected, d) {
        (selected as? Item.T)?.let { s -> d?.path?.filter { it.ts in s.t.start..s.t.end } }.orEmpty()
    }
    val fit = remember(selected, d) {
        when (val s = selected) {
            is Item.V -> listOf(LatLng(s.v.lat, s.v.lon))
            is Item.T -> highlight.map { it.latLng() }
            null -> (d?.path?.map { it.latLng() }.orEmpty() + d?.visits?.map { LatLng(it.lat, it.lon) }.orEmpty())
        }.takeIf { it.isNotEmpty() }?.let { CameraTarget(it) }
    }
    val replay = remember(d) { d?.let { Replay(it.path) } }
    LaunchedEffect(playing) {
        val r = replay ?: return@LaunchedEffect
        if (!playing) return@LaunchedEffect
        selected = null
        val t0 = withFrameNanos { it }
        while (true) {
            val f = (withFrameNanos { it } - t0) / 1e9 / r.seconds
            cursor = r.at(f)
            if (f >= 1) break
        }
        delay(900); playing = false; cursor = null
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        DayHeader(day, today, setDay) { picking = true }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val peek = maxHeight * 0.58f
            val hidden = maxHeight - peek
            BottomSheetScaffold(
                sheetContent = {
                    HorizontalPager(pager, Modifier.fillMaxSize(), key = { it }) { p ->
                        val date = Epoch.plusDays(p.toLong())
                        LaunchedEffect(date, reload) { days[date] = Repo.day(date) }
                        DayPage(
                            date, days[date], peek, hidden, if (date == day) selected else null, if (date == day) cursor?.ts else null, error,
                            select = { selected = it; playing = false; cursor = null }, edit = { editing = it },
                            scrub = { ts -> playing = false; cursor = ts?.let { t -> positionAt(days[date]?.path.orEmpty(), t)?.copy(ts = t) } },
                        )
                    }
                },
                sheetPeekHeight = peek, sheetContainerColor = MaterialTheme.colorScheme.background, sheetTonalElevation = 0.dp, sheetShadowElevation = 12.dp,
                sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), sheetMaxWidth = 720.dp,
                snackbarHost = {},
            ) {
                Box(Modifier.fillMaxSize()) {
                    GeoMap(
                        MapData(path = d?.path.orEmpty(), trips = d?.trips.orEmpty(), highlight = highlight, visits = d?.visits.orEmpty(), cursor = cursor),
                        Modifier.fillMaxSize(), dark = dark, fit = fit, fitBottomDp = peek.value.toInt(),
                    )
                    androidx.compose.animation.AnimatedVisibility(cursor != null, Modifier.align(Alignment.TopCenter).padding(12.dp), enter = fadeIn() + scaleIn(initialScale = 0.8f), exit = fadeOut()) {
                        val at = cursor?.ts
                        var shown by remember { mutableStateOf("") } // keeps its text while fading out
                        if (at != null) shown = Fmt.clock(at) + (d?.let { labelAt(it, at) }?.let { " · $it" } ?: "")
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.inverseSurface, shadowElevation = 4.dp) {
                            Text(shown, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.inverseOnSurface)
                        }
                    }
                    if (replay?.worthwhile == true) Box(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = peek + 12.dp)) {
                        MapButton(if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, if (playing) "Stop the replay" else "Replay this day", selected = playing) {
                            playing = !playing; cursor = null
                        }
                    }
                }
            }
            SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))
        }
    }

    if (picking) DayPicker(day, today, { picking = false }) { setDay(it) }

    fun run(done: String? = null, undo: (suspend () -> Unit)? = null, action: suspend () -> Unit) {
        editing = null; selected = null
        scope.launch {
            error = runCatching { action(); reload++ }.exceptionOrNull()?.let { it.message ?: "That didn't work. Try again." }
            if (error == null && done != null && snack.showSnackbar(done, undo?.let { "Undo" }, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed && undo != null)
                error = runCatching { undo(); reload++ }.exceptionOrNull()?.message
        }
    }
    when (val e = editing) {
        is Item.V -> VisitSheet(e.v, { editing = null },
            hide = { run("Visit hidden", { Repo.hideVisit(e.v, hidden = false) }) { Repo.hideVisit(e.v) } },
            rename = { name -> run("Renamed to $name") { Repo.renameVisit(e.v, name) } },
            savePlace = { p -> run("${p.name} saved. It names your other visits here too.") { Repo.savePlace(p) } })
        is Item.T -> ModeSheet(e.t, { editing = null }) { mode -> run("Changed to ${modeLabel(mode).lowercase()}", { Repo.setTripMode(e.t, e.t.mode) }) { Repo.setTripMode(e.t, mode) } }
        null -> {}
    }
}

/** What was going on at [ts]: the place's name or how you moved. */
private fun labelAt(d: Day, ts: Long): String? =
    d.trips.firstOrNull { ts > it.start && ts < it.end }?.let { modeLabel(it.mode) }
        ?: d.visits.firstOrNull { ts in it.start..it.end }?.let { it.name ?: "Unnamed place" }

@Composable
private fun DayHeader(day: LocalDate, today: LocalDate, setDay: (LocalDate) -> Unit, pick: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            AnimatedContent(day, Modifier.weight(1f), transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (fadeIn(settle()) + slideInHorizontally(settle()) { dir * it / 6 }) togetherWith (fadeOut(tween(120)) + slideOutHorizontally(settle()) { -dir * it / 6 })
            }, label = "day") { d ->
                Column(Modifier.semantics(mergeDescendants = true) { heading(); liveRegion = LiveRegionMode.Polite }) {
                    Text(when (d) {
                        today -> "Today"
                        today.minusDays(1) -> "Yesterday"
                        else -> d.format(DateTimeFormatter.ofPattern("EEEE"))
                    }, style = MaterialTheme.typography.headlineSmall)
                    Text(d.format(DateTimeFormatter.ofPattern("d MMMM yyyy")), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            androidx.compose.animation.AnimatedVisibility(day != today, enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) { TextButton({ setDay(today) }) { Text("Today") } }
            IconButton(pick) { Icon(Icons.Rounded.CalendarMonth, "Pick a date") }
        }
        WeekStrip(day, today, setDay)
    }
}

/** One week at a time; a dot means something was recorded that day. */
@Composable
private fun WeekStrip(day: LocalDate, today: LocalDate, setDay: (LocalDate) -> Unit) {
    val weeks = rememberPagerState(page(day) / 7) { page(today) / 7 + 1 }
    LaunchedEffect(day) { (page(day) / 7).let { if (it != weeks.currentPage) weeks.animateScrollToPage(it) } }
    val points by App.db.points().count().collectAsState(0)
    HorizontalPager(weeks, contentPadding = PaddingValues(horizontal = 12.dp), key = { it }) { w ->
        val monday = Epoch.plusWeeks(w.toLong())
        val active by produceState(emptySet<LocalDate>(), monday, points > 0) { value = Repo.activeDays(monday) }
        Row(Modifier.fillMaxWidth()) {
            (0L..6L).forEach { i ->
                val d = monday.plusDays(i)
                val on = d == day
                val future = d > today
                val fill by animateColorAsState(if (on) MaterialTheme.colorScheme.primary else Color.Transparent, label = "day")
                val ink = when {
                    on -> MaterialTheme.colorScheme.onPrimary
                    future -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    else -> MaterialTheme.colorScheme.onSurface
                }
                Column(
                    Modifier.weight(1f).padding(horizontal = 2.dp).clip(RoundedCornerShape(14.dp)).background(fill)
                        .selectable(on, enabled = !future, role = Role.Tab) { setDay(d) }.padding(vertical = 6.dp)
                        .clearAndSetSemantics {
                            contentDescription = d.format(DateTimeFormatter.ofPattern("EEEE d MMMM")) + if (d in active) ", recorded" else ", nothing recorded"
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(d.format(DateTimeFormatter.ofPattern("EEEEE")), style = MaterialTheme.typography.labelSmall, color = if (on) ink else ink.copy(alpha = ink.alpha * 0.7f))
                    Text("${d.dayOfMonth}", style = MaterialTheme.typography.titleSmall, color = ink)
                    Box(Modifier.padding(top = 3.dp).size(5.dp).background(if (d in active) (if (on) ink else MaterialTheme.colorScheme.primary) else Color.Transparent, CircleShape))
                }
            }
        }
    }
}

@Composable
private fun DayPage(
    date: LocalDate, d: Day?, visible: Dp, hidden: Dp, selected: Item?, cursor: Long?, error: String?,
    select: (Item?) -> Unit, edit: (Item) -> Unit, scrub: (Long?) -> Unit,
) {
    if (d == null) return DaySkeleton()
    val items = remember(d) { (d.visits.map { Item.V(it) } + d.trips.map { Item.T(it) }).sortedBy { it.start } }
    val (from, to) = remember(date) { Repo.dayRange(date) }
    val isToday = date == LocalDate.now()
    val list = rememberLazyListState()
    val density = LocalDensity.current
    // The sheet reaches below the screen until it's pulled up, so the list can't know that a row it
    // unfolded is out of sight. Move it up here, but never past the top.
    LaunchedEffect(selected) {
        val key = selected?.key ?: return@LaunchedEffect
        delay(280) // unfolded
        val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return@LaunchedEffect
        val limit = with(density) { (visible - 56.dp).toPx() } // 56: the handle above the list and some air
        val over = row.offset + row.size - limit
        if (over > 0) list.animateScrollBy(minOf(over, row.offset.toFloat()), settle())
    }
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = hidden + 24.dp)) {
        if (d.note != null) item { Note(d.note) }
        if (error != null) item { Note(error, error = true) }
        if (items.isEmpty()) {
            item {
                if (d.path.isEmpty()) EmptyState(Icons.Rounded.EventBusy, "Nothing recorded",
                    if (isToday) "Start recording on the Map to fill this day." else "GeoTracker wasn't recording on this day.")
                else EmptyState(Icons.Rounded.HourglassTop, "Just getting started", "Stays and trips appear here after a few minutes.")
            }
            return@LazyColumn
        }
        item(key = "summary") {
            val places = d.visits.size
            Column(Modifier.entrance()) {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.Bottom) {
                    CountUp(d.trips.sumOf { it.distance }, MaterialTheme.typography.headlineMedium, Modifier.padding(end = 12.dp), MaterialTheme.colorScheme.primary, Fmt::dist)
                    Text("${Fmt.dur(d.trips.sumOf { it.end - it.start })} moving · $places ${if (places == 1) "stop" else "stops"}",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 5.dp))
                }
                DayRibbon(
                    remember(d) { spans(d.visits, d.trips, from, to) }, from, to, Modifier.padding(top = 4.dp, bottom = 10.dp),
                    now = if (isToday) System.currentTimeMillis() else null, cursor = cursor, onScrub = scrub,
                    describe = "The day at a glance: $places stops and ${d.trips.size} trips. The list below has the details.",
                )
            }
        }
        itemsIndexed(items, key = { _, it -> it.key }) { i, item ->
            val open = selected == item
            val live = cursor != null && cursor in item.start..item.end
            Row(Modifier.animateItem().entrance(i + 1)) {
                when (item) {
                    is Item.V -> VisitRow(item.v, from, to, isToday && item === items.last(), open, live, i == 0, i == items.lastIndex, { select(if (open) null else item) }) { edit(item) }
                    is Item.T -> TripRow(item.t, d.path, open, live, i == 0, i == items.lastIndex, { select(if (open) null else item) }) { edit(item) }
                }
            }
        }
    }
}

@Composable
private fun DaySkeleton() = Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).clearAndSetSemantics { contentDescription = "Loading" }, verticalArrangement = Arrangement.spacedBy(20.dp)) {
    Skeleton(Modifier.size(120.dp, 30.dp))
    Skeleton(Modifier.fillMaxWidth().height(12.dp), CircleShape)
    repeat(4) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Skeleton(Modifier.size(36.dp), CircleShape); Spacer(Modifier.width(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Skeleton(Modifier.size(150.dp, 16.dp)); Skeleton(Modifier.size(210.dp, 12.dp)) }
        }
    }
}

/** A row on the vertical timeline: a rail on the left, content on the right. Opened, it shows more and what you can do. */
@Composable
private fun Rail(
    open: Boolean, live: Boolean, first: Boolean, last: Boolean, onClick: () -> Unit, node: @Composable () -> Unit, line: Color,
    content: @Composable ColumnScope.() -> Unit,
) {
    val fill by animateColorAsState(if (open || live) MaterialTheme.colorScheme.surface else Color.Transparent, settle(), label = "row")
    val haptic = LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(fill)
            .clickable(onClickLabel = if (open) "Close" else "Show details", role = Role.Button) { haptic.performHapticFeedback(HapticFeedbackType.ContextClick); onClick() }
            .height(IntrinsicSize.Min).padding(horizontal = 8.dp),
    ) {
        Box(Modifier.width(40.dp).fillMaxHeight().drawBehind {
            val y = 32.dp.toPx()
            drawLine(line, Offset(size.width / 2, if (first) y else 0f), Offset(size.width / 2, if (last) y else size.height), 3.dp.toPx())
        }, contentAlignment = Alignment.TopCenter) { Box(Modifier.padding(top = 14.dp).size(36.dp), contentAlignment = Alignment.Center) { node() } }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).padding(vertical = 12.dp).animateContentSize(settle(250)), content = content)
    }
}

@Composable
private fun VisitRow(v: Visit, from: Long, to: Long, latest: Boolean, open: Boolean, live: Boolean, first: Boolean, last: Boolean, onClick: () -> Unit, onEdit: () -> Unit) {
    val ctx = LocalContext.current
    Rail(open, live, first, last, onClick, {
        IconBadge(placeIcon(v.icon), 36, MaterialTheme.colorScheme.onPrimary, if (v.name != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }, MaterialTheme.colorScheme.outline) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(v.name ?: "Unnamed place", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = if (open) 3 else 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(8.dp))
            Text(Fmt.dur(v.end - v.start), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // A night at home runs over midnight: "until 8:24" reads better than a start on another day.
        val times = when {
            v.start < from && (v.end >= to || latest) -> "All day"
            v.start < from -> "Until ${Fmt.clock(v.end)}"
            v.end >= to || latest -> "From ${Fmt.clock(v.start)}"
            else -> "${Fmt.clock(v.start)} – ${Fmt.clock(v.end)}"
        }
        Text(listOfNotNull(times, v.city.takeIf { !open }).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        if (open) {
            v.address?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp)) }
            Actions {
                FilledTonalButton(onEdit) { Icon(Icons.Rounded.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(if (v.name == null) "Name it" else "Edit") }
                OutlinedButton({ openDirections(ctx, v.lat, v.lon, v.name) }) { Icon(Icons.Rounded.Directions, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Directions") }
            }
        }
    }
}

@Composable
private fun TripRow(t: Trip, path: List<Fix>, open: Boolean, live: Boolean, first: Boolean, last: Boolean, onClick: () -> Unit, onEdit: () -> Unit) {
    Rail(open, live, first, last, onClick, { ModeBadge(t.mode, 32) }, modeColor(t.mode).copy(alpha = 0.55f)) {
        val unsure = t.confidence in 0.01..0.6
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(modeLabel(t.mode) + if (unsure) "?" else "", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(Fmt.dist(t.distance), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(if (open) "${Fmt.clock(t.start)} – ${Fmt.clock(t.end)}" else Fmt.dur(t.end - t.start), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (open) {
            val top = remember(t, path) { topSpeed(path.filter { it.ts in t.start..t.end }) }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Stat("Duration", Fmt.dur(t.end - t.start), Modifier.weight(1.2f))
                Stat("Average", Fmt.speed(t.distance / ((t.end - t.start).coerceAtLeast(1) / 1000.0)), Modifier.weight(1f))
                top?.let { Stat("Fastest", Fmt.speed(it), Modifier.weight(1f)) }
            }
            Actions { FilledTonalButton(onEdit) { Icon(Icons.Rounded.SwapHoriz, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(if (unsure) "Not sure. Correct it" else "Change how I travelled") } }
        }
    }
}

@Composable
private fun Actions(content: @Composable () -> Unit) =
    FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPicker(day: LocalDate, today: LocalDate, close: () -> Unit, open: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        yearRange = Epoch.year..today.year,
        selectableDates = object : SelectableDates {
            // The picker speaks UTC midnights; compare calendar dates, not instants, or "today"
            // is unselectable for part of the day east of UTC (e.g. India after 18:30 UTC).
            override fun isSelectableDate(utcTimeMillis: Long) =
                !Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().isAfter(LocalDate.now())
        },
    )
    DatePickerDialog(
        onDismissRequest = close,
        confirmButton = {
            TextButton({
                state.selectedDateMillis?.let { open(maxOf(Epoch, Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())) }
                close()
            }) { Text("Open day") }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    ) { DatePicker(state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModeSheet(t: Trip, close: () -> Unit, pick: (String) -> Unit) {
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).navigationBarsPadding().padding(bottom = 12.dp)) {
            Text("How did you travel?", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 12.dp).semantics { heading() })
            Text("Your correction also counts in Insights.", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            modes.forEach { m ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).selectable(m == t.mode, role = Role.RadioButton) { if (m == t.mode) close() else pick(m) }
                        .padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    ModeBadge(m, 40); Spacer(Modifier.width(16.dp))
                    Text(if (m == "unknown") "Something else" else modeLabel(m), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    if (m == t.mode) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VisitSheet(v: Visit, close: () -> Unit, hide: () -> Unit, rename: (String) -> Unit, savePlace: (PlaceRow) -> Unit) {
    var name by rememberSaveable { mutableStateOf(v.name.orEmpty()) }
    var place by rememberSaveable { mutableStateOf(v.name == null) } // an unnamed spot is usually worth remembering
    val ok = name.isNotBlank() && (place || name.trim() != v.name)
    fun save() {
        if (!ok) return
        if (place) savePlace(PlaceRow(name = name.trim(), lat = v.lat, lon = v.lon, radius = maxOf(50.0, v.radius))) else rename(name.trim())
    }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (v.name == null) "What's this place?" else "Edit visit", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            Text(listOfNotNull(Fmt.dateTime(v.start), Fmt.dur(v.end - v.start), v.address).joinToString(" · "), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(name, { name = it.take(80) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { save() }))
            if (v.icon == null) Toggle("Remember this place", "Every visit here gets this name, past and future.", place) { place = it }
            Button(::save, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = ok, shape = RoundedCornerShape(18.dp)) { Text(if (place) "Save place" else "Rename this visit") }
            TextButton(hide, Modifier.align(Alignment.CenterHorizontally), colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Icon(Icons.Rounded.VisibilityOff, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Hide this visit")
            }
        }
    }
}
