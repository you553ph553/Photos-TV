package com.photocast.shared.security

import com.photocast.shared.PhotoCastConstants
import com.photocast.shared.diag.PhotoCastLog
import java.math.BigInteger
import java.net.InetAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import org.bouncycastle.crypto.agreement.jpake.JPAKEParticipant
import org.bouncycastle.crypto.agreement.jpake.JPAKEPrimeOrderGroups
import org.bouncycastle.crypto.digests.SHA256Digest

/**
 * État observable côté TV pour l'interface utilisateur.
 */
sealed class TvPairingState {
  data object Waiting : TvPairingState()

  data class ShowingCode(
    val code: String,
    val phoneName: String,
    val expiresAtMillis: Long,
    val attemptsRemaining: Int,
    val pairingId: String = "",
  ) : TvPairingState()

  data class LockedOut(
    val lockedUntilMillis: Long,
  ) : TvPairingState()

  data class Connected(
    val phoneName: String,
    val phoneCertFingerprint: String,
    val sessionToken: String = "",
    val mediaHost: String? = null,
    val mediaPort: Int? = null,
  ) : TvPairingState()
}

/**
 * Machine à états d'appairage et de session côté TV.
 */
class PairingSessionManager(
  private val tvName: String,
  private val tvCertFingerprint: String,
  private val clockMs: () -> Long = { System.currentTimeMillis() },
  private val codeGenerator: () -> String = { generateSixDigitCode() },
  private val onStateChanged: (TvPairingState) -> Unit = {},
  private val onSessionEnded: () -> Unit = {},
) {

  private data class PendingChallenge(
    val pairingId: String,
    val code: String,
    val phoneName: String,
    val phoneCertFingerprint: String,
    val expiresAtMillis: Long,
    var attemptsRemaining: Int,
    var participant: JPAKEParticipant? = null,
    var keyingMaterial: BigInteger? = null,
  )

  private data class ActiveSession(
    val token: String,
    val phoneName: String,
    val phoneCertFingerprint: String,
    var mediaHost: String? = null,
    var mediaPort: Int? = null,
    var lastActivityMillis: Long = 0L,
  )

  private val random = SecureRandom()
  private var pending: PendingChallenge? = null
  private var activeSession: ActiveSession? = null
  private var lockoutLevel: Int = 0
  private var lockedUntilMillis: Long = 0L

  @Synchronized
  fun currentState(): TvPairingState {
    val now = clockMs()
    val session = activeSession
    if (session != null) {
      return TvPairingState.Connected(
        phoneName = session.phoneName,
        phoneCertFingerprint = session.phoneCertFingerprint,
        sessionToken = session.token,
        mediaHost = session.mediaHost,
        mediaPort = session.mediaPort,
      )
    }
    if (now < lockedUntilMillis) {
      return TvPairingState.LockedOut(lockedUntilMillis)
    }
    val ch = pending
    if (ch != null && now < ch.expiresAtMillis) {
      return TvPairingState.ShowingCode(
        code = ch.code,
        phoneName = ch.phoneName,
        expiresAtMillis = ch.expiresAtMillis,
        attemptsRemaining = ch.attemptsRemaining,
        pairingId = ch.pairingId,
      )
    }
    return TvPairingState.Waiting
  }

  @Synchronized
  fun handleMessage(
    message: WireMessage,
    peerCertFingerprint: String,
    peerHostAddress: String? = null,
  ): WireMessage {
    val now = clockMs()
    expireIfNeeded(now)

    return when (message.type) {
      MessageType.PAIR_INIT -> handlePairInit(message, peerCertFingerprint, now)
      MessageType.PAIR_R1 -> handleRound1(message, peerCertFingerprint, now)
      MessageType.PAIR_R2 -> handleRound2(message, peerCertFingerprint, now)
      MessageType.PAIR_CONFIRM -> handleConfirm(message, peerCertFingerprint, now)
      MessageType.MEDIA_READY -> handleMediaReady(message, peerCertFingerprint, peerHostAddress)
      MessageType.PING -> handlePing(message, peerCertFingerprint)
      MessageType.DISCONNECT -> handleDisconnect(message, peerCertFingerprint)
      else -> errorReply(PairingErrorCode.PROTOCOL_ERROR, "Message inattendu.")
    }
  }

  @Synchronized
  fun forceDisconnect() {
    val hadSession = activeSession != null || pending != null
    activeSession = null
    pending = null
    emitState()
    if (hadSession) {
      PhotoCastLog.info("Appairage", "Session terminée et jeton révoqué.")
      onSessionEnded()
    }
  }

  @Synchronized
  fun verifyAuthorizedRequest(sessionToken: String?, peerCertFingerprint: String): Boolean {
    val session = activeSession ?: return false
    if (sessionToken.isNullOrBlank()) return false
    val fpMatches = constantTimeEquals(session.phoneCertFingerprint, peerCertFingerprint)
    val tokenMatches = constantTimeEquals(session.token, sessionToken)
    return fpMatches && tokenMatches
  }

  @Synchronized
  fun checkExpirationTick() {
    val now = clockMs()
    val changed = expireIfNeeded(now)
    if (changed || (lockedUntilMillis > 0L && now >= lockedUntilMillis)) {
      if (lockedUntilMillis > 0L && now >= lockedUntilMillis) {
        lockedUntilMillis = 0L
      }
      emitState()
    }
  }

  private fun handlePairInit(
    message: WireMessage,
    peerCertFingerprint: String,
    now: Long,
  ): WireMessage {
    val existing = activeSession
    if (existing != null) {
      val silentMs = now - existing.lastActivityMillis
      val isStale = silentMs > STALE_SESSION_TIMEOUT_MS
      if (isStale) {
        PhotoCastLog.warn(
          "Appairage",
          "Session précédente inactive depuis ${silentMs / 1000L} s (${existing.phoneName}) — remplacement autorisé avec nouveau code.",
        )
        activeSession = null
        emitState()
        onSessionEnded()
      } else {
        return errorReply(
          PairingErrorCode.BUSY,
          "Un autre téléphone est déjà connecté à cette TV.",
        )
      }
    }
    if (now < lockedUntilMillis) {
      val remainingSec = remainingSeconds(lockedUntilMillis, now)
      return WireMessage(
        type = MessageType.PAIR_ERROR,
        errorCode = PairingErrorCode.LOCKED_OUT,
        lockoutSeconds = remainingSec,
        errorMessage = "Trop d’essais. Réessayez dans $remainingSec s.",
      )
    }

    val pairingId = randomToken(16)
    val code = codeGenerator()
    val expiresAt = now + PhotoCastConstants.PAIRING_CODE_TTL_SECONDS * 1000L
    val phoneName = message.deviceName?.take(48).orEmpty().ifBlank { "Téléphone Android" }

    pending = PendingChallenge(
      pairingId = pairingId,
      code = code,
      phoneName = phoneName,
      phoneCertFingerprint = peerCertFingerprint,
      expiresAtMillis = expiresAt,
      attemptsRemaining = PhotoCastConstants.PAIRING_MAX_ATTEMPTS,
    )
    PhotoCastLog.info("Appairage", "Demande de connexion reçue de $phoneName (code généré, valable ${PhotoCastConstants.PAIRING_CODE_TTL_SECONDS} s).")
    emitState()

    return WireMessage(
      type = MessageType.PAIR_CHALLENGE,
      pairingId = pairingId,
      deviceName = tvName,
      expiresInSeconds = PhotoCastConstants.PAIRING_CODE_TTL_SECONDS,
      attemptsRemaining = PhotoCastConstants.PAIRING_MAX_ATTEMPTS,
    )
  }

  private fun handleRound1(
    message: WireMessage,
    peerCertFingerprint: String,
    now: Long,
  ): WireMessage {
    val ch = validatePending(message.pairingId, peerCertFingerprint, now) ?: return pendingFailure(message.pairingId, now)
    val r1Wire = message.round1 ?: return errorReply(PairingErrorCode.PROTOCOL_ERROR, "Charge utile Tour 1 absente.")

    return try {
      val participant = JPAKEParticipant(
        PairingProtocol.ROLE_TV,
        ch.code.toCharArray(),
        JPAKEPrimeOrderGroups.NIST_3072,
        SHA256Digest(),
        random,
      )
      val tvR1 = participant.createRound1PayloadToSend()
      participant.validateRound1PayloadReceived(JpakeCodec.decodeRound1(r1Wire))
      ch.participant = participant
      ch.keyingMaterial = null
      WireMessage(
        type = MessageType.PAIR_R1_REPLY,
        pairingId = ch.pairingId,
        round1 = JpakeCodec.encodeRound1(tvR1),
      )
    } catch (_: Exception) {
      ch.participant = null
      errorReply(PairingErrorCode.PROTOCOL_ERROR, "Échec de validation J-PAKE (tour 1).")
    }
  }

  private fun handleRound2(
    message: WireMessage,
    peerCertFingerprint: String,
    now: Long,
  ): WireMessage {
    val ch = validatePending(message.pairingId, peerCertFingerprint, now) ?: return pendingFailure(message.pairingId, now)
    val r2Wire = message.round2 ?: return errorReply(PairingErrorCode.PROTOCOL_ERROR, "Charge utile Tour 2 absente.")
    val participant = ch.participant ?: return errorReply(PairingErrorCode.PROTOCOL_ERROR, "État J-PAKE invalide.")

    return try {
      val tvR2 = participant.createRound2PayloadToSend()
      participant.validateRound2PayloadReceived(JpakeCodec.decodeRound2(r2Wire))
      ch.keyingMaterial = participant.calculateKeyingMaterial()
      WireMessage(
        type = MessageType.PAIR_R2_REPLY,
        pairingId = ch.pairingId,
        round2 = JpakeCodec.encodeRound2(tvR2),
      )
    } catch (_: Exception) {
      ch.participant = null
      ch.keyingMaterial = null
      errorReply(PairingErrorCode.PROTOCOL_ERROR, "Échec de validation J-PAKE (tour 2).")
    }
  }

  private fun handleConfirm(
    message: WireMessage,
    peerCertFingerprint: String,
    now: Long,
  ): WireMessage {
    val ch = validatePending(message.pairingId, peerCertFingerprint, now) ?: return pendingFailure(message.pairingId, now)
    val receivedTag = message.confirmTag ?: return errorReply(PairingErrorCode.PROTOCOL_ERROR, "Tag de confirmation absent.")
    val keyMaterial = ch.keyingMaterial ?: return errorReply(PairingErrorCode.PROTOCOL_ERROR, "Clé J-PAKE absente.")

    val expectedPhoneTag = PairingKeyConfirmation.computeTag(
      keyingMaterial = keyMaterial,
      senderRole = PairingProtocol.ROLE_PHONE,
      pairingId = ch.pairingId,
      phoneCertFingerprint = ch.phoneCertFingerprint,
      tvCertFingerprint = tvCertFingerprint,
    )

    if (!PairingKeyConfirmation.verifyTag(expectedPhoneTag, receivedTag)) {
      ch.participant = null
      ch.keyingMaterial = null
      ch.attemptsRemaining -= 1

      if (ch.attemptsRemaining <= 0) {
        val lockoutSec = nextLockoutSeconds()
        lockedUntilMillis = now + lockoutSec * 1000L
        pending = null
        emitState()
        return WireMessage(
          type = MessageType.PAIR_ERROR,
          pairingId = ch.pairingId,
          errorCode = PairingErrorCode.LOCKED_OUT,
          attemptsRemaining = 0,
          lockoutSeconds = lockoutSec,
          errorMessage = "3 essais incorrects. Blocage temporaire de $lockoutSec s.",
        )
      }

      emitState()
      return WireMessage(
        type = MessageType.PAIR_ERROR,
        pairingId = ch.pairingId,
        errorCode = PairingErrorCode.INVALID_CODE,
        attemptsRemaining = ch.attemptsRemaining,
        errorMessage = "Code incorrect (${ch.attemptsRemaining} essai(s) restant(s)).",
      )
    }

    val tvTag = PairingKeyConfirmation.computeTag(
      keyingMaterial = keyMaterial,
      senderRole = PairingProtocol.ROLE_TV,
      pairingId = ch.pairingId,
      phoneCertFingerprint = ch.phoneCertFingerprint,
      tvCertFingerprint = tvCertFingerprint,
    )
    val sessionToken = randomToken(32)
    activeSession = ActiveSession(
      token = sessionToken,
      phoneName = ch.phoneName,
      phoneCertFingerprint = ch.phoneCertFingerprint,
      lastActivityMillis = now,
    )
    pending = null
    lockoutLevel = 0
    lockedUntilMillis = 0L
    PhotoCastLog.info("Appairage", "Appairage J-PAKE réussi avec ${ch.phoneName}.")
    emitState()

    return WireMessage(
      type = MessageType.PAIR_OK,
      pairingId = ch.pairingId,
      deviceName = tvName,
      confirmTag = tvTag,
      sessionToken = sessionToken,
      phoneCertFingerprint = ch.phoneCertFingerprint,
    )
  }

  private fun handleMediaReady(
    message: WireMessage,
    peerCertFingerprint: String,
    peerHostAddress: String?,
  ): WireMessage {
    if (!verifyAuthorizedRequest(message.sessionToken, peerCertFingerprint)) {
      PhotoCastLog.warn("Appairage", "MEDIA_READY refusé : session invalide.")
      return errorReply(PairingErrorCode.UNAUTHORIZED, "Session invalide.")
    }
    val port = message.mediaPort ?: run {
      PhotoCastLog.warn("Appairage", "MEDIA_READY refusé : port manquant.")
      return errorReply(PairingErrorCode.PROTOCOL_ERROR, "Port média manquant.")
    }
    if (port !in 1..65535) {
      PhotoCastLog.warn("Appairage", "MEDIA_READY refusé : port hors plage ($port).")
      return errorReply(PairingErrorCode.PROTOCOL_ERROR, "Port média invalide.")
    }

    val normalizedPeer = peerHostAddress?.let { LocalNetworkValidator.normalizeIpHost(it) }?.takeIf { it.isNotBlank() }
    val normalizedHint = message.mediaHost?.let { LocalNetworkValidator.normalizeIpHost(it) }?.takeIf { it.isNotBlank() }
    val chosenHost = when {
      normalizedPeer != null -> normalizedPeer
      normalizedHint != null -> {
        val hintValid = runCatching {
          LocalNetworkValidator.isLocalAddress(InetAddress.getByName(normalizedHint), allowLoopback = false)
        }.getOrDefault(false)
        if (hintValid) normalizedHint else null
      }
      else -> null
    }

    if (chosenHost.isNullOrBlank()) {
      PhotoCastLog.error("Appairage", "MEDIA_READY refusé : adresse IP du téléphone introuvable.")
      return errorReply(PairingErrorCode.PROTOCOL_ERROR, "Adresse média invalide.")
    }

    val session = activeSession ?: return errorReply(PairingErrorCode.UNAUTHORIZED, "Aucune session active.")
    session.mediaHost = chosenHost
    session.mediaPort = port
    session.lastActivityMillis = clockMs()
    PhotoCastLog.info("Média", "Canal média prêt annoncé par ${session.phoneName} sur $chosenHost:$port.")
    emitState()
    return WireMessage(
      type = MessageType.MEDIA_ACK,
      mediaHost = chosenHost,
      mediaPort = port,
      phoneCertFingerprint = session.phoneCertFingerprint,
    )
  }

  private fun handlePing(message: WireMessage, peerCertFingerprint: String): WireMessage {
    if (!verifyAuthorizedRequest(message.sessionToken, peerCertFingerprint)) {
      return errorReply(PairingErrorCode.UNAUTHORIZED, "Session invalide ou expirée.")
    }
    activeSession?.lastActivityMillis = clockMs()
    return WireMessage(type = MessageType.PONG, deviceName = tvName)
  }

  private fun handleDisconnect(message: WireMessage, peerCertFingerprint: String): WireMessage {
    if (!verifyAuthorizedRequest(message.sessionToken, peerCertFingerprint)) {
      return errorReply(PairingErrorCode.UNAUTHORIZED, "Session invalide.")
    }
    activeSession = null
    pending = null
    emitState()
    onSessionEnded()
    return WireMessage(type = MessageType.BYE)
  }

  private fun validatePending(
    pairingId: String?,
    peerCertFingerprint: String,
    now: Long,
  ): PendingChallenge? {
    if (now < lockedUntilMillis) return null
    val ch = pending ?: return null
    if (now >= ch.expiresAtMillis) {
      pending = null
      emitState()
      return null
    }
    if (pairingId != ch.pairingId) return null
    if (!constantTimeEquals(ch.phoneCertFingerprint, peerCertFingerprint)) return null
    return ch
  }

  private fun pendingFailure(pairingId: String?, now: Long): WireMessage {
    if (now < lockedUntilMillis) {
      val sec = remainingSeconds(lockedUntilMillis, now)
      return WireMessage(
        type = MessageType.PAIR_ERROR,
        pairingId = pairingId,
        errorCode = PairingErrorCode.LOCKED_OUT,
        lockoutSeconds = sec,
        errorMessage = "Blocage temporaire de $sec s.",
      )
    }
    return WireMessage(
      type = MessageType.PAIR_ERROR,
      pairingId = pairingId,
      errorCode = PairingErrorCode.CODE_EXPIRED,
      errorMessage = "Code expiré. Demandez un nouveau code.",
    )
  }

  private fun expireIfNeeded(now: Long): Boolean {
    val ch = pending ?: return false
    if (now >= ch.expiresAtMillis) {
      pending = null
      emitState()
      return true
    }
    return false
  }

  private fun nextLockoutSeconds(): Long {
    val schedule = longArrayOf(15L, 30L, 60L, 120L, 300L)
    val idx = lockoutLevel.coerceAtMost(schedule.lastIndex)
    lockoutLevel += 1
    return schedule[idx]
  }

  private fun remainingSeconds(untilMillis: Long, now: Long): Long =
    ((untilMillis - now + 999L) / 1000L).coerceAtLeast(1L)

  private fun emitState() {
    onStateChanged(currentState())
  }

  private fun randomToken(numBytes: Int): String {
    val bytes = ByteArray(numBytes)
    random.nextBytes(bytes)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
  }

  private fun constantTimeEquals(a: String, b: String): Boolean =
    MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

  private fun errorReply(code: PairingErrorCode, message: String): WireMessage =
    WireMessage(type = MessageType.PAIR_ERROR, errorCode = code, errorMessage = message)

  companion object {
    const val STALE_SESSION_TIMEOUT_MS = 25_000L

    fun generateSixDigitCode(): String {
      val n = SecureRandom().nextInt(1_000_000)
      return n.toString().padStart(PhotoCastConstants.PAIRING_CODE_LENGTH, '0')
    }
  }
}
