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

private val SlateNight = Color(0xFF0F141E)
private val SlateCard = Color(0xFF182030)
private val SlateElevated = Color(0xFF212C42)
private val SlateBorder = Color(0xFF2D3B56)
private val WarmAmber = Color(0xFFF2B861)
private val WarmAmberDark = Color(0xFF47300A)
private val CastBlue = Color(0xFF5BA4CF)
private val CastBlueContainer = Color(0xFF16354A)
private val CoralAccent = Color(0xFFE07A5F)
val EmeraldStatus = Color(0xFF56C596)
private val InkLight = Color(0xFFF1F4F9)
private val InkMuted = Color(0xFFA7B3C7)

private val DisplayFont = FontFamily(Font(R.font.space_grotesk, FontWeight.Bold))
private val BodyFont = FontFamily(Font(R.font.plus_jakarta_sans, FontWeight.Normal))

private val PhoneDarkColors = darkColorScheme(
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

private val PhoneTypography = Typography(
  displaySmall = TextStyle(
    fontFamily = DisplayFont,
    fontWeight = FontWeight.Bold,
    fontSize = 30.sp,
    lineHeight = 36.sp,
  ),
  titleMedium = TextStyle(
    fontFamily = DisplayFont,
    fontWeight = FontWeight.SemiBold,
    fontSize = 16.sp,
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
  small = RoundedCornerShape(10.dp),
  medium = RoundedCornerShape(16.dp),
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
