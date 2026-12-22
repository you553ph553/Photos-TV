package com.photocast.phone.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.photocast.phone.R

private val ObsidianBg = Color(0xFF070A10)
private val ObsidianCard = Color(0xFF101724)
private val ObsidianElevated = Color(0xFF1A2438)
private val ObsidianBorder = Color(0xFF2B3A57)
private val WarmAmber = Color(0xFFF5B951)
private val WarmAmberDark = Color(0xFF3A2404)
private val IceBlue = Color(0xFF67B7E8)
private val IceBlueContainer = Color(0xFF132E42)
private val CoralAccent = Color(0xFFF27676)
val EmeraldStatus = Color(0xFF52D19A)
private val InkLight = Color(0xFFF4F7FC)
private val InkMuted = Color(0xFF9AA8BF)

private val DisplayFont = FontFamily(Font(R.font.space_grotesk, FontWeight.Bold))
private val BodyFont = FontFamily(Font(R.font.plus_jakarta_sans, FontWeight.Normal))

private val PhoneDarkColors = darkColorScheme(
  primary = WarmAmber,
  onPrimary = WarmAmberDark,
  primaryContainer = WarmAmberDark,
  onPrimaryContainer = WarmAmber,
  secondary = IceBlue,
  onSecondary = ObsidianBg,
  secondaryContainer = IceBlueContainer,
  onSecondaryContainer = IceBlue,
  tertiary = CoralAccent,
  onTertiary = ObsidianBg,
  background = ObsidianBg,
  onBackground = InkLight,
  surface = ObsidianCard,
  onSurface = InkLight,
  surfaceVariant = ObsidianElevated,
  onSurfaceVariant = InkMuted,
  outline = ObsidianBorder,
)

private val PhoneTypography = Typography(
  displaySmall = TextStyle(
    fontFamily = DisplayFont,
    fontWeight = FontWeight.Bold,
    fontSize = 28.sp,
    lineHeight = 34.sp,
    letterSpacing = (-0.4).sp,
  ),
  titleMedium = TextStyle(
    fontFamily = DisplayFont,
    fontWeight = FontWeight.SemiBold,
    fontSize = 17.sp,
    lineHeight = 22.sp,
  ),
  bodyMedium = TextStyle(
    fontFamily = BodyFont,
    fontWeight = FontWeight.Normal,
    fontSize = 14.sp,
    lineHeight = 20.sp,
  ),
  labelLarge = TextStyle(
    fontFamily = BodyFont,
    fontWeight = FontWeight.SemiBold,
    fontSize = 13.sp,
    lineHeight = 18.sp,
  ),
)

private val PhoneShapes = Shapes(
  small = RoundedCornerShape(12.dp),
  medium = RoundedCornerShape(18.dp),
  large = RoundedCornerShape(24.dp),
)

@Composable
fun PhotoCastPhoneTheme(content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme = PhoneDarkColors,
    typography = PhoneTypography,
    shapes = PhoneShapes,
    content = content,
  )
}
