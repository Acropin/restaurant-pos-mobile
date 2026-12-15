package com.example

import com.example.security.ApprovalDeviceKeyManager
import com.example.security.ApprovalTokenCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ApprovalCryptoTest {

  @Test
  fun defaultTtlIsTenSeconds_andSignVerifyRoundtripMatchesPayload() {
    assertEquals(10_000L, ApprovalTokenCodec.DEFAULT_TTL_MILLIS)

    val now = 1_750_000_000_000L
    val keyInfo = ApprovalDeviceKeyManager.getOrCreateDeviceKey("rest_alpha", "st_waiter_1")
    val (token, encoded) = ApprovalTokenCodec.issueSignedToken(
      restaurantId = "rest_alpha",
      tableId = "tbl_1",
      tableNumber = 1,
      waiterId = "st_waiter_1",
      nowMillis = now
    )

    assertTrue(encoded.startsWith("SD1."))
    assertEquals(now + 10_000L, token.expiresAtMillis)
    assertEquals(keyInfo.deviceKeyId, token.deviceKeyId)

    val verified = ApprovalTokenCodec.parseAndVerifySignature(encoded, keyInfo.publicKeyBase64).getOrThrow()
    assertEquals("rest_alpha", verified.restaurantId)
    assertEquals("tbl_1", verified.tableId)
    assertEquals(1, verified.tableNumber)
    assertEquals("st_waiter_1", verified.waiterId)
    assertEquals(token.redemptionId, verified.redemptionId)
  }

  @Test
  fun tamperedOrWrongPublicKey_failsCryptographicVerification() {
    val (_, encoded) = ApprovalTokenCodec.issueSignedToken(
      restaurantId = "rest_alpha",
      tableId = "tbl_1",
      tableNumber = 1,
      waiterId = "st_waiter_1",
      nowMillis = 1_750_000_000_000L
    )
    val otherKey = ApprovalDeviceKeyManager.getOrCreateDeviceKey("rest_beta", "st_waiter_2")

    // Wrong public key rejects signature
    val wrongKeyRes = ApprovalTokenCodec.parseAndVerifySignature(encoded, otherKey.publicKeyBase64)
    assertTrue(wrongKeyRes.isFailure)

    // Tampered payload rejects signature
    val parts = encoded.split(".")
    val tampered = "${parts[0]}.${parts[1].reversed()}.${parts[2]}"
    val keyInfo = ApprovalDeviceKeyManager.getOrCreateDeviceKey("rest_alpha", "st_waiter_1")
    assertTrue(ApprovalTokenCodec.parseAndVerifySignature(tampered, keyInfo.publicKeyBase64).isFailure)
  }
}
