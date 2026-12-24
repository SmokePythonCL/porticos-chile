package cl.porticoschile.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import cl.porticoschile.core.Tier
import cl.porticoschile.data.MapTheme

// Respaldo para Android 11 y anteriores: el verde de las señales de autopista
private val Light = lightColorScheme(
    primary = Color(0xFF1C6B50), onPrimary = Color.White, primaryContainer = Color(0xFFA7F2D0), onPrimaryContainer = Color(0xFF00513A),
    secondary = Color(0xFF4C6358), onSecondary = Color.White, secondaryContainer = Color(0xFFCFE9DA), onSecondaryContainer = Color(0xFF354B41),
    tertiary = Color(0xFF3E6374), onTertiary = Color.White, tertiaryContainer = Color(0xFFC1E8FC), onTertiaryContainer = Color(0xFF254B5B),
    background = Color(0xFFF5FBF5), onBackground = Color(0xFF171D1A), surface = Color(0xFFF5FBF5), onSurface = Color(0xFF171D1A),
    surfaceVariant = Color(0xFFDBE5DE), onSurfaceVariant = Color(0xFF404944), outline = Color(0xFF707973), outlineVariant = Color(0xFFBFC9C2),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFEFF5EF), surfaceContainer = Color(0xFFE9EFE9),
    surfaceContainerHigh = Color(0xFFE4EAE4), surfaceContainerHighest = Color(0xFFDEE4DE),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF8BD5B4), onPrimary = Color(0xFF003827), primaryContainer = Color(0xFF00513A), onPrimaryContainer = Color(0xFFA7F2D0),
    secondary = Color(0xFFB3CCBF), onSecondary = Color(0xFF1F352B), secondaryContainer = Color(0xFF354B41), onSecondaryContainer = Color(0xFFCFE9DA),
    tertiary = Color(0xFFA5CCDF), onTertiary = Color(0xFF073543), tertiaryContainer = Color(0xFF254B5B), onTertiaryContainer = Color(0xFFC1E8FC),
    background = Color(0xFF0F1512), onBackground = Color(0xFFDEE4DE), surface = Color(0xFF0F1512), onSurface = Color(0xFFDEE4DE),
    surfaceVariant = Color(0xFF404944), onSurfaceVariant = Color(0xFFBFC9C2), outline = Color(0xFF89938C), outlineVariant = Color(0xFF404944),
    surfaceContainerLowest = Color(0xFF0A0F0D), surfaceContainerLow = Color(0xFF171D1A), surfaceContainer = Color(0xFF1B211E),
    surfaceContainerHigh = Color(0xFF252B28), surfaceContainerHighest = Color(0xFF303633),
)

@Immutable
data class TierColor(val container: Color, val content: Color)

/** Colores de tarifa. No siguen al fondo de pantalla: deben significar siempre lo mismo. */
@Immutable
data class TariffColors(val base: TierColor, val peak: TierColor, val saturation: TierColor) {
    fun of(tier: Tier) = when (tier) {
        Tier.BASE -> base
        Tier.PEAK -> peak
        Tier.SATURATION -> saturation
    }
}

private val LightTariffs = TariffColors(
    TierColor(Color(0xFFC9EED2), Color(0xFF0B4A22)), TierColor(Color(0xFFFFDFA6), Color(0xFF5A3D00)), TierColor(Color(0xFFFFDAD5), Color(0xFF7D1A12)),
)
private val DarkTariffs = TariffColors(
    TierColor(Color(0xFF144D29), Color(0xFFC4F0CE)), TierColor(Color(0xFF5E4100), Color(0xFFFFDFA6)), TierColor(Color(0xFF7D1A12), Color(0xFFFFDAD5)),
)

val LocalTariffColors = staticCompositionLocalOf { LightTariffs }

@Composable
fun MapTheme.isDark() = when (this) {
    MapTheme.SYSTEM -> isSystemInDarkTheme()
    MapTheme.LIGHT -> false
    MapTheme.DARK -> true
}

@Composable
fun porticosColors(dark: Boolean): ColorScheme {
    val context = LocalContext.current
    return when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> if (dark) Dark else Light
    }
}

@Composable
fun PorticosTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scheme = porticosColors(dark)
    CompositionLocalProvider(LocalTariffColors provides if (dark) DarkTariffs else LightTariffs) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
