package com.photocast.tv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import com.photocast.tv.R

private val TvObsidian = Color(0xFF070A10)
private val TvSurface = Color(0xFF101724)
private val TvSurfaceVariant = Color(0xFF1A2438)
private val TvSurfaceBorder = Color(0xFF2B3A57)
private val TvAmber = Color(0xFFF5B951)
private val TvAmberDark = Color(0xFF3A2404)
private val TvIceBlue = Color(0xFF67B7E8)
private val TvCoral = Color(0xFFF27676)
private val TvInk = Color(0xFFF4F7FC)
private val TvMuted = Color(0xFF9AA8BF)

val TvEmerald = Color(0xFF52D19A)
val TvGlassSurface = Color(0xCC0D131F)
val TvGlassRail = Color(0xE60A0F19)
val TvFavoriteRose = TvCoral

private val DisplayFont = FontFamily(Font(R.font.space_grotesk, FontWeight.Bold))
private val BodyFont = FontFamily(Font(R.font.plus_jakarta_sans, FontWeight.Normal))

@OptIn(ExperimentalTvMaterial3Api::class)
private val PhotoCastTvColors = darkColorScheme(
  primary = TvAmber,
  onPrimary = TvAmberDark,
  primaryContainer = TvAmberDark,
  onPrimaryContainer = TvAmber,
  secondary = TvIceBlue,
  onSecondary = TvObsidian,
  tertiary = TvCoral,
  onTertiary = TvObsidian,
  background = TvObsidian,
  onBackground = TvInk,
  surface = TvSurface,
  onSurface = TvInk,
  surfaceVariant = TvSurfaceVariant,
  onSurfaceVariant = TvMuted,
  border = TvSurfaceBorder,
)

@OptIn(ExperimentalTvMaterial3Api::class)
private val PhotoCastTvTypography = Typography(
  displaySmall = TextStyle(
    fontFamily = DisplayFont,
    fontWeight = FontWeight.Bold,
    fontSize = 38.sp,
    lineHeight = 44.sp,
    letterSpacing = (-0.5).sp,
  ),
  headlineSmall = TextStyle(
    fontFamily = DisplayFont,
    fontWeight = FontWeight.SemiBold,
    fontSize = 24.sp,
    lineHeight = 30.sp,
    letterSpacing = (-0.2).sp,
  ),
  titleMedium = TextStyle(
    fontFamily = DisplayFont,
    fontWeight = FontWeight.SemiBold,
    fontSize = 19.sp,
    lineHeight = 24.sp,
  ),
  bodyLarge = TextStyle(
    fontFamily = BodyFont,
    fontWeight = FontWeight.Normal,
    fontSize = 17.sp,
    lineHeight = 24.sp,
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
    fontSize = 15.sp,
    lineHeight = 20.sp,
  ),
)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun PhotoCastTvTheme(content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme = PhotoCastTvColors,
    typography = PhotoCastTvTypography,
    content = content,
  )
}
