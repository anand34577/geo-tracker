package app.geotracker.ui

import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.geotracker.App
import app.geotracker.R
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

// Same palette as the web app (web/src/index.css): warm stone neutrals, teal accent.
private val Light = lightColorScheme(
    primary = Color(0xFF0F766E), onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1), onPrimaryContainer = Color(0xFF042F2E),
    secondary = Color(0xFFF97316), onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCFBF1), onSecondaryContainer = Color(0xFF042F2E),
    background = Color(0xFFF6F5F3), onBackground = Color(0xFF1C1917),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF1C1917),
    surfaceVariant = Color(0xFFF5F5F4), onSurfaceVariant = Color(0xFF57534E),
    surfaceContainer = Color(0xFFF5F5F4), surfaceContainerHigh = Color(0xFFEEEDEC),
    surfaceContainerLow = Color(0xFFFAFAF9), surfaceContainerHighest = Color(0xFFE7E5E4),
    outline = Color(0xFFD6D3D1), outlineVariant = Color(0xFFE7E5E4),
    inverseSurface = Color(0xFF292524), inverseOnSurface = Color(0xFFFAFAF9), inversePrimary = Color(0xFF5EEAD4),
    surfaceTint = Color(0xFF0F766E), error = Color(0xFFB91C1C),
    tertiaryContainer = Color(0xFFFEF3C7), onTertiaryContainer = Color(0xFF713F12), // needs attention, not broken
)

private val Dark = darkColorScheme(
    primary = Color(0xFF2DD4BF), onPrimary = Color(0xFF042F2E),
    primaryContainer = Color(0xFF0D2A27), onPrimaryContainer = Color(0xFF99F6E4),
    secondary = Color(0xFFFB923C), onSecondary = Color(0xFF2A1004),
    secondaryContainer = Color(0xFF0D2A27), onSecondaryContainer = Color(0xFF99F6E4),
    background = Color(0xFF0C0A09), onBackground = Color(0xFFFAFAF9),
    surface = Color(0xFF171412), onSurface = Color(0xFFFAFAF9),
    surfaceVariant = Color(0xFF211E1C), onSurfaceVariant = Color(0xFFB8B2AD),
    surfaceContainer = Color(0xFF1C1917), surfaceContainerHigh = Color(0xFF211E1C),
    surfaceContainerLow = Color(0xFF151210), surfaceContainerHighest = Color(0xFF2E2A27),
    outline = Color(0xFF3D3835), outlineVariant = Color(0xFF2A2624),
    inverseSurface = Color(0xFFF5F5F4), inverseOnSurface = Color(0xFF1C1917), inversePrimary = Color(0xFF0F766E),
    surfaceTint = Color(0xFF2DD4BF), error = Color(0xFFF87171),
    tertiaryContainer = Color(0xFF3B2A0A), onTertiaryContainer = Color(0xFFFDE68A),
)

/** Inter, like the web app. One variable file; Android fills in other scripts with its own fonts. */
@OptIn(ExperimentalTextApi::class)
private val Inter = FontFamily(listOf(400, 500, 600, 700).map {
    Font(R.font.inter, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})

private val Type = Typography().run {
    // Tabular digits: numbers that tick (speed, distance, clock) must not make the text jump.
    fun TextStyle.inter(weight: FontWeight? = null, tight: Double = 0.0) =
        copy(fontFamily = Inter, fontWeight = weight ?: fontWeight, letterSpacing = tight.sp, fontFeatureSettings = "tnum")
    copy(
        displayLarge.inter(FontWeight.Bold, -1.5), displayMedium.inter(FontWeight.Bold, -1.2), displaySmall.inter(FontWeight.Bold, -1.0),
        headlineLarge.inter(FontWeight.Bold, -0.8), headlineMedium.inter(FontWeight.Bold, -0.7), headlineSmall.inter(FontWeight.Bold, -0.4),
        titleLarge.inter(FontWeight.SemiBold, -0.3), titleMedium.inter(FontWeight.SemiBold, -0.1), titleSmall.inter(FontWeight.SemiBold),
        bodyLarge.inter(tight = -0.1), bodyMedium.inter(), bodySmall.inter(),
        labelLarge.inter(FontWeight.SemiBold), labelMedium.inter(FontWeight.Medium),
        labelSmall.inter(FontWeight.Medium).copy(fontSize = 12.sp, lineHeight = 16.sp),
    )
}

@Composable
fun isDark(): Boolean = when (App.prefs.theme) {
    "light" -> false
    "dark" -> true
    else -> isSystemInDarkTheme()
}

@Composable
fun GeoTheme(dark: Boolean, content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Type, content = content)

// ── Formatting ───────────────────────────────────────────────

object Fmt {
    private val imperial get() = App.prefs.units == "imperial"
    // The phone's own 12/24-hour switch, which the locale alone doesn't know about.
    private val time get() = DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(App.app)) "HH:mm" else "h:mm a")
    private val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

    fun dist(m: Double): String = if (imperial) {
        val mi = m / 1609.344
        if (mi < 0.1) "${(m * 3.281).toInt()} ft" else if (mi < 10) "%.1f mi".format(mi) else "%,d mi".format(mi.toLong())
    } else {
        if (m < 1000) "${m.toInt()} m" else if (m < 10_000) "%.1f km".format(m / 1000) else "%,d km".format((m / 1000).toLong())
    }

    fun speed(ms: Double): String = if (imperial) "%.0f mph".format(ms * 2.23694) else "%.0f km/h".format(ms * 3.6)

    fun dur(ms: Long): String {
        val d = Duration.ofMillis(ms.coerceAtLeast(0))
        return when {
            d.toDays() >= 2 -> "${d.toDays()} d"
            d.toHours() >= 1 -> "${d.toHours()} h" + (d.toMinutes() % 60).let { if (it > 0) " $it min" else "" } // toMinutesPart() is API 31+
            d.toMinutes() >= 1 -> "${d.toMinutes()} min"
            else -> "${d.seconds} s"
        }
    }

    fun clock(ts: Long): String = time.format(Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()))
    /** A round hour for an axis: "6 AM" or "06:00". */
    fun hour(h: Int): String = java.time.LocalTime.of(h, 0).format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(App.app)) "HH:mm" else "h a"))
    fun dateTime(ts: Long): String = "${date.format(Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()))}, ${clock(ts)}"

    fun ago(ts: Long): String {
        val s = (System.currentTimeMillis() - ts) / 1000
        return when {
            ts <= 0 -> "never"
            s < 60 -> "just now"
            s < 3600 -> "${s / 60} min ago"
            s < 86_400 -> "${s / 3600} h ago"
            s < 2 * 86_400 -> "yesterday"
            else -> "${s / 86_400} days ago"
        }
    }
}

val modes = listOf("walk", "cycle", "drive", "train", "flight", "unknown")

fun modeIcon(m: String): ImageVector = when (m) {
    "walk" -> Icons.AutoMirrored.Rounded.DirectionsWalk
    "cycle" -> Icons.Rounded.DirectionsBike
    "drive" -> Icons.Rounded.DirectionsCar
    "train" -> Icons.Rounded.Train
    "flight" -> Icons.Rounded.Flight
    else -> Icons.Rounded.HelpOutline
}

fun modeLabel(m: String) = when (m) {
    "walk" -> "Walking"; "cycle" -> "Cycling"; "drive" -> "Driving"
    "train" -> "Train"; "flight" -> "Flight"; else -> "Moving"
}

fun modeColor(m: String) = when (m) {
    "walk" -> Color(0xFF16A34A); "cycle" -> Color(0xFFEA7A0C); "drive" -> Color(0xFF2563EB)
    "train" -> Color(0xFF9333EA); "flight" -> Color(0xFFDB2777); else -> Color(0xFF78716C)
}

/** Same icon names as the web app (web/src/components/places.tsx). */
val placeIcons: Map<String, Pair<String, ImageVector>> = linkedMapOf(
    "map-pin" to ("Place" to Icons.Rounded.Place), "home" to ("Home" to Icons.Rounded.Home), "briefcase" to ("Work" to Icons.Rounded.Work),
    "school" to ("School" to Icons.Rounded.School), "gym" to ("Gym" to Icons.Rounded.FitnessCenter), "shop" to ("Shop" to Icons.Rounded.ShoppingCart),
    "coffee" to ("Coffee" to Icons.Rounded.LocalCafe), "food" to ("Food" to Icons.Rounded.Restaurant), "family" to ("Family" to Icons.Rounded.Groups),
    "health" to ("Health" to Icons.Rounded.LocalHospital), "park" to ("Park" to Icons.Rounded.Park), "heart" to ("Favourite" to Icons.Rounded.Favorite),
)

fun placeIcon(name: String?): ImageVector = placeIcons[name]?.second ?: Icons.Rounded.Place
