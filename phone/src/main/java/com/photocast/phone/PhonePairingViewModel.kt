package com.photocast.phone

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.photocast.phone.media.MediaStoreMediaProvider
import com.photocast.phone.net.DiscoveredTv
import com.photocast.phone.net.PhoneNsdDiscovery
import com.photocast.phone.service.PhotoCastServerService
import com.photocast.shared.PhotoCastConstants
import com.photocast.shared.diag.LogEntry
import com.photocast.shared.diag.PhotoCastLog
import com.photocast.shared.media.AlbumInfo
import com.photocast.shared.media.MusicTrackInfo
import com.photocast.shared.media.PhoneMediaServer
import com.photocast.shared.media.PlaybackStatusReport
import com.photocast.shared.media.RemoteCommand
import com.photocast.shared.media.RemoteCommandMessage
import com.photocast.shared.media.SlideshowTransition
import com.photocast.shared.net.ActiveTvSession
import com.photocast.shared.net.ChallengeResult
import com.photocast.shared.net.MediaReadyResult
import com.photocast.shared.net.PairingResult
import com.photocast.shared.net.PendingTvChallenge
import com.photocast.shared.net.PhonePairingClient
import com.photocast.shared.security.LocalNetworkValidator
import com.photocast.shared.security.PairingQrPayload
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed class MediaServerStatus {
  data object Idle : MediaServerStatus()
  data object Starting : MediaServerStatus()
  data class Running(val port: Int) : MediaServerStatus()
  data class Error(val message: String) : MediaServerStatus()
}

sealed class PhoneConnectionState {
  data object Idle : PhoneConnectionState()
  data object Searching : PhoneConnectionState()
  data object NoTvFound : PhoneConnectionState()
  data object RequestingCode : PhoneConnectionState()

  data class EnterCode(
    val challenge: PendingTvChallenge,
    val remainingSeconds: Long,
    val attemptsRemaining: Int,
    val isVerifying: Boolean = false,
    val errorMessage: String? = null,
    val isExpired: Boolean = false,
  ) : PhoneConnectionState()

  data class Connected(
    val session: ActiveTvSession,
  ) : PhoneConnectionState()
}

class PhonePairingViewModel(application: Application) : AndroidViewModel(application) {

  private val cacheManager = (application as PhotoCastPhoneApp).cacheManager
  private val discovery = PhoneNsdDiscovery(application)
  private val mediaProvider = MediaStoreMediaProvider(application)
  private val pairingClient = PhonePairingClient(
    phoneName = Build.MODEL?.take(32)?.ifBlank { "Téléphone Android" } ?: "Téléphone Android",
  )

  val discoveredTvs: StateFlow<List<DiscoveredTv>> = discovery.devices

  private val _uiState = MutableStateFlow<PhoneConnectionState>(PhoneConnectionState.Idle)
  val uiState: StateFlow<PhoneConnectionState> = _uiState.asStateFlow()

  private val _manualError = MutableStateFlow<String?>(null)
  val manualError: StateFlow<String?> = _manualError.asStateFlow()

  private val _albums = MutableStateFlow<List<AlbumInfo>>(emptyList())
  val albums: StateFlow<List<AlbumInfo>> = _albums.asStateFlow()

  private val _selectedAlbumIds = MutableStateFlow<Set<String>>(emptySet())
  val selectedAlbumIds: StateFlow<Set<String>> = _selectedAlbumIds.asStateFlow()

  private val _isPlayingRemote = MutableStateFlow(false)
  val isPlayingRemote: StateFlow<Boolean> = _isPlayingRemote.asStateFlow()

  private val _mediaServerStatus = MutableStateFlow<MediaServerStatus>(MediaServerStatus.Idle)
  val mediaServerStatus: StateFlow<MediaServerStatus> = _mediaServerStatus.asStateFlow()

  private val _musicTrack = MutableStateFlow(MusicTrackInfo())
  val musicTrack: StateFlow<MusicTrackInfo> = _musicTrack.asStateFlow()

  private val _playbackStatus = MutableStateFlow(PlaybackStatusReport())
  val playbackStatus: StateFlow<PlaybackStatusReport> = _playbackStatus.asStateFlow()

  private val _slideshowSpeedSeconds = MutableStateFlow(5)
  val slideshowSpeedSeconds: StateFlow<Int> = _slideshowSpeedSeconds.asStateFlow()

  private val _slideshowTransition = MutableStateFlow(SlideshowTransition.FADE)
  val slideshowTransition: StateFlow<SlideshowTransition> = _slideshowTransition.asStateFlow()

  private val _musicVolume = MutableStateFlow(0.8f)
  val musicVolume: StateFlow<Float> = _musicVolume.asStateFlow()

  private val _musicEnabled = MutableStateFlow(true)
  val musicEnabled: StateFlow<Boolean> = _musicEnabled.asStateFlow()

  val logEntries: StateFlow<List<LogEntry>> = PhotoCastLog.entries

  private var searchTimeoutJob: Job? = null
  private var countdownJob: Job? = null
  private var heartbeatJob: Job? = null
  private var mediaNotifyJob: Job? = null
  private var mediaBroadcastJob: Job? = null

  private val albumSelectionLock = Any()
  private val isRefreshingAlbums = AtomicBoolean(false)

  @Volatile
  private var lastBroadcastedAlbumIds: Set<String> = emptySet()

  init {
    PhotoCastServerService.attachStopCallback {
      viewModelScope.launch(Dispatchers.Main) {
        disconnect()
      }
    }
  }

  fun clearLogs() {
    PhotoCastLog.clear()
  }

  fun refreshAlbums() {
    if (!isRefreshingAlbums.compareAndSet(false, true)) return
    viewModelScope.launch(Dispatchers.IO) {
      try {
        val list = mediaProvider.listAlbums()
        // Ne modifie jamais la sélection de l'utilisateur ni ne diffuse MEDIA_UPDATED ici :
        // seule une action explicite de l'utilisateur (toggleAlbum) change les albums partagés.
        _albums.value = list
      } finally {
        isRefreshingAlbums.set(false)
      }
    }
  }

  fun toggleAlbum(albumId: String) {
    val next: Set<String>
    synchronized(albumSelectionLock) {
      val current = _selectedAlbumIds.value
      next = if (current.contains(albumId)) current - albumId else current + albumId
      if (next == current) return
      _selectedAlbumIds.value = next
      mediaProvider.setSharedAlbums(next)
    }
    PhotoCastLog.info("Albums", "Sélection mise à jour : ${next.size} album(s) partagé(s).")
    scheduleMediaUpdatedBroadcast(next)
  }

  private fun scheduleMediaUpdatedBroadcast(selectedSnapshot: Set<String>) {
    mediaBroadcastJob?.cancel()
    mediaBroadcastJob = viewModelScope.launch(Dispatchers.IO) {
      delay(250L)
      if (selectedSnapshot == lastBroadcastedAlbumIds) return@launch
      lastBroadcastedAlbumIds = selectedSnapshot
      PhotoCastServerService.broadcastCommand(RemoteCommand.MEDIA_UPDATED)
    }
  }

  fun sendRemoteCommand(command: RemoteCommand) {
    if (command == RemoteCommand.PLAY) _isPlayingRemote.value = true
    if (command == RemoteCommand.PAUSE) _isPlayingRemote.value = false
    viewModelScope.launch(Dispatchers.IO) {
      PhotoCastServerService.broadcastCommand(command)
    }
  }

  fun selectMusicTrack(uri: Uri) {
    viewModelScope.launch(Dispatchers.IO) {
      val info = mediaProvider.setMusicTrack(uri)
      _musicTrack.value = info
      PhotoCastServerService.broadcastCommand(RemoteCommand.MUSIC_UPDATED)
    }
  }

  fun clearMusicTrack() {
    viewModelScope.launch(Dispatchers.IO) {
      _musicTrack.value = mediaProvider.clearMusicTrack()
      PhotoCastServerService.broadcastCommand(RemoteCommand.MUSIC_UPDATED)
    }
  }

  fun setSlideshowSpeed(seconds: Int) {
    val safe = seconds.coerceIn(3, 30)
    _slideshowSpeedSeconds.value = safe
    viewModelScope.launch(Dispatchers.IO) {
      PhotoCastServerService.broadcastCommandMessage(
        RemoteCommandMessage(
          command = RemoteCommand.SET_SPEED,
          intervalSeconds = safe,
        )
      )
    }
  }

  fun setSlideshowTransition(transition: SlideshowTransition) {
    _slideshowTransition.value = transition
    viewModelScope.launch(Dispatchers.IO) {
      PhotoCastServerService.broadcastCommandMessage(
        RemoteCommandMessage(
          command = RemoteCommand.SET_TRANSITION,
          transitionName = transition.name,
        )
      )
    }
  }

  fun setMusicVolume(volume: Float) {
    val safe = volume.coerceIn(0f, 1f)
    _musicVolume.value = safe
    viewModelScope.launch(Dispatchers.IO) {
      PhotoCastServerService.broadcastCommandMessage(
        RemoteCommandMessage(
          command = RemoteCommand.SET_MUSIC_VOLUME,
          musicVolume = safe,
        )
      )
    }
  }

  fun setMusicEnabled(enabled: Boolean) {
    _musicEnabled.value = enabled
    viewModelScope.launch(Dispatchers.IO) {
      PhotoCastServerService.broadcastCommandMessage(
        RemoteCommandMessage(
          command = RemoteCommand.SET_MUSIC_ENABLED,
          musicEnabled = enabled,
        )
      )
    }
  }

  fun loadAlbumPreview(albumId: String): Bitmap? =
    mediaProvider.loadAlbumPreviewBitmap(albumId)

  fun loadItemPreview(itemId: Long, isVideo: Boolean): Bitmap? =
    mediaProvider.loadItemPreviewBitmap(itemId, isVideo)

  fun startSearch() {
    _manualError.value = null
    searchTimeoutJob?.cancel()
    _uiState.value = PhoneConnectionState.Searching
    discovery.startDiscovery()

    searchTimeoutJob = viewModelScope.launch {
      delay(8_000L)
      if (_uiState.value is PhoneConnectionState.Searching && discoveredTvs.value.isEmpty()) {
        discovery.stopDiscovery()
        _uiState.value = PhoneConnectionState.NoTvFound
      }
    }
  }

  fun stopSearch() {
    searchTimeoutJob?.cancel()
    discovery.stopDiscovery()
    if (_uiState.value is PhoneConnectionState.Searching) {
      _uiState.value = if (discoveredTvs.value.isEmpty()) {
        PhoneConnectionState.NoTvFound
      } else {
        PhoneConnectionState.Idle
      }
    }
  }

  fun connectToTv(tv: DiscoveredTv) {
    _manualError.value = null
    requestCodeForHost(tv.host, tv.port)
  }

  fun connectManualIp(rawInput: String) {
    val parsed = LocalNetworkValidator.parseHostAndPort(
      rawInput,
      PhotoCastConstants.DEFAULT_HTTPS_PORT,
    )
    if (parsed == null) {
      _manualError.value = getApplication<Application>().getString(R.string.error_invalid_ip)
      return
    }
    _manualError.value = null
    requestCodeForHost(parsed.first, parsed.second)
  }

  fun clearManualError() {
    _manualError.value = null
  }

  /**
   * Traite un QR code scanné (format photocast://connect ou photocast://pair).
   * Retourne un message d'erreur français si invalide ou hors Wi-Fi local, null si accepté.
   */
  fun handleScannedQr(raw: String): String? {
    val payload = PairingQrPayload.parse(raw)
      ?: return getApplication<Application>().getString(R.string.qr_invalid_code)

    val hostValid = runCatching {
      val addr = InetAddress.getByName(payload.host)
      LocalNetworkValidator.isLocalAddress(addr, allowLoopback = false)
    }.getOrDefault(false)
    if (!hostValid) {
      return getApplication<Application>().getString(R.string.qr_non_local_error)
    }

    _manualError.value = null
    searchTimeoutJob?.cancel()
    countdownJob?.cancel()
    discovery.stopDiscovery()

    return when (payload) {
      is PairingQrPayload.Connect -> {
        PhotoCastLog.info("QR", "QR de connexion scanné pour ${payload.tvName} (${payload.host}:${payload.port}).")
        requestCodeForHost(payload.host, payload.port)
        null
      }
      is PairingQrPayload.Pair -> {
        PhotoCastLog.info("QR", "QR d’appairage scanné pour ${payload.tvName} (${payload.host}:${payload.port}).")
        val existingChallenge = (_uiState.value as? PhoneConnectionState.EnterCode)?.challenge
        val fingerprint = payload.tvCertFingerprint.ifBlank { existingChallenge?.tvCertFingerprint.orEmpty() }
        if (fingerprint.isBlank()) {
          // Aucune empreinte TLS disponible : on demande un nouveau challenge pour épingler proprement
          requestCodeForHost(payload.host, payload.port)
          return null
        }

        val challenge = PendingTvChallenge(
          host = payload.host,
          port = payload.port,
          tvName = payload.tvName,
          pairingId = payload.pairingId,
          tvCertFingerprint = fingerprint,
          expiresAtMillis = existingChallenge?.expiresAtMillis
            ?: (System.currentTimeMillis() + PhotoCastConstants.PAIRING_CODE_TTL_SECONDS * 1000L),
          attemptsRemaining = existingChallenge?.attemptsRemaining ?: PhotoCastConstants.PAIRING_MAX_ATTEMPTS,
        )
        _uiState.value = PhoneConnectionState.EnterCode(
          challenge = challenge,
          remainingSeconds = ((challenge.expiresAtMillis - System.currentTimeMillis() + 999L) / 1000L)
            .coerceAtLeast(1L),
          attemptsRemaining = challenge.attemptsRemaining,
          isVerifying = false,
        )
        submitCode(payload.code, autoFallbackOnExpired = true)
        null
      }
    }
  }

  private fun requestCodeForHost(host: String, port: Int) {
    searchTimeoutJob?.cancel()
    countdownJob?.cancel()
    discovery.stopDiscovery()
    _uiState.value = PhoneConnectionState.RequestingCode

    viewModelScope.launch {
      when (val result = pairingClient.requestChallenge(host, port)) {
        is ChallengeResult.Ready -> {
          val ch = result.challenge
          startCodeCountdown(ch, ch.attemptsRemaining)
        }
        is ChallengeResult.LockedOut -> {
          _uiState.value = PhoneConnectionState.Idle
          _manualError.value = result.message
        }
        is ChallengeResult.Busy -> {
          _uiState.value = PhoneConnectionState.Idle
          _manualError.value = result.message
        }
        is ChallengeResult.Error -> {
          _uiState.value = PhoneConnectionState.Idle
          _manualError.value = result.message
        }
      }
    }
  }

  fun submitCode(rawCode: String, autoFallbackOnExpired: Boolean = false) {
    val current = _uiState.value as? PhoneConnectionState.EnterCode ?: return
    if (current.isExpired || current.isVerifying) return

    _uiState.value = current.copy(isVerifying = true, errorMessage = null)

    viewModelScope.launch {
      when (val result = pairingClient.pairWithCode(current.challenge, rawCode)) {
        is PairingResult.Connected -> {
          countdownJob?.cancel()
          startMediaServerAndNotify(result.session)
          _uiState.value = PhoneConnectionState.Connected(result.session)
          refreshAlbums()
          startHeartbeat(result.session)
        }
        is PairingResult.InvalidCode -> {
          val remaining = ((current.challenge.expiresAtMillis - System.currentTimeMillis() + 999L) / 1000L)
            .coerceAtLeast(0L)
          _uiState.value = current.copy(
            attemptsRemaining = result.attemptsRemaining,
            remainingSeconds = remaining,
            isVerifying = false,
            errorMessage = getApplication<Application>().getString(
              R.string.state_code_incorrect,
              result.attemptsRemaining,
            ),
            isExpired = remaining == 0L,
          )
        }
        is PairingResult.CodeExpired -> {
          countdownJob?.cancel()
          if (autoFallbackOnExpired) {
            // Ex. si le QR appartenait à une session expirée ou à un autre certificat téléphone :
            // on relance automatiquement une demande sécurisée sur la même TV.
            PhotoCastLog.warn("QR", "QR expiré ou lié à un autre téléphone — nouvelle demande envoyée à la TV.")
            requestCodeForHost(current.challenge.host, current.challenge.port)
          } else {
            _uiState.value = current.copy(
              remainingSeconds = 0L,
              isVerifying = false,
              isExpired = true,
              errorMessage = getApplication<Application>().getString(R.string.state_code_expired),
            )
          }
        }
        is PairingResult.LockedOut -> {
          countdownJob?.cancel()
          _uiState.value = PhoneConnectionState.Idle
          _manualError.value = getApplication<Application>().getString(
            R.string.state_locked_out,
            result.lockoutSeconds,
          )
        }
        is PairingResult.Error -> {
          _uiState.value = current.copy(
            isVerifying = false,
            errorMessage = result.message,
          )
        }
      }
    }
  }

  fun requestNewCode() {
    val current = _uiState.value as? PhoneConnectionState.EnterCode ?: return
    requestCodeForHost(current.challenge.host, current.challenge.port)
  }

  fun cancelPairing() {
    countdownJob?.cancel()
    _uiState.value = PhoneConnectionState.Idle
    _manualError.value = null
  }

  fun disconnect() {
    val connected = _uiState.value as? PhoneConnectionState.Connected
    heartbeatJob?.cancel()
    countdownJob?.cancel()
    mediaNotifyJob?.cancel()
    mediaBroadcastJob?.cancel()
    lastBroadcastedAlbumIds = emptySet()
    stopMediaServer()
    mediaProvider.clearMemoryCache()
    cacheManager.purgeAll()
    _musicTrack.value = MusicTrackInfo()
    _playbackStatus.value = PlaybackStatusReport()
    _isPlayingRemote.value = false
    _mediaServerStatus.value = MediaServerStatus.Idle
    _uiState.value = PhoneConnectionState.Idle
    _manualError.value = null

    if (connected != null) {
      viewModelScope.launch {
        pairingClient.disconnect(connected.session)
        cacheManager.purgeAll()
      }
    }
  }

  fun retryMediaHandshake() {
    val connected = _uiState.value as? PhoneConnectionState.Connected ?: return
    startMediaServerAndNotify(connected.session)
  }

  private fun startMediaServerAndNotify(session: ActiveTvSession) {
    mediaNotifyJob?.cancel()
    _mediaServerStatus.value = MediaServerStatus.Starting

    mediaNotifyJob = viewModelScope.launch(Dispatchers.IO) {
      val port = try {
        val server = PhoneMediaServer(
          identity = pairingClient.identity,
          pinnedTvFingerprint = session.tvCertFingerprint,
          sessionToken = session.sessionToken,
          mediaProvider = mediaProvider,
          onPlaybackStatus = { report ->
            _playbackStatus.value = report
            _isPlayingRemote.value = report.isPlaying
            _slideshowSpeedSeconds.value = report.intervalSeconds
            runCatching { SlideshowTransition.valueOf(report.transitionName) }
              .onSuccess { _slideshowTransition.value = it }
            _musicVolume.value = report.musicVolume
            _musicEnabled.value = report.musicEnabled
          },
        )
        PhotoCastServerService.startWithServer(
          context = getApplication(),
          server = server,
          tvName = session.tvName,
        )
      } catch (e: Exception) {
        val msg = "Démarrage serveur HTTPS impossible (${e.message ?: e.javaClass.simpleName})."
        PhotoCastLog.error("Serveur HTTPS", msg)
        _mediaServerStatus.value = MediaServerStatus.Error(msg)
        return@launch
      }

      var lastError = "Aucune confirmation reçue de la TV."
      repeat(3) { attempt ->
        when (val res = pairingClient.notifyMediaReadyDetailed(session, port)) {
          is MediaReadyResult.Confirmed -> {
            _mediaServerStatus.value = MediaServerStatus.Running(res.port)
            val currentSelection = _selectedAlbumIds.value
            if (currentSelection.isNotEmpty() && currentSelection != lastBroadcastedAlbumIds) {
              lastBroadcastedAlbumIds = currentSelection
              PhotoCastServerService.broadcastCommand(RemoteCommand.MEDIA_UPDATED)
            }
            return@launch
          }
          is MediaReadyResult.Failed -> {
            lastError = res.message
            if (attempt < 2) delay(900L)
          }
        }
      }
      _mediaServerStatus.value = MediaServerStatus.Error(lastError)
    }
  }

  private fun stopMediaServer() {
    PhotoCastServerService.stopServiceAndServer(getApplication())
  }

  private fun startCodeCountdown(challenge: PendingTvChallenge, attemptsRemaining: Int) {
    countdownJob?.cancel()
    countdownJob = viewModelScope.launch {
      while (true) {
        val remaining = ((challenge.expiresAtMillis - System.currentTimeMillis() + 999L) / 1000L)
          .coerceAtLeast(0L)
        val existing = _uiState.value as? PhoneConnectionState.EnterCode
        if (remaining <= 0L) {
          _uiState.value = PhoneConnectionState.EnterCode(
            challenge = challenge,
            remainingSeconds = 0L,
            attemptsRemaining = existing?.attemptsRemaining ?: attemptsRemaining,
            isVerifying = false,
            errorMessage = getApplication<Application>().getString(R.string.state_code_expired),
            isExpired = true,
          )
          break
        }
        _uiState.value = PhoneConnectionState.EnterCode(
          challenge = challenge,
          remainingSeconds = remaining,
          attemptsRemaining = existing?.attemptsRemaining ?: attemptsRemaining,
          isVerifying = existing?.isVerifying ?: false,
          errorMessage = existing?.errorMessage,
          isExpired = false,
        )
        delay(500L)
      }
    }
  }

  private fun startHeartbeat(session: ActiveTvSession) {
    heartbeatJob?.cancel()
    heartbeatJob = viewModelScope.launch {
      var consecutiveFailures = 0
      val maxFailures = 6
      while (true) {
        delay(5_000L)
        val ok = pairingClient.ping(session)
        if (ok) {
          if (consecutiveFailures > 0) {
            PhotoCastLog.info("Appairage", "Connexion rétablie avec ${session.tvName}.")
          }
          consecutiveFailures = 0
        } else {
          consecutiveFailures += 1
          PhotoCastLog.warn(
            "Appairage",
            "Battement de cœur TV manqué ($consecutiveFailures/$maxFailures).",
          )
          if (consecutiveFailures >= maxFailures) {
            // Dernier effort pour libérer proprement l'état côté TV
            runCatching { pairingClient.disconnect(session) }
            stopMediaServer()
            mediaProvider.clearMemoryCache()
            cacheManager.purgeAll()
            _mediaServerStatus.value = MediaServerStatus.Idle
            _uiState.value = PhoneConnectionState.Idle
            _manualError.value = "Connexion avec la TV interrompue."
            break
          }
        }
      }
    }
  }

  override fun onCleared() {
    searchTimeoutJob?.cancel()
    countdownJob?.cancel()
    heartbeatJob?.cancel()
    mediaNotifyJob?.cancel()
    mediaBroadcastJob?.cancel()
    discovery.stopDiscovery()
    PhotoCastServerService.attachStopCallback(null)
    if (_uiState.value !is PhoneConnectionState.Connected) {
      stopMediaServer()
      mediaProvider.clearMemoryCache()
      cacheManager.purgeAll()
    }
    super.onCleared()
  }
}
