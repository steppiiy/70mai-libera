package it.liberafvg.dashcam70mai.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Navy = Color(0xFF0B1F33)
private val Teal = Color(0xFF1F6F73)
private val Surface = Color(0xFFF4F6F8)
private val Card = Color(0xFFFFFFFF)
private val Danger = Color(0xFFB3261E)

private val colors = lightColorScheme(
    primary = Teal,
    onPrimary = Color.White,
    secondary = Navy,
    onSecondary = Color.White,
    background = Surface,
    onBackground = Navy,
    surface = Card,
    onSurface = Navy,
    error = Danger,
    onError = Color.White
)

@Composable
fun MaiTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, content = content)
}
