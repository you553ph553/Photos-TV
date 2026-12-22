package com.photocast.shared.media

import com.photocast.shared.diag.PhotoCastLog
import com.photocast.shared.net.ChallengeResult
import com.photocast.shared.net.MediaReadyResult
import com.photocast.shared.net.PairingResult
import com.photocast.shared.net.PhonePairingClient
import com.photocast.shared.net.TvPairingServer
import com.photocast.shared.security.LocalNetworkValidator
import com.photocast.shared.security.TlsIdentity
import com.photocast.shared.security.TvPairingState
import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaServerPerformanceTest {

  private val sampleItems = (1..6).map { idx ->
    MediaItem(
      id = idx.toLong(),
      displayName = "photo_$idx.jpg",
      albumId = "album_1",
      albumName = "Vacances",
      mimeType = "image/jpeg",
      type = MediaType.PHOTO,
      dateTakenMillis = 1_700_000_000_000L + idx * 1000L,
      width = 3840,
      height = 2160,
      sizeBytes = 4096L,
    )
  }

  private val sampleVideoBytes = ByteArray(1024) { (it % 251).toByte() }

  private val sampleAlbums = listOf(
    AlbumInfo(id = "album_1", name = "Vacances", count = 6),
  )

  private val sampleMusicBytes = ByteArray(512) { ((it * 7) % 251).toByte() }

  @Volatile
  private var musicEnabledForTest: Boolean = false

  private val fakeProvider = object : PhoneMediaProvider {
    override fun listAlbums(): List<AlbumInfo> = sampleAlbums

    override fun listMedia(offset: Int, limit: Int): MediaPage {
      val safeOffset = offset.coerceIn(0, sampleItems.size)
      val safeEnd = (safeOffset + limit).coerceAtMost(sampleItems.size)
      return MediaPage(sampleItems.subList(safeOffset, safeEnd), sampleItems.size, safeOffset, limit)
    }

    override fun loadThumbnail(id: Long, targetWidth: Int, targetHeight: Int): EncodedMedia? {
      if (id == 999L) return null
      return EncodedMedia(ByteArray(256) { id.toByte() }, "image/jpeg", targetWidth, targetHeight)
    }

    override fun loadPhoto(id: Long, maxWidth: Int, maxHeight: Int): EncodedMedia? {
      if (id == 999L) return null
      return EncodedMedia(ByteArray(2048) { (id * 3).toByte() }, "image/jpeg", maxWidth, maxHeight)
    }

    override fun openVideoStream(id: Long): VideoStreamHandle? {
      if (id == 999L) return null
      if (id == 998L) return VideoStreamHandle(ByteArrayInputStream(ByteArray(0)), 0L, "video/mp4")
      return VideoStreamHandle(ByteArrayInputStream(sampleVideoBytes), sampleVideoBytes.size.toLong(), "video/mp4")
    }

    override fun getMusicInfo(): MusicTrackInfo =
      if (musicEnabledForTest) {
        MusicTrackInfo(
          available = true,
          displayName = "souvenirs.mp3",
          mimeType = "audio/mpeg",
          sizeBytes = sampleMusicBytes.size.toLong(),
          version = 1L,
        )
      } else {
        MusicTrackInfo(available = false, version = 0L)
      }

    override fun openMusicStream(): VideoStreamHandle? =
      if (musicEnabledForTest) {
        VideoStreamHandle(ByteArrayInputStream(sampleMusicBytes), sampleMusicBytes.size.toLong(), "audio/mpeg")
      } else {
        null
      }
  }

  @Test
  fun mediaServer_keepAlive_range206_authAndWebSocket_workEndToEnd() = runBlocking {
    val phoneId = TlsIdentity.generate("Phone")
    val tvId = TlsIdentity.generate("TV")
    val token = "session_token_test_123456"

    val receivedStatus = AtomicReference<PlaybackStatusReport?>()
    val statusLatch = CountDownLatch(1)
    val server = PhoneMediaServer(
      identity = phoneId,
      pinnedTvFingerprint = tvId.fingerprintHex,
      sessionToken = token,
      mediaProvider = fakeProvider,
      allowLoopbackForTests = true,
      onPlaybackStatus = { report ->
        receivedStatus.set(report)
        statusLatch.countDown()
      },
    )
    val port = server.start()
    val client = TvMediaClient(
      identity = tvId,
      host = "127.0.0.1",
      port = port,
      pinnedPhoneFingerprint = phoneId.fingerprintHex,
      sessionToken = token,
    )
    val badTokenClient = TvMediaClient(
      identity = tvId,
      host = "127.0.0.1",
      port = port,
      pinnedPhoneFingerprint = phoneId.fingerprintHex,
      sessionToken = "mauvais_jeton",
    )

    try {
      // 1) Liste paginée + keep-alive
      val page = client.fetchMediaPage(offset = 0, limit = 6)
      assertEquals(6, page.items.size)

      // 2) Miniature d'abord + hit cache RAM au second appel
      val thumb1 = client.fetchThumbnail(sampleItems[0], 360, 240)
      assertFalse(thumb1.metrics.fromCache)
      assertEquals(256, thumb1.bytes.size)
      val thumb2 = client.fetchThumbnail(sampleItems[0], 360, 240)
      assertTrue(thumb2.metrics.fromCache)
      assertEquals(0L, thumb2.metrics.elapsedMs)

      // 3) Photo à la résolution TV + mesure débit
      val photo = client.fetchPhoto(sampleItems[0], 1920, 1080)
      assertFalse(photo.metrics.fromCache)
      assertEquals("1920×1080", photo.metrics.resolutionLabel)
      assertEquals(2048, photo.bytes.size)

      // 4) Vidéo en streaming direct HTTP Range (206 Partial Content) + helpers Media3
      val (status, slice) = client.fetchVideoRange(itemId = 1L, startByte = 100L, endByte = 299L)
      assertEquals(206, status)
      assertEquals(200, slice.size)
      assertArrayEquals(sampleVideoBytes.copyOfRange(100, 300), slice)
      assertEquals("${client.baseUrl}/api/video/1", client.videoUrl(1L))
      assertEquals(token, client.authHeaders()["X-PhotoCast-Token"])

      // 4b) Vidéo de taille nulle -> 404 propre (jamais de Content-Length: 0 invalide)
      val (zeroStatus, _) = client.fetchVideoRange(itemId = 998L, startByte = 0L, endByte = 15L)
      assertEquals(404, zeroStatus)

      // 4c) Plage Range hors limites -> 416
      val (badRangeStatus, _) = client.fetchVideoRange(itemId = 1L, startByte = 5000L, endByte = 6000L)
      assertEquals(416, badRangeStatus)

      // 4d) Musique du diaporama : absente -> 404, présente -> info + Range 206
      musicEnabledForTest = false
      assertFalse(client.fetchMusicInfo().available)
      val (missingMusicStatus, _) = client.fetchMusicRange(0L, 63L)
      assertEquals(404, missingMusicStatus)

      musicEnabledForTest = true
      val musicInfo = client.fetchMusicInfo()
      assertTrue(musicInfo.available)
      assertEquals("souvenirs.mp3", musicInfo.displayName)
      assertEquals("${client.baseUrl}/api/music", client.musicUrl())
      val (musicStatus, musicSlice) = client.fetchMusicRange(32L, 95L)
      assertEquals(206, musicStatus)
      assertEquals(64, musicSlice.size)
      assertArrayEquals(sampleMusicBytes.copyOfRange(32, 96), musicSlice)

      // 5) Rejet strict si jeton de session invalide
      val unauthorizedFailed = runCatching { badTokenClient.fetchMediaPage() }.isFailure
      assertTrue(unauthorizedFailed)

      // 6) WebSocket TLS temps réel pour les commandes enrichies (vitesse, transition, volume, muet)
      val received = AtomicReference<RemoteCommandMessage?>()
      val latch = CountDownLatch(1)
      client.connectCommandsWebSocketMessages { msg ->
        received.set(msg)
        latch.countDown()
      }
      Thread.sleep(250L)
      server.broadcastCommandMessage(
        RemoteCommandMessage(
          command = RemoteCommand.SET_MUSIC_VOLUME,
          intervalSeconds = 10,
          transitionName = SlideshowTransition.KEN_BURNS.name,
          musicVolume = 0.45f,
          musicEnabled = true,
        )
      )
      assertTrue("Command message should arrive via TLS WebSocket", latch.await(4, TimeUnit.SECONDS))
      val got = received.get()
      assertNotNull(got)
      assertEquals(RemoteCommand.SET_MUSIC_VOLUME, got?.command)
      assertEquals(10, got?.intervalSeconds)
      assertEquals(SlideshowTransition.KEN_BURNS.name, got?.transitionName)
      assertEquals(0.45f, got?.musicVolume ?: -1f, 0.001f)
      assertEquals(true, got?.musicEnabled)

      // 6b) Remontée d'état en direct TV -> téléphone via POST /api/status
      val statusOk = client.reportPlaybackStatus(
        PlaybackStatusReport(
          mediaId = 42L,
          displayName = "coucher_soleil.jpg",
          albumName = "Vacances",
          isVideo = false,
          isPlaying = true,
          isSlideshow = true,
          index = 2,
          totalCount = 12,
          intervalSeconds = 10,
          transitionName = SlideshowTransition.KEN_BURNS.name,
          musicVolume = 0.45f,
          musicEnabled = true,
        )
      )
      assertTrue(statusOk)
      assertTrue("Playback status should reach server callback", statusLatch.await(4, TimeUnit.SECONDS))
      val gotStatus = receivedStatus.get()
      assertNotNull(gotStatus)
      assertEquals(42L, gotStatus?.mediaId)
      assertEquals("coucher_soleil.jpg", gotStatus?.displayName)
      assertEquals(2, gotStatus?.index)
      assertEquals(12, gotStatus?.totalCount)
      assertEquals(0.45f, gotStatus?.musicVolume ?: -1f, 0.001f)

      // 7) Purge complète du cache mémoire à la fermeture
      assertTrue(client.photoCache.sizeBytes() > 0L)
      client.close()
      assertEquals(0L, client.photoCache.sizeBytes())
      assertEquals(0L, client.thumbCache.sizeBytes())
    } finally {
      badTokenClient.close()
      client.close()
      server.stop()
    }
  }

  @Test
  fun mediaMemoryCache_evictsLeastRecentlyUsedWhenOverBudget() {
    val cache = MediaMemoryCache(maxBytes = 100)
    cache.put("a", ByteArray(40))
    cache.put("b", ByteArray(40))
    assertNotNull(cache.get("a")) // 'a' devient la plus récente ; 'b' sera évincée en premier
    cache.put("c", ByteArray(40))

    assertTrue(cache.contains("a"))
    assertFalse(cache.contains("b"))
    assertTrue(cache.contains("c"))
    assertEquals(80L, cache.sizeBytes())

    cache.clear()
    assertEquals(0L, cache.sizeBytes())
    assertNull(cache.get("a"))
  }

  @Test
  fun httpRangeParser_handlesStandardOpenSuffixAndInvalidRanges() {
    val r1 = HttpRangeParser.parse("bytes=10-19", 100)
    assertEquals(ByteRange(10, 19), r1)
    assertEquals(10L, r1?.length)

    val r2 = HttpRangeParser.parse("bytes=50-", 100)
    assertEquals(ByteRange(50, 99), r2)

    val r3 = HttpRangeParser.parse("bytes=-25", 100)
    assertEquals(ByteRange(75, 99), r3)

    assertNull(HttpRangeParser.parse("bytes=200-300", 100))
    assertNull(HttpRangeParser.parse("bytes=50-10", 100))
  }

  @Test
  fun fullPairingToMediaFlow_logsWithoutSecrets_andDeliversMediaUpdated() = runBlocking {
    PhotoCastLog.clear()
    val pairingCode = "482917"

    val tvServer = TvPairingServer(
      tvName = "TV-Test",
      preferredPort = 0,
      allowLoopbackForTests = true,
      codeGenerator = { pairingCode },
    )
    val tvPort = tvServer.start()
    val phoneClient = PhonePairingClient(
      phoneName = "Pixel-Test",
      allowLoopbackForTests = true,
    )

    var mediaServer: PhoneMediaServer? = null
    var mediaClient: TvMediaClient? = null
    try {
      // 1) Appairage J-PAKE complet
      val challengeRes = phoneClient.requestChallenge("127.0.0.1", tvPort)
      assertTrue(challengeRes is ChallengeResult.Ready)
      val challenge = (challengeRes as ChallengeResult.Ready).challenge

      val pairRes = phoneClient.pairWithCode(challenge, pairingCode)
      assertTrue(pairRes is PairingResult.Connected)
      val session = (pairRes as PairingResult.Connected).session

      // 2) Démarrage serveur média côté téléphone et annonce MEDIA_READY à la TV
      mediaServer = PhoneMediaServer(
        identity = phoneClient.identity,
        pinnedTvFingerprint = session.tvCertFingerprint,
        sessionToken = session.sessionToken,
        mediaProvider = fakeProvider,
        allowLoopbackForTests = true,
      )
      val mediaPort = mediaServer.start()
      val readyRes = phoneClient.notifyMediaReadyDetailed(session, mediaPort, localHostHint = "::ffff:127.0.0.1")
      assertTrue(readyRes is MediaReadyResult.Confirmed)
      val confirmed = readyRes as MediaReadyResult.Confirmed
      assertEquals(mediaPort, confirmed.port)
      assertEquals("127.0.0.1", confirmed.host)

      val connectedState = tvServer.state.value as TvPairingState.Connected
      assertEquals("127.0.0.1", connectedState.mediaHost)
      assertEquals(mediaPort, connectedState.mediaPort)

      // 3) Client TV lit /api/albums et /api/media
      mediaClient = TvMediaClient(
        identity = tvServer.identity,
        host = connectedState.mediaHost!!,
        port = connectedState.mediaPort!!,
        pinnedPhoneFingerprint = connectedState.phoneCertFingerprint,
        sessionToken = connectedState.sessionToken,
      )
      val albums = mediaClient.fetchAlbums()
      assertEquals(1, albums.size)
      assertEquals("Vacances", albums[0].name)

      val page = mediaClient.fetchMediaPage(offset = 0, limit = 10)
      assertEquals(6, page.items.size)

      // 4) Erreur 404 explicite sur miniature inexistante
      val missingErr = runCatching {
        mediaClient.fetchThumbnail(sampleItems[0].copy(id = 999L), 360, 240)
      }.exceptionOrNull()
      assertNotNull(missingErr)
      assertTrue(missingErr!!.message!!.contains("404"))

      // 5) Notification temps réel MEDIA_UPDATED quand un album est coché sur le téléphone
      val updatedLatch = CountDownLatch(1)
      mediaClient.connectCommandsWebSocket { cmd ->
        if (cmd == RemoteCommand.MEDIA_UPDATED) updatedLatch.countDown()
      }
      Thread.sleep(250L)
      mediaServer.broadcastCommand(RemoteCommand.MEDIA_UPDATED)
      assertTrue("MEDIA_UPDATED should reach TV", updatedLatch.await(4, TimeUnit.SECONDS))

      // 6) Vérifie que le Journal enregistre les requêtes et NE CONTIENT NI jeton NI code
      val allLogs = PhotoCastLog.entries.value.joinToString("\n") { "${it.source} ${it.message}" }
      assertTrue("Journal should contain /api/albums", allLogs.contains("/api/albums"))
      assertTrue("Journal should contain /api/media", allLogs.contains("/api/media"))
      assertTrue("Journal should contain 404", allLogs.contains("404"))
      assertFalse("Journal must NEVER leak pairing code", allLogs.contains(pairingCode))
      assertFalse("Journal must NEVER leak session token", allLogs.contains(session.sessionToken))
    } finally {
      mediaClient?.close()
      mediaServer?.stop()
      tvServer.stop()
    }
  }

  @Test
  fun localNetworkValidator_normalizesIpv4MappedAndBracketsIpv6() {
    assertEquals("192.168.1.42", LocalNetworkValidator.normalizeIpHost("::ffff:192.168.1.42"))
    assertEquals("fe80::1", LocalNetworkValidator.normalizeIpHost("fe80::1%wlan0"))
    assertEquals("192.168.1.42", LocalNetworkValidator.formatUrlHost("::ffff:192.168.1.42"))
    assertEquals("[fe80::1]", LocalNetworkValidator.formatUrlHost("fe80::1%wlan0"))
    assertEquals("[2001:db8::1]", LocalNetworkValidator.formatUrlHost("[2001:db8::1]"))
  }

  @Test
  fun photoCastLog_sanitizesSensitiveHeadersAndQueries() {
    val raw = "GET /api/media?token=SECRET123&code=998877 X-PhotoCast-Token: ABCDEF99"
    val clean = PhotoCastLog.sanitize(raw)
    assertFalse(clean.contains("SECRET123"))
    assertFalse(clean.contains("998877"))
    assertFalse(clean.contains("ABCDEF99"))
  }
}
