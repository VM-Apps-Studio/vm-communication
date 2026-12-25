package com.vmapps.communication.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF006D5B),
    onPrimary = Color.White,
    secondary = Color(0xFF4B635C),
    background = Color(0xFFF6FAF8),
    surface = Color.White
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF69DFC5),
    onPrimary = Color(0xFF00382E),
    secondary = Color(0xFFB2CCC4),
    background = Color(0xFF0E1513),
    surface = Color(0xFF17201D)
)

@Composable
fun VMCommunicationTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
