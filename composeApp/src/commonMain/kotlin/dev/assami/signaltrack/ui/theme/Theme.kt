package dev.assami.signaltrack.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.assami.signaltrack.core.model.ProximityLevel
import dev.assami.signaltrack.shared.model.ThemeMode
import dev.assami.signaltrack.ui.SystemBarIcons
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.Font
import signaltrack.composeapp.generated.resources.Res
import signaltrack.composeapp.generated.resources.inter

private val Blue = Color(0xFF0B5FD1)
private val Ink = Color(0xFF0F172A)

private val Light =
    lightColorScheme(
        primary = Blue,
        onPrimary = Color.White,
        primaryContainer = Color(0xFFDBEAFE),
        onPrimaryContainer = Color(0xFF1E3A8A),
        secondary = Color(0xFF0D9488),
        secondaryContainer = Color(0xFFDBEAFE),
        onSecondaryContainer = Blue,
        surfaceContainer = Color.White,
        background = Color(0xFFF8F9FC),
        surface = Color.White,
        onSurface = Ink,
        surfaceVariant = Color(0xFFF1F5F9),
        onSurfaceVariant = Color(0xFF475569),
        error = Color(0xFFB3261E),
        errorContainer = Color(0xFFFEE2E2),
        outline = Color(0xFFCBD5E1),
    )

private val Dark =
    darkColorScheme(
        primary = Color(0xFF93C5FD),
        onPrimary = Color(0xFF0B1B3F),
        primaryContainer = Color(0xFF1E3A8A),
        onPrimaryContainer = Color(0xFFDBEAFE),
        secondary = Color(0xFF5EEAD4),
        secondaryContainer = Color(0xFF1E3A8A),
        onSecondaryContainer = Color(0xFFDBEAFE),
        surfaceContainer = Color(0xFF111827),
        background = Color(0xFF0B1120),
        surface = Color(0xFF111827),
        onSurface = Color(0xFFE5E7EB),
        surfaceVariant = Color(0xFF1F2937),
        onSurfaceVariant = Color(0xFF9CA3AF),
        error = Color(0xFFF87171),
        errorContainer = Color(0xFF7F1D1D),
        outline = Color(0xFF374151),
    )

/** Couleurs de proximité : toujours accompagnées d'un texte et d'une icône (accessibilité, F-UX-03). */
object Proximity {
    fun color(
        level: ProximityLevel,
        dark: Boolean,
    ): Color =
        when (level) {
            ProximityLevel.VERY_CLOSE -> if (dark) Color(0xFF4ADE80) else Color(0xFF0E7A4A)
            ProximityLevel.CLOSE -> if (dark) Color(0xFF93C5FD) else Color(0xFF1668B3)
            ProximityLevel.FAR -> if (dark) Color(0xFFFBBF24) else Color(0xFF9A5B00)
            ProximityLevel.OUT_OF_RANGE -> if (dark) Color(0xFF9CA3AF) else Color(0xFF5F6673)
        }
}

@Composable
fun SignalTheme(
    mode: ThemeMode,
    content: @Composable () -> Unit,
) {
    val dark =
        when (mode) {
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
        }
    SystemBarIcons(dark)
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        shapes =
            Shapes(
                small = RoundedCornerShape(10.dp),
                medium = RoundedCornerShape(16.dp),
                large = RoundedCornerShape(24.dp),
            ),
        typography = interTypography(),
        content = content,
    )
}

/** Inter (police variable, licence OFL incluse dans le fichier), comme sur la maquette. */
@OptIn(ExperimentalResourceApi::class)
@Composable
private fun interTypography(): Typography {
    val inter =
        FontFamily(
            listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map {
                Font(Res.font.inter, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
            },
        )
    val d = Typography()

    fun TextStyle.inter() = copy(fontFamily = inter)
    return Typography(
        displayLarge = d.displayLarge.inter(),
        displayMedium = TextStyle(fontFamily = inter, fontSize = 56.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp),
        displaySmall = d.displaySmall.inter(),
        headlineLarge = d.headlineLarge.inter(),
        headlineMedium = d.headlineMedium.inter(),
        headlineSmall = TextStyle(fontFamily = inter, fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
        titleLarge = d.titleLarge.inter(),
        titleMedium = TextStyle(fontFamily = inter, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
        titleSmall = d.titleSmall.inter(),
        bodyLarge = d.bodyLarge.inter(),
        bodyMedium = d.bodyMedium.inter(),
        bodySmall = d.bodySmall.inter(),
        labelLarge = d.labelLarge.inter(),
        labelMedium = d.labelMedium.inter(),
        labelSmall = d.labelSmall.inter(),
    )
}

@Composable
fun isDark() = MaterialTheme.colorScheme.background.let { it.red + it.green + it.blue < 1.0f }

private val DARK_TONES =
    mapOf(
        Color(0xFF0E7A4A) to Color(0xFF4ADE80),
        Color(0xFF1668B3) to Color(0xFF93C5FD),
        Color(0xFF9A5B00) to Color(0xFFFBBF24),
        Color(0xFFB3261E) to Color(0xFFF87171),
    )

/** Teinte de statut lisible sur le fond courant (4,5:1 au moins, clair comme sombre). */
fun Color.tone(dark: Boolean): Color = if (dark) DARK_TONES[this] ?: this else this
