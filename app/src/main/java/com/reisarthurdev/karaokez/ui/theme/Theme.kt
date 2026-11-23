package com.reisarthurdev.karaokez.ui.theme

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

// Paleta de fallback (Android < 12, sem Material You dinâmico): magenta/roxo do ícone.
private val LightFallback = lightColorScheme(
    primary = Color(0xFF8E2A6B),
    secondary = Color(0xFF6F5866),
    tertiary = Color(0xFF5B4BA8),
)
private val DarkFallback = darkColorScheme(
    primary = Color(0xFFFFAEDB),
    secondary = Color(0xFFDDBECF),
    tertiary = Color(0xFFC7BFFF),
)

@Composable
fun KaraokezTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkFallback
        else -> LightFallback
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}
