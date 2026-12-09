package com.tazztone.losslesscut.ui.compose.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.tazztone.losslesscut.R

fun getAccentColor(name: String?): Color {
    return when (name?.lowercase()) {
        "purple" -> PurpleAccent
        "green" -> GreenAccent
        "yellow" -> YellowAccent
        "red" -> RedAccent
        "orange" -> OrangeAccent
        else -> CyanAccent
    }
}

private val BaseDarkColorScheme = darkColorScheme(
    primary = CyanAccent,
    onPrimary = Color.Black,
    secondary = SurfaceVariant,
    onSecondary = Color.White,
    surface = DarkGray,
    onSurface = TextColor,
    onSurfaceVariant = OnSurfaceVariant,
    background = DeepDark,
    onBackground = TextColor
)

/**
 * OPPO Sans UI (GB2312 subset) for hanzi and Latin, with the platform default appended so
 * glyphs outside the subset — German umlauts, CJK Extension A — still resolve. Compose has no
 * XML font-family fallback chain, hence the explicit two-entry family here.
 */
private val AppFontFamily = FontFamily(
    Font(R.font.oppo_sans_ui, FontWeight.Normal),
    Font(R.font.oppo_sans_ui, FontWeight.Medium),
    Font(R.font.oppo_sans_ui, FontWeight.SemiBold),
    Font(R.font.oppo_sans_ui, FontWeight.Bold)
)

private val AppTypography = Typography().let { base ->
    Typography(
        displayLarge = base.displayLarge.copy(fontFamily = AppFontFamily),
        displayMedium = base.displayMedium.copy(fontFamily = AppFontFamily),
        displaySmall = base.displaySmall.copy(fontFamily = AppFontFamily),
        headlineLarge = base.headlineLarge.copy(fontFamily = AppFontFamily),
        headlineMedium = base.headlineMedium.copy(fontFamily = AppFontFamily),
        headlineSmall = base.headlineSmall.copy(fontFamily = AppFontFamily),
        titleLarge = base.titleLarge.copy(fontFamily = AppFontFamily),
        titleMedium = base.titleMedium.copy(fontFamily = AppFontFamily),
        titleSmall = base.titleSmall.copy(fontFamily = AppFontFamily),
        bodyLarge = base.bodyLarge.copy(fontFamily = AppFontFamily),
        bodyMedium = base.bodyMedium.copy(fontFamily = AppFontFamily),
        bodySmall = base.bodySmall.copy(fontFamily = AppFontFamily),
        labelLarge = base.labelLarge.copy(fontFamily = AppFontFamily),
        labelMedium = base.labelMedium.copy(fontFamily = AppFontFamily),
        labelSmall = base.labelSmall.copy(fontFamily = AppFontFamily)
    )
}

@Composable
fun LosslessCutTheme(
    accentColorName: String? = null,
    content: @Composable () -> Unit
) {
    val accentColor = remember(accentColorName) { getAccentColor(accentColorName) }
    val colorScheme = remember(accentColor) {
        BaseDarkColorScheme.copy(
            primary = accentColor,
            onPrimary = if (accentColor == YellowAccent || accentColor == CyanAccent || accentColor == GreenAccent) {
                Color.Black
            } else {
                Color.White
            }
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        content = content
    )
}

