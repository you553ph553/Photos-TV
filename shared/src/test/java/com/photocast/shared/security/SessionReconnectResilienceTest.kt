package com.photocast.shared.security

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import org.bouncycastle.crypto.agreement.jpake.JPAKEParticipant
import org.bouncycastle.crypto.agreement.jpake.JPAKEPrimeOrderGroups
import org.bouncycastle.crypto.digests.SHA256Digest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionReconnectResilienceTest {

  private fun completePairing(
    manager: PairingSessionManager,
    phoneFp: String,
    tvFp: String,
    code: String,
  ): String {
    val init = manager.handleMessage(WireMessage(type = MessageType.PAIR_INIT, deviceName = "Phone"), phoneFp)
    assertEquals(MessageType.PAIR_CHALLENGE, init.type)
    val pairingId = init.pairingId!!

    val participant = JPAKEParticipant(
      PairingProtocol.ROLE_PHONE,
      code.toCharArray(),
      JPAKEPrimeOrderGroups.NIST_3072,
      SHA256Digest(),
      java.security.SecureRandom(),
    )
    val r1Reply = manager.handleMessage(
      WireMessage(
        type = MessageType.PAIR_R1,
        pairingId = pairingId,
        round1 = JpakeCodec.encodeRound1(participant.createRound1PayloadToSend()),
      ),
      phoneFp,
    )
    assertEquals(MessageType.PAIR_R1_REPLY, r1Reply.type)
    participant.validateRound1PayloadReceived(JpakeCodec.decodeRound1(r1Reply.round1!!))

    val r2Reply = manager.handleMessage(
      WireMessage(
        type = MessageType.PAIR_R2,
        pairingId = pairingId,
        round2 = JpakeCodec.encodeRound2(participant.createRound2PayloadToSend()),
      ),
      phoneFp,
    )
    assertEquals(MessageType.PAIR_R2_REPLY, r2Reply.type)
    participant.validateRound2PayloadReceived(JpakeCodec.decodeRound2(r2Reply.round2!!))

    val keyMaterial = participant.calculateKeyingMaterial()
    val phoneTag = PairingKeyConfirmation.computeTag(
      keyingMaterial = keyMaterial,
      senderRole = PairingProtocol.ROLE_PHONE,
      pairingId = pairingId,
      phoneCertFingerprint = phoneFp,
      tvCertFingerprint = tvFp,
    )
    val ok = manager.handleMessage(
      WireMessage(type = MessageType.PAIR_CONFIRM, pairingId = pairingId, confirmTag = phoneTag),
      phoneFp,
    )
    assertEquals(MessageType.PAIR_OK, ok.type)
    return ok.sessionToken!!
  }

  @Test
  fun activeSessionBlocksNewPairing_whileStaleSessionAllowsFreshCodeReconnect() {
    val now = AtomicLong(1_000_000L)
    val sessionEndedCount = AtomicInteger(0)
    val codes = listOf("123456", "654321")
    var codeIdx = 0
    val manager = PairingSessionManager(
      tvName = "TV-Salon",
      tvCertFingerprint = "tv_fp_abc",
      clockMs = { now.get() },
      codeGenerator = { codes[codeIdx++ % codes.size] },
      onSessionEnded = { sessionEndedCount.incrementAndGet() },
    )

    val phoneFp = "phone_fp_111"
    val otherPhoneFp = "phone_fp_222"
    val token1 = completePairing(manager, phoneFp, "tv_fp_abc", "123456")

    // 1) Après 10 s (session active), un nouvel appairage est refusé (BUSY)
    now.addAndGet(10_000L)
    val busyReply = manager.handleMessage(WireMessage(type = MessageType.PAIR_INIT, deviceName = "Other"), otherPhoneFp)
    assertEquals(MessageType.PAIR_ERROR, busyReply.type)
    assertEquals(PairingErrorCode.BUSY, busyReply.errorCode)

    // 2) Un PING rafraîchit l'horodatage d'activité de la session
    val pong = manager.handleMessage(WireMessage(type = MessageType.PING, sessionToken = token1), phoneFp)
    assertEquals(MessageType.PONG, pong.type)
    now.addAndGet(20_000L) // seulement 20 s depuis le dernier PING (< 25 s)
    val stillBusy = manager.handleMessage(WireMessage(type = MessageType.PAIR_INIT, deviceName = "Phone"), phoneFp)
    assertEquals(MessageType.PAIR_ERROR, stillBusy.type)
    assertEquals(PairingErrorCode.BUSY, stillBusy.errorCode)

    // 3) Après > 25 s sans activité (téléphone coupé / Wi-Fi perdu), la reconnexion est autorisée avec un NOUVEAU code
    now.addAndGet(6_000L) // 26 s depuis le dernier PING
    val token2 = completePairing(manager, phoneFp, "tv_fp_abc", "654321")
    assertNotEquals(token1, token2)
    assertTrue("Previous stale session should trigger cleanup", sessionEndedCount.get() >= 1)
    assertTrue(manager.verifyAuthorizedRequest(token2, phoneFp))
  }
}
