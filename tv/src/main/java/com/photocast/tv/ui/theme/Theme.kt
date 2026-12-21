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

private val TvBg = Color(0xFF0F141E)
private val TvSurface = Color(0xFF182030)
private val TvSurfaceVariant = Color(0xFF212C42)
private val TvAmber = Color(0xFFF2B861)
private val TvAmberDark = Color(0xFF47300A)
private val TvBlue = Color(0xFF5BA4CF)
private val TvInk = Color(0xFFF1F4F9)
private val TvMuted = Color(0xFFA7B3C7)
val TvEmerald = Color(0xFF56C596)

private val DisplayFont = FontFamily(Font(R.font.space_grotesk, FontWeight.Bold))
private val BodyFont = FontFamily(Font(R.font.plus_jakarta_sans, FontWeight.Normal))

@OptIn(ExperimentalTvMaterial3Api::class)
private val PhotoCastTvColors = darkColorScheme(
  primary = TvAmber,
  onPrimary = TvAmberDark,
  primaryContainer = TvAmberDark,
  onPrimaryContainer = TvAmber,
  secondary = TvBlue,
  onSecondary = TvBg,
  background = TvBg,
  onBackground = TvInk,
  surface = TvSurface,
  onSurface = TvInk,
  surfaceVariant = TvSurfaceVariant,
  onSurfaceVariant = TvMuted,
)

@OptIn(ExperimentalTvMaterial3Api::class)
private val PhotoCastTvTypography = Typography(
  displaySmall = TextStyle(
    fontFamily = DisplayFont,
    fontWeight = FontWeight.Bold,
    fontSize = 36.sp,
    lineHeight = 42.sp,
  ),
  headlineSmall = TextStyle(
    fontFamily = DisplayFont,
    fontWeight = FontWeight.SemiBold,
    fontSize = 24.sp,
    lineHeight = 30.sp,
  ),
  bodyLarge = TextStyle(
    fontFamily = BodyFont,
    fontWeight = FontWeight.Normal,
    fontSize = 18.sp,
    lineHeight = 26.sp,
  ),
  bodyMedium = TextStyle(
    fontFamily = BodyFont,
    fontWeight = FontWeight.Normal,
    fontSize = 15.sp,
    lineHeight = 22.sp,
  ),
  labelLarge = TextStyle(
    fontFamily = BodyFont,
    fontWeight = FontWeight.SemiBold,
    fontSize = 16.sp,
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
