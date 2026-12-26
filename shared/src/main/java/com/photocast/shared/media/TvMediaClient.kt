package com.photocast.shared.media

import com.google.gson.reflect.TypeToken
import com.photocast.shared.diag.PhotoCastLog
import com.photocast.shared.security.LocalNetworkValidator
import com.photocast.shared.security.PairingProtocol
import com.photocast.shared.security.TlsIdentity
import java.io.EOFException
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import java.security.KeyStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.ConnectionSpec
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.TlsVersion
import okhttp3.WebSocket
import okhttp3.WebSocketListener

data class DownloadedMedia(
  val bytes: ByteArray,
  val metrics: LoadMetrics,
)

/**
 * Client média TV utilisant OkHttp :
 * - TLS 1.3 uniquement + certificat téléphone épinglé + certificat client TV.
 * - HTTP/1.1 Keep-Alive (ConnectionPool réutilisé).
 * - Annulation immédiate via coroutine cancellation (`Call.cancel()`).
 * - WebSocket TLS pour les commandes temps réel avec le même jeton de session.
 * - Mesures réelles de temps de chargement (ms) et débit (Ko/s, Mo/s).
 */
class TvMediaClient(
  identity: TlsIdentity,
  private val host: String,
  private val port: Int,
  private val pinnedPhoneFingerprint: String,
  private val sessionToken: String,
  private val cacheBudget: CacheBudget = ImageSamplingMath.computeCacheBudgetBytes(
    Runtime.getRuntime().maxMemory()
  ),
) {

  private val urlHost: String = LocalNetworkValidator.formatUrlHost(host)
  val baseUrl: String = "https://$urlHost:$port"

  val totalCacheBudgetBytes: Int = cacheBudget.totalBytes
  val thumbCache = MediaMemoryCache(maxBytes = cacheBudget.thumbBytes)
  val photoCache = MediaMemoryCache(maxBytes = cacheBudget.photoBytes)

  private val _latestMetrics = MutableStateFlow<LoadMetrics?>(null)
  val latestMetrics: StateFlow<LoadMetrics?> = _latestMetrics.asStateFlow()

  private val _metricsHistory = MutableStateFlow<List<LoadMetrics>>(emptyList())
  val metricsHistory: StateFlow<List<LoadMetrics>> = _metricsHistory.asStateFlow()

  private val client: OkHttpClient = buildPinnedOkHttpClient(identity, pinnedPhoneFingerprint)
  @Volatile
  private var activeWebSocket: WebSocket? = null
  private val isClosed = AtomicBoolean(false)
  private val wsGeneration = AtomicInteger(0)
  private val wsReconnectAttempt = AtomicInteger(0)
  private val wsSchedulerLock = Any()
  @Volatile
  private var wsReconnectScheduler: ScheduledExecutorService? = null

  /** Client OkHttp TLS 1.3 épinglé réutilisé pour le streaming vidéo Media3 (keep-alive partagé). */
  val httpClient: OkHttpClient
    get() = client

  fun videoUrl(itemId: Long): String = "$baseUrl/api/video/$itemId"

  fun musicUrl(): String = "$baseUrl/api/music"

  fun authHeaders(): Map<String, String> = mapOf(PairingProtocol.TOKEN_HEADER to sessionToken)

  suspend fun fetchMusicInfo(): MusicTrackInfo {
    val url = "$baseUrl/api/music/info"
    val request = authenticatedRequest(url).build()
    val (bytes, _) = executeCancellable(request, tag = "music_info")
    return PairingProtocol.gson.fromJson(bytes.toString(Charsets.UTF_8), MusicTrackInfo::class.java)
      ?: MusicTrackInfo()
  }

  suspend fun fetchMusicRange(startByte: Long, endByte: Long): Pair<Int, ByteArray> {
    val url = "$baseUrl/api/music"
    val request = authenticatedRequest(url)
      .header("Range", "bytes=$startByte-$endByte")
      .build()
    return suspendCancellableCoroutine { cont ->
      val call = client.newCall(request)
      cont.invokeOnCancellation { call.cancel() }
      call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
          if (cont.isActive) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
          try {
            response.use { res ->
              val bytes = res.body?.bytes() ?: ByteArray(0)
              if (cont.isActive) cont.resume(res.code to bytes)
            }
          } catch (t: Throwable) {
            if (cont.isActive) cont.resumeWithException(t)
          }
        }
      })
    }
  }

  suspend fun fetchAlbums(): List<AlbumInfo> {
    val url = "$baseUrl/api/albums"
    val request = authenticatedRequest(url).build()
    val (bytes, _) = executeCancellable(request, tag = "albums_list")
    val listType = object : TypeToken<List<AlbumInfo>>() {}.type
    return PairingProtocol.gson.fromJson<List<AlbumInfo>>(bytes.toString(Charsets.UTF_8), listType) ?: emptyList()
  }

  suspend fun fetchMediaPage(offset: Int = 0, limit: Int = 60): MediaPage {
    val url = "$baseUrl/api/media?offset=$offset&limit=$limit"
    val request = authenticatedRequest(url).build()
    val startNs = System.nanoTime()
    val (bytes, _) = executeCancellable(request, tag = "media_list")
    val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
    recordMetrics(
      LoadMetrics(
        label = "Liste médias",
        elapsedMs = elapsedMs,
        bytes = bytes.size.toLong(),
        fromCache = false,
        isThumbnail = false,
      )
    )
    return PairingProtocol.gson.fromJson(bytes.toString(Charsets.UTF_8), MediaPage::class.java)
  }

  suspend fun fetchThumbnail(
    item: MediaItem,
    targetWidth: Int = 360,
    targetHeight: Int = 240,
  ): DownloadedMedia {
    val cacheKey = "t_${item.id}_${targetWidth}x$targetHeight"
    thumbCache.get(cacheKey)?.let { cached ->
      val metric = LoadMetrics(
        label = item.displayName,
        elapsedMs = 0L,
        bytes = cached.size.toLong(),
        fromCache = true,
        isThumbnail = true,
        resolutionLabel = "${targetWidth}×$targetHeight",
      )
      recordMetrics(metric)
      return DownloadedMedia(cached, metric)
    }

    val url = "$baseUrl/api/thumb/${item.id}?w=$targetWidth&h=$targetHeight"
    val request = authenticatedRequest(url).build()
    val startNs = System.nanoTime()
    val (bytes, _) = executeCancellable(request, tag = "thumb_${item.id}", maxRetries = 2)
    val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
    thumbCache.put(cacheKey, bytes)
    val metric = LoadMetrics(
      label = item.displayName,
      elapsedMs = elapsedMs,
      bytes = bytes.size.toLong(),
      fromCache = false,
      isThumbnail = true,
      resolutionLabel = "${targetWidth}×$targetHeight",
    )
    recordMetrics(metric)
    return DownloadedMedia(bytes, metric)
  }

  suspend fun fetchPhoto(
    item: MediaItem,
    maxWidth: Int,
    maxHeight: Int,
    isPrefetch: Boolean = false,
  ): DownloadedMedia {
    val cappedW = maxWidth.coerceIn(256, 3840)
    val cappedH = maxHeight.coerceIn(256, 3840)
    val cacheKey = "p_${item.id}_${cappedW}x$cappedH"
    photoCache.get(cacheKey)?.let { cached ->
      val metric = LoadMetrics(
        label = item.displayName,
        elapsedMs = 0L,
        bytes = cached.size.toLong(),
        fromCache = true,
        isThumbnail = false,
        resolutionLabel = "${cappedW}×$cappedH",
      )
      if (!isPrefetch) recordMetrics(metric)
      return DownloadedMedia(cached, metric)
    }

    val url = "$baseUrl/api/photo/${item.id}?maxW=$cappedW&maxH=$cappedH"
    val request = authenticatedRequest(url).build()
    val startNs = System.nanoTime()
    val tagPrefix = if (isPrefetch) "photo_prefetch_" else "photo_"
    val (bytes, headers) = executeCancellable(request, tag = "${tagPrefix}${item.id}", maxRetries = 2)
    val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
    photoCache.put(cacheKey, bytes)

    val actualW = headers.first
    val actualH = headers.second
    val resLabel = if (actualW != null && actualH != null) "${actualW}×$actualH" else "≤ ${cappedW}×$cappedH"

    val metric = LoadMetrics(
      label = if (isPrefetch) "Préchargée : ${item.displayName}" else item.displayName,
      elapsedMs = elapsedMs,
      bytes = bytes.size.toLong(),
      fromCache = false,
      isThumbnail = false,
      resolutionLabel = resLabel,
    )
    recordMetrics(metric)
    return DownloadedMedia(bytes, metric)
  }

  /**
   * Requête Range directe pour vérifier / streamer une vidéo sans transcodage.
   */
  suspend fun fetchVideoRange(itemId: Long, startByte: Long, endByte: Long): Pair<Int, ByteArray> {
    val url = "$baseUrl/api/video/$itemId"
    val request = authenticatedRequest(url)
      .header("Range", "bytes=$startByte-$endByte")
      .build()
    return suspendCancellableCoroutine { cont ->
      val call = client.newCall(request)
      cont.invokeOnCancellation { call.cancel() }
      call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
          if (cont.isActive) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
          try {
            response.use { res ->
              val bytes = res.body?.bytes() ?: ByteArray(0)
              if (cont.isActive) cont.resume(res.code to bytes)
            }
          } catch (t: Throwable) {
            if (cont.isActive) cont.resumeWithException(t)
          }
        }
      })
    }
  }

  suspend fun reportPlaybackStatus(status: PlaybackStatusReport): Boolean {
    val url = "$baseUrl/api/status"
    val json = PairingProtocol.gson.toJson(status)
    val body = json.toRequestBody("application/json; charset=utf-8".toMediaType())
    val request = authenticatedRequest(url).post(body).build()
    return runCatching {
      suspendCancellableCoroutine<Boolean> { cont ->
        val call = client.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
          override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resume(false)
          }

          override fun onResponse(call: Call, response: Response) {
            response.use { res ->
              if (cont.isActive) cont.resume(res.isSuccessful)
            }
          }
        })
      }
    }.getOrDefault(false)
  }

  fun connectCommandsWebSocket(onCommand: (RemoteCommand) -> Unit) {
    connectCommandsWebSocketMessages { msg -> onCommand(msg.command) }
  }

  fun connectCommandsWebSocketMessages(onMessage: (RemoteCommandMessage) -> Unit) {
    if (isClosed.get()) return
    val gen = wsGeneration.incrementAndGet()
    wsReconnectAttempt.set(0)
    activeWebSocket?.cancel()
    openWebSocketInternal(gen = gen, onMessage = onMessage)
  }

  private fun openWebSocketInternal(
    gen: Int,
    onMessage: (RemoteCommandMessage) -> Unit,
  ) {
    if (isClosed.get() || wsGeneration.get() != gen) return
    val wsUrl = "wss://$urlHost:$port/ws"
    val request = authenticatedRequest(wsUrl).build()
    activeWebSocket = client.newWebSocket(
      request,
      object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
          wsReconnectAttempt.set(0)
          PhotoCastLog.info("WebSocket TV", "WSS /ws → ${response.code} (connecté)")
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
          val msg = runCatching {
            PairingProtocol.gson.fromJson(text, RemoteCommandMessage::class.java)
          }.getOrNull() ?: return
          PhotoCastLog.info("WebSocket TV", "Commande reçue : ${msg.command}")
          onMessage(msg)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
          val codePart = response?.code?.let { " (HTTP $it)" }.orEmpty()
          PhotoCastLog.warn("WebSocket TV", "Erreur WSS$codePart : ${t.message ?: t.javaClass.simpleName}")
          if (isClosed.get() || wsGeneration.get() != gen) return
          if (response?.code == 401 || response?.code == 403) return
          scheduleWebSocketReconnect(gen = gen, onMessage = onMessage)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
          PhotoCastLog.info("WebSocket TV", "WSS fermé ($code)")
          if (isClosed.get() || wsGeneration.get() != gen) return
          scheduleWebSocketReconnect(gen = gen, onMessage = onMessage)
        }
      },
    )
  }

  private fun scheduleWebSocketReconnect(
    gen: Int,
    onMessage: (RemoteCommandMessage) -> Unit,
  ) {
    if (isClosed.get() || wsGeneration.get() != gen) return
    val attempt = wsReconnectAttempt.incrementAndGet()
    // Délai progressif : 1 s, 2 s, 4 s, 8 s, 16 s, puis plafonné à 30 s.
    val shift = (attempt - 1).coerceIn(0, 5)
    val delayMs = (1_000L shl shift).coerceAtMost(30_000L)
    PhotoCastLog.info("WebSocket TV", "Reconnexion WSS dans ${delayMs / 1_000L} s (tentative $attempt)…")
    val scheduler = synchronized(wsSchedulerLock) {
      if (isClosed.get() || wsGeneration.get() != gen) return
      wsReconnectScheduler ?: Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "PhotoCast-WsReconnect").apply { isDaemon = true }
      }.also { wsReconnectScheduler = it }
    }
    runCatching {
      scheduler.schedule(
        { openWebSocketInternal(gen = gen, onMessage = onMessage) },
        delayMs,
        TimeUnit.MILLISECONDS,
      )
    }
  }

  fun cancelByTagPrefix(prefix: String) {
    for (call in client.dispatcher.queuedCalls()) {
      val tag = call.request().tag() as? String ?: continue
      if (tag.startsWith(prefix)) call.cancel()
    }
    for (call in client.dispatcher.runningCalls()) {
      val tag = call.request().tag() as? String ?: continue
      if (tag.startsWith(prefix)) call.cancel()
    }
  }

  fun clearCaches() {
    thumbCache.clear()
    photoCache.clear()
  }

  fun close() {
    isClosed.set(true)
    wsGeneration.incrementAndGet()
    wsReconnectScheduler?.shutdownNow()
    wsReconnectScheduler = null
    activeWebSocket?.close(1000, "Déconnexion")
    activeWebSocket = null
    client.dispatcher.cancelAll()
    client.connectionPool.evictAll()
    clearCaches()
  }

  private fun authenticatedRequest(url: String): Request.Builder =
    Request.Builder()
      .url(url)
      .header(PairingProtocol.TOKEN_HEADER, sessionToken)

  private suspend fun executeCancellable(
    request: Request,
    tag: String,
    maxRetries: Int = 1,
  ): Pair<ByteArray, Pair<String?, String?>> {
    var lastError: IOException? = null
    for (attempt in 0..maxRetries) {
      try {
        return executeOnceCancellable(request, tag)
      } catch (e: IOException) {
        lastError = e
        val isTransient = e is EOFException ||
          e is SocketException ||
          e is SocketTimeoutException ||
          e is java.net.ConnectException ||
          (e.cause is EOFException) ||
          (e.cause is SocketException) ||
          (e.cause is SocketTimeoutException) ||
          (e.cause is java.net.ConnectException)
        if (!isTransient || isClosed.get() || attempt >= maxRetries) throw e
        val delayMs = 250L * (attempt + 1)
        PhotoCastLog.warn(
          "Client TV",
          "Nouvelle tentative ${attempt + 1}/$maxRetries dans ${delayMs} ms (${request.url.encodedPath}).",
        )
        client.connectionPool.evictAll()
        delay(delayMs)
      }
    }
    throw lastError ?: IOException("Erreur réseau locale.")
  }

  private suspend fun executeOnceCancellable(
    request: Request,
    tag: String,
  ): Pair<ByteArray, Pair<String?, String?>> = suspendCancellableCoroutine { cont ->
    val tagged = request.newBuilder().tag(tag).build()
    val path = tagged.url.encodedPath
    val startNs = System.nanoTime()
    val call = client.newCall(tagged)
    cont.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
      override fun onFailure(call: Call, e: IOException) {
        if (!call.isCanceled()) {
          PhotoCastLog.error("Client TV", "GET $path → échec", e)
        }
        if (cont.isActive) {
          cont.resumeWithException(IOException(friendlyNetworkError(e), e))
        }
      }

      override fun onResponse(call: Call, response: Response) {
        try {
          response.use { res ->
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            if (!res.isSuccessful) {
              val message = when (res.code) {
                401, 403 -> "HTTP ${res.code} : session refusée par le téléphone."
                404 -> "HTTP 404 : élément introuvable sur le téléphone."
                else -> "HTTP ${res.code} : erreur du serveur téléphone."
              }
              PhotoCastLog.warn("Client TV", "GET $path → ${res.code} (${elapsedMs} ms)")
              if (cont.isActive) cont.resumeWithException(IOException(message))
              return
            }
            val bytes = res.body?.bytes() ?: ByteArray(0)
            PhotoCastLog.info("Client TV", "GET $path → ${res.code} (${bytes.size / 1024} Ko, ${elapsedMs} ms)")
            val w = res.header("X-Photo-Width")
            val h = res.header("X-Photo-Height")
            if (cont.isActive) cont.resume(bytes to (w to h))
          }
        } catch (t: Throwable) {
          if (cont.isActive) cont.resumeWithException(t)
        }
      }
    })
  }

  private fun friendlyNetworkError(e: IOException): String {
    val msg = e.message.orEmpty()
    return when {
      e is javax.net.ssl.SSLException || msg.contains("Empreinte", ignoreCase = true) ->
        "Erreur TLS / certificat : reconnectez le téléphone."
      e is java.net.SocketTimeoutException ->
        "Délai dépassé : le téléphone ne répond pas."
      e is java.net.ConnectException ->
        "Téléphone inaccessible (serveur arrêté ou pare-feu Wi-Fi)."
      msg.isNotBlank() -> msg
      else -> "Erreur réseau locale."
    }
  }

  private fun recordMetrics(metric: LoadMetrics) {
    _latestMetrics.value = metric
    val updated = (listOf(metric) + _metricsHistory.value).take(6)
    _metricsHistory.value = updated
  }

  private fun buildPinnedOkHttpClient(
    identity: TlsIdentity,
    pinnedFingerprint: String,
  ): OkHttpClient {
    val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
      load(null, null)
      setKeyEntry("photocast", identity.privateKey, CharArray(0), arrayOf(identity.certificate))
    }
    val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
      init(ks, CharArray(0))
    }
    val trustManager = object : X509TrustManager {
      override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
      override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        if (chain.isNullOrEmpty()) throw CertificateException("Certificat serveur absent.")
        chain[0].checkValidity()
        val actual = TlsIdentity.sha256Hex(chain[0].encoded).lowercase().toByteArray(Charsets.UTF_8)
        val expected = pinnedFingerprint.lowercase().toByteArray(Charsets.UTF_8)
        if (!MessageDigest.isEqual(expected, actual)) {
          throw CertificateException("Empreinte TLS du téléphone non conforme.")
        }
      }

      override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
    val sslContext = SSLContext.getInstance(TlsIdentity.PROTOCOL_TLS_1_3).apply {
      init(kmf.keyManagers, arrayOf<TrustManager>(trustManager), SecureRandom())
    }
    val tls13Only = ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
      .tlsVersions(TlsVersion.TLS_1_3)
      .build()

    return OkHttpClient.Builder()
      .sslSocketFactory(sslContext.socketFactory, trustManager)
      .hostnameVerifier { _, _ -> true } // L'identité est vérifiée par empreinte SHA-256 épinglée.
      .connectionSpecs(listOf(tls13Only))
      .connectionPool(ConnectionPool(6, 20, TimeUnit.SECONDS))
      .retryOnConnectionFailure(true)
      .connectTimeout(6, TimeUnit.SECONDS)
      .readTimeout(20, TimeUnit.SECONDS)
      .pingInterval(15, TimeUnit.SECONDS)
      .build()
  }
}
