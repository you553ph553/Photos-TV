package com.photocast.shared.net

import com.photocast.shared.diag.PhotoCastLog
import com.photocast.shared.security.JpakeCodec
import com.photocast.shared.security.LocalNetworkValidator
import com.photocast.shared.security.MessageType
import com.photocast.shared.security.PairingErrorCode
import com.photocast.shared.security.PairingKeyConfirmation
import com.photocast.shared.security.PairingProtocol
import com.photocast.shared.security.TlsIdentity
import com.photocast.shared.security.WireMessage
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.SecureRandom
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bouncycastle.crypto.agreement.jpake.JPAKEParticipant
import org.bouncycastle.crypto.agreement.jpake.JPAKEPrimeOrderGroups
import org.bouncycastle.crypto.digests.SHA256Digest

data class PendingTvChallenge(
  val host: String,
  val port: Int,
  val tvName: String,
  val pairingId: String,
  val tvCertFingerprint: String,
  val expiresAtMillis: Long,
  val attemptsRemaining: Int,
)

data class ActiveTvSession(
  val host: String,
  val port: Int,
  val tvName: String,
  val tvCertFingerprint: String,
  val sessionToken: String,
)

sealed class ChallengeResult {
  data class Ready(val challenge: PendingTvChallenge) : ChallengeResult()
  data class LockedOut(val lockoutSeconds: Long, val message: String) : ChallengeResult()
  data class Busy(val message: String) : ChallengeResult()
  data class Error(val message: String) : ChallengeResult()
}

sealed class PairingResult {
  data class Connected(val session: ActiveTvSession) : PairingResult()
  data class InvalidCode(val attemptsRemaining: Int, val message: String) : PairingResult()
  data class CodeExpired(val message: String) : PairingResult()
  data class LockedOut(val lockoutSeconds: Long, val message: String) : PairingResult()
  data class Error(val message: String) : PairingResult()
}

sealed class MediaReadyResult {
  data class Confirmed(val host: String?, val port: Int) : MediaReadyResult()
  data class Failed(val message: String) : MediaReadyResult()
}

/**
 * Client TLS 1.3 + J-PAKE côté téléphone.
 *
 * - Refuse toute adresse IP hors réseau local.
 * - Exige TLS 1.3 uniquement.
 * - Épingle l'empreinte SHA-256 du certificat de la TV dès la phase J-PAKE et pour
 *   chaque requête ultérieure.
 * - Le code à 6 chiffres n'est jamais envoyé sur le réseau.
 */
class PhonePairingClient(
  private val phoneName: String,
  private val allowLoopbackForTests: Boolean = false,
  private val connectTimeoutMs: Int = 6_000,
) {

  val identity: TlsIdentity = TlsIdentity.generate("PhotoCast-Phone-$phoneName")
  private val random = SecureRandom()

  suspend fun requestChallenge(host: String, port: Int): ChallengeResult = withContext(Dispatchers.IO) {
    val targetAddr = try {
      InetAddress.getByName(host)
    } catch (_: Exception) {
      return@withContext ChallengeResult.Error("Adresse IP invalide.")
    }

    if (!LocalNetworkValidator.isLocalAddress(targetAddr, allowLoopbackForTests)) {
      return@withContext ChallengeResult.Error("Connexion refusée : adresse hors du réseau local.")
    }

    try {
      openTlsSocket(host, port, pinnedTvFingerprint = null).use { socket ->
        val tvFingerprint = TlsIdentity.extractPeerFingerprint(socket)
          ?: return@withContext ChallengeResult.Error("Certificat TV introuvable.")

        val reply = exchange(
          socket,
          WireMessage(type = MessageType.PAIR_INIT, deviceName = phoneName),
        ) ?: return@withContext ChallengeResult.Error("Réponse vide de la TV.")

        when (reply.type) {
          MessageType.PAIR_CHALLENGE -> {
            val pairingId = reply.pairingId
              ?: return@withContext ChallengeResult.Error("Identifiant d’appairage manquant.")
            val ttlSec = reply.expiresInSeconds ?: 60L
            ChallengeResult.Ready(
              PendingTvChallenge(
                host = host,
                port = port,
                tvName = reply.deviceName ?: "Google TV",
                pairingId = pairingId,
                tvCertFingerprint = tvFingerprint,
                expiresAtMillis = System.currentTimeMillis() + ttlSec * 1000L,
                attemptsRemaining = reply.attemptsRemaining ?: 3,
              )
            )
          }
          MessageType.PAIR_ERROR -> when (reply.errorCode) {
            PairingErrorCode.LOCKED_OUT -> ChallengeResult.LockedOut(
              reply.lockoutSeconds ?: 15L,
              reply.errorMessage ?: "Blocage temporaire actif.",
            )
            PairingErrorCode.BUSY -> ChallengeResult.Busy(
              reply.errorMessage ?: "Un autre téléphone est déjà connecté.",
            )
            else -> ChallengeResult.Error(reply.errorMessage ?: "Impossible de démarrer l’appairage.")
          }
          else -> ChallengeResult.Error("Réponse inattendue de la TV.")
        }
      }
    } catch (e: Exception) {
      ChallengeResult.Error("TV inaccessible sur $host:$port.")
    }
  }

  suspend fun pairWithCode(
    challenge: PendingTvChallenge,
    enteredCode: String,
  ): PairingResult = withContext(Dispatchers.IO) {
    val cleanCode = enteredCode.filter { it.isDigit() }
    if (cleanCode.length != 6) {
      return@withContext PairingResult.Error("Saisissez les 6 chiffres affichés sur la TV.")
    }

    try {
      // Certificat TV STRICTEMENT épinglé dès la négociation J-PAKE.
      openTlsSocket(challenge.host, challenge.port, pinnedTvFingerprint = challenge.tvCertFingerprint).use { socket ->
        val reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.UTF_8))
        val writer = BufferedWriter(OutputStreamWriter(socket.outputStream, Charsets.UTF_8))

        val participant = JPAKEParticipant(
          PairingProtocol.ROLE_PHONE,
          cleanCode.toCharArray(),
          JPAKEPrimeOrderGroups.NIST_3072,
          SHA256Digest(),
          random,
        )

        // Tour 1 J-PAKE
        val phoneR1 = participant.createRound1PayloadToSend()
        val r1Reply = exchange(
          reader,
          writer,
          WireMessage(
            type = MessageType.PAIR_R1,
            pairingId = challenge.pairingId,
            round1 = JpakeCodec.encodeRound1(phoneR1),
          ),
        ) ?: return@withContext PairingResult.Error("Connexion interrompue (tour 1).")

        if (r1Reply.type == MessageType.PAIR_ERROR) {
          return@withContext mapPairingError(r1Reply)
        }
        val tvR1Wire = r1Reply.round1
          ?: return@withContext PairingResult.Error("Charge utile J-PAKE (tour 1) manquante.")
        participant.validateRound1PayloadReceived(JpakeCodec.decodeRound1(tvR1Wire))

        // Tour 2 J-PAKE
        val phoneR2 = participant.createRound2PayloadToSend()
        val r2Reply = exchange(
          reader,
          writer,
          WireMessage(
            type = MessageType.PAIR_R2,
            pairingId = challenge.pairingId,
            round2 = JpakeCodec.encodeRound2(phoneR2),
          ),
        ) ?: return@withContext PairingResult.Error("Connexion interrompue (tour 2).")

        if (r2Reply.type == MessageType.PAIR_ERROR) {
          return@withContext mapPairingError(r2Reply)
        }
        val tvR2Wire = r2Reply.round2
          ?: return@withContext PairingResult.Error("Charge utile J-PAKE (tour 2) manquante.")
        participant.validateRound2PayloadReceived(JpakeCodec.decodeRound2(tvR2Wire))

        // Tour 3 : confirmation de clé HMAC-SHA256 liant les deux empreintes TLS 1.3.
        val keyingMaterial = participant.calculateKeyingMaterial()
        val phoneTag = PairingKeyConfirmation.computeTag(
          keyingMaterial = keyingMaterial,
          senderRole = PairingProtocol.ROLE_PHONE,
          pairingId = challenge.pairingId,
          phoneCertFingerprint = identity.fingerprintHex,
          tvCertFingerprint = challenge.tvCertFingerprint,
        )

        val confirmReply = exchange(
          reader,
          writer,
          WireMessage(
            type = MessageType.PAIR_CONFIRM,
            pairingId = challenge.pairingId,
            confirmTag = phoneTag,
          ),
        ) ?: return@withContext PairingResult.Error("Connexion interrompue (confirmation).")

        if (confirmReply.type == MessageType.PAIR_ERROR) {
          return@withContext mapPairingError(confirmReply)
        }
        if (confirmReply.type != MessageType.PAIR_OK) {
          return@withContext PairingResult.Error("Réponse inattendue de la TV.")
        }

        val expectedTvTag = PairingKeyConfirmation.computeTag(
          keyingMaterial = keyingMaterial,
          senderRole = PairingProtocol.ROLE_TV,
          pairingId = challenge.pairingId,
          phoneCertFingerprint = identity.fingerprintHex,
          tvCertFingerprint = challenge.tvCertFingerprint,
        )
        val receivedTvTag = confirmReply.confirmTag.orEmpty()
        if (!PairingKeyConfirmation.verifyTag(expectedTvTag, receivedTvTag)) {
          return@withContext PairingResult.Error("Confirmation de clé de la TV invalide.")
        }

        val token = confirmReply.sessionToken
          ?: return@withContext PairingResult.Error("Jeton de session absent.")

        PairingResult.Connected(
          ActiveTvSession(
            host = challenge.host,
            port = challenge.port,
            tvName = confirmReply.deviceName ?: challenge.tvName,
            tvCertFingerprint = challenge.tvCertFingerprint,
            sessionToken = token,
          )
        )
      }
    } catch (_: Exception) {
      PairingResult.Error("Impossible de vérifier le code avec la TV.")
    }
  }

  suspend fun notifyMediaReady(
    session: ActiveTvSession,
    mediaPort: Int,
    localHostHint: String? = LocalNetworkValidator.findLocalIpv4Address(),
  ): Boolean = notifyMediaReadyDetailed(session, mediaPort, localHostHint) is MediaReadyResult.Confirmed

  suspend fun notifyMediaReadyDetailed(
    session: ActiveTvSession,
    mediaPort: Int,
    localHostHint: String? = LocalNetworkValidator.findLocalIpv4Address(),
  ): MediaReadyResult = withContext(Dispatchers.IO) {
    try {
      openTlsSocket(session.host, session.port, pinnedTvFingerprint = session.tvCertFingerprint).use { socket ->
        val reply = exchange(
          socket,
          WireMessage(
            type = MessageType.MEDIA_READY,
            sessionToken = session.sessionToken,
            mediaHost = localHostHint,
            mediaPort = mediaPort,
          ),
        )
        if (reply?.type == MessageType.MEDIA_ACK) {
          val confirmedPort = reply.mediaPort ?: mediaPort
          PhotoCastLog.info(
            "Appairage",
            "MEDIA_READY confirmé par ${session.tvName} (${reply.mediaHost ?: "IP locale"}:$confirmedPort).",
          )
          MediaReadyResult.Confirmed(reply.mediaHost, confirmedPort)
        } else {
          val msg = reply?.errorMessage ?: "Réponse inattendue de la TV (${reply?.type ?: "vide"})."
          PhotoCastLog.error("Appairage", "MEDIA_READY refusé : $msg")
          MediaReadyResult.Failed(msg)
        }
      }
    } catch (e: Exception) {
      val msg = "Impossible d’annoncer le serveur média à la TV (${e.message ?: e.javaClass.simpleName})."
      PhotoCastLog.error("Appairage", msg)
      MediaReadyResult.Failed(msg)
    }
  }

  suspend fun ping(session: ActiveTvSession): Boolean = withContext(Dispatchers.IO) {
    runCatching {
      openTlsSocket(session.host, session.port, pinnedTvFingerprint = session.tvCertFingerprint).use { socket ->
        val reply = exchange(
          socket,
          WireMessage(type = MessageType.PING, sessionToken = session.sessionToken),
        )
        reply?.type == MessageType.PONG
      }
    }.getOrDefault(false)
  }

  suspend fun disconnect(session: ActiveTvSession): Boolean = withContext(Dispatchers.IO) {
    runCatching {
      openTlsSocket(session.host, session.port, pinnedTvFingerprint = session.tvCertFingerprint).use { socket ->
        val reply = exchange(
          socket,
          WireMessage(type = MessageType.DISCONNECT, sessionToken = session.sessionToken),
        )
        reply?.type == MessageType.BYE
      }
    }.getOrDefault(false)
  }

  private fun openTlsSocket(
    host: String,
    port: Int,
    pinnedTvFingerprint: String?,
  ): SSLSocket {
    val ctx = identity.createTls13Context(pinnedPeerFingerprint = pinnedTvFingerprint)
    val socket = ctx.socketFactory.createSocket() as SSLSocket
    socket.enabledProtocols = arrayOf(TlsIdentity.PROTOCOL_TLS_1_3)
    socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
    socket.soTimeout = 10_000
    socket.startHandshake()
    return socket
  }

  private fun exchange(socket: SSLSocket, message: WireMessage): WireMessage? {
    val reader = BufferedReader(InputStreamReader(socket.inputStream, Charsets.UTF_8))
    val writer = BufferedWriter(OutputStreamWriter(socket.outputStream, Charsets.UTF_8))
    return exchange(reader, writer, message)
  }

  private fun exchange(
    reader: BufferedReader,
    writer: BufferedWriter,
    message: WireMessage,
  ): WireMessage? {
    writer.write(PairingProtocol.toJsonLine(message))
    writer.write("\n")
    writer.flush()
    val line = reader.readLine() ?: return null
    return PairingProtocol.fromJsonLine(line)
  }

  private fun mapPairingError(reply: WireMessage): PairingResult = when (reply.errorCode) {
    PairingErrorCode.INVALID_CODE -> PairingResult.InvalidCode(
      attemptsRemaining = reply.attemptsRemaining ?: 0,
      message = reply.errorMessage ?: "Code incorrect.",
    )
    PairingErrorCode.CODE_EXPIRED -> PairingResult.CodeExpired(
      message = reply.errorMessage ?: "Code expiré.",
    )
    PairingErrorCode.LOCKED_OUT -> PairingResult.LockedOut(
      lockoutSeconds = reply.lockoutSeconds ?: 15L,
      message = reply.errorMessage ?: "Trop d’essais. Patientez avant de réessayer.",
    )
    else -> PairingResult.Error(reply.errorMessage ?: "Erreur lors de l’appairage.")
  }
}
