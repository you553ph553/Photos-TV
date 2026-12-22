package com.photocast.tv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.photocast.shared.diag.PhotoCastLog
import com.photocast.shared.media.ImageSamplingMath

/**
 * Décodeur d'images sécurisé pour Android TV / Google TV.
 *
 * - Lit d'abord les bornes (inJustDecodeBounds) sans allouer de pixels.
 * - Calcule inSampleSize (puissance de 2) pour supporter les photos 12, 50 et 100 MP sans OOM.
 * - Utilise RGB_565 par défaut (2× moins de RAM que ARGB_8888 pour les photos opaques).
 * - Recycle immédiatement tout bitmap intermédiaire surdimensionné jamais exposé à l'UI.
 * - Rétente automatiquement avec un échantillonnage doublé en cas d'OutOfMemoryError.
 */
object TvBitmapDecoder {

  fun decodeSampled(
    bytes: ByteArray,
    maxWidth: Int,
    maxHeight: Int,
    preferRgb565: Boolean = true,
  ): Bitmap? {
    if (bytes.isEmpty() || maxWidth <= 0 || maxHeight <= 0) return null

    val bounds = BitmapFactory.Options().apply {
      inJustDecodeBounds = true
    }
    try {
      BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    } catch (_: Throwable) {
      return null
    }

    val rawW = bounds.outWidth
    val rawH = bounds.outHeight
    if (rawW <= 0 || rawH <= 0) return null

    val safeTarget = ImageSamplingMath.computeScaledDimensions(
      srcWidth = rawW,
      srcHeight = rawH,
      maxWidth = maxWidth,
      maxHeight = maxHeight,
    )

    var sample = ImageSamplingMath.computeInSampleSize(
      srcWidth = rawW,
      srcHeight = rawH,
      reqWidth = safeTarget.width,
      reqHeight = safeTarget.height,
    )

    var decoded: Bitmap? = null
    repeat(3) { attempt ->
      val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = if (preferRgb565) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        inScaled = false
      }
      decoded = try {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
      } catch (_: OutOfMemoryError) {
        PhotoCastLog.warn(
          "Mémoire TV",
          "OOM au décodage (${rawW}×${rawH}, sample=$sample, essai ${attempt + 1}) — réduction automatique.",
        )
        System.gc()
        sample = (sample * 2).coerceAtMost(64)
        null
      } catch (err: Throwable) {
        PhotoCastLog.warn(
          "Décodage TV",
          "Image illisible (${rawW}×${rawH}) : ${err.message ?: err.javaClass.simpleName}",
        )
        return null
      }
      if (decoded != null) return@repeat
    }

    val source = decoded ?: return null
    val finalTarget = ImageSamplingMath.computeScaledDimensions(
      srcWidth = source.width,
      srcHeight = source.height,
      maxWidth = maxWidth,
      maxHeight = maxHeight,
    )

    if (finalTarget.width >= source.width && finalTarget.height >= source.height) {
      return source
    }

    return try {
      val scaled = Bitmap.createScaledBitmap(source, finalTarget.width, finalTarget.height, true)
      if (scaled !== source) {
        source.recycle()
      }
      scaled
    } catch (_: OutOfMemoryError) {
      PhotoCastLog.warn("Mémoire TV", "OOM lors du redimensionnement final, image échantillonnée conservée.")
      source
    }
  }
}
