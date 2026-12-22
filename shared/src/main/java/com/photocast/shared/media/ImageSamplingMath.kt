package com.photocast.shared.media

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class TargetDimensions(
  val width: Int,
  val height: Int,
)

data class CacheBudget(
  val totalBytes: Int,
  val thumbBytes: Int,
  val photoBytes: Int,
)

/**
 * Calculs purs (testables sur JVM) pour borner la mémoire et échantillonner
 * les photos très haute définition (12, 50, 100 MP) à la résolution réelle de la TV.
 */
object ImageSamplingMath {
  const val FULL_HD_LONG = 1920
  const val FULL_HD_SHORT = 1080
  const val UHD_LONG = 3840
  const val UHD_SHORT = 2160

  private const val MIN_4K_LONG = 3200
  private const val MIN_4K_SHORT = 1800

  private const val MIN_TOTAL_CACHE_BYTES = 4 * 1024 * 1024
  private const val MAX_TOTAL_CACHE_BYTES = 64 * 1024 * 1024

  /**
   * Retourne la résolution cible de décodage :
   * - max 1920×1080 sur une TV Full HD / HD / intermédiaire ;
   * - 3840×2160 uniquement si l'écran TV est réellement 4K.
   */
  fun resolveTargetDisplaySize(screenWidthPx: Int, screenHeightPx: Int): TargetDimensions {
    val safeW = screenWidthPx.coerceAtLeast(640)
    val safeH = screenHeightPx.coerceAtLeast(360)
    val isLandscape = safeW >= safeH
    val longSide = max(safeW, safeH)
    val shortSide = min(safeW, safeH)

    val is4kTv = longSide >= MIN_4K_LONG && shortSide >= MIN_4K_SHORT
    val capLong = if (is4kTv) UHD_LONG else FULL_HD_LONG
    val capShort = if (is4kTv) UHD_SHORT else FULL_HD_SHORT

    val targetLong = longSide.coerceAtMost(capLong)
    val targetShort = shortSide.coerceAtMost(capShort)

    return if (isLandscape) {
      TargetDimensions(width = targetLong, height = targetShort)
    } else {
      TargetDimensions(width = targetShort, height = targetLong)
    }
  }

  /**
   * Calcule un facteur `inSampleSize` (puissance de 2) garantissant que l'image décodée
   * reste compacte en RAM même pour des capteurs 50 MP ou 100 MP.
   */
  fun computeInSampleSize(
    srcWidth: Int,
    srcHeight: Int,
    reqWidth: Int,
    reqHeight: Int,
    maxPixels: Long = reqWidth.toLong() * reqHeight.toLong() * 2L,
  ): Int {
    if (srcWidth <= 0 || srcHeight <= 0 || reqWidth <= 0 || reqHeight <= 0) return 1
    var sample = 1
    val safeMaxPixels = maxPixels.coerceAtLeast(reqWidth.toLong() * reqHeight.toLong())
    while (sample < 64) {
      val halfW = (srcWidth / sample).coerceAtLeast(1)
      val halfH = (srcHeight / sample).coerceAtLeast(1)
      val pixels = halfW.toLong() * halfH.toLong()
      val fitsBounds = halfW <= reqWidth * 2 && halfH <= reqHeight * 2 && pixels <= safeMaxPixels
      if (fitsBounds) break
      sample *= 2
    }
    return sample
  }

  /**
   * Dimensions finales homothétiques ne dépassant jamais `maxWidth × maxHeight`
   * (sans jamais agrandir une petite image).
   */
  fun computeScaledDimensions(
    srcWidth: Int,
    srcHeight: Int,
    maxWidth: Int,
    maxHeight: Int,
  ): TargetDimensions {
    val safeW = srcWidth.coerceAtLeast(1)
    val safeH = srcHeight.coerceAtLeast(1)
    val capW = maxWidth.coerceAtLeast(1)
    val capH = maxHeight.coerceAtLeast(1)
    val scale = minOf(1.0, capW.toDouble() / safeW, capH.toDouble() / safeH)
    return if (scale >= 1.0) {
      TargetDimensions(safeW, safeH)
    } else {
      TargetDimensions(
        width = (safeW * scale).roundToInt().coerceAtLeast(1),
        height = (safeH * scale).roundToInt().coerceAtLeast(1),
      )
    }
  }

  /**
   * Budget cache mémoire borné à ~1/8 du heap JVM disponible (25 % miniatures, 75 % photos).
   */
  fun computeCacheBudgetBytes(maxMemoryBytes: Long): CacheBudget {
    val oneEighth = (maxMemoryBytes / 8L).coerceIn(
      MIN_TOTAL_CACHE_BYTES.toLong(),
      MAX_TOTAL_CACHE_BYTES.toLong(),
    ).toInt()
    val thumb = (oneEighth / 4).coerceAtLeast(1 * 1024 * 1024)
    val photo = (oneEighth - thumb).coerceAtLeast(2 * 1024 * 1024)
    return CacheBudget(
      totalBytes = thumb + photo,
      thumbBytes = thumb,
      photoBytes = photo,
    )
  }

  fun estimateBitmapBytes(width: Int, height: Int, bytesPerPixel: Int = 2): Long =
    width.coerceAtLeast(0).toLong() * height.coerceAtLeast(0).toLong() * bytesPerPixel.coerceAtLeast(1).toLong()
}
