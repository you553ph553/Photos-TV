package com.photocast.shared.media

import com.photocast.shared.diag.PhotoCastLog
import com.photocast.shared.security.TlsIdentity
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageMemoryStressTest {

  private data class MegapixelCase(
    val label: String,
    val width: Int,
    val height: Int,
    val rawRgbaBytes: Long,
  )

  private val megapixelCases = listOf(
    MegapixelCase("12 MP", 4000, 3000, 4000L * 3000L * 4L),
    MegapixelCase("50 MP", 8192, 6144, 8192L * 6144L * 4L),
    MegapixelCase("100 MP", 12000, 8333, 12000L * 8333L * 4L),
  )

  @Test
  fun samplingMath_keeps12_50_100MpBitmapsBoundedOnFullHdAnd4k() {
    val fullHdCap = ImageSamplingMath.resolveTargetDisplaySize(1920, 1080)
    assertEquals(TargetDimensions(1920, 1080), fullHdCap)

    val uhdCap = ImageSamplingMath.resolveTargetDisplaySize(3840, 2160)
    assertEquals(TargetDimensions(3840, 2160), uhdCap)

    // Full HD: max ~4.15 Mo en RGB_565 (jamais les ~48/201/400 Mo bruts)
    val maxFullHdRgb565 = 1920L * 1080L * 2L
    // 4K : max ~16.59 Mo en RGB_565
    val maxUhdRgb565 = 3840L * 2160L * 2L

    for (case in megapixelCases) {
      val fhdSample = ImageSamplingMath.computeInSampleSize(case.width, case.height, fullHdCap.width, fullHdCap.height)
      assertTrue("${case.label} FHD sample should be power of two >= 2", fhdSample >= 2 && (fhdSample and (fhdSample - 1)) == 0)
      val fhdScaled = ImageSamplingMath.computeScaledDimensions(case.width, case.height, fullHdCap.width, fullHdCap.height)
      assertTrue("${case.label} FHD width <= 1920", fhdScaled.width <= fullHdCap.width)
      assertTrue("${case.label} FHD height <= 1080", fhdScaled.height <= fullHdCap.height)
      val fhdBytes = ImageSamplingMath.estimateBitmapBytes(fhdScaled.width, fhdScaled.height, bytesPerPixel = 2)
      assertTrue("${case.label} FHD RGB_565 bytes ($fhdBytes) must fit <= $maxFullHdRgb565", fhdBytes <= maxFullHdRgb565)
      assertTrue("${case.label} FHD must reduce memory > 10x vs raw RGBA", fhdBytes * 10L < case.rawRgbaBytes)

      val uhdSample = ImageSamplingMath.computeInSampleSize(case.width, case.height, uhdCap.width, uhdCap.height)
      assertTrue("${case.label} 4K sample must be power of two >= 1", uhdSample >= 1 && (uhdSample and (uhdSample - 1)) == 0)
      val uhdScaled = ImageSamplingMath.computeScaledDimensions(case.width, case.height, uhdCap.width, uhdCap.height)
      assertTrue("${case.label} 4K width <= 3840", uhdScaled.width <= uhdCap.width)
      assertTrue("${case.label} 4K height <= 2160", uhdScaled.height <= uhdCap.height)
      val uhdBytes = ImageSamplingMath.estimateBitmapBytes(uhdScaled.width, uhdScaled.height, bytesPerPixel = 2)
      assertTrue("${case.label} 4K RGB_565 bytes ($uhdBytes) must fit <= $maxUhdRgb565", uhdBytes <= maxUhdRgb565)
    }
  }

  @Test
  fun resolveTargetDisplaySize_capsNon4kAtFullHdAndAllowsTrue4k() {
    assertEquals(TargetDimensions(1280, 720), ImageSamplingMath.resolveTargetDisplaySize(1280, 720))
    assertEquals(TargetDimensions(1920, 1080), ImageSamplingMath.resolveTargetDisplaySize(1920, 1080))
    // 1440p (2K) reste borné à 1920×1080 car ce n'est pas une vraie TV 4K
    assertEquals(TargetDimensions(1920, 1080), ImageSamplingMath.resolveTargetDisplaySize(2560, 1440))
    assertEquals(TargetDimensions(3840, 2160), ImageSamplingMath.resolveTargetDisplaySize(3840, 2160))
    // Portrait non-4K
    assertEquals(TargetDimensions(1080, 1920), ImageSamplingMath.resolveTargetDisplaySize(1440, 2560))
  }

  @Test
  fun computeCacheBudgetBytes_scalesToOneEighthHeapAndClampsSafely() {
    val mb = 1024 * 1024L
    val b64 = ImageSamplingMath.computeCacheBudgetBytes(64 * mb)
    assertEquals(8 * mb, b64.totalBytes.toLong())
    assertEquals(2 * mb, b64.thumbBytes.toLong())
    assertEquals(6 * mb, b64.photoBytes.toLong())

    val b192 = ImageSamplingMath.computeCacheBudgetBytes(192 * mb)
    assertEquals(24 * mb, b192.totalBytes.toLong())

    val b256 = ImageSamplingMath.computeCacheBudgetBytes(256 * mb)
    assertEquals(32 * mb, b256.totalBytes.toLong())

    val b512 = ImageSamplingMath.computeCacheBudgetBytes(512 * mb)
    assertEquals(64 * mb, b512.totalBytes.toLong())

    // Plafond à 64 Mo même sur très grand heap
    val b2048 = ImageSamplingMath.computeCacheBudgetBytes(2048 * mb)
    assertEquals(64 * mb, b2048.totalBytes.toLong())

    // Plancher à 4 Mo même sur très petit heap
    val b16 = ImageSamplingMath.computeCacheBudgetBytes(16 * mb)
    assertEquals(4 * mb, b16.totalBytes.toLong())
  }

  @Test
  fun rapidPhotoBurst_prefetchesOnlyNextAndPrevious_andKeepsCacheStrictlyBounded() = runBlocking {
    val phoneId = TlsIdentity.generate("PhoneStress")
    val tvId = TlsIdentity.generate("TvStress")
    val token = "stress_session_token_987654"

    val totalPhotos = 40
    val payloadBytes = 256 * 1024 // 256 Ko par photo encodée (simule des clichés haute résolution compressés)
    val items = (1..totalPhotos).map { idx ->
      val dims = megapixelCases[idx % megapixelCases.size]
      MediaItem(
        id = idx.toLong(),
        displayName = "stress_${dims.label.replace(" ", "")}_$idx.jpg",
        albumId = "album_stress",
        albumName = "Rafale",
        mimeType = "image/jpeg",
        type = MediaType.PHOTO,
        dateTakenMillis = 1_700_000_000_000L + idx * 1000L,
        width = dims.width,
        height = dims.height,
        sizeBytes = payloadBytes.toLong(),
      )
    }

    val requestedPhotoIds = Collections.synchronizedList(mutableListOf<Long>())
    val activeRequests = AtomicInteger(0)
    val maxObservedCacheBytes = java.util.concurrent.atomic.AtomicLong(0L)

    val provider = object : PhoneMediaProvider {
      override fun listAlbums(): List<AlbumInfo> = listOf(AlbumInfo("album_stress", "Rafale", totalPhotos))
      override fun listMedia(offset: Int, limit: Int): MediaPage {
        val safeOffset = offset.coerceIn(0, items.size)
        val safeEnd = (safeOffset + limit).coerceAtMost(items.size)
        return MediaPage(items.subList(safeOffset, safeEnd), items.size, safeOffset, limit)
      }

      override fun loadThumbnail(id: Long, targetWidth: Int, targetHeight: Int): EncodedMedia =
        EncodedMedia(ByteArray(16 * 1024) { id.toByte() }, "image/jpeg", targetWidth, targetHeight)

      override fun loadPhoto(id: Long, maxWidth: Int, maxHeight: Int): EncodedMedia {
        activeRequests.incrementAndGet()
        requestedPhotoIds.add(id)
        try {
          // Léger délai simulant un décodage/transfert 12-100 MP afin de tester les annulations en rafale
          Thread.sleep(15L)
          val capped = ImageSamplingMath.computeScaledDimensions(12000, 8333, maxWidth, maxHeight)
          return EncodedMedia(ByteArray(payloadBytes) { (id + it).toByte() }, "image/jpeg", capped.width, capped.height)
        } finally {
          activeRequests.decrementAndGet()
        }
      }

      override fun openVideoStream(id: Long): VideoStreamHandle? = null
    }

    val server = PhoneMediaServer(
      identity = phoneId,
      pinnedTvFingerprint = tvId.fingerprintHex,
      sessionToken = token,
      mediaProvider = provider,
      allowLoopbackForTests = true,
    )
    val port = server.start()

    // Petit budget volontaire (~4 Mo total : 1 Mo miniatures, 3 Mo photos) pour vérifier l'éviction LRU sous pression
    val tightBudget = ImageSamplingMath.computeCacheBudgetBytes(32L * 1024L * 1024L)
    val client = TvMediaClient(
      identity = tvId,
      host = "127.0.0.1",
      port = port,
      pinnedPhoneFingerprint = phoneId.fingerprintHex,
      sessionToken = token,
      cacheBudget = tightBudget,
    )
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val prefetcher = PhotoPrefetcher(client, scope)

    try {
      // 1) Rafale rapide de 40 changements de photo (index 0 -> 39)
      for (i in 0 until totalPhotos) {
        prefetcher.prefetchAround(items, currentIndex = i, tvWidth = 1920, tvHeight = 1080)
        val totalUsed = client.thumbCache.sizeBytes() + client.photoCache.sizeBytes()
        maxObservedCacheBytes.accumulateAndGet(totalUsed, ::maxOf)
        delay(5L)
      }

      // 2) Position stable au milieu (index 20 -> id 21) : seul id 22 (suiv.) et id 20 (préc.) doivent être préchargés
      delay(250L)
      requestedPhotoIds.clear()
      val settledIndex = 20
      prefetcher.prefetchAround(items, currentIndex = settledIndex, tvWidth = 1920, tvHeight = 1080)
      delay(400L)

      val settledSet = requestedPhotoIds.toSet()
      assertEquals("Prefetch must fetch strictly 1 next (id=22) and 1 prev (id=20)", setOf(20L, 22L), settledSet)
      assertFalse("Must NOT prefetch +2 (id=23)", settledSet.contains(23L))
      assertFalse("Must NOT prefetch +3 (id=24)", settledSet.contains(24L))

      // 3) Vérifier aussi un petit débordement volontaire du cache photo sous charge
      for (i in 0 until totalPhotos) {
        client.photoCache.put("burst_$i", ByteArray(payloadBytes) { i.toByte() })
        val totalUsed = client.thumbCache.sizeBytes() + client.photoCache.sizeBytes()
        maxObservedCacheBytes.accumulateAndGet(totalUsed, ::maxOf)
        assertTrue(
          "Cache usage ($totalUsed) must stay <= budget (${client.totalCacheBudgetBytes})",
          totalUsed <= client.totalCacheBudgetBytes.toLong(),
        )
      }

      val finalUsed = client.thumbCache.sizeBytes() + client.photoCache.sizeBytes()
      assertTrue("Final cache ($finalUsed) must stay <= budget (${client.totalCacheBudgetBytes})", finalUsed <= client.totalCacheBudgetBytes.toLong())
      assertTrue("Peak cache (${maxObservedCacheBytes.get()}) must stay <= budget (${client.totalCacheBudgetBytes})", maxObservedCacheBytes.get() <= client.totalCacheBudgetBytes.toLong())
    } finally {
      prefetcher.cancelAll()
      scope.cancel()
      client.close()
      server.stop()
    }
  }

  @Test
  fun crashTraceSanitizer_masksTokensAndPairingCodes() {
    val error = IllegalStateException(
      "Échec sur /api/media?token=TOK_ABC_123&code=482917 X-PhotoCast-Token: HDR_XYZ sessionToken=SESS_999 Bearer BRR_777 code: 654321"
    )
    val trace = PhotoCastLog.formatThrowableTrace(error, maxFrames = 6)

    assertTrue("Trace should keep exception type", trace.contains("IllegalStateException"))
    assertFalse("Trace must mask query token", trace.contains("TOK_ABC_123"))
    assertFalse("Trace must mask query code", trace.contains("482917"))
    assertFalse("Trace must mask header token", trace.contains("HDR_XYZ"))
    assertFalse("Trace must mask sessionToken pair", trace.contains("SESS_999"))
    assertFalse("Trace must mask Bearer token", trace.contains("BRR_777"))
    assertFalse("Trace must mask pairing code pair", trace.contains("654321"))
  }
}
