package app.geotracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DayMathTest {
    private val min = 60_000L

    @Test fun spansAreClippedToTheDayAndInOrder() {
        val visits = listOf(Visit(-50, 40, 0.0, 0.0, 50.0, 3), Visit(200, 300, 0.0, 0.0, 50.0, 3))
        val trips = listOf(Trip(40, 80, 900.0, "walk", 1.0))
        assertEquals(listOf(Span(0, 40, null), Span(40, 80, "walk")), spans(visits, trips, 0, 100))
    }

    @Test fun positionLiesBetweenTheFixesAround() {
        val path = listOf(Fix(100, 10.0, 20.0), Fix(200, 12.0, 24.0))
        val p = positionAt(path, 150)!!
        assertEquals(11.0, p.lat, 1e-9); assertEquals(22.0, p.lon, 1e-9)
        assertEquals(path[0], positionAt(path, 5)); assertEquals(path[1], positionAt(path, 999)); assertEquals(path[1], positionAt(path, 200))
        assertNull(positionAt(emptyList(), 1))
    }

    @Test fun replayMovesByDistanceNotTime() {
        // Eight hours at a desk, then ten minutes of moving: half way through is half the way, not the desk.
        val path = List(97) { Fix(it * 5 * min, 52.5, 13.4) } + List(10) { Fix(480 * min + (it + 1) * min, 52.5, 13.4 + (it + 1) * 0.002) }
        val r = Replay(path)
        assertTrue(r.worthwhile)
        assertEquals(13.41, r.at(0.5).lon, 1e-4)
        assertTrue(r.at(0.5).ts > 480 * min)
        assertEquals(path.last().lon, r.at(1.0).lon, 1e-9)
        assertTrue(r.seconds in 6.0..20.0)
    }

    @Test fun replayNeedsSomewhereToGo() {
        assertFalse(Replay(emptyList()).worthwhile)
        assertFalse(Replay(listOf(Fix(0, 1.0, 1.0))).worthwhile)
        assertFalse(Replay(List(50) { Fix(it * min, 52.5, 13.4) }).worthwhile)
    }

    @Test fun topSpeedIgnoresOneSpike() {
        val steady = List(60) { Fix(it * 10_000L, 52.5, 13.4 + it * 0.0005) } // about 3.4 m/s
        val spiked = steady.toMutableList().also { it[30] = it[30].copy(lon = it[30].lon + 0.02) }
        assertEquals(3.4, topSpeed(steady)!!, 0.1)
        assertEquals(3.4, topSpeed(spiked)!!, 0.1)
        assertNull(topSpeed(steady.take(3)))
    }

    @Test fun changeNeedsSomethingToCompareWith() {
        assertEquals(50, change(15_000.0, 10_000.0)); assertEquals(-100, change(0.0, 10_000.0))
        assertNull(change(5_000.0, 0.0)); assertNull(change(1e9, 2_000.0))
    }

    @Test fun aRunningPeriodIsComparedDayForDay() {
        fun d(y: Int, m: Int, day: Int) = LocalDate.of(y, m, day)
        val month = { x: LocalDate -> x.minusMonths(1) }
        assertEquals(d(2026, 11, 1) to d(2026, 11, 25), previousPeriod(d(2026, 12, 1), d(2026, 12, 31), d(2026, 12, 25), month))
        assertEquals(d(2026, 11, 1) to d(2026, 11, 30), previousPeriod(d(2026, 12, 1), d(2026, 12, 31), d(2027, 1, 3), month))
        // The 30th of March has no counterpart in February.
        assertEquals(d(2026, 2, 1) to d(2026, 2, 28), previousPeriod(d(2026, 3, 1), d(2026, 3, 31), d(2026, 3, 30), month))
    }

    @Test fun defaultsAreTheBalancedPreset() {
        assertEquals(Quality.Balanced, Quality.of(10, 0, 50, true, 120))
        assertNull(Quality.of(10, 0, 50, false, 120)); assertNull(Quality.of(7, 0, 50, true, 120))
    }
}
