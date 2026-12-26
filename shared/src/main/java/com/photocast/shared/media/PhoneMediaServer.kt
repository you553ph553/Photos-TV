package com.photocast.shared.media

import com.photocast.shared.diag.PhotoCastLog
import com.photocast.shared.security.LocalNetworkValidator
import com.photocast.shared.security.PairingProtocol
import com.photocast.shared.security.TlsIdentity
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

data class EncodedMedia(
  val bytes: ByteArray,
  val contentType: String,
  val width: Int = 0,
  val height: Int = 0,
)

data class VideoStreamHandle(
  val inputStream: InputStream,
  val totalLength: Long,
  val contentType: String,
)

interface PhoneMediaProvider {
  fun listAlbums(): List<AlbumInfo> = emptyList()
  fun listMedia(offset: Int, limit: Int): MediaPage
  fun loadThumbnail(id: Long, targetWidth: Int, targetHeight: Int): EncodedMedia?
  fun loadPhoto(id: Long, maxWidth: Int, maxHeight: Int): EncodedMedia?
  fun openVideoStream(id: Long): VideoStreamHandle?
  fun getMusicInfo(): MusicTrackInfo = MusicTrackInfo()
  fun openMusicStream(): VideoStreamHandle? = null
}

/**
 * Serveur média local HTTPS (TLS 1.3 uniquement, keep-alive, HTTP Range, WebSocket TLS).
 *
 * - Certificat client épinglé strictement sur l'empreinte de la TV appairée.
 * - Jeton de session vérifié en temps constant sur chaque requête HTTP et WebSocket.
 * - Refuse toute adresse hors réseau local.
 * - Ne sert que les médias retournés par [mediaProvider] (albums partagés uniquement).
 */
class PhoneMediaServer(
  private val identity: TlsIdentity,
  private val pinnedTvFingerprint: String,
  private val sessionToken: String,
  private val mediaProvider: PhoneMediaProvider,
  private val allowLoopbackForTests: Boolean = false,
  private val preferredPort: Int = 0,
  private val onPlaybackStatus: (PlaybackStatusReport) -> Unit = {},
) {

  private class WsClient(val output: OutputStream) {
    @Synchronized
    fun sendText(text: String): Boolean {
      return runCatching {
        val payload = text.toByteArray(Charsets.UTF_8)
        output.write(0x81) // FIN + text frame
        when {
          payload.size <= 125 -> output.write(payload.size)
          payload.size <= 65535 -> {
            output.write(126)
            output.write((payload.size ushr 8) and 0xFF)
            output.write(payload.size and 0xFF)
          }
          else -> {
            output.write(127)
            val len = payload.size.toLong()
            for (i in 7 downTo 0) {
              output.write(((len ushr (i * 8)) and 0xFFL).toInt())
            }
          }
        }
        output.write(payload)
        output.flush()
        true
      }.getOrDefault(false)
    }

    @Synchronized
    fun sendPong(payload: ByteArray) {
      runCatching {
        output.write(0x8A) // FIN + pong
        val capped = if (payload.size <= 125) payload else payload.copyOf(125)
        output.write(capped.size)
        output.write(capped)
        output.flush()
      }
    }

    @Synchronized
    fun close() {
      runCatching { output.close() }
    }
  }

  @Volatile
  private var serverSocket: SSLServerSocket? = null

  @Volatile
  private var running: Boolean = false

  private val acceptExecutor = Executors.newSingleThreadExecutor()
  private val workerExecutor = Executors.newCachedThreadPool()
  private val wsClients = CopyOnWriteArrayList<WsClient>()

  var listeningPort: Int = -1
    private set

  @Synchronized
  fun start(): Int {
    if (running) return listeningPort
    val sslContext = identity.createTls13Context(pinnedPeerFingerprint = pinnedTvFingerprint)
    val server = (sslContext.serverSocketFactory.createServerSocket() as SSLServerSocket).apply {
      reuseAddress = true
      enabledProtocols = arrayOf(TlsIdentity.PROTOCOL_TLS_1_3)
      needClientAuth = true
      try {
        bind(InetSocketAddress("0.0.0.0", preferredPort), 16)
      } catch (_: Exception) {
        bind(InetSocketAddress("0.0.0.0", 0), 16)
      }
    }
    serverSocket = server
    listeningPort = server.localPort
    running = true
    acceptExecutor.execute { acceptLoop(server) }
    PhotoCastLog.info("Serveur HTTPS", "Serveur média TLS 1.3 démarré sur le port $listeningPort.")
    return listeningPort
  }

  fun broadcastCommand(command: RemoteCommand) {
    broadcastCommandMessage(RemoteCommandMessage(command))
  }

  fun broadcastCommandMessage(message: RemoteCommandMessage) {
    val json = PairingProtocol.gson.toJson(message)
    val dead = mutableListOf<WsClient>()
    for (client in wsClients) {
      if (!client.sendText(json)) {
        dead.add(client)
      }
    }
    wsClients.removeAll(dead.toSet())
  }

  @Synchronized
  fun stop() {
    running = false
    for (client in wsClients) {
      client.close()
    }
    wsClients.clear()
    runCatching { serverSocket?.close() }
    serverSocket = null
    acceptExecutor.shutdownNow()
    workerExecutor.shutdownNow()
  }

  private fun acceptLoop(server: SSLServerSocket) {
    while (running && !server.isClosed) {
      val socket = try {
        server.accept() as SSLSocket
      } catch (e: Exception) {
        if (!running || server.isClosed) break
        PhotoCastLog.warn("Serveur HTTPS", "Erreur accept transitoire : ${e.message ?: e.javaClass.simpleName}")
        try {
          Thread.sleep(50L)
        } catch (_: InterruptedException) {
          break
        }
        continue
      }
      val addr = socket.inetAddress
      if (addr == null || !LocalNetworkValidator.isLocalAddress(addr, allowLoopbackForTests)) {
        runCatching { socket.close() }
        continue
      }
      workerExecutor.execute { handleConnection(socket) }
    }
  }

  private fun handleConnection(socket: SSLSocket) {
    socket.use { ssl ->
      runCatching {
        ssl.enabledProtocols = arrayOf(TlsIdentity.PROTOCOL_TLS_1_3)
        ssl.tcpNoDelay = true
        ssl.soTimeout = 60_000
        ssl.startHandshake()

        val peerFp = TlsIdentity.extractPeerFingerprint(ssl) ?: return
        if (!constantTimeEquals(peerFp, pinnedTvFingerprint)) return

        val input = BufferedInputStream(ssl.inputStream, 32 * 1024)
        val output = BufferedOutputStream(ssl.outputStream, 32 * 1024)

        // Boucle HTTP/1.1 keep-alive
        while (running && !ssl.isClosed) {
          val requestLine = readHttpLine(input) ?: break
          if (requestLine.isEmpty()) continue
          val parts = requestLine.split(' ')
          if (parts.size < 2) {
            sendSimple(output, 400, "Bad Request", "text/plain", "Requête invalide", close = true)
            break
          }
          val method = parts[0].uppercase()
          val rawTarget = parts[1]
          val headers = readHeaders(input)
          val keepAlive = !headers["connection"].equals("close", ignoreCase = true)

          // Vérification stricte du jeton de session en temps constant
          val token = headers[PairingProtocol.TOKEN_HEADER.lowercase()]
          val path = rawTarget.substringBefore('?')
          if (token == null || !constantTimeEquals(token, sessionToken)) {
            PhotoCastLog.warn("Serveur HTTPS", "$method $path → 401 (jeton absent ou invalide)")
            sendSimple(output, 401, "Unauthorized", "text/plain", "Session non autorisée", close = true)
            break
          }

          val query = parseQuery(rawTarget.substringAfter('?', ""))
          val reqStartNs = System.nanoTime()

          // Upgrade WebSocket TLS pour les commandes temps réel
          if (path == "/ws" && headers["upgrade"].equals("websocket", ignoreCase = true)) {
            PhotoCastLog.info("WebSocket", "GET /ws → 101 Switching Protocols")
            ssl.soTimeout = 90_000
            handleWebSocket(input, output, headers)
            break
          }

          if (method == "POST" && (path == "/api/status" || path == "/status")) {
            val statusCode = handlePlaybackStatusPost(input, headers, output, keepAlive)
            val elapsedMs = ((System.nanoTime() - reqStartNs) / 1_000_000L).coerceAtLeast(0L)
            if (statusCode >= 400) {
              PhotoCastLog.warn("Serveur HTTPS", "POST $path → $statusCode (${elapsedMs} ms)")
            }
            if (!keepAlive) break else continue
          }

          if (method != "GET" && method != "HEAD") {
            PhotoCastLog.warn("Serveur HTTPS", "$method $path → 405")
            sendSimple(output, 405, "Method Not Allowed", "text/plain", "Méthode non supportée", close = !keepAlive)
            if (!keepAlive) break else continue
          }

          val headOnly = method == "HEAD"
          val statusCode = when {
            path == "/api/albums" || path == "/albums" -> {
              handleAlbumsList(output, headOnly, keepAlive)
            }
            path == "/api/media" || path == "/media" -> {
              handleMediaList(output, query, headOnly, keepAlive)
            }
            path.startsWith("/api/thumb/") || path.startsWith("/thumb/") -> {
              val idStr = path.removePrefix("/api/thumb/").removePrefix("/thumb/")
              handleThumb(output, idStr.toLongOrNull(), query, headOnly, keepAlive)
            }
            path.startsWith("/api/photo/") || path.startsWith("/photo/") -> {
              val idStr = path.removePrefix("/api/photo/").removePrefix("/photo/")
              handlePhoto(output, idStr.toLongOrNull(), query, headOnly, keepAlive)
            }
            path == "/api/music/info" || path == "/music/info" -> {
              handleMusicInfo(output, headOnly, keepAlive)
            }
            path == "/api/music" || path == "/music" -> {
              handleMusicStream(output, headers["range"], headOnly, keepAlive)
            }
            path.startsWith("/api/video/") || path.startsWith("/video/") -> {
              val idStr = path.removePrefix("/api/video/").removePrefix("/video/")
              handleVideo(output, idStr.toLongOrNull(), headers["range"], headOnly, keepAlive)
            }
            else -> {
              sendSimple(output, 404, "Not Found", "text/plain", "Introuvable", close = !keepAlive)
              404
            }
          }

          val elapsedMs = ((System.nanoTime() - reqStartNs) / 1_000_000L).coerceAtLeast(0L)
          if (statusCode >= 400) {
            PhotoCastLog.warn("Serveur HTTPS", "$method $path → $statusCode (${elapsedMs} ms)")
          } else {
            PhotoCastLog.info("Serveur HTTPS", "$method $path → $statusCode (${elapsedMs} ms)")
          }

          if (!keepAlive) break
        }
      }.onFailure { err ->
        if (running) {
          PhotoCastLog.warn("Serveur HTTPS", "Connexion fermée/erreur : ${err.message ?: err.javaClass.simpleName}")
        }
      }
    }
  }

  private fun handlePlaybackStatusPost(
    input: InputStream,
    headers: Map<String, String>,
    output: OutputStream,
    keepAlive: Boolean,
  ): Int {
    val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
    if (contentLength <= 0 || contentLength > 16 * 1024) {
      sendSimple(output, 400, "Bad Request", "text/plain", "Corps invalide", close = !keepAlive)
      return 400
    }
    val bodyBytes = ByteArray(contentLength)
    if (!readFully(input, bodyBytes)) {
      sendSimple(output, 400, "Bad Request", "text/plain", "Corps incomplet", close = true)
      return 400
    }
    val report = runCatching {
      PairingProtocol.gson.fromJson(bodyBytes.toString(Charsets.UTF_8), PlaybackStatusReport::class.java)
    }.getOrNull()
    if (report == null) {
      sendSimple(output, 400, "Bad Request", "text/plain", "JSON invalide", close = !keepAlive)
      return 400
    }
    onPlaybackStatus(report)
    sendSimple(output, 200, "OK", "application/json; charset=utf-8", "{\"ok\":true}", close = !keepAlive)
    return 200
  }

  private fun handleAlbumsList(
    output: OutputStream,
    headOnly: Boolean,
    keepAlive: Boolean,
  ): Int {
    val albums = mediaProvider.listAlbums()
    val jsonBytes = PairingProtocol.gson.toJson(albums).toByteArray(Charsets.UTF_8)
    sendBytes(output, 200, "OK", "application/json; charset=utf-8", jsonBytes, headOnly, keepAlive)
    return 200
  }

  private fun handleMediaList(
    output: OutputStream,
    query: Map<String, String>,
    headOnly: Boolean,
    keepAlive: Boolean,
  ): Int {
    val offset = (query["offset"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
    val limit = (query["limit"]?.toIntOrNull() ?: 60).coerceIn(1, 200)
    val page = mediaProvider.listMedia(offset, limit)
    val jsonBytes = PairingProtocol.gson.toJson(page).toByteArray(Charsets.UTF_8)
    sendBytes(output, 200, "OK", "application/json; charset=utf-8", jsonBytes, headOnly, keepAlive)
    return 200
  }

  private fun handleThumb(
    output: OutputStream,
    id: Long?,
    query: Map<String, String>,
    headOnly: Boolean,
    keepAlive: Boolean,
  ): Int {
    if (id == null) {
      sendSimple(output, 400, "Bad Request", "text/plain", "Identifiant invalide", close = !keepAlive)
      return 400
    }
    val w = (query["w"]?.toIntOrNull() ?: 360).coerceIn(64, 1024)
    val h = (query["h"]?.toIntOrNull() ?: 240).coerceIn(64, 1024)
    val encoded = try {
      mediaProvider.loadThumbnail(id, w, h)
    } catch (_: OutOfMemoryError) {
      PhotoCastLog.warn("Serveur HTTPS", "Mémoire insuffisante pour miniature id=$id")
      sendSimple(output, 503, "Service Unavailable", "text/plain", "Mémoire insuffisante", close = !keepAlive)
      return 503
    }
    if (encoded == null) {
      sendSimple(output, 404, "Not Found", "text/plain", "Miniature introuvable", close = !keepAlive)
      return 404
    }
    sendBytes(output, 200, "OK", encoded.contentType, encoded.bytes, headOnly, keepAlive)
    return 200
  }

  private fun handlePhoto(
    output: OutputStream,
    id: Long?,
    query: Map<String, String>,
    headOnly: Boolean,
    keepAlive: Boolean,
  ): Int {
    if (id == null) {
      sendSimple(output, 400, "Bad Request", "text/plain", "Identifiant invalide", close = !keepAlive)
      return 400
    }
    val maxW = (query["maxW"]?.toIntOrNull() ?: 1920).coerceIn(256, 3840)
    val maxH = (query["maxH"]?.toIntOrNull() ?: 1080).coerceIn(256, 3840)
    val encoded = try {
      mediaProvider.loadPhoto(id, maxW, maxH)
    } catch (_: OutOfMemoryError) {
      PhotoCastLog.warn("Serveur HTTPS", "Mémoire insuffisante pour photo id=$id")
      sendSimple(output, 503, "Service Unavailable", "text/plain", "Mémoire insuffisante", close = !keepAlive)
      return 503
    }
    if (encoded == null) {
      sendSimple(output, 404, "Not Found", "text/plain", "Photo introuvable", close = !keepAlive)
      return 404
    }
    val extra = if (encoded.width > 0 && encoded.height > 0) {
      mapOf("X-Photo-Width" to encoded.width.toString(), "X-Photo-Height" to encoded.height.toString())
    } else {
      emptyMap()
    }
    sendBytes(output, 200, "OK", encoded.contentType, encoded.bytes, headOnly, keepAlive, extra)
    return 200
  }

  private fun handleMusicInfo(
    output: OutputStream,
    headOnly: Boolean,
    keepAlive: Boolean,
  ): Int {
    val info = mediaProvider.getMusicInfo()
    val jsonBytes = PairingProtocol.gson.toJson(info).toByteArray(Charsets.UTF_8)
    sendBytes(output, 200, "OK", "application/json; charset=utf-8", jsonBytes, headOnly, keepAlive)
    return 200
  }

  private fun handleMusicStream(
    output: OutputStream,
    rangeHeader: String?,
    headOnly: Boolean,
    keepAlive: Boolean,
  ): Int {
    val handle = mediaProvider.openMusicStream()
    if (handle == null) {
      sendSimple(output, 404, "Not Found", "text/plain", "Aucune musique sélectionnée", close = !keepAlive)
      return 404
    }
    return streamHandleWithRange(
      label = "Musique",
      handle = handle,
      output = output,
      rangeHeader = rangeHeader,
      headOnly = headOnly,
      keepAlive = keepAlive,
    )
  }

  private fun handleVideo(
    output: OutputStream,
    id: Long?,
    rangeHeader: String?,
    headOnly: Boolean,
    keepAlive: Boolean,
  ): Int {
    if (id == null) {
      sendSimple(output, 400, "Bad Request", "text/plain", "Identifiant invalide", close = !keepAlive)
      return 400
    }
    val handle = mediaProvider.openVideoStream(id)
    if (handle == null) {
      sendSimple(output, 404, "Not Found", "text/plain", "Vidéo introuvable", close = !keepAlive)
      return 404
    }
    return streamHandleWithRange(
      label = "Vidéo id=$id",
      handle = handle,
      output = output,
      rangeHeader = rangeHeader,
      headOnly = headOnly,
      keepAlive = keepAlive,
    )
  }

  private fun streamHandleWithRange(
    label: String,
    handle: VideoStreamHandle,
    output: OutputStream,
    rangeHeader: String?,
    headOnly: Boolean,
    keepAlive: Boolean,
  ): Int {
    handle.inputStream.use { stream ->
      val total = handle.totalLength
      if (total <= 0L) {
        PhotoCastLog.warn("Serveur HTTPS", "$label ignoré (taille inconnue ou nulle)")
        sendSimple(output, 404, "Not Found", "text/plain", "Taille média invalide", close = !keepAlive)
        return 404
      }
      val connHeader = if (keepAlive) "keep-alive" else "close"
      val parsedRange = if (!rangeHeader.isNullOrBlank()) HttpRangeParser.parse(rangeHeader, total) else null

      if (!rangeHeader.isNullOrBlank() && parsedRange == null) {
        PhotoCastLog.warn("Serveur HTTPS", "$label Range invalide : $rangeHeader / $total")
        val headers = buildString {
          append("HTTP/1.1 416 Range Not Satisfiable\r\n")
          append("Content-Range: bytes */$total\r\n")
          append("Accept-Ranges: bytes\r\n")
          append("Content-Length: 0\r\n")
          append("Connection: $connHeader\r\n\r\n")
        }
        output.write(headers.toByteArray(Charsets.ISO_8859_1))
        output.flush()
        return 416
      }

      if (parsedRange != null) {
        PhotoCastLog.info(
          "Serveur HTTPS",
          "$label Range ${parsedRange.start}-${parsedRange.endInclusive}/$total (${handle.contentType})",
        )
        val headerText = buildString {
          append("HTTP/1.1 206 Partial Content\r\n")
          append("Content-Type: ${handle.contentType}\r\n")
          append("Accept-Ranges: bytes\r\n")
          append("Content-Range: bytes ${parsedRange.start}-${parsedRange.endInclusive}/$total\r\n")
          append("Content-Length: ${parsedRange.length}\r\n")
          append("Cache-Control: no-store\r\n")
          append("Connection: $connHeader\r\n\r\n")
        }
        output.write(headerText.toByteArray(Charsets.ISO_8859_1))
        if (!headOnly) {
          skipFully(stream, parsedRange.start)
          copyExactBytes(stream, output, parsedRange.length)
        }
        output.flush()
        return 206
      } else {
        val headerText = buildString {
          append("HTTP/1.1 200 OK\r\n")
          append("Content-Type: ${handle.contentType}\r\n")
          append("Accept-Ranges: bytes\r\n")
          append("Content-Length: $total\r\n")
          append("Cache-Control: no-store\r\n")
          append("Connection: $connHeader\r\n\r\n")
        }
        output.write(headerText.toByteArray(Charsets.ISO_8859_1))
        if (!headOnly) {
          copyExactBytes(stream, output, total)
        }
        output.flush()
        return 200
      }
    }
  }

  private fun handleWebSocket(
    input: InputStream,
    output: OutputStream,
    headers: Map<String, String>,
  ) {
    val key = headers["sec-websocket-key"] ?: return
    val accept = Base64.getEncoder().encodeToString(
      MessageDigest.getInstance("SHA-1")
        .digest((key.trim() + WS_GUID).toByteArray(Charsets.ISO_8859_1))
    )
    val handshake = buildString {
      append("HTTP/1.1 101 Switching Protocols\r\n")
      append("Upgrade: websocket\r\n")
      append("Connection: Upgrade\r\n")
      append("Sec-WebSocket-Accept: $accept\r\n\r\n")
    }
    output.write(handshake.toByteArray(Charsets.ISO_8859_1))
    output.flush()

    val client = WsClient(output)
    wsClients.add(client)
    try {
      while (running) {
        val b0 = input.read()
        if (b0 < 0) break
        val b1 = input.read()
        if (b1 < 0) break

        val opcode = b0 and 0x0F
        val masked = (b1 and 0x80) != 0
        var payloadLen = (b1 and 0x7F).toLong()
        when (payloadLen) {
          126L -> {
            val hi = input.read()
            val lo = input.read()
            if (hi < 0 || lo < 0) break
            payloadLen = ((hi shl 8) or lo).toLong()
          }
          127L -> {
            var v = 0L
            for (i in 0 until 8) {
              val b = input.read()
              if (b < 0) return
              v = (v shl 8) or b.toLong()
            }
            payloadLen = v
          }
        }
        if (payloadLen > 64 * 1024) break // Limite stricte anti-abus mémoire

        val mask = if (masked) ByteArray(4) else null
        if (mask != null && !readFully(input, mask)) break
        val payload = ByteArray(payloadLen.toInt())
        if (payload.isNotEmpty() && !readFully(input, payload)) break
        if (mask != null) {
          for (i in payload.indices) {
            payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
          }
        }

        when (opcode) {
          0x08 -> break // Close frame
          0x09 -> client.sendPong(payload) // Ping -> Pong
          else -> Unit
        }
      }
    } finally {
      wsClients.remove(client)
    }
  }

  private fun sendSimple(
    output: OutputStream,
    code: Int,
    reason: String,
    contentType: String,
    body: String,
    close: Boolean,
  ) {
    sendBytes(output, code, reason, contentType, body.toByteArray(Charsets.UTF_8), headOnly = false, keepAlive = !close)
  }

  private fun sendBytes(
    output: OutputStream,
    code: Int,
    reason: String,
    contentType: String,
    bytes: ByteArray,
    headOnly: Boolean,
    keepAlive: Boolean,
    extraHeaders: Map<String, String> = emptyMap(),
  ) {
    val connHeader = if (keepAlive) "keep-alive" else "close"
    val header = buildString {
      append("HTTP/1.1 $code $reason\r\n")
      append("Content-Type: $contentType\r\n")
      append("Content-Length: ${bytes.size}\r\n")
      append("Cache-Control: no-store\r\n")
      append("Keep-Alive: timeout=60, max=200\r\n")
      extraHeaders.forEach { (k, v) -> append("$k: $v\r\n") }
      append("Connection: $connHeader\r\n\r\n")
    }
    output.write(header.toByteArray(Charsets.ISO_8859_1))
    if (!headOnly && bytes.isNotEmpty()) {
      output.write(bytes)
    }
    output.flush()
  }

  private fun readHttpLine(input: InputStream): String? {
    val buf = ByteArrayOutputStream(128)
    while (true) {
      val b = input.read()
      if (b < 0) {
        return if (buf.size() == 0) null else buf.toString(Charsets.ISO_8859_1.name())
      }
      if (b == '\n'.code) {
        val raw = buf.toString(Charsets.ISO_8859_1.name())
        return if (raw.endsWith("\r")) raw.dropLast(1) else raw
      }
      buf.write(b)
      if (buf.size() > 8192) return null
    }
  }

  private fun readHeaders(input: InputStream): Map<String, String> {
    val map = HashMap<String, String>()
    while (true) {
      val line = readHttpLine(input) ?: break
      if (line.isEmpty()) break
      val idx = line.indexOf(':')
      if (idx > 0) {
        map[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
      }
    }
    return map
  }

  private fun parseQuery(query: String): Map<String, String> {
    if (query.isBlank()) return emptyMap()
    val result = HashMap<String, String>()
    for (pair in query.split('&')) {
      val idx = pair.indexOf('=')
      if (idx > 0) {
        result[pair.substring(0, idx)] = pair.substring(idx + 1)
      }
    }
    return result
  }

  private fun skipFully(input: InputStream, bytesToSkip: Long) {
    var remaining = bytesToSkip
    val discard = ByteArray(16 * 1024)
    while (remaining > 0L) {
      val skipped = input.skip(remaining)
      if (skipped > 0L) {
        remaining -= skipped
      } else {
        val read = input.read(discard, 0, minOf(discard.size.toLong(), remaining).toInt())
        if (read < 0) break
        remaining -= read
      }
    }
  }

  private fun copyExactBytes(input: InputStream, output: OutputStream, count: Long) {
    val buffer = ByteArray(64 * 1024)
    var remaining = count
    while (remaining > 0L) {
      val toRead = minOf(buffer.size.toLong(), remaining).toInt()
      val read = input.read(buffer, 0, toRead)
      if (read < 0) break
      output.write(buffer, 0, read)
      remaining -= read
    }
  }

  private fun readFully(input: InputStream, dest: ByteArray): Boolean {
    var offset = 0
    while (offset < dest.size) {
      val read = input.read(dest, offset, dest.size - offset)
      if (read < 0) return false
      offset += read
    }
    return true
  }

  private fun constantTimeEquals(a: String, b: String): Boolean =
    MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

  companion object {
    private const val WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
  }
}
