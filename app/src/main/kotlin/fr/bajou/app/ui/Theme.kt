package fr.bajou.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import fr.bajou.app.R

/** Colors of the style guide. Provisional: the whole look is in this file, so that it can change in one place. */
object Palette {
    val Honey = Color(0xFFF59A45)
    val Ink = Color(0xFF231C47)
    val InkSoft = Color(0xFF574F78)
    val Wall = Color(0xFF5B5FA8)
    val Rug = Color(0xFFE9E0F2)
    val Lamp = Color(0xFFFFD48A)
    val Paper = Color(0xFFFFFCFA)
}

/** A pane of glass over the room: [Day] while there is much to sort, [Evening] once it is calm. */
enum class Glass(val pane: Color, val tile: Color, val edge: Color, val text: Color, val softText: Color, val progress: Color) {
    Day(Color(0xBDFFFAF6), Color(0x9EFFFFFF), Color(0xD9FFFFFF), Palette.Ink, Palette.InkSoft, Palette.Honey),
    Evening(Color(0x9E231C47), Color(0x1FFFFFFF), Color(0x42FFFFFF), Color.White, Color(0xFFD9D3EE), Palette.Lamp),
}

private val light = lightColorScheme(
    primary = Palette.Honey, onPrimary = Palette.Ink,
    secondaryContainer = Palette.Rug, onSecondaryContainer = Palette.Ink,
    background = Palette.Paper, onBackground = Palette.Ink, surface = Palette.Paper, onSurface = Palette.Ink,
    onSurfaceVariant = Palette.InkSoft, surfaceContainer = Palette.Rug, surfaceContainerHighest = Palette.Rug,
    inverseSurface = Palette.Ink, inverseOnSurface = Color.White,
)

private val dark = darkColorScheme(
    primary = Palette.Honey, onPrimary = Palette.Ink,
    secondaryContainer = Color(0xFF3A3268), onSecondaryContainer = Color.White,
    background = Color(0xFF17122F), onBackground = Color.White, surface = Color(0xFF17122F), onSurface = Color.White,
    onSurfaceVariant = Color(0xFFD9D3EE), surfaceContainer = Palette.Ink, surfaceContainerHighest = Color(0xFF3A3268),
    inverseSurface = Color.White, inverseOnSurface = Palette.Ink,
)

@OptIn(ExperimentalTextApi::class)
private fun variable(file: Int, vararg weights: Int) = FontFamily(
    weights.map { Font(file, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) },
)

private val headings = variable(R.font.bricolage_grotesque, 700, 800)
private val text = variable(R.font.figtree, 400, 500, 600, 700)

private val typography = Typography().run {
    fun TextStyle.heading(weight: Int) = copy(fontFamily = headings, fontWeight = FontWeight(weight), letterSpacing = (-0.02).em)
    fun TextStyle.body(weight: Int) = copy(fontFamily = text, fontWeight = FontWeight(weight), letterSpacing = 0.em)
    Typography(
        displayLarge.heading(800), displayMedium.heading(800), displaySmall.heading(800),
        headlineLarge.heading(800), headlineMedium.heading(700), headlineSmall.heading(700),
        titleLarge.heading(700), titleMedium.body(700), titleSmall.body(700),
        bodyLarge.body(500), bodyMedium.body(500), bodySmall.body(500),
        // Buttons at 16 sp, and nothing below 14 sp except captions.
        bodyLarge.body(700), bodyMedium.body(600), bodyMedium.body(600),
    )
}

@Composable
fun AppTheme(isDark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) =
    MaterialTheme(if (isDark) dark else light, typography = typography, content = content)

/** For screens set in the room, dark whatever the phone's setting. */
@Composable
fun EveningTheme(content: @Composable () -> Unit) = MaterialTheme(dark, typography = typography, content = content)
