package studio.dxr.animation.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ColorSoftRed = androidx.compose.ui.graphics.Color(0xFFFF8AA0)

private val DxrDarkColorScheme = darkColorScheme(
    primary = DxrRed,
    onPrimary = DxrInkPrimary,
    primaryContainer = DxrRedContainer,
    onPrimaryContainer = ColorSoftRed,
    secondary = DxrMagenta,
    onSecondary = DxrInkPrimary,
    secondaryContainer = DxrMagentaContainer,
    onSecondaryContainer = DxrInkPrimary,
    tertiary = DxrCyan,
    onTertiary = DxrVoidBlack,
    tertiaryContainer = DxrCyanContainer,
    onTertiaryContainer = DxrCyan,
    background = DxrVoidBlack,
    onBackground = DxrInkPrimary,
    surface = DxrObsidian,
    onSurface = DxrInkPrimary,
    surfaceVariant = DxrCharcoal,
    onSurfaceVariant = DxrInkSecondary,
    surfaceContainerLowest = DxrVoidBlack,
    surfaceContainerLow = DxrObsidian,
    surfaceContainer = DxrCharcoal,
    surfaceContainerHigh = DxrPanel,
    surfaceContainerHighest = DxrPanelHigh,
    outline = DxrBorder,
    outlineVariant = DxrBorderSubtle,
    error = DxrError,
    onError = DxrVoidBlack,
)

val DxrShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun DxrAnimationTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = DxrDarkColorScheme,
        typography = DxrTypography,
        shapes = DxrShapes,
        content = content,
    )
}
