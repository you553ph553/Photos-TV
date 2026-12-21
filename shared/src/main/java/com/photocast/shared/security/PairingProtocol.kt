package com.photocast.shared.security

import com.google.gson.Gson

enum class MessageType {
  PAIR_INIT,
  PAIR_CHALLENGE,
  PAIR_R1,
  PAIR_R1_REPLY,
  PAIR_R2,
  PAIR_R2_REPLY,
  PAIR_CONFIRM,
  PAIR_OK,
  PAIR_ERROR,
  MEDIA_READY,
  MEDIA_ACK,
  PING,
  PONG,
  DISCONNECT,
  BYE,
}

enum class PairingErrorCode {
  INVALID_CODE,
  CODE_EXPIRED,
  LOCKED_OUT,
  BUSY,
  UNAUTHORIZED,
  PROTOCOL_ERROR,
}

data class WireMessage(
  val type: MessageType,
  val pairingId: String? = null,
  val deviceName: String? = null,
  val expiresInSeconds: Long? = null,
  val attemptsRemaining: Int? = null,
  val lockoutSeconds: Long? = null,
  val round1: Round1Wire? = null,
  val round2: Round2Wire? = null,
  val confirmTag: String? = null,
  val sessionToken: String? = null,
  val mediaHost: String? = null,
  val mediaPort: Int? = null,
  val phoneCertFingerprint: String? = null,
  val errorCode: PairingErrorCode? = null,
  val errorMessage: String? = null,
)

object PairingProtocol {
  val gson: Gson = Gson()

  const val ROLE_PHONE = "phone"
  const val ROLE_TV = "tv"
  const val TOKEN_HEADER = "X-PhotoCast-Token"

  fun toJsonLine(message: WireMessage): String = gson.toJson(message)

  fun fromJsonLine(line: String): WireMessage? =
    runCatching { gson.fromJson(line, WireMessage::class.java) }.getOrNull()
}
