package org.sonorahq.sonora.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.sonorahq.sonora.R

// The two built-in themes of the desktop app, crates/ui/src/theme.rs.
private val Dark = darkColorScheme(
    primary = Color(0xFFFAFAFA), onPrimary = Color(0xFF171717),
    primaryContainer = Color(0xFF262626), onPrimaryContainer = Color(0xFFFAFAFA),
    secondary = Color(0xFFFAFAFA), onSecondary = Color(0xFF171717),
    secondaryContainer = Color(0xFF262626), onSecondaryContainer = Color(0xFFFAFAFA),
    tertiary = Color(0xFFFAFAFA), onTertiary = Color(0xFF171717),
    background = Color(0xFF0B0B0B), onBackground = Color(0xFFFAFAFA),
    surface = Color(0xFF0B0B0B), onSurface = Color(0xFFFAFAFA),
    surfaceVariant = Color(0xFF262626), onSurfaceVariant = Color(0xFF919191),
    surfaceContainerLowest = Color(0xFF070707), surfaceContainerLow = Color(0xFF141414),
    surfaceContainer = Color(0xFF141414), surfaceContainerHigh = Color(0xFF171717),
    surfaceContainerHighest = Color(0xFF262626),
    surfaceTint = Color.Transparent,
    inverseSurface = Color(0xFFFAFAFA), inverseOnSurface = Color(0xFF171717), inversePrimary = Color(0xFF171717),
    outline = Color(0xFF505050), outlineVariant = Color(0xFF262626),
    error = Color(0xFFFF6369), onError = Color(0xFF171717),
)

private val Light = lightColorScheme(
    primary = Color(0xFF171717), onPrimary = Color(0xFFFAFAFA),
    primaryContainer = Color(0xFFE5E5E5), onPrimaryContainer = Color(0xFF171717),
    secondary = Color(0xFF171717), onSecondary = Color(0xFFFAFAFA),
    secondaryContainer = Color(0xFFE5E5E5), onSecondaryContainer = Color(0xFF171717),
    tertiary = Color(0xFF171717), onTertiary = Color(0xFFFAFAFA),
    background = Color(0xFFFAFAFA), onBackground = Color(0xFF171717),
    surface = Color(0xFFFAFAFA), onSurface = Color(0xFF171717),
    surfaceVariant = Color(0xFFE5E5E5), onSurfaceVariant = Color(0xFF5E5E5E),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF5F5F5), surfaceContainerHigh = Color(0xFFF5F5F5),
    surfaceContainerHighest = Color(0xFFE5E5E5),
    surfaceTint = Color.Transparent,
    inverseSurface = Color(0xFF171717), inverseOnSurface = Color(0xFFFAFAFA), inversePrimary = Color(0xFFFAFAFA),
    outline = Color(0xFF9B9B9B), outlineVariant = Color(0xFFE5E5E5),
    error = Color(0xFFDC2626), onError = Color(0xFFFAFAFA),
)

private val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

private val Type = Typography().run {
    fun TextStyle.inter(weight: FontWeight? = null) = copy(fontFamily = Inter, fontWeight = weight ?: fontWeight)
    Typography(
        displayLarge = displayLarge.inter(), displayMedium = displayMedium.inter(), displaySmall = displaySmall.inter(),
        headlineLarge = headlineLarge.inter(FontWeight.Bold), headlineMedium = headlineMedium.inter(FontWeight.Bold),
        headlineSmall = headlineSmall.inter(FontWeight.Bold), titleLarge = titleLarge.inter(FontWeight.SemiBold),
        titleMedium = titleMedium.inter(FontWeight.SemiBold), titleSmall = titleSmall.inter(FontWeight.SemiBold),
        bodyLarge = bodyLarge.inter(), bodyMedium = bodyMedium.inter(), bodySmall = bodySmall.inter(),
        labelLarge = labelLarge.inter(), labelMedium = labelMedium.inter(), labelSmall = labelSmall.inter(),
    )
}

@Composable
fun SonoraTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (isSystemInDarkTheme()) Dark else Light,
    typography = Type,
    shapes = Shapes(
        extraSmall = RoundedCornerShape(4.dp), small = RoundedCornerShape(6.dp), medium = RoundedCornerShape(8.dp),
        large = RoundedCornerShape(12.dp), extraLarge = RoundedCornerShape(16.dp),
    ),
    content = content,
)
