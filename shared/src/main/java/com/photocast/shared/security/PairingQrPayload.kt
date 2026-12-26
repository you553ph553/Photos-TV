package com.photocast.shared.security

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Matrice binaire d'un QR code généré hors ligne (ZXing).
 * Indépendante d'Android pour être testable directement en JVM.
 */
class QrMatrix(
  val width: Int,
  val height: Int,
  private val bits: BooleanArray,
) {
  init {
    require(width > 0 && height > 0) { "Dimensions QR invalides." }
    require(bits.size == width * height) { "Taille de matrice QR incohérente." }
  }

  fun isDark(x: Int, y: Int): Boolean = bits[y * width + x]

  fun darkModuleCount(): Int = bits.count { it }
}

/**
 * Charge utile QR strictement locale pour PhotoCast (schéma photocast:// uniquement).
 *
 * - [Connect] : affiché sur l'écran d'attente de la TV pour démarrer l'appairage
 *   (déclenche l'affichage du code à 6 chiffres et du QR de validation).
 * - [Pair] : affiché à côté du code à 6 chiffres pendant la fenêtre de 60 s.
 *   Utilise exactement le même `pairingId`, le même code et la même négociation
 *   J-PAKE + TLS 1.3 épinglée que la saisie manuelle du code.
 */
sealed class PairingQrPayload {
  abstract val host: String
  abstract val port: Int
  abstract val tvName: String
  abstract val tvCertFingerprint: String

  abstract fun encode(): String

  data class Connect(
    override val host: String,
    override val port: Int,
    override val tvName: String,
    override val tvCertFingerprint: String = "",
  ) : PairingQrPayload() {
    override fun encode(): String = buildString {
      append(SCHEME).append("://").append(HOST_CONNECT)
      append("?h=").append(urlEncode(host.trim()))
      append("&p=").append(port)
      append("&n=").append(urlEncode(tvName.take(40)))
      if (tvCertFingerprint.isNotBlank()) {
        append("&fp=").append(urlEncode(tvCertFingerprint.trim()))
      }
    }
  }

  data class Pair(
    override val host: String,
    override val port: Int,
    override val tvName: String,
    val pairingId: String,
    val code: String,
    override val tvCertFingerprint: String = "",
  ) : PairingQrPayload() {
    override fun encode(): String = buildString {
      append(SCHEME).append("://").append(HOST_PAIR)
      append("?h=").append(urlEncode(host.trim()))
      append("&p=").append(port)
      append("&n=").append(urlEncode(tvName.take(40)))
      append("&id=").append(urlEncode(pairingId.trim()))
      append("&c=").append(urlEncode(code.trim()))
      if (tvCertFingerprint.isNotBlank()) {
        append("&fp=").append(urlEncode(tvCertFingerprint.trim()))
      }
    }
  }

  companion object {
    private const val SCHEME = "photocast"
    private const val HOST_CONNECT = "connect"
    private const val HOST_PAIR = "pair"

    fun parse(raw: String): PairingQrPayload? {
      val trimmed = raw.trim()
      val prefix = "$SCHEME://"
      if (!trimmed.startsWith(prefix, ignoreCase = true)) return null

      val withoutScheme = trimmed.substring(prefix.length)
      val qIdx = withoutScheme.indexOf('?')
      if (qIdx <= 0) return null

      val action = withoutScheme.substring(0, qIdx).lowercase()
      val query = withoutScheme.substring(qIdx + 1)
      val params = parseQuery(query)

      val host = params["h"]?.trim()?.takeIf { it.isNotEmpty() } ?: return null
      val port = params["p"]?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
      val tvName = params["n"]?.trim()?.take(40).orEmpty().ifBlank { "Google TV" }
      val fingerprint = params["fp"]?.trim().orEmpty()
      if (fingerprint.isNotEmpty() && !fingerprint.matches(HEX_FP_REGEX)) {
        return null
      }

      return when (action) {
        HOST_CONNECT -> Connect(
          host = host,
          port = port,
          tvName = tvName,
          tvCertFingerprint = fingerprint,
        )
        HOST_PAIR -> {
          val pairingId = params["id"]?.trim()?.takeIf { it.isNotEmpty() } ?: return null
          val code = params["c"]?.trim() ?: return null
          if (!code.matches(SIX_DIGIT_REGEX)) return null
          Pair(
            host = host,
            port = port,
            tvName = tvName,
            pairingId = pairingId,
            code = code,
            tvCertFingerprint = fingerprint,
          )
        }
        else -> null
      }
    }

    fun encodeQrMatrix(content: String, margin: Int = 1): QrMatrix {
      require(content.isNotBlank()) { "Contenu QR vide." }
      val hints = mapOf(
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        EncodeHintType.CHARACTER_SET to "UTF-8",
        EncodeHintType.MARGIN to margin.coerceIn(0, 4),
      )
      val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints)
      val w = matrix.width
      val h = matrix.height
      val bits = BooleanArray(w * h)
      for (y in 0 until h) {
        val rowOffset = y * w
        for (x in 0 until w) {
          bits[rowOffset + x] = matrix.get(x, y)
        }
      }
      return QrMatrix(width = w, height = h, bits = bits)
    }

    private fun parseQuery(query: String): Map<String, String> {
      val map = LinkedHashMap<String, String>()
      for (pair in query.split('&')) {
        if (pair.isEmpty()) continue
        val eqIdx = pair.indexOf('=')
        if (eqIdx <= 0) continue
        val key = urlDecode(pair.substring(0, eqIdx))
        val value = urlDecode(pair.substring(eqIdx + 1))
        map[key] = value
      }
      return map
    }

    private fun urlEncode(value: String): String =
      URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    private fun urlDecode(value: String): String =
      runCatching { URLDecoder.decode(value, StandardCharsets.UTF_8.name()) }.getOrDefault(value)

    private val SIX_DIGIT_REGEX = Regex("^\\d{6}$")
    private val HEX_FP_REGEX = Regex("^[0-9a-fA-F:]{16,128}$")
  }
}
