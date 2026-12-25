package app.geotracker.ui

import android.animation.ValueAnimator
import android.content.Context
import androidx.compose.animation.core.animate
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.geotracker.Fix
import app.geotracker.Person
import app.geotracker.PlaceRow
import app.geotracker.Trip
import app.geotracker.Visit
import app.geotracker.distance
import org.json.JSONObject
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdate
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

// OpenFreeMap: the web app's default basemap. Free, no key, and cacheable for offline use.
fun styleUrl(dark: Boolean) = if (dark) "https://tiles.openfreemap.org/styles/dark" else "https://tiles.openfreemap.org/styles/liberty"

/** Everything a map can show. Each part is only redrawn when that part changes. */
data class MapData(
    val path: List<Fix> = emptyList(),
    val trips: List<Trip> = emptyList(), // colours the path by how you travelled
    val highlight: List<Fix> = emptyList(),
    val visits: List<Visit> = emptyList(),
    val places: List<PlaceRow> = emptyList(),
    val people: List<Person> = emptyList(),
    val me: Fix? = null,
    val cursor: Fix? = null, // where the ribbon or the replay is
    val pick: LatLng? = null,
    val pickRadius: Double = 0.0,
)

/**
 * A request to move the camera. It has identity equality on purpose: asking for the same spot
 * twice (My location, pan away, My location again) must move the camera twice, and a list or a
 * LatLng would compare equal and be ignored.
 */
class CameraTarget(val points: List<LatLng>) {
    constructor(point: LatLng) : this(listOf(point))
}

@Composable
fun GeoMap(
    data: MapData,
    modifier: Modifier = Modifier,
    dark: Boolean,
    fit: CameraTarget? = null,       // fit the camera to these points each time a new target is given
    follow: CameraTarget? = null,    // or centre on its first point
    fitTopDp: Int = 0,               // how much of the map cards cover, above and below
    fitBottomDp: Int = 0,
    active: Boolean = true,          // false stops drawing but keeps the map, so coming back is instant
    onClick: ((LatLng) -> Unit)? = null,
    onLongClick: ((LatLng) -> Unit)? = null,
    onPan: () -> Unit = {},          // a finger moved the map
    onMap: (MapLibreMap) -> Unit = {},
) {
    val ctx = LocalContext.current
    val density = ctx.resources.displayMetrics.density
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongClick by rememberUpdatedState(onLongClick)
    val currentOnPan by rememberUpdatedState(onPan)
    val currentOnMap by rememberUpdatedState(onMap)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = remember { MapView(ctx).apply { onCreate(null) } }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val primary = if (dark) Color(0xFF2DD4BF) else Color(0xFF0F766E)
    val accent = Color(0xFFF97316)

    // Moving the camera is an animation like any other: none when the phone says none.
    fun move(m: MapLibreMap, to: CameraUpdate) {
        if (ValueAnimator.areAnimatorsEnabled()) m.animateCamera(to, 700) else m.moveCamera(to)
    }

    DisposableEffect(lifecycle) {
        onDispose { view.onDestroy() }
    }
    DisposableEffect(lifecycle, active) {
        if (!active) return@DisposableEffect onDispose {}
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStart()
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onResume()
        onDispose {
            lifecycle.removeObserver(obs)
            view.onPause(); view.onStop()
        }
    }

    LaunchedEffect(dark) {
        style = null
        view.getMapAsync { m ->
            if (map == null) { // once per map: a style change must not stack another click listener
                m.uiSettings.isAttributionEnabled = true
                m.uiSettings.isLogoEnabled = false
                m.uiSettings.isCompassEnabled = true
                m.uiSettings.isRotateGesturesEnabled = true
                m.addOnMapClickListener { ll -> currentOnClick?.invoke(ll); currentOnClick != null }
                m.addOnMapLongClickListener { ll -> currentOnLongClick?.invoke(ll); currentOnLongClick != null }
                m.addOnCameraMoveStartedListener { if (it == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) currentOnPan() }
                currentOnMap(m)
            }
            map = m
            m.setStyle(Style.Builder().fromUri(styleUrl(dark))) { s ->
                addLayers(s, primary, accent, dark)
                style = s
            }
        }
    }

    // The credit must stay visible (OpenStreetMap's licence asks for it), so it follows the cards.
    LaunchedEffect(map, fitTopDp, fitBottomDp) {
        val ui = map?.uiSettings ?: return@LaunchedEffect
        ui.setAttributionMargins((8 * density).toInt(), 0, 0, ((fitBottomDp + 8) * density).toInt())
        ui.setCompassMargins(0, ((fitTopDp + 12) * density).toInt(), (16 * density).toInt(), 0)
    }

    style?.let { s ->
        LaunchedEffect(s, data.path, data.trips, data.visits) { s.set("path", coloredPath(data.path, data.trips, data.visits, primary.hex())) }
        LaunchedEffect(s, data.highlight) {
            s.set("highlight", coloredPath(data.highlight, data.trips, data.visits, primary.hex()))
            s.getLayer("path")?.setProperties(lineOpacity(if (data.highlight.isEmpty()) 1f else 0.3f)) // the rest steps back
        }
        LaunchedEffect(s, data.visits) { s.set("visits", visitDots(data.visits)) }
        LaunchedEffect(s, data.places) { s.set("places", placeCircles(data.places)) }
        LaunchedEffect(s, data.people) { s.set("people", peopleDots(data.people)) }
        LaunchedEffect(s, data.cursor) { s.set("cursor", dot(data.cursor)) }
        LaunchedEffect(s, data.pick, data.pickRadius) { s.set("pick", dot(data.pick?.let { Fix(0, it.latitude, it.longitude, acc = data.pickRadius) })) }
        // Fixes come seconds apart: glide to the new one instead of jumping, unless it's far away.
        var drawn by remember { mutableStateOf<Fix?>(null) }
        LaunchedEffect(s, data.me) {
            val to = data.me
            val a = drawn
            if (to != null && a != null && app.geotracker.distance(a.lat, a.lon, to.lat, to.lon) in 0.5..500.0) {
                animate(0f, 1f, animationSpec = settle(900)) { f, _ ->
                    drawn = to.copy(lat = a.lat + (to.lat - a.lat) * f, lon = a.lon + (to.lon - a.lon) * f)
                    s.set("me", dot(drawn))
                }
            }
            drawn = to; s.set("me", dot(to))
        }
    }

    LaunchedEffect(map, fit) {
        val m = map ?: return@LaunchedEffect
        val pts = fit?.points?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
        if (pts.size == 1 || pts.all { it == pts[0] }) move(m, CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(pts[0]).zoom(15.0)
            .padding(0.0, (fitTopDp * density).toDouble(), 0.0, (fitBottomDp * density).toDouble()).build()))
        else {
            val side = (40 * density).toInt()
            // The padding of an earlier centring would add up with the one given here.
            m.moveCamera(CameraUpdateFactory.paddingTo(0.0, 0.0, 0.0, 0.0))
            val top = (fitTopDp * density).toInt() + side
            val bottom = (fitBottomDp * density).toInt() + side
            move(m, CameraUpdateFactory.newLatLngBounds(LatLngBounds.Builder().includes(pts).build(), side, top, side, bottom))
        }
    }

    LaunchedEffect(map, follow) {
        val m = map ?: return@LaunchedEffect
        follow?.points?.firstOrNull()?.let {
            move(m, CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(it).zoom(maxOf(m.cameraPosition.zoom, 15.0))
                .padding(0.0, (fitTopDp * density).toDouble(), 0.0, (fitBottomDp * density).toDouble()).build()))
        }
    }

    AndroidView({ view }, modifier)
}

// A font the map server really has. With the default one the labels fail to load, and MapLibre then
// draws nothing at all from that source: no stops, no family.
private val LabelFont = arrayOf("Noto Sans Bold")

private fun addLayers(s: Style, primary: Color, accent: Color, dark: Boolean) {
    val ink = android.graphics.Color.parseColor(if (dark) "#fafaf9" else "#1c1917")
    val halo = android.graphics.Color.parseColor(if (dark) "#0c0a09" else "#ffffff")
    listOf("path", "highlight", "visits", "places", "people", "me", "cursor", "pick").forEach { s.addSource(GeoJsonSource(it)) }
    s.addLayer(CircleLayer("places", "places").withProperties(
        meterRadius(),
        circleColor(primary.toArgb()), circleOpacity(0.10f), circleStrokeColor(primary.toArgb()), circleStrokeWidth(1f), circleStrokeOpacity(0.5f),
    ))
    s.addLayer(LineLayer("path-casing", "path").withProperties(
        lineColor(halo), lineWidth(8f), lineOpacity(0.85f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND)))
    s.addLayer(LineLayer("path", "path").withProperties(
        lineColor(Expression.get("color")), lineWidth(4.5f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND)))
    s.addLayer(LineLayer("highlight", "highlight").withProperties(
        lineColor(Expression.get("color")), lineWidth(7f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND)))
    s.addLayer(CircleLayer("visits", "visits").withProperties(
        circleRadius(7f), circleColor(android.graphics.Color.WHITE), circleStrokeColor(primary.toArgb()), circleStrokeWidth(3.5f)))
    s.addLayer(SymbolLayer("visit-labels", "visits").withProperties(
        textField(Expression.get("name")), textFont(LabelFont), textSize(12f), textOffset(arrayOf(0f, 1.4f)), textAnchor(Property.TEXT_ANCHOR_TOP),
        textColor(ink), textHaloColor(halo), textHaloWidth(1.5f), textOptional(true)))
    s.addLayer(CircleLayer("people", "people").withProperties(
        circleRadius(9f), circleColor(Expression.get("color")), circleStrokeColor(android.graphics.Color.WHITE), circleStrokeWidth(3f)))
    s.addLayer(SymbolLayer("people-labels", "people").withProperties(
        textField(Expression.get("name")), textFont(LabelFont), textSize(12f), textOffset(arrayOf(0f, 1.5f)), textAnchor(Property.TEXT_ANCHOR_TOP),
        textColor(ink), textHaloColor(halo), textHaloWidth(1.5f)))
    s.addLayer(CircleLayer("me-acc", "me").withProperties(
        meterRadius(),
        circleColor(primary.toArgb()), circleOpacity(0.15f)))
    s.addLayer(CircleLayer("me", "me").withProperties(
        circleRadius(8f), circleColor(primary.toArgb()), circleStrokeColor(android.graphics.Color.WHITE), circleStrokeWidth(3f)))
    s.addLayer(SymbolLayer("place-labels", "places").withProperties(
        textField(Expression.get("name")), textFont(LabelFont), textSize(12f), textOffset(arrayOf(0f, -1.3f)), textAnchor(Property.TEXT_ANCHOR_BOTTOM), textColor(primary.toArgb()), textHaloColor(halo), textHaloWidth(1.5f), textOptional(true)))
    s.addLayer(CircleLayer("cursor", "cursor").withProperties(
        circleRadius(9f), circleColor(ink), circleStrokeColor(halo), circleStrokeWidth(3f)))
    s.addLayer(CircleLayer("pick-radius", "pick").withProperties(
        meterRadius(),
        circleColor(accent.toArgb()), circleOpacity(0.18f), circleStrokeColor(accent.toArgb()), circleStrokeWidth(1.5f)))
    s.addLayer(CircleLayer("pick", "pick").withProperties(
        circleRadius(7f), circleColor(accent.toArgb()), circleStrokeColor(android.graphics.Color.WHITE), circleStrokeWidth(3f)))
}

/**
 * Circles sized in meters: "px" is the radius in pixels at zoom 20 (MapLibre's 512 px tiles are
 * ~0.0746 m/px there at the equator), and base-2 interpolation scales it with zoom exactly.
 */
private fun metersAtZ20(m: Double, lat: Double) = m / (0.0746 * Math.cos(Math.toRadians(lat)))

private fun meterRadius() = circleRadius(Expression.interpolate(Expression.exponential(2), Expression.zoom(),
    Expression.stop(0, 0), Expression.stop(22, Expression.product(Expression.get("px"), Expression.literal(4)))))

private fun pt(lat: Double, lon: Double) = Point.fromLngLat(lon, lat)

private fun Style.set(id: String, fc: FeatureCollection) { getSourceAs<GeoJsonSource>(id)?.setGeoJson(fc) }

private fun Color.hex() = "#%06x".format(toArgb() and 0xFFFFFF)

/**
 * The path in pieces: each trip in its mode's colour, the rest in [base]. While you stayed somewhere
 * GPS scribbles around the spot, so a stay is one point.
 */
private fun coloredPath(path: List<Fix>, trips: List<Trip>, visits: List<Visit>, base: String): FeatureCollection {
    val sorted = trips.sortedBy { it.start }
    val out = ArrayList<Feature>()
    var cur = ArrayList<Fix>()
    var color = base
    fun flush() {
        // Break the line over long silent gaps so we don't draw straight lines across cities.
        splitGaps(cur).filter { it.size > 1 }.forEach { seg ->
            out += Feature.fromGeometry(LineString.fromLngLats(seg.map { pt(it.lat, it.lon) })).apply { addStringProperty("color", color) }
        }
    }
    var t = 0
    var v = 0
    var stay: Visit? = null
    val stays = visits.sortedBy { it.start }
    for (p in path) {
        while (v < stays.size && stays[v].end < p.ts) v++
        val here = stays.getOrNull(v)?.takeIf { p.ts >= it.start }
        if (here != null) {
            if (here !== stay) {
                stay = here
                cur += Fix(p.ts, here.lat, here.lon); flush(); cur = arrayListOf(cur.last())
            }
            continue
        }
        // Leaving a stay: the piece from its centre belongs to what comes next.
        if (stay != null) { stay = null; color = "" }
        while (t < sorted.size && sorted[t].end < p.ts) t++
        val c = sorted.getOrNull(t)?.takeIf { p.ts >= it.start }?.let { modeColor(it.mode).hex() } ?: base
        if (color.isNotEmpty() && c != color && cur.isNotEmpty()) {
            val last = cur.last()
            flush(); cur = arrayListOf(last) // the pieces touch
        }
        color = c
        cur += p
    }
    flush()
    return FeatureCollection.fromFeatures(out)
}

private fun visitDots(visits: List<Visit>) = FeatureCollection.fromFeatures(visits.map { v ->
    Feature.fromGeometry(pt(v.lat, v.lon)).apply { addStringProperty("name", v.name ?: "") }
})

private fun placeCircles(places: List<PlaceRow>) = FeatureCollection.fromFeatures(places.map { p ->
    Feature.fromGeometry(pt(p.lat, p.lon)).apply { addNumberProperty("px", metersAtZ20(p.radius, p.lat)); addStringProperty("name", p.name) }
})

private fun peopleDots(people: List<Person>) = FeatureCollection.fromFeatures(people.mapNotNull { p ->
    p.point?.let { f ->
        Feature.fromGeometry(pt(f.lat, f.lon)).apply {
            addStringProperty("name", p.name); addStringProperty("color", p.color.ifEmpty { "#0d9488" })
        }
    }
})

private fun dot(f: Fix?) = FeatureCollection.fromFeatures(listOfNotNull(f?.let {
    Feature.fromGeometry(pt(it.lat, it.lon)).apply { addNumberProperty("px", metersAtZ20(it.acc ?: 0.0, it.lat)) }
}))

/**
 * Breaks the drawn line where the phone went silent for over [gapMs] and the position jumped by
 * more than 1 km, so an outage (a bus through a tunnel) is not drawn as a made-up straight road.
 */
fun splitGaps(pts: List<Fix>, gapMs: Long = 3 * 60_000): List<List<Fix>> {
    val out = ArrayList<List<Fix>>()
    var cur = ArrayList<Fix>()
    for (p in pts) {
        if (cur.isNotEmpty() && p.ts - cur.last().ts > gapMs && app.geotracker.distance(cur.last().lat, cur.last().lon, p.lat, p.lon) > 1000) {
            out += cur; cur = ArrayList()
        }
        cur += p
    }
    if (cur.isNotEmpty()) out += cur
    return out
}

fun Fix.latLng() = LatLng(lat, lon)

// ── Offline regions ──────────────────────────────────────────

data class Region(val region: OfflineRegion, val name: String, val styleDark: Boolean)

object Offline {
    fun list(ctx: Context, done: (List<Region>) -> Unit) {
        OfflineManager.getInstance(ctx).listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) {
                done(offlineRegions.orEmpty().map { r ->
                    val meta = runCatching { JSONObject(String(r.metadata)) }.getOrNull()
                    Region(r, meta?.optString("name") ?: "Area ${r.id}", meta?.optBoolean("dark") ?: false)
                })
            }
            override fun onError(error: String) = done(emptyList())
        })
    }

    /** Downloads the visible area, zoom [current-1 .. 16], for the given style. */
    fun download(ctx: Context, bounds: LatLngBounds, zoom: Double, dark: Boolean, name: String, progress: (Int, Boolean, String?) -> Unit) {
        val mgr = OfflineManager.getInstance(ctx)
        mgr.setOfflineMapboxTileCountLimit(200_000)
        val def = OfflineTilePyramidRegionDefinition(styleUrl(dark), bounds, maxOf(0.0, zoom - 1), 16.0, ctx.resources.displayMetrics.density)
        val meta = JSONObject().put("name", name).put("dark", dark).toString().toByteArray()
        mgr.createOfflineRegion(def, meta, object : OfflineManager.CreateOfflineRegionCallback {
            override fun onCreate(offlineRegion: OfflineRegion) {
                offlineRegion.setObserver(object : OfflineRegion.OfflineRegionObserver {
                    override fun onStatusChanged(status: OfflineRegionStatus) {
                        val pct = if (status.requiredResourceCount > 0) (100 * status.completedResourceCount / status.requiredResourceCount).toInt() else 0
                        progress(pct, status.isComplete, null)
                        if (status.isComplete) offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                    }
                    override fun onError(error: OfflineRegionError) = progress(0, false, error.message)
                    override fun mapboxTileCountLimitExceeded(limit: Long) = progress(0, true, "Area too large: zoom in and try again")
                })
                offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
            }
            override fun onError(error: String) = progress(0, true, error)
        })
    }
}
