package io.github.ezn24.dontspammeau.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// Premium Emerald/Mint Green Palette for Call Blocker (protection, safety)
private val EmeraldPrimary = Color(0xFF00E676)
private val EmeraldDarkPrimary = Color(0xFF107C41)

private val DarkColorScheme = darkColorScheme(
    primary = EmeraldPrimary,
    onPrimary = Color(0xFF00391C),
    primaryContainer = Color(0xFF00532C),
    onPrimaryContainer = Color(0xFF8FFFAD),
    secondary = Color(0xFFB4CBB4),
    onSecondary = Color(0xFF203524),
    background = Color(0xFF121212),
    onBackground = Color(0xFFE2E3DD),
    surface = Color(0xFF1A1C18),
    onSurface = Color(0xFFE2E3DD),
    surfaceVariant = Color(0xFF2E322A),
    onSurfaceVariant = Color(0xFFC2C8BC),
    outline = Color(0xFF8C9388)
)

private val AmoledColorScheme = darkColorScheme(
    primary = EmeraldPrimary,
    onPrimary = Color(0xFF00391C),
    primaryContainer = Color(0xFF00532C),
    onPrimaryContainer = Color(0xFF8FFFAD),
    secondary = Color(0xFFB4CBB4),
    onSecondary = Color(0xFF203524),
    background = Color(0xFF000000),      // Pure black background
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF121212),         // Slightly lighter than black for cards
    onSurface = Color(0xFFE2E3DD),
    surfaceVariant = Color(0xFF1E1E1E),
    onSurfaceVariant = Color(0xFFC2C8BC),
    outline = Color(0xFF333333)
)

private val LightColorScheme = lightColorScheme(
    primary = EmeraldDarkPrimary,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF8FFFAD),
    onPrimaryContainer = Color(0xFF00210E),
    secondary = Color(0xFF526350),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF9FAF7),      // Warm off-white
    onBackground = Color(0xFF1A1C18),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1A1C18),
    surfaceVariant = Color(0xFFDFE4D7),
    onSurfaceVariant = Color(0xFF43483F),
    outline = Color(0xFF73796E)
)

@Composable
fun DontSpamMeTheme(
    themeMode: String = "system", // "light", "dark", "system"
    pureBlackEnabled: Boolean = false,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val darkTheme = isSystemInDarkTheme()
    
    val isDark = when (themeMode) {
        "light" -> false
        "dark" -> true
        else -> darkTheme
    }

    val colorScheme = if (isDark) {
        if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val context = LocalContext.current
            val baseScheme = dynamicDarkColorScheme(context)
            if (pureBlackEnabled) {
                baseScheme.copy(
                    background = Color.Black,
                    surface = Color(0xFF121212),
                    surfaceVariant = Color(0xFF1E1E1E),
                    outline = Color(0xFF333333)
                )
            } else {
                baseScheme
            }
        } else {
            if (pureBlackEnabled) AmoledColorScheme else DarkColorScheme
        }
    } else {
        if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val context = LocalContext.current
            dynamicLightColorScheme(context)
        } else {
            LightColorScheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
