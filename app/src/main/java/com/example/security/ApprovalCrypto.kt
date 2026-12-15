package com.example.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject

data class EnrolledKeyInfo(
  val deviceKeyId: String,
  val publicKeyBase64: String,
  val backedByAndroidKeystore: Boolean
)

data class ApprovalToken(
  val version: Int = 1,
  val restaurantId: String,
  val tableId: String,
  val tableNumber: Int,
  val waiterId: String,
  val deviceKeyId: String,
  val issuedAtMillis: Long,
  val expiresAtMillis: Long,
  val redemptionId: String
)

/**
 * Manages hardware/OS-backed ES256 (P-256) signing keys in AndroidKeyStore so private keys
 * never leave the device. Uses a canonical deterministic alias derived from `accountScope`
 * and `restaurantId` so dormant enrollment and signing agree on the exact same Keystore entry.
 * Falls back to an in-memory JCA EC keypair only when AndroidKeyStore is unavailable (headless JVM/Robolectric tests).
 */
object ApprovalDeviceKeyManager {
  private const val ANDROID_KEYSTORE = "AndroidKeyStore"
  private const val KEY_ALIAS_PREFIX = "servedesk_checkout_es256_"
  private val testMemoryKeyPairs = ConcurrentHashMap<String, KeyPair>()

  fun buildCanonicalAlias(accountScope: String, restaurantId: String): String {
    val cleanScope = accountScope.trim().lowercase()
    val cleanRest = restaurantId.trim().lowercase()
    val digest = MessageDigest.getInstance("SHA-256")
      .digest("$cleanScope|$cleanRest".toByteArray(Charsets.UTF_8))
      .joinToString("") { "%02x".format(it) }
      .take(32)
    return "$KEY_ALIAS_PREFIX$digest"
  }

  fun getOrCreateDeviceKey(restaurantId: String, accountScopeOrWaiterId: String): EnrolledKeyInfo {
    val alias = buildCanonicalAlias(accountScopeOrWaiterId, restaurantId)
    val ks = tryGetAndroidKeyStore()
    if (ks != null) {
      val existing = ks.getCertificate(alias)?.publicKey
      if (existing != null) {
        return toEnrolledKeyInfo(existing, backedByKeystore = true)
      }
      val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
      val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
        .setDigests(KeyProperties.DIGEST_SHA256)
        .build()
      kpg.initialize(spec)
      val kp = kpg.generateKeyPair()
      return toEnrolledKeyInfo(kp.public, backedByKeystore = true)
    }

    val kp = testMemoryKeyPairs.getOrPut(alias) {
      val kpg = KeyPairGenerator.getInstance("EC")
      kpg.initialize(ECGenParameterSpec("secp256r1"))
      kpg.generateKeyPair()
    }
    return toEnrolledKeyInfo(kp.public, backedByKeystore = false)
  }

  fun deleteDeviceKey(restaurantId: String, accountScopeOrWaiterId: String) {
    val alias = buildCanonicalAlias(accountScopeOrWaiterId, restaurantId)
    testMemoryKeyPairs.remove(alias)
    val ks = tryGetAndroidKeyStore() ?: return
    if (ks.containsAlias(alias)) {
      ks.deleteEntry(alias)
    }
  }

  internal fun getPrivateKey(restaurantId: String, accountScopeOrWaiterId: String): PrivateKey {
    val alias = buildCanonicalAlias(accountScopeOrWaiterId, restaurantId)
    val ks = tryGetAndroidKeyStore()
    if (ks != null) {
      val entry = ks.getKey(alias, null) as? PrivateKey
      if (entry != null) return entry
      getOrCreateDeviceKey(restaurantId, accountScopeOrWaiterId)
      return ks.getKey(alias, null) as PrivateKey
    }
    getOrCreateDeviceKey(restaurantId, accountScopeOrWaiterId)
    return testMemoryKeyPairs.getValue(alias).private
  }

  private fun toEnrolledKeyInfo(publicKey: PublicKey, backedByKeystore: Boolean): EnrolledKeyInfo {
    val encoded = publicKey.encoded
    val digest = MessageDigest.getInstance("SHA-256").digest(encoded)
    val hex = digest.joinToString("") { "%02x".format(it) }.take(12)
    val pubB64 = Base64.encodeToString(encoded, Base64.NO_WRAP)
    return EnrolledKeyInfo(
      deviceKeyId = "dk_$hex",
      publicKeyBase64 = pubB64,
      backedByAndroidKeystore = backedByKeystore
    )
  }

  private fun tryGetAndroidKeyStore(): KeyStore? {
    return try {
      KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    } catch (_: Exception) {
      null
    }
  }
}

object ApprovalTokenCodec {
  const val DEFAULT_TTL_MILLIS = 10_000L

  fun issueSignedToken(
    restaurantId: String,
    tableId: String,
    tableNumber: Int,
    waiterId: String,
    nowMillis: Long = System.currentTimeMillis(),
    ttlMillis: Long = DEFAULT_TTL_MILLIS,
    redemptionId: String = UUID.randomUUID().toString()
  ): Pair<ApprovalToken, String> {
    val keyInfo = ApprovalDeviceKeyManager.getOrCreateDeviceKey(restaurantId, waiterId)
    val token = ApprovalToken(
      version = 1,
      restaurantId = restaurantId,
      tableId = tableId,
      tableNumber = tableNumber,
      waiterId = waiterId,
      deviceKeyId = keyInfo.deviceKeyId,
      issuedAtMillis = nowMillis,
      expiresAtMillis = nowMillis + ttlMillis,
      redemptionId = redemptionId
    )
    val payloadJson = JSONObject().apply {
      put("v", token.version)
      put("alg", "ES256")
      put("rid", token.restaurantId)
      put("tid", token.tableId)
      put("tbl", token.tableNumber)
      put("wid", token.waiterId)
      put("dkid", token.deviceKeyId)
      put("iat", token.issuedAtMillis)
      put("exp", token.expiresAtMillis)
      put("jti", token.redemptionId)
    }.toString()

    val payloadB64 = Base64.encodeToString(
      payloadJson.toByteArray(Charsets.UTF_8),
      Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
    )
    val signingInput = "SD1.$payloadB64"
    val privateKey = ApprovalDeviceKeyManager.getPrivateKey(restaurantId, waiterId)
    val sig = Signature.getInstance("SHA256withECDSA").run {
      initSign(privateKey)
      update(signingInput.toByteArray(Charsets.UTF_8))
      sign()
    }
    val sigB64 = Base64.encodeToString(sig, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    return token to "$signingInput.$sigB64"
  }

  fun parseAndVerifySignature(
    encodedProof: String,
    publicKeyBase64: String
  ): Result<ApprovalToken> {
    val token = parseUnsafe(encodedProof).getOrElse { return Result.failure(it) }
    val parts = encodedProof.split(".")
    if (parts.size != 3 || parts[0] != "SD1") {
      return Result.failure(IllegalArgumentException("Malformed approval proof header"))
    }
    return try {
      val signingInput = "${parts[0]}.${parts[1]}"
      val sigBytes = Base64.decode(parts[2], Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
      val pubBytes = Base64.decode(publicKeyBase64, Base64.NO_WRAP)
      val pubKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(pubBytes))
      val valid = Signature.getInstance("SHA256withECDSA").run {
        initVerify(pubKey)
        update(signingInput.toByteArray(Charsets.UTF_8))
        verify(sigBytes)
      }
      if (!valid) {
        Result.failure(SecurityException("Invalid ES256 proof signature"))
      } else {
        Result.success(token)
      }
    } catch (e: Exception) {
      Result.failure(SecurityException("Proof cryptographic verification failed: ${e.message}"))
    }
  }

  fun parseUnsafe(encodedProof: String): Result<ApprovalToken> {
    val parts = encodedProof.trim().split(".")
    if (parts.size != 3 || parts[0] != "SD1") {
      return Result.failure(IllegalArgumentException("Invalid approval proof format"))
    }
    return try {
      val payloadBytes = Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
      val obj = JSONObject(String(payloadBytes, Charsets.UTF_8))
      val token = ApprovalToken(
        version = obj.optInt("v", 1),
        restaurantId = obj.getString("rid"),
        tableId = obj.getString("tid"),
        tableNumber = obj.getInt("tbl"),
        waiterId = obj.getString("wid"),
        deviceKeyId = obj.getString("dkid"),
        issuedAtMillis = obj.getLong("iat"),
        expiresAtMillis = obj.getLong("exp"),
        redemptionId = obj.getString("jti")
      )
      if (token.restaurantId.isBlank() || token.tableId.isBlank() || token.redemptionId.isBlank()) {
        Result.failure(IllegalArgumentException("Proof missing required bindings"))
      } else {
        Result.success(token)
      }
    } catch (e: Exception) {
      Result.failure(IllegalArgumentException("Corrupt approval proof payload: ${e.message}"))
    }
  }
}
