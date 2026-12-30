package com.shahid.jarvis.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val JarvisBg = Color(0xFF070D14)
val JarvisSurface = Color(0xFF0F1A26)
val JarvisSurfaceElevated = Color(0xFF152536)
val JarvisCyan = Color(0xFF00E5FF)
val JarvisCyanSoft = Color(0xFF80F3FF)
val JarvisMint = Color(0xFF00FFA3)
val JarvisAmber = Color(0xFFFFB300)
val JarvisRed = Color(0xFFFF5252)
val JarvisText = Color(0xFFE8F4F8)
val JarvisTextMuted = Color(0xFF8CA6B5)
val JarvisBorder = Color(0xFF1E3A4F)

private val JarvisColorScheme = darkColorScheme(
    primary = JarvisCyan,
    onPrimary = Color(0xFF00141A),
    secondary = JarvisAmber,
    onSecondary = Color(0xFF1F1400),
    background = JarvisBg,
    onBackground = JarvisText,
    surface = JarvisSurface,
    onSurface = JarvisText,
    surfaceVariant = JarvisSurfaceElevated,
    onSurfaceVariant = JarvisTextMuted,
    error = JarvisRed,
    outline = JarvisBorder
)

@Composable
fun JarvisTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = JarvisColorScheme,
        content = content
    )
}
