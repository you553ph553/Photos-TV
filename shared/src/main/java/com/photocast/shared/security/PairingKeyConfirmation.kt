package com.photocast.shared.security

import java.math.BigInteger
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Confirmation de clé J-PAKE par HMAC-SHA256 standard.
 * Lie le secret issu de J-PAKE aux empreintes SHA-256 des certificats TLS 1.3
 * des deux appareils ainsi qu'à l'identifiant unique de session d'appairage.
 */
object PairingKeyConfirmation {

  private const val HMAC_ALGORITHM = "HmacSHA256"

  fun computeTag(
    keyingMaterial: BigInteger,
    senderRole: String,
    pairingId: String,
    phoneCertFingerprint: String,
    tvCertFingerprint: String,
  ): String {
    val macKeyBytes = deriveMacKey(keyingMaterial)
    val mac = Mac.getInstance(HMAC_ALGORITHM).apply {
      init(SecretKeySpec(macKeyBytes, HMAC_ALGORITHM))
    }
    val transcript = listOf(
      "PhotoCast-JPAKE-Confirm-v1",
      senderRole,
      pairingId,
      phoneCertFingerprint.lowercase(),
      tvCertFingerprint.lowercase(),
    ).joinToString("|")

    val tag = mac.doFinal(transcript.toByteArray(Charsets.UTF_8))
    return Base64.getUrlEncoder().withoutPadding().encodeToString(tag)
  }

  fun verifyTag(expectedTag: String, receivedTag: String): Boolean {
    val expected = expectedTag.toByteArray(Charsets.UTF_8)
    val received = receivedTag.toByteArray(Charsets.UTF_8)
    return MessageDigest.isEqual(expected, received)
  }

  private fun deriveMacKey(keyingMaterial: BigInteger): ByteArray {
    val sha256 = MessageDigest.getInstance("SHA-256")
    sha256.update(keyingMaterial.toByteArray())
    sha256.update("PhotoCast-ConfirmKey".toByteArray(Charsets.UTF_8))
    return sha256.digest()
  }
}
