package com.photocast.shared.security

import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSession
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder

/**
 * Identité TLS 1.3 éphémère générée en mémoire (ECDSA P-256).
 * Aucune clé privée n'est enregistrée sur le stockage de l'appareil.
 */
class TlsIdentity private constructor(
  val certificate: X509Certificate,
  val privateKey: PrivateKey,
  val fingerprintHex: String,
) {

  /**
   * Construit un [SSLContext] restreint strictement à TLS 1.3.
   *
   * - Si [pinnedPeerFingerprint] est non nul, seul ce certificat exact est accepté
   *   pendant la poignée de main TLS.
   * - Si [pinnedPeerFingerprint] est nul (phase d'appairage initial), le certificat
   *   pair est accepté temporairement puis authentifié par J-PAKE + confirmation de clé
   *   liant les empreintes SHA-256 des deux certificats.
   */
  fun createTls13Context(pinnedPeerFingerprint: String? = null): SSLContext {
    val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
      load(null, null)
      setKeyEntry("photocast", privateKey, CharArray(0), arrayOf(certificate))
    }
    val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
      init(ks, CharArray(0))
    }

    val trustManager = object : X509TrustManager {
      override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        verifyPeerChain(chain, pinnedPeerFingerprint)
      }

      override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        verifyPeerChain(chain, pinnedPeerFingerprint)
      }

      override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    return SSLContext.getInstance("TLSv1.3").apply {
      init(kmf.keyManagers, arrayOf<TrustManager>(trustManager), SecureRandom())
    }
  }

  private fun verifyPeerChain(chain: Array<out X509Certificate>?, pinnedFingerprint: String?) {
    if (chain.isNullOrEmpty()) {
      throw CertificateException("Certificat pair manquant.")
    }
    val peer = chain[0]
    peer.checkValidity()
    if (pinnedFingerprint != null) {
      val actual = sha256Hex(peer.encoded)
      val expectedBytes = pinnedFingerprint.lowercase().toByteArray(Charsets.UTF_8)
      val actualBytes = actual.lowercase().toByteArray(Charsets.UTF_8)
      if (!MessageDigest.isEqual(expectedBytes, actualBytes)) {
        throw CertificateException("Empreinte TLS différente du certificat épinglé.")
      }
    }
  }

  companion object {
    const val PROTOCOL_TLS_1_3 = "TLSv1.3"
    private val bcProvider = BouncyCastleProvider()

    fun generate(commonName: String): TlsIdentity {
      val random = SecureRandom()
      val keyPairGen = KeyPairGenerator.getInstance("EC")
      keyPairGen.initialize(ECGenParameterSpec("secp256r1"), random)
      val keyPair = keyPairGen.generateKeyPair()

      val now = System.currentTimeMillis()
      val notBefore = Date(now - 60_000L)
      val notAfter = Date(now + 24L * 60L * 60L * 1000L) // Validité 24 h (éphémère en mémoire)
      val serial = BigInteger(128, random)
      val subject = X500Name("CN=$commonName")

      val certBuilder = JcaX509v3CertificateBuilder(
        subject,
        serial,
        notBefore,
        notAfter,
        subject,
        keyPair.public,
      )
      val signer = JcaContentSignerBuilder("SHA256withECDSA")
        .setProvider(bcProvider)
        .build(keyPair.private)
      val cert = JcaX509CertificateConverter()
        .setProvider(bcProvider)
        .getCertificate(certBuilder.build(signer))

      val fingerprint = sha256Hex(cert.encoded)
      return TlsIdentity(cert, keyPair.private, fingerprint)
    }

    fun sha256Hex(bytes: ByteArray): String {
      val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
      return buildString(digest.size * 2) {
        for (b in digest) {
          val v = b.toInt() and 0xFF
          append(HEX_CHARS[v ushr 4])
          append(HEX_CHARS[v and 0x0F])
        }
      }
    }

    fun extractPeerFingerprint(socket: SSLSocket): String? {
      return extractPeerFingerprint(socket.session)
    }

    fun extractPeerFingerprint(session: SSLSession): String? {
      val certs = runCatching { session.peerCertificates }.getOrNull() ?: return null
      val leaf = certs.firstOrNull() ?: return null
      return sha256Hex(leaf.encoded)
    }

    private const val HEX_CHARS = "0123456789abcdef"
  }
}
