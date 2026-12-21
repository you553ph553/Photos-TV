package com.photocast.shared.security

import com.photocast.shared.PhotoCastConstants
import java.math.BigInteger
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
  ) : TvPairingState()

  data class LockedOut(
    val lockedUntilMillis: Long,
  ) : TvPairingState()

  data class Connected(
    val phoneName: String,
    val phoneCertFingerprint: String,
  ) : TvPairingState()
}

/**
 * Machine à états d'appairage et de session côté TV.
 *
 * Garanties :
 * - Un seul téléphone connecté à la fois.
 * - Nouveau code à 6 chiffres à chaque demande de connexion (jamais transmis sur le réseau).
 * - Validité 60 s, usage unique, 3 essais par code.
 * - Blocage temporaire croissant après épuisement des essais (15 s, 30 s, 60 s, 120 s, 300 s).
 * - J-PAKE (BouncyCastle) + confirmation HMAC-SHA256 liant les deux empreintes TLS 1.3.
 * - Jeton de session aléatoire 256 bits en mémoire uniquement, révoqué à la déconnexion.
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
      return TvPairingState.Connected(session.phoneName, session.phoneCertFingerprint)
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
      )
    }
    return TvPairingState.Waiting
  }

  /**
   * Traite une requête reçue sur le canal TLS 1.3 de la TV.
   */
  @Synchronized
  fun handleMessage(message: WireMessage, peerCertFingerprint: String): WireMessage {
    val now = clockMs()
    expireIfNeeded(now)

    return when (message.type) {
      MessageType.PAIR_INIT -> handlePairInit(message, peerCertFingerprint, now)
      MessageType.PAIR_R1 -> handleRound1(message, peerCertFingerprint, now)
      MessageType.PAIR_R2 -> handleRound2(message, peerCertFingerprint, now)
      MessageType.PAIR_CONFIRM -> handleConfirm(message, peerCertFingerprint, now)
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
    if (activeSession != null) {
      return errorReply(
        PairingErrorCode.BUSY,
        "Un autre téléphone est déjà connecté à cette TV.",
      )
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
    emitState()

    // Le code ne quitte JAMAIS la TV et ne circule pas sur le réseau.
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
    } catch (e: Exception) {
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
    } catch (e: Exception) {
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

    // Succès : code détruit (usage unique), blocage réinitialisé, jeton de session créé.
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
    )
    pending = null
    lockoutLevel = 0
    lockedUntilMillis = 0L
    emitState()

    return WireMessage(
      type = MessageType.PAIR_OK,
      pairingId = ch.pairingId,
      deviceName = tvName,
      confirmTag = tvTag,
      sessionToken = sessionToken,
    )
  }

  private fun handlePing(message: WireMessage, peerCertFingerprint: String): WireMessage {
    if (!verifyAuthorizedRequest(message.sessionToken, peerCertFingerprint)) {
      return errorReply(PairingErrorCode.UNAUTHORIZED, "Session invalide ou expirée.")
    }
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
    fun generateSixDigitCode(): String {
      val n = SecureRandom().nextInt(1_000_000)
      return n.toString().padStart(PhotoCastConstants.PAIRING_CODE_LENGTH, '0')
    }
  }
}
