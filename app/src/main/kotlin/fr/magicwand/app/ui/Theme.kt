package fr.magicwand.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Neutral look until the design is settled. Screens only use the roles of [MaterialTheme], never a color of
 * their own, so the final design can land here without touching them.
 */
@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (dark) darkColorScheme(
        primary = Color(0xFFA8D8C2), onPrimary = Color(0xFF0C3528),
        secondaryContainer = Color(0xFF2B3A34), onSecondaryContainer = Color(0xFFD5F0E3),
        background = Color(0xFF111513), surface = Color(0xFF111513),
        surfaceContainer = Color(0xFF1C2220), surfaceContainerHighest = Color(0xFF2B3230),
    ) else lightColorScheme(
        primary = Color(0xFF1F4D3F), onPrimary = Color.White,
        secondaryContainer = Color(0xFFDDEAE3), onSecondaryContainer = Color(0xFF0C3528),
        background = Color(0xFFF8FAF7), surface = Color(0xFFF8FAF7),
        surfaceContainer = Color(0xFFECF1ED), surfaceContainerHighest = Color(0xFFDFE6E1),
    ),
    content = content,
)
