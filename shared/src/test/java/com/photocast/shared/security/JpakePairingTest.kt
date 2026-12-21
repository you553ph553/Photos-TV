package com.photocast.shared.security

import com.photocast.shared.net.ChallengeResult
import com.photocast.shared.net.PairingResult
import com.photocast.shared.net.PhonePairingClient
import com.photocast.shared.net.TvPairingServer
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JpakePairingTest {

  @Test
  fun pairing_withValidCode_succeedsAndEnforcesPinningAndRevocation() = runBlocking {
    val sessionEnded = AtomicBoolean(false)
    val server = TvPairingServer(
      tvName = "TV Salon",
      preferredPort = 0,
      allowLoopbackForTests = true,
      codeGenerator = { "482913" },
      onSessionEnded = { sessionEnded.set(true) },
    )
    val port = server.start()
    try {
      val phone = PhonePairingClient(phoneName = "Pixel Test", allowLoopbackForTests = true)
      val challengeRes = phone.requestChallenge("127.0.0.1", port)
      assertTrue("Expected ChallengeResult.Ready, got $challengeRes", challengeRes is ChallengeResult.Ready)
      val challenge = (challengeRes as ChallengeResult.Ready).challenge

      val pairRes = phone.pairWithCode(challenge, "482913")
      assertTrue("Expected PairingResult.Connected, got $pairRes", pairRes is PairingResult.Connected)
      val session = (pairRes as PairingResult.Connected).session

      // Session valide avec empreinte épinglée
      assertTrue(phone.ping(session))
      assertTrue(server.sessionManager.verifyAuthorizedRequest(session.sessionToken, phone.identity.fingerprintHex))

      // Rejet si jeton incorrect ou certificat différent
      assertFalse(server.sessionManager.verifyAuthorizedRequest("mauvais-jeton", phone.identity.fingerprintHex))
      assertFalse(server.sessionManager.verifyAuthorizedRequest(session.sessionToken, "0000000000000000"))

      // Usage unique : le même challenge ne peut pas être rejoué
      val replay = phone.pairWithCode(challenge, "482913")
      assertTrue(replay is PairingResult.CodeExpired)

      // Déconnexion = jeton révoqué + callback de purge déclenché
      assertTrue(phone.disconnect(session))
      assertTrue(sessionEnded.get())
      assertFalse(server.sessionManager.verifyAuthorizedRequest(session.sessionToken, phone.identity.fingerprintHex))
      assertFalse(phone.ping(session))
    } finally {
      server.stop()
    }
  }

  @Test
  fun pairing_withWrongCode_failsAndLocksOutAfterThreeAttempts() = runBlocking {
    val nowMs = AtomicLong(1_000_000L)
    val server = TvPairingServer(
      tvName = "TV Chambre",
      preferredPort = 0,
      allowLoopbackForTests = true,
      clockMs = { nowMs.get() },
      codeGenerator = { "739154" },
    )
    val port = server.start()
    try {
      val phone = PhonePairingClient(phoneName = "Pixel Test", allowLoopbackForTests = true)
      val challenge = (phone.requestChallenge("127.0.0.1", port) as ChallengeResult.Ready).challenge

      val attempt1 = phone.pairWithCode(challenge, "000000")
      assertTrue("Expected InvalidCode(2), got $attempt1", attempt1 is PairingResult.InvalidCode)
      assertEquals(2, (attempt1 as PairingResult.InvalidCode).attemptsRemaining)

      val attempt2 = phone.pairWithCode(challenge, "111111")
      assertTrue("Expected InvalidCode(1), got $attempt2", attempt2 is PairingResult.InvalidCode)
      assertEquals(1, (attempt2 as PairingResult.InvalidCode).attemptsRemaining)

      val attempt3 = phone.pairWithCode(challenge, "222222")
      assertTrue("Expected LockedOut, got $attempt3", attempt3 is PairingResult.LockedOut)
      assertEquals(15L, (attempt3 as PairingResult.LockedOut).lockoutSeconds)

      // Pendant le blocage, toute nouvelle demande est refusée
      val blockedInit = phone.requestChallenge("127.0.0.1", port)
      assertTrue(blockedInit is ChallengeResult.LockedOut)
    } finally {
      server.stop()
    }
  }

  @Test
  fun pairing_withExpiredCode_returnsCodeExpiredEvenWithRightCode() = runBlocking {
    val nowMs = AtomicLong(5_000_000L)
    val server = TvPairingServer(
      tvName = "TV Bureau",
      preferredPort = 0,
      allowLoopbackForTests = true,
      clockMs = { nowMs.get() },
      codeGenerator = { "605284" },
    )
    val port = server.start()
    try {
      val phone = PhonePairingClient(phoneName = "Pixel Test", allowLoopbackForTests = true)
      val challenge = (phone.requestChallenge("127.0.0.1", port) as ChallengeResult.Ready).challenge

      // Avance l'horloge au-delà des 60 secondes de validité
      nowMs.addAndGet(60_001L)

      val expiredRes = phone.pairWithCode(challenge, "605284")
      assertTrue("Expected CodeExpired, got $expiredRes", expiredRes is PairingResult.CodeExpired)
    } finally {
      server.stop()
    }
  }

  @Test
  fun pairing_singlePhoneAtATime_rejectsSecondPhone() = runBlocking {
    val server = TvPairingServer(
      tvName = "TV Salon",
      preferredPort = 0,
      allowLoopbackForTests = true,
      codeGenerator = { "314159" },
    )
    val port = server.start()
    try {
      val phone1 = PhonePairingClient(phoneName = "Phone 1", allowLoopbackForTests = true)
      val phone2 = PhonePairingClient(phoneName = "Phone 2", allowLoopbackForTests = true)

      val ch1 = (phone1.requestChallenge("127.0.0.1", port) as ChallengeResult.Ready).challenge
      assertTrue(phone1.pairWithCode(ch1, "314159") is PairingResult.Connected)

      val ch2 = phone2.requestChallenge("127.0.0.1", port)
      assertTrue("Expected Busy for second phone, got $ch2", ch2 is ChallengeResult.Busy)
    } finally {
      server.stop()
    }
  }

  @Test
  fun localNetworkValidator_rejectsPublicIpsAndAcceptsLanIps() = runBlocking {
    assertTrue(LocalNetworkValidator.isLocalAddress(InetAddress.getByName("192.168.1.42")))
    assertTrue(LocalNetworkValidator.isLocalAddress(InetAddress.getByName("10.0.0.5")))
    assertTrue(LocalNetworkValidator.isLocalAddress(InetAddress.getByName("172.16.4.9")))
    assertFalse(LocalNetworkValidator.isLocalAddress(InetAddress.getByName("8.8.8.8")))
    assertNull(LocalNetworkValidator.parseHostAndPort("8.8.8.8", 8443))
    assertEquals("192.168.1.42" to 8443, LocalNetworkValidator.parseHostAndPort("192.168.1.42", 8443))

    val phone = PhonePairingClient(phoneName = "Pixel", allowLoopbackForTests = false)
    val rejected = phone.requestChallenge("8.8.8.8", 8443)
    assertTrue(rejected is ChallengeResult.Error)
  }
}
