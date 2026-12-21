package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val PhotoCastDarkColors = darkColorScheme(
  primary = WarmAmber,
  onPrimary = WarmAmberDark,
  primaryContainer = WarmAmberDark,
  onPrimaryContainer = WarmAmber,
  secondary = CastBlue,
  onSecondary = SlateNight,
  secondaryContainer = CastBlueContainer,
  onSecondaryContainer = CastBlue,
  tertiary = CoralAccent,
  onTertiary = SlateNight,
  background = SlateNight,
  onBackground = InkLight,
  surface = SlateCard,
  onSurface = InkLight,
  surfaceVariant = SlateElevated,
  onSurfaceVariant = InkMuted,
  outline = SlateBorder,
)

private val PhotoCastShapes = Shapes(
  small = RoundedCornerShape(10.dp),
  medium = RoundedCornerShape(16.dp),
  large = RoundedCornerShape(24.dp),
)

@Composable
fun MyApplicationTheme(
  content: @Composable () -> Unit,
) {
  MaterialTheme(
    colorScheme = PhotoCastDarkColors,
    typography = PhotoCastTypography,
    shapes = PhotoCastShapes,
    content = content,
  )
}
