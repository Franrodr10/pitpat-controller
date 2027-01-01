package io.github.franrodr10.gastos.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Claro = lightColorScheme(
    primary = Color(0xFF0B5A5E), onPrimary = Color.White, primaryContainer = Color(0xFFD3E8E7), onPrimaryContainer = Color(0xFF06393B),
    secondary = Color(0xFF0B5A5E), onSecondary = Color.White, tertiary = Color(0xFF7A4B00),
    secondaryContainer = Color(0xFFD3E8E7), onSecondaryContainer = Color(0xFF06393B),
    background = Color(0xFFF5F7F7), onBackground = Color(0xFF142020), surface = Color(0xFFF5F7F7), onSurface = Color(0xFF142020),
    surfaceVariant = Color(0xFFE6ECEB), onSurfaceVariant = Color(0xFF526160), outline = Color(0xFF7C8A89), outlineVariant = Color(0xFFD3DBDA),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color(0xFFEDF1F0), surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFE6ECEB), error = Color(0xFFAE2B20),
)

private val Oscuro = darkColorScheme(
    primary = Color(0xFF7FCFCB), onPrimary = Color(0xFF00302F), primaryContainer = Color(0xFF17494A), onPrimaryContainer = Color(0xFFCDEDEB),
    secondary = Color(0xFF7FCFCB), onSecondary = Color(0xFF00302F), tertiary = Color(0xFFF3C77A),
    secondaryContainer = Color(0xFF17494A), onSecondaryContainer = Color(0xFFCDEDEB),
    background = Color(0xFF0E1414), onBackground = Color(0xFFE2EAE9), surface = Color(0xFF0E1414), onSurface = Color(0xFFE2EAE9),
    surfaceVariant = Color(0xFF253130), onSurfaceVariant = Color(0xFFA9B7B6), outline = Color(0xFF7F8D8C), outlineVariant = Color(0xFF2D3A39),
    surfaceContainerLowest = Color(0xFF171F1F), surfaceContainerLow = Color(0xFF171F1F), surfaceContainer = Color(0xFF151D1D),
    surfaceContainerHigh = Color(0xFF1D2727), surfaceContainerHighest = Color(0xFF253130), error = Color(0xFFFFB4A9),
)

/** Lo que Material no nombra: dinero que entra y avisos. */
@Immutable
data class Extra(val entra: Color, val aviso: Color, val fondoAviso: Color)

val LocalExtra = staticCompositionLocalOf { Extra(Color.Unspecified, Color.Unspecified, Color.Unspecified) }

/** Cifras de ancho fijo, para que los importes cuadren en columna. */
val Cifras = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun Tema(contenido: @Composable () -> Unit) {
    val oscuro = isSystemInDarkTheme()
    val extra = if (oscuro) Extra(Color(0xFF8BD6A3), Color(0xFFF3C77A), Color(0xFF3A2E15)) else Extra(Color(0xFF1B7340), Color(0xFF7A4B00), Color(0xFFFCEFD6))
    val base = Typography()
    CompositionLocalProvider(LocalExtra provides extra) {
        MaterialTheme(
            colorScheme = if (oscuro) Oscuro else Claro,
            typography = base.copy(
                headlineMedium = base.headlineMedium.copy(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
                titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
                titleSmall = base.titleSmall.copy(letterSpacing = 0.sp),
                bodyLarge = base.bodyLarge.copy(letterSpacing = 0.sp),
                bodyMedium = base.bodyMedium.copy(letterSpacing = 0.sp),
                labelLarge = base.labelLarge.copy(letterSpacing = 0.sp),
            ),
            content = contenido,
        )
    }
}
