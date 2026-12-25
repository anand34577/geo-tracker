package app.geotracker

import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.geotracker.ui.GeoTheme
import app.geotracker.ui.InsightsScreen
import app.geotracker.ui.MapScreen
import app.geotracker.ui.PlacesScreen
import app.geotracker.ui.SettingsScreen
import app.geotracker.ui.TimelineScreen
import app.geotracker.ui.Welcome
import app.geotracker.ui.rememberReadiness
import app.geotracker.ui.rememberStart
import app.geotracker.ui.settle
import java.time.LocalDate

enum class Tab(val label: String, val icon: ImageVector, val selected: ImageVector) {
    Map("Map", Icons.Outlined.Map, Icons.Rounded.Map),
    Timeline("Timeline", Icons.Outlined.Timeline, Icons.Rounded.Timeline),
    Insights("Insights", Icons.Outlined.BarChart, Icons.Rounded.BarChart),
    Places("Places", Icons.Outlined.Place, Icons.Rounded.Place),
    Settings("Settings", Icons.Outlined.Settings, Icons.Rounded.Settings),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (App.prefs.tracking && !TrackingService.state.value.running) runCatching { TrackingService.start(this) }
        setContent {
            val version by App.prefs.version.collectAsState()
            val system = isSystemInDarkTheme()
            val dark = when (App.prefs.theme.also { version }) { "light" -> false; "dark" -> true; else -> system }
            // Re-applied only when the theme flips, not on every recomposition.
            SideEffect {
                enableEdgeToEdge(
                    statusBarStyle = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0),
                    navigationBarStyle = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0),
                )
            }
            var tab by rememberSaveable { mutableStateOf(Tab.Map) }
            var day by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
            var connecting by rememberSaveable { mutableStateOf(false) }
            val states = rememberSaveableStateHolder() // each tab keeps its scroll position and choices
            BackHandler(tab != Tab.Map) { tab = Tab.Map }

            GeoTheme(dark) {
                Scaffold(containerColor = MaterialTheme.colorScheme.background, bottomBar = { BottomBar(tab) { tab = it } }) { pad ->
                    // Consume the bar's inset so a screen's imePadding() only adds what the keyboard
                    // covers beyond the bottom bar, instead of stacking on top of it.
                    val bottom = pad.calculateBottomPadding()
                    Box(Modifier.fillMaxSize().padding(bottom = bottom).consumeWindowInsets(PaddingValues(bottom = bottom))) {
                        val openDay: (LocalDate) -> Unit = { day = it.toString(); tab = Tab.Timeline }
                        // The map stays alive under the other tabs: loading it again on every visit is what makes a map app feel slow.
                        Box(if (tab == Tab.Map) Modifier else Modifier.clearAndSetSemantics {}) {
                            MapScreen(dark, tab == Tab.Map, openDay) { tab = Tab.Settings }
                        }
                        AnimatedContent(tab, transitionSpec = {
                            (fadeIn(settle(260)) + scaleIn(settle(260), initialScale = 0.98f)) togetherWith fadeOut(tween(120))
                        }, label = "tab") { t ->
                            if (t != Tab.Map) Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                                states.SaveableStateProvider(t) {
                                    when (t) {
                                        Tab.Timeline -> TimelineScreen(dark, LocalDate.parse(day)) { day = it.toString() }
                                        Tab.Insights -> InsightsScreen(dark, openDay) { tab = Tab.Map }
                                        Tab.Places -> PlacesScreen(dark)
                                        else -> SettingsScreen(connecting) { connecting = it }
                                    }
                                }
                            } else Box(Modifier.fillMaxSize())
                        }
                    }
                }
                // Asked once, and never of someone who already uses the app.
                val start = rememberStart(rememberReadiness())
                val points by remember { App.db.points().count() }.collectAsState(-1)
                AnimatedVisibility(!App.prefs.welcomed && points == 0 && !App.prefs.connected && !App.prefs.tracking, enter = fadeIn(), exit = fadeOut(settle(400)) + scaleOut(settle(400), 1.06f)) {
                    BackHandler { App.prefs.welcomed = true }
                    Welcome(
                        start = { App.prefs.welcomed = true; start() },
                        connect = { App.prefs.welcomed = true; connecting = true; tab = Tab.Settings },
                        later = { App.prefs.welcomed = true },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // A background start can have been refused while the app was gone (Android 12+); with the
        // app in the foreground starting is always allowed, so tracking picks back up here.
        if (App.prefs.tracking && !TrackingService.state.value.running) TrackingService.start(this)
    }
}

@Composable
private fun BottomBar(tab: Tab, open: (Tab) -> Unit) {
    val haptic = LocalHapticFeedback.current
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
        Tab.entries.forEach { t ->
            val on = tab == t
            val pop by animateFloatAsState(if (on) 1f else 0.92f, spring(0.45f, 500f), label = "icon")
            NavigationBarItem(
                selected = on, onClick = { if (!on) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); open(t) },
                icon = { Icon(if (on) t.selected else t.icon, null, Modifier.graphicsLayer { scaleX = pop; scaleY = pop }) },
                // Five labels share one row: past 130% they would be cut off, so they stop growing there.
                label = {
                    val d = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(d.density, minOf(d.fontScale, 1.3f))) { Text(t.label, maxLines = 1) }
                },
                colors = NavigationBarItemDefaults.colors(
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                ),
            )
        }
    }
}
