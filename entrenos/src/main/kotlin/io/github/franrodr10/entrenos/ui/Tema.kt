package io.github.franrodr10.entrenos.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import io.github.franrodr10.comun.tipografia
import io.github.franrodr10.entrenos.motor.Tipo

private val Claro = lightColorScheme(
    primary = Color(0xFF1B4F94), onPrimary = Color.White, primaryContainer = Color(0xFFD6E4F7), onPrimaryContainer = Color(0xFF0B2F5E),
    secondary = Color(0xFF1B4F94), onSecondary = Color.White, secondaryContainer = Color(0xFFD6E4F7), onSecondaryContainer = Color(0xFF0B2F5E), tertiary = Color(0xFF7A4B00),
    background = Color(0xFFF5F7FA), onBackground = Color(0xFF141A22), surface = Color(0xFFF5F7FA), onSurface = Color(0xFF141A22),
    surfaceVariant = Color(0xFFE5EAF0), onSurfaceVariant = Color(0xFF535F6D), outline = Color(0xFF7D8996), outlineVariant = Color(0xFFD3DAE2),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color(0xFFECF0F5), surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFE5EAF0),
    error = Color(0xFFAE2B20),
)

private val Oscuro = darkColorScheme(
    primary = Color(0xFF9CC2F5), onPrimary = Color(0xFF0A2C57), primaryContainer = Color(0xFF1E416F), onPrimaryContainer = Color(0xFFD9E7FB),
    secondary = Color(0xFF9CC2F5), onSecondary = Color(0xFF0A2C57), secondaryContainer = Color(0xFF1E416F), onSecondaryContainer = Color(0xFFD9E7FB), tertiary = Color(0xFFF3C77A),
    background = Color(0xFF0F131A), onBackground = Color(0xFFE3E8EF), surface = Color(0xFF0F131A), onSurface = Color(0xFFE3E8EF),
    surfaceVariant = Color(0xFF262E39), onSurfaceVariant = Color(0xFFA9B4C2), outline = Color(0xFF808B99), outlineVariant = Color(0xFF2C3541),
    surfaceContainerLowest = Color(0xFF181E27), surfaceContainerLow = Color(0xFF181E27), surfaceContainer = Color(0xFF161B23), surfaceContainerHigh = Color(0xFF1E2530), surfaceContainerHighest = Color(0xFF262E39),
    error = Color(0xFFFFB4A9),
)

/** Un color fijo por deporte, distinguible con daltonismo, y siempre con su nombre al lado. */
@Immutable
data class Extra(val bjj: Color, val boxeo: Color, val gimnasio: Color, val aviso: Color, val fondoAviso: Color) {
    fun de(t: Tipo) = when (t) { Tipo.BJJ -> bjj; Tipo.BOXEO -> boxeo; Tipo.GIMNASIO -> gimnasio }
}

val LocalExtra = staticCompositionLocalOf<Extra> { error("Falta el tema") }

@Composable
fun Tema(contenido: @Composable () -> Unit) {
    val oscuro = isSystemInDarkTheme()
    val extra = if (oscuro) Extra(Color(0xFF338CED), Color(0xFFE76624), Color(0xFF00A888), Color(0xFFF3C77A), Color(0xFF3A2E15))
    else Extra(Color(0xFF257DE0), Color(0xFFF47230), Color(0xFF00B894), Color(0xFF7A4B00), Color(0xFFFCEFD6))
    CompositionLocalProvider(LocalExtra provides extra) { MaterialTheme(if (oscuro) Oscuro else Claro, typography = tipografia(), content = contenido) }
}
