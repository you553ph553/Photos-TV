package com.photocast.shared.net

import com.photocast.shared.PhotoCastConstants
import com.photocast.shared.diag.PhotoCastLog
import com.photocast.shared.security.LocalNetworkValidator
import com.photocast.shared.security.MessageType
import com.photocast.shared.security.PairingProtocol
import com.photocast.shared.security.PairingSessionManager
import com.photocast.shared.security.TlsIdentity
import com.photocast.shared.security.TvPairingState
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Serveur TLS 1.3 d'appairage côté TV.
 *
 * - Refuse toute adresse IP hors réseau local avant même le handshake TLS.
 * - Exige TLS 1.3 uniquement et un certificat client (mutual TLS).
 * - Gère un seul téléphone actif à la fois et délègue la logique J-PAKE à [PairingSessionManager].
 */
class TvPairingServer(
  val tvName: String,
  private val preferredPort: Int = PhotoCastConstants.DEFAULT_HTTPS_PORT,
  private val allowLoopbackForTests: Boolean = false,
  private val clockMs: () -> Long = { System.currentTimeMillis() },
  private val codeGenerator: () -> String = { PairingSessionManager.generateSixDigitCode() },
  private val onSessionEnded: () -> Unit = {},
) {

  val identity: TlsIdentity = TlsIdentity.generate("PhotoCast-TV-$tvName")

  private val _state = MutableStateFlow<TvPairingState>(TvPairingState.Waiting)
  val state: StateFlow<TvPairingState> = _state.asStateFlow()

  val sessionManager = PairingSessionManager(
    tvName = tvName,
    tvCertFingerprint = identity.fingerprintHex,
    clockMs = clockMs,
    codeGenerator = codeGenerator,
    onStateChanged = { _state.value = it },
    onSessionEnded = onSessionEnded,
  )

  @Volatile
  private var serverSocket: SSLServerSocket? = null

  @Volatile
  private var running: Boolean = false

  private val acceptExecutor = Executors.newSingleThreadExecutor()
  private val clientExecutor = Executors.newCachedThreadPool()
  private var tickScheduler: ScheduledExecutorService? = null

  var listeningPort: Int = -1
    private set

  @Synchronized
  fun start(): Int {
    if (running) return listeningPort

    val sslContext = identity.createTls13Context(pinnedPeerFingerprint = null)
    val factory = sslContext.serverSocketFactory
    val server = (factory.createServerSocket() as SSLServerSocket).apply {
      reuseAddress = true
      enabledProtocols = arrayOf(TlsIdentity.PROTOCOL_TLS_1_3)
      needClientAuth = true
      try {
        bind(InetSocketAddress("0.0.0.0", preferredPort), 8)
      } catch (_: Exception) {
        bind(InetSocketAddress("0.0.0.0", 0), 8)
      }
    }

    serverSocket = server
    listeningPort = server.localPort
    running = true
    _state.value = sessionManager.currentState()

    tickScheduler = Executors.newSingleThreadScheduledExecutor().also { scheduler ->
      scheduler.scheduleAtFixedRate(
        { sessionManager.checkExpirationTick() },
        1L,
        1L,
        TimeUnit.SECONDS,
      )
    }

    acceptExecutor.execute { acceptLoop(server) }
    PhotoCastLog.info("Serveur TV", "Serveur d’appairage TLS 1.3 démarré sur le port $listeningPort.")
    return listeningPort
  }

  private fun acceptLoop(server: SSLServerSocket) {
    while (running && !server.isClosed) {
      val socket = try {
        server.accept() as SSLSocket
      } catch (e: Exception) {
        if (!running || server.isClosed) break
        PhotoCastLog.warn("Serveur TV", "Erreur accept transitoire : ${e.message ?: e.javaClass.simpleName}")
        try {
          Thread.sleep(50L)
        } catch (_: InterruptedException) {
          break
        }
        continue
      }

      val remoteAddress = socket.inetAddress
      if (remoteAddress == null || !LocalNetworkValidator.isLocalAddress(remoteAddress, allowLoopbackForTests)) {
        PhotoCastLog.warn("Serveur TV", "Connexion refusée : adresse hors réseau local.")
        runCatching { socket.close() }
        continue
      }

      clientExecutor.execute { handleClient(socket) }
    }
  }

  private fun handleClient(socket: SSLSocket) {
    socket.use { ssl ->
      runCatching {
        ssl.enabledProtocols = arrayOf(TlsIdentity.PROTOCOL_TLS_1_3)
        ssl.soTimeout = 15_000
        ssl.startHandshake()

        val peerFingerprint = TlsIdentity.extractPeerFingerprint(ssl) ?: return
        val rawPeerHost = ssl.inetAddress?.hostAddress
        val peerHost = rawPeerHost?.let { LocalNetworkValidator.normalizeIpHost(it) }
        val reader = BufferedReader(InputStreamReader(ssl.inputStream, Charsets.UTF_8))
        val writer = BufferedWriter(OutputStreamWriter(ssl.outputStream, Charsets.UTF_8))

        while (running && !ssl.isClosed) {
          val line = reader.readLine() ?: break
          val request = PairingProtocol.fromJsonLine(line) ?: break
          val reply = sessionManager.handleMessage(request, peerFingerprint, peerHost)
          writer.write(PairingProtocol.toJsonLine(reply))
          writer.write("\n")
          writer.flush()

          if (request.type == MessageType.DISCONNECT || reply.type == MessageType.BYE) {
            break
          }
        }
      }.onFailure { err ->
        if (running) {
          PhotoCastLog.warn("Serveur TV", "Canal TLS interrompu : ${err.message ?: err.javaClass.simpleName}")
        }
      }
    }
  }

  @Synchronized
  fun disconnectCurrentPhone() {
    sessionManager.forceDisconnect()
  }

  @Synchronized
  fun stop() {
    running = false
    tickScheduler?.shutdownNow()
    tickScheduler = null
    runCatching { serverSocket?.close() }
    serverSocket = null
    sessionManager.forceDisconnect()
    acceptExecutor.shutdownNow()
    clientExecutor.shutdownNow()
  }
}
