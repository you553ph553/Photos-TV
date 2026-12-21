package com.photocast.shared.security

import java.math.BigInteger
import java.util.Base64
import org.bouncycastle.crypto.agreement.jpake.JPAKERound1Payload
import org.bouncycastle.crypto.agreement.jpake.JPAKERound2Payload

data class Round1Wire(
  val participantId: String,
  val gx1: String,
  val gx2: String,
  val kpX1: List<String>,
  val kpX2: List<String>,
)

data class Round2Wire(
  val participantId: String,
  val a: String,
  val kpX2s: List<String>,
)

object JpakeCodec {

  private fun encodeBigInt(value: BigInteger): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray())

  private fun decodeBigInt(encoded: String): BigInteger =
    BigInteger(Base64.getUrlDecoder().decode(encoded))

  fun encodeRound1(payload: JPAKERound1Payload): Round1Wire = Round1Wire(
    participantId = payload.participantId,
    gx1 = encodeBigInt(payload.gx1),
    gx2 = encodeBigInt(payload.gx2),
    kpX1 = payload.knowledgeProofForX1.map(::encodeBigInt),
    kpX2 = payload.knowledgeProofForX2.map(::encodeBigInt),
  )

  fun decodeRound1(wire: Round1Wire): JPAKERound1Payload = JPAKERound1Payload(
    wire.participantId,
    decodeBigInt(wire.gx1),
    decodeBigInt(wire.gx2),
    wire.kpX1.map(::decodeBigInt).toTypedArray(),
    wire.kpX2.map(::decodeBigInt).toTypedArray(),
  )

  fun encodeRound2(payload: JPAKERound2Payload): Round2Wire = Round2Wire(
    participantId = payload.participantId,
    a = encodeBigInt(payload.a),
    kpX2s = payload.knowledgeProofForX2s.map(::encodeBigInt),
  )

  fun decodeRound2(wire: Round2Wire): JPAKERound2Payload = JPAKERound2Payload(
    wire.participantId,
    decodeBigInt(wire.a),
    wire.kpX2s.map(::decodeBigInt).toTypedArray(),
  )
}
