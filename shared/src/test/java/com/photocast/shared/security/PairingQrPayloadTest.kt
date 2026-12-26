package com.photocast.shared.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingQrPayloadTest {

  private val sampleFingerprint = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"

  @Test
  fun connectPayload_roundTripsWithAccentedTvName() {
    val original = PairingQrPayload.Connect(
      host = "192.168.1.42",
      port = 44321,
      tvName = "TV du Salon — Été",
      tvCertFingerprint = sampleFingerprint,
    )
    val encoded = original.encode()
    assertTrue(encoded.startsWith("photocast://connect?"))

    val parsed = PairingQrPayload.parse(encoded)
    assertEquals(original, parsed)
  }

  @Test
  fun pairPayload_roundTripsWithSixDigitCodeAndPairingId() {
    val original = PairingQrPayload.Pair(
      host = "192.168.0.15",
      port = 44321,
      tvName = "Google TV Chambre",
      pairingId = "pid_AbCdEf_123456",
      code = "042918",
      tvCertFingerprint = sampleFingerprint,
    )
    val encoded = original.encode()
    assertTrue(encoded.startsWith("photocast://pair?"))

    val parsed = PairingQrPayload.parse(encoded)
    assertEquals(original, parsed)
  }

  @Test
  fun parse_rejectsNonPhotoCastSchemesAndMalformedPayloads() {
    assertNull(PairingQrPayload.parse("https://example.com/pair?h=192.168.1.1&p=8443&id=abc&c=123456"))
    assertNull(PairingQrPayload.parse("photocast://unknown?h=192.168.1.1&p=8443"))
    assertNull(PairingQrPayload.parse("photocast://connect?h=192.168.1.1&p=99999"))
    assertNull(PairingQrPayload.parse("photocast://connect?h=192.168.1.1&p=0"))
    assertNull(PairingQrPayload.parse("photocast://pair?h=192.168.1.1&p=8443&id=abc&c=12345"))
    assertNull(PairingQrPayload.parse("photocast://pair?h=192.168.1.1&p=8443&id=abc&c=12a456"))
    assertNull(PairingQrPayload.parse("photocast://pair?h=192.168.1.1&p=8443&c=123456"))
    assertNull(PairingQrPayload.parse("photocast://connect?h=192.168.1.1&p=8443&fp=not-hex!"))
  }

  @Test
  fun encodeQrMatrix_generatesValidSquareMatrix() {
    val payload = PairingQrPayload.Pair(
      host = "192.168.1.42",
      port = 44321,
      tvName = "Google TV",
      pairingId = "test-id-01",
      code = "654321",
      tvCertFingerprint = sampleFingerprint,
    ).encode()

    val matrix = PairingQrPayload.encodeQrMatrix(payload, margin = 1)
    assertEquals(matrix.width, matrix.height)
    assertTrue(matrix.width >= 21)
    assertNotNull(matrix.isDark(0, 0))
    val darkCount = matrix.darkModuleCount()
    val totalCount = matrix.width * matrix.height
    assertTrue(darkCount in (totalCount / 5)..(totalCount * 4 / 5))
  }
}
