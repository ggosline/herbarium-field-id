package org.herbarium.fieldid.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val ForestDeep = Color(0xFF143624)
val ForestPrimary = Color(0xFF1B5E3A)
val ForestSoft = Color(0xFFE6F4EC)
val ForestBorder = Color(0xFFA7D7BC)

val AppBg = Color(0xFFF6F8F5)
val InkDark = Color(0xFF16211A)
val InkSoft = Color(0xFF4E6054)
val LineSubtle = Color(0xFFDFE7E1)

val CrimsonDeep = Color(0xFF7F1D1D)
val CrimsonMid = Color(0xFFB91C1C)
val GoldAccent = Color(0xFFFBBF24)
val GoldSoft = Color(0xFFFEF3C7)

val AmberBg = Color(0xFFFFFBEB)
val AmberBorder = Color(0xFFF59E0B)
val AmberInk = Color(0xFF78350F)

val OrangeBg = Color(0xFFFFF7ED)
val OrangeBorder = Color(0xFFFB923C)
val OrangeInk = Color(0xFF7C2D12)

private val HerbariumColorScheme = lightColorScheme(
    primary = ForestPrimary,
    onPrimary = Color.White,
    primaryContainer = ForestSoft,
    onPrimaryContainer = ForestDeep,
    secondary = Color(0xFF3E6850),
    onSecondary = Color.White,
    background = AppBg,
    onBackground = InkDark,
    surface = Color.White,
    onSurface = InkDark,
    surfaceVariant = Color(0xFFEEF3EF),
    onSurfaceVariant = InkSoft,
    outline = LineSubtle,
    error = CrimsonMid,
    onError = Color.White
)

@Composable
fun HerbariumTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = HerbariumColorScheme,
        content = content
    )
}
