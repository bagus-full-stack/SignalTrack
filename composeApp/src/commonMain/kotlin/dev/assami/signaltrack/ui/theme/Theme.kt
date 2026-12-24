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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.assami.signaltrack.core.model.ProximityLevel
import dev.assami.signaltrack.shared.model.ThemeMode
import dev.assami.signaltrack.ui.SystemBarIcons

private val Blue = Color(0xFF2563EB)
private val Ink = Color(0xFF0F172A)

private val Light =
    lightColorScheme(
        primary = Blue,
        onPrimary = Color.White,
        primaryContainer = Color(0xFFDBEAFE),
        onPrimaryContainer = Color(0xFF1E3A8A),
        secondary = Color(0xFF0D9488),
        secondaryContainer = Color(0xFFCCFBF1),
        background = Color(0xFFF8FAFC),
        surface = Color.White,
        onSurface = Ink,
        surfaceVariant = Color(0xFFF1F5F9),
        onSurfaceVariant = Color(0xFF475569),
        error = Color(0xFFDC2626),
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
        secondaryContainer = Color(0xFF134E4A),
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
            ProximityLevel.VERY_CLOSE -> if (dark) Color(0xFF4ADE80) else Color(0xFF16A34A)
            ProximityLevel.CLOSE -> if (dark) Color(0xFF5EEAD4) else Color(0xFF0D9488)
            ProximityLevel.FAR -> if (dark) Color(0xFFFBBF24) else Color(0xFFD97706)
            ProximityLevel.OUT_OF_RANGE -> if (dark) Color(0xFF6B7280) else Color(0xFF94A3B8)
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
        typography =
            Typography(
                displayMedium = TextStyle(fontSize = 44.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp),
                headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
                titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
            ),
        content = content,
    )
}

@Composable
fun isDark() = MaterialTheme.colorScheme.background.let { it.red + it.green + it.blue < 1.0f }
