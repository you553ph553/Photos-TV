package com.photocast.phone

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.photocast.phone.net.DiscoveredTv
import com.photocast.phone.net.PhoneNsdDiscovery
import com.photocast.shared.PhotoCastConstants
import com.photocast.shared.net.ActiveTvSession
import com.photocast.shared.net.ChallengeResult
import com.photocast.shared.net.PairingResult
import com.photocast.shared.net.PendingTvChallenge
import com.photocast.shared.net.PhonePairingClient
import com.photocast.shared.security.LocalNetworkValidator
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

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
  private val pairingClient = PhonePairingClient(
    phoneName = Build.MODEL?.take(32)?.ifBlank { "Téléphone Android" } ?: "Téléphone Android",
  )

  val discoveredTvs: StateFlow<List<DiscoveredTv>> = discovery.devices

  private val _uiState = MutableStateFlow<PhoneConnectionState>(PhoneConnectionState.Idle)
  val uiState: StateFlow<PhoneConnectionState> = _uiState.asStateFlow()

  private val _manualError = MutableStateFlow<String?>(null)
  val manualError: StateFlow<String?> = _manualError.asStateFlow()

  private var searchTimeoutJob: Job? = null
  private var countdownJob: Job? = null
  private var heartbeatJob: Job? = null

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

  fun submitCode(rawCode: String) {
    val current = _uiState.value as? PhoneConnectionState.EnterCode ?: return
    if (current.isExpired || current.isVerifying) return

    _uiState.value = current.copy(isVerifying = true, errorMessage = null)

    viewModelScope.launch {
      when (val result = pairingClient.pairWithCode(current.challenge, rawCode)) {
        is PairingResult.Connected -> {
          countdownJob?.cancel()
          _uiState.value = PhoneConnectionState.Connected(result.session)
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
          _uiState.value = current.copy(
            remainingSeconds = 0L,
            isVerifying = false,
            isExpired = true,
            errorMessage = getApplication<Application>().getString(R.string.state_code_expired),
          )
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
    _uiState.value = PhoneConnectionState.Idle
    _manualError.value = null
    cacheManager.purgeAll()

    if (connected != null) {
      viewModelScope.launch {
        pairingClient.disconnect(connected.session)
        cacheManager.purgeAll()
      }
    }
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
      while (true) {
        delay(5_000L)
        val ok = pairingClient.ping(session)
        if (!ok) {
          cacheManager.purgeAll()
          _uiState.value = PhoneConnectionState.Idle
          _manualError.value = "Connexion avec la TV interrompue."
          break
        }
      }
    }
  }

  override fun onCleared() {
    searchTimeoutJob?.cancel()
    countdownJob?.cancel()
    heartbeatJob?.cancel()
    discovery.stopDiscovery()
    cacheManager.purgeAll()
    super.onCleared()
  }
}
