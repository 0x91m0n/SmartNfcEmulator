package xyz.x91m0n.sne.ui

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import xyz.x91m0n.sne.R
import xyz.x91m0n.sne.model.AppThemeMode

val NothingRed = Color(0xFFD71921)
val ActiveGreen = Color(0xFF22C55E)
val WarningAmber = Color(0xFFF59E0B)

val NdotFontFamily = FontFamily(
    Font(R.font.ndot_matrix, FontWeight.Normal),
    Font(R.font.ndot_matrix, FontWeight.Medium),
    Font(R.font.ndot_matrix, FontWeight.SemiBold),
    Font(R.font.ndot_matrix, FontWeight.Bold)
)

@Immutable
data class SneVisuals(
    val isMatrixStyle: Boolean = true,
    val isDark: Boolean = true,
    val cardCorner: Dp = 20.dp,
    val borderWidth: Dp = 1.dp,
    val displayFont: FontFamily = NdotFontFamily,
    val monoFont: FontFamily = FontFamily.Monospace,
    val activeIndicator: Color = ActiveGreen,
    val terminalBg: Color = Color(0xFF08080A)
)

val LocalSneVisuals = staticCompositionLocalOf { SneVisuals() }

private val NothingDarkColors = darkColorScheme(
    primary = NothingRed, onPrimary = Color.White,
    primaryContainer = Color(0xFF2B0E10), onPrimaryContainer = Color(0xFFFFDAD6),
    secondary = ActiveGreen, onSecondary = Color.Black,
    background = Color(0xFF000000), onBackground = Color(0xFFF5F5F7),
    surface = Color(0xFF101013), onSurface = Color(0xFFF5F5F7),
    surfaceVariant = Color(0xFF19191E), onSurfaceVariant = Color(0xFF9A9AA6),
    outline = Color(0xFF282830), outlineVariant = Color(0xFF1C1C22)
)

private val NothingLightColors = lightColorScheme(
    primary = NothingRed, onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE5E6), onPrimaryContainer = Color(0xFF410004),
    secondary = Color(0xFF16A34A), onSecondary = Color.White,
    background = Color(0xFFF3F3F5), onBackground = Color(0xFF0D0D0F),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF0D0D0F),
    surfaceVariant = Color(0xFFE8E8EC), onSurfaceVariant = Color(0xFF5A5A66),
    outline = Color(0xFFD0D0D8), outlineVariant = Color(0xFFE2E2E8)
)

private val CyberTerminalColors = darkColorScheme(
    primary = Color(0xFF00E676), onPrimary = Color(0xFF001A0C),
    primaryContainer = Color(0xFF0A2918), onPrimaryContainer = Color(0xFF9EFFC3),
    secondary = Color(0xFF00E5FF), onSecondary = Color.Black,
    background = Color(0xFF000000), onBackground = Color(0xFFE2F5EA),
    surface = Color(0xFF070D09), onSurface = Color(0xFFE2F5EA),
    surfaceVariant = Color(0xFF0F1B13), onSurfaceVariant = Color(0xFF7CA58A),
    outline = Color(0xFF1B3A26), outlineVariant = Color(0xFF112618)
)

private val NordFrostColors = darkColorScheme(
    primary = Color(0xFF88C0D0), onPrimary = Color(0xFF0D1B22),
    primaryContainer = Color(0xFF263B47), onPrimaryContainer = Color(0xFFD8EFF6),
    secondary = Color(0xFFA3BE8C), onSecondary = Color(0xFF10190C),
    background = Color(0xFF1A1E26), onBackground = Color(0xFFECEFF4),
    surface = Color(0xFF232833), onSurface = Color(0xFFECEFF4),
    surfaceVariant = Color(0xFF2E3440), onSurfaceVariant = Color(0xFFA5B1C2),
    outline = Color(0xFF3E4656), outlineVariant = Color(0xFF2D3340)
)

private val TokyoEmberColors = darkColorScheme(
    primary = Color(0xFFFF6B4A), onPrimary = Color.White,
    primaryContainer = Color(0xFF3D1916), onPrimaryContainer = Color(0xFFFFDAD2),
    secondary = Color(0xFFFFB454), onSecondary = Color(0xFF241500),
    background = Color(0xFF110E1B), onBackground = Color(0xFFF6F2FA),
    surface = Color(0xFF1A1628), onSurface = Color(0xFFF6F2FA),
    surfaceVariant = Color(0xFF241E36), onSurfaceVariant = Color(0xFFA89EC0),
    outline = Color(0xFF372E4F), outlineVariant = Color(0xFF27213A)
)

private val FallbackM3Dark = darkColorScheme(
    primary = Color(0xFFA8C7FA), onPrimary = Color(0xFF062E6F),
    primaryContainer = Color(0xFF0842A0), onPrimaryContainer = Color(0xFFD3E3FD),
    secondary = Color(0xFF7FCFFF),
    background = Color(0xFF111318), surface = Color(0xFF191C22), surfaceVariant = Color(0xFF232730), outline = Color(0xFF3A3F4B)
)

private val FallbackM3Light = lightColorScheme(
    primary = Color(0xFF0B57D0), onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E3FD), onPrimaryContainer = Color(0xFF041E49),
    secondary = Color(0xFF00639B),
    background = Color(0xFFF8F9FC), surface = Color(0xFFFFFFFF), surfaceVariant = Color(0xFFEDF1F7), outline = Color(0xFFC4C7C5)
)

@Composable
fun SneTheme(themeMode: AppThemeMode, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()

    val isDark = when (themeMode) {
        AppThemeMode.NOTHING_LIGHT -> false
        AppThemeMode.MATERIAL_YOU -> systemDark
        else -> true
    }

    val colorScheme = when (themeMode) {
        AppThemeMode.NOTHING_DARK -> NothingDarkColors
        AppThemeMode.NOTHING_LIGHT -> NothingLightColors
        AppThemeMode.CYBER_TERMINAL -> CyberTerminalColors
        AppThemeMode.NORD_FROST -> NordFrostColors
        AppThemeMode.TOKYO_EMBER -> TokyoEmberColors
        AppThemeMode.MATERIAL_YOU -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (systemDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else {
                if (systemDark) FallbackM3Dark else FallbackM3Light
            }
        }
    }

    val visuals = when (themeMode) {
        AppThemeMode.NOTHING_DARK -> SneVisuals(true, true, 20.dp, 1.dp, NdotFontFamily, FontFamily.Monospace, ActiveGreen, Color(0xFF08080A))
        AppThemeMode.NOTHING_LIGHT -> SneVisuals(true, false, 20.dp, 1.dp, NdotFontFamily, FontFamily.Monospace, Color(0xFF16A34A), Color(0xFFEAEAEF))
        AppThemeMode.CYBER_TERMINAL -> SneVisuals(true, true, 14.dp, 1.dp, NdotFontFamily, FontFamily.Monospace, Color(0xFF00E676), Color(0xFF040805))
        AppThemeMode.NORD_FROST -> SneVisuals(false, true, 22.dp, 1.dp, FontFamily.SansSerif, FontFamily.Monospace, Color(0xFFA3BE8C), Color(0xFF14181F))
        AppThemeMode.TOKYO_EMBER -> SneVisuals(false, true, 22.dp, 1.dp, FontFamily.SansSerif, FontFamily.Monospace, Color(0xFFFFB454), Color(0xFF0C0914))
        AppThemeMode.MATERIAL_YOU -> SneVisuals(false, isDark, 26.dp, 0.dp, FontFamily.SansSerif, FontFamily.Monospace, colorScheme.primary, colorScheme.surfaceVariant)
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            @Suppress("DEPRECATION") window.statusBarColor = colorScheme.background.toArgb()
            @Suppress("DEPRECATION") window.navigationBarColor = colorScheme.surface.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !isDark
            controller.isAppearanceLightNavigationBars = !isDark
        }
    }

    CompositionLocalProvider(LocalSneVisuals provides visuals) {
        MaterialTheme(colorScheme = colorScheme, typography = Typography(), content = content)
    }
}
