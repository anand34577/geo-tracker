package app.geotracker

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

// Pure helpers behind the day ribbon, the replay and the comparisons. No Android here, so they are unit tested.

/** A coloured stretch of a day. [mode] is null for a stay. */
data class Span(val from: Long, val to: Long, val mode: String?)

/** The day's stays and trips, clipped to it and in order. */
fun spans(visits: List<Visit>, trips: List<Trip>, from: Long, to: Long): List<Span> =
    (visits.map { Span(it.start, it.end, null) } + trips.map { Span(it.start, it.end, it.mode) })
        .map { it.copy(from = maxOf(it.from, from), to = minOf(it.to, to)) }
        .filter { it.to > it.from }.sortedBy { it.from }

/** Where you were at [ts], between the two fixes around it. Null without a path. */
fun positionAt(path: List<Fix>, ts: Long): Fix? {
    if (path.isEmpty()) return null
    val i = path.binarySearchBy(ts) { it.ts }
    if (i >= 0) return path[i]
    val next = -i - 1
    if (next == 0) return path.first()
    if (next == path.size) return path.last()
    val a = path[next - 1]
    val b = path[next]
    return between(a, b, (ts - a.ts).toDouble() / (b.ts - a.ts))
}

private fun between(a: Fix, b: Fix, f: Double) =
    Fix((a.ts + (b.ts - a.ts) * f).toLong(), a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f)

/** Plays a day back at an even pace over distance, so hours of sitting still take no time. */
class Replay(path: List<Fix>) {
    private val pts = path.filterIndexed { i, _ -> i % (path.size / 1000 + 1) == 0 || i == path.size - 1 }
    private val along = DoubleArray(pts.size)

    init {
        for (i in 1 until pts.size) along[i] = along[i - 1] + distance(pts[i - 1].lat, pts[i - 1].lon, pts[i].lat, pts[i].lon)
    }

    val length get() = along.lastOrNull() ?: 0.0
    /** Too short to be worth watching below 200 m. */
    val worthwhile get() = length >= 200
    /** 6 s for a stroll up to 20 s for a long journey. */
    val seconds get() = (6 + length / 2_000).coerceAtMost(20.0)

    fun at(progress: Double): Fix {
        val d = length * progress.coerceIn(0.0, 1.0)
        var i = along.binarySearch(d)
        if (i < 0) i = -i - 1
        if (i <= 0) return pts.first()
        if (i >= pts.size) return pts.last()
        val gap = along[i] - along[i - 1]
        return between(pts[i - 1], pts[i], if (gap > 0) (d - along[i - 1]) / gap else 1.0)
    }
}

/** Fastest sustained speed (m/s) in these fixes; single GPS spikes are left out. Null when unknown. */
fun topSpeed(pts: List<Fix>): Double? {
    val speeds = pts.zipWithNext { a, b ->
        val dt = (b.ts - a.ts) / 1000.0
        if (dt < 5) null else distance(a.lat, a.lon, b.lat, b.lon) / dt
    }.filterNotNull()
    return if (speeds.size < 5) null else TimelineBuilder.percentile(speeds.toDoubleArray(), 0.95)
}

/** Change in percent, or null when there is too little before to compare with (under 1 km). */
fun change(now: Double, before: Double): Int? =
    if (before < 1000) null else ((now - before) / before * 100).roundToInt().takeIf { it in -100..999 }

/**
 * The period before [from]..[to]. A period still running is compared with the same number of days,
 * otherwise the 3rd of a month always looks like a collapse.
 */
fun previousPeriod(from: LocalDate, to: LocalDate, today: LocalDate, back: (LocalDate) -> LocalDate): Pair<LocalDate, LocalDate> {
    val start = back(from)
    val end = from.minusDays(1)
    if (today >= to) return start to end
    return start to minOf(end, start.plusDays(ChronoUnit.DAYS.between(from, today)))
}

/** How hard the phone works for a detailed track. The numbers behind it stay adjustable. */
enum class Quality(val interval: Int, val minDistance: Int, val maxAccuracy: Int, val stillInterval: Int) {
    Detailed(5, 0, 50, 60), Balanced(10, 0, 50, 120), Saver(30, 20, 50, 300);

    companion object {
        /** Null when the numbers were set by hand. */
        fun of(interval: Int, minDistance: Int, maxAccuracy: Int, adaptive: Boolean, stillInterval: Int) =
            entries.firstOrNull { adaptive && it.interval == interval && it.minDistance == minDistance && it.maxAccuracy == maxAccuracy && it.stillInterval == stillInterval }
    }
}
