package com.example.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

internal val Context.sessionDataStore by preferencesDataStore(name = "servedesk_session")

enum class AuthSessionMode {
  NONE,
  RESTRO_LIVE
}

data class StaffSessionState(
  val authMode: AuthSessionMode = AuthSessionMode.NONE,
  val sessionToken: String? = null,
  val accountScope: String? = null,
  val staffId: String? = null,
  val staffEmail: String? = null,
  val staffName: String? = null,
  val expiresAtMillis: Long = 0L,
  val pendingInviteToken: String? = null,
  val pendingInviteRawUrl: String? = null,
  val recoveryReason: String? = null
) {
  val isLiveAuthenticated: Boolean
    get() = authMode == AuthSessionMode.RESTRO_LIVE && !sessionToken.isNullOrBlank()

  fun isExpiredAt(nowMillis: Long): Boolean {
    return authMode == AuthSessionMode.RESTRO_LIVE &&
      expiresAtMillis > 0L &&
      nowMillis >= expiresAtMillis
  }
}

interface SessionCipher {
  fun encrypt(plaintext: String): String
  fun decrypt(encoded: String): String
  fun resetKey() {}
}

class SessionCipherException(message: String, cause: Throwable? = null) : GeneralSecurityException(message, cause)

/**
 * Android Keystore AES-256-GCM authenticated encryption for session tokens and pending invites.
 * Falls back to an in-memory JCA AES-256-GCM key ONLY when AndroidKeyStore is absent (headless JVM/Robolectric tests).
 */
class AndroidKeystoreSessionCipher(
  private val keyAlias: String = DEFAULT_KEY_ALIAS
) : SessionCipher {

  companion object {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val DEFAULT_KEY_ALIAS = "servedesk_session_aes256_gcm_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val PREFIX = "enc:v1:"
    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12

    @Volatile
    private var jvmFallbackKey: SecretKey? = null
  }

  override fun encrypt(plaintext: String): String {
    val key = getOrCreateKey()
    val cipher = Cipher.getInstance(TRANSFORMATION)
    if (tryGetAndroidKeyStore() != null) {
      cipher.init(Cipher.ENCRYPT_MODE, key)
    } else {
      val iv = ByteArray(IV_BYTES).apply { SecureRandom().nextBytes(this) }
      cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
    }
    val ivBytes = cipher.iv
    val cipherBytes = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
    val ivB64 = Base64.encodeToString(ivBytes, Base64.NO_WRAP)
    val cipherB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
    return "$PREFIX$ivB64:$cipherB64"
  }

  override fun decrypt(encoded: String): String {
    if (!encoded.startsWith(PREFIX)) {
      throw SessionCipherException("Invalid encrypted envelope prefix")
    }
    val rest = encoded.removePrefix(PREFIX)
    val sep = rest.indexOf(':')
    if (sep <= 0 || sep >= rest.length - 1) {
      throw SessionCipherException("Malformed encrypted envelope")
    }
    val ivBytes = runCatching { Base64.decode(rest.substring(0, sep), Base64.NO_WRAP) }
      .getOrElse { throw SessionCipherException("Corrupt IV", it) }
    val cipherBytes = runCatching { Base64.decode(rest.substring(sep + 1), Base64.NO_WRAP) }
      .getOrElse { throw SessionCipherException("Corrupt ciphertext", it) }
    if (ivBytes.size != IV_BYTES) {
      throw SessionCipherException("Invalid GCM IV length")
    }

    return try {
      val key = getExistingKeyOrThrow()
      val cipher = Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, ivBytes))
      String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
    } catch (e: KeyPermanentlyInvalidatedException) {
      throw SessionCipherException("Keystore key invalidated", e)
    } catch (e: AEADBadTagException) {
      throw SessionCipherException("AEAD authentication tag mismatch", e)
    } catch (e: GeneralSecurityException) {
      throw SessionCipherException("Session decryption failed", e)
    }
  }

  override fun resetKey() {
    val ks = tryGetAndroidKeyStore()
    if (ks != null) {
      runCatching {
        if (ks.containsAlias(keyAlias)) ks.deleteEntry(keyAlias)
      }
    } else {
      jvmFallbackKey = null
    }
  }

  private fun getExistingKeyOrThrow(): SecretKey {
    val ks = tryGetAndroidKeyStore()
    if (ks != null) {
      val entry = ks.getKey(keyAlias, null) as? SecretKey
      return entry ?: throw SessionCipherException("Missing Keystore secret key")
    }
    return jvmFallbackKey ?: throw SessionCipherException("Missing test secret key")
  }

  private fun getOrCreateKey(): SecretKey {
    val ks = tryGetAndroidKeyStore()
    if (ks != null) {
      val existing = ks.getKey(keyAlias, null) as? SecretKey
      if (existing != null) return existing
      val kgen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
      val spec = KeyGenParameterSpec.Builder(
        keyAlias,
        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
      )
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .setRandomizedEncryptionRequired(true)
        .build()
      kgen.init(spec)
      return kgen.generateKey()
    }
    jvmFallbackKey?.let { return it }
    val raw = ByteArray(32).apply { SecureRandom().nextBytes(this) }
    val secret = SecretKeySpec(raw, "AES")
    jvmFallbackKey = secret
    return secret
  }

  private fun tryGetAndroidKeyStore(): KeyStore? {
    return try {
      KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    } catch (_: Exception) {
      null
    }
  }
}

class StaffSessionStore(
  private val context: Context,
  private val cipher: SessionCipher = AndroidKeystoreSessionCipher()
) {
  internal object Keys {
    val AUTH_MODE = stringPreferencesKey("auth_mode")
    val EXPIRES_AT = longPreferencesKey("expires_at_millis")
    val RECOVERY_REASON = stringPreferencesKey("recovery_reason")

    // Encrypted at-rest keys
    val ENC_PAY_LATER = stringPreferencesKey("enc_pay_later")
    val ENC_SESSION_TOKEN = stringPreferencesKey("enc_session_token")
    val ENC_ACCOUNT_SCOPE = stringPreferencesKey("enc_account_scope")
    val ENC_STAFF_ID = stringPreferencesKey("enc_staff_id")
    val ENC_STAFF_EMAIL = stringPreferencesKey("enc_staff_email")
    val ENC_STAFF_NAME = stringPreferencesKey("enc_staff_name")
    val ENC_PENDING_INVITE_TOKEN = stringPreferencesKey("enc_pending_invite_token")
    val ENC_PENDING_INVITE_RAW_URL = stringPreferencesKey("enc_pending_invite_raw_url")

    // Legacy plaintext keys (migrated & deleted immediately)
    val LEGACY_SESSION_TOKEN = stringPreferencesKey("session_token")
    val LEGACY_STAFF_ID = stringPreferencesKey("staff_id")
    val LEGACY_STAFF_EMAIL = stringPreferencesKey("staff_email")
    val LEGACY_STAFF_NAME = stringPreferencesKey("staff_name")
    val LEGACY_PENDING_INVITE_TOKEN = stringPreferencesKey("pending_invite_token")
    val LEGACY_PENDING_INVITE_RAW_URL = stringPreferencesKey("pending_invite_raw_url")
  }

  val sessionFlow: Flow<StaffSessionState> = context.sessionDataStore.data.map { prefs ->
    decodePreferences(prefs)
  }

  suspend fun getSessionSnapshot(): StaffSessionState {
    migrateLegacyPlaintextIfNeeded()
    val raw = context.sessionDataStore.data.first()
    return try {
      decodePreferencesStrict(raw)
    } catch (e: SessionCipherException) {
      clearCorruptedProtectedState("Encrypted session could not be verified. Please sign in again.")
      StaffSessionState(
        authMode = AuthSessionMode.NONE,
        recoveryReason = "Encrypted session could not be verified. Please sign in again."
      )
    }
  }

  suspend fun migrateLegacyPlaintextIfNeeded() {
    val current = context.sessionDataStore.data.first()
    val hasLegacy = current.contains(Keys.LEGACY_SESSION_TOKEN) ||
      current.contains(Keys.LEGACY_STAFF_ID) ||
      current.contains(Keys.LEGACY_STAFF_EMAIL) ||
      current.contains(Keys.LEGACY_STAFF_NAME) ||
      current.contains(Keys.LEGACY_PENDING_INVITE_TOKEN) ||
      current.contains(Keys.LEGACY_PENDING_INVITE_RAW_URL)
    if (!hasLegacy) return

    context.sessionDataStore.edit { prefs ->
      migrateField(prefs, Keys.LEGACY_SESSION_TOKEN, Keys.ENC_SESSION_TOKEN)
      migrateField(prefs, Keys.LEGACY_STAFF_ID, Keys.ENC_STAFF_ID)
      migrateField(prefs, Keys.LEGACY_STAFF_EMAIL, Keys.ENC_STAFF_EMAIL)
      migrateField(prefs, Keys.LEGACY_STAFF_NAME, Keys.ENC_STAFF_NAME)
      migrateField(prefs, Keys.LEGACY_PENDING_INVITE_TOKEN, Keys.ENC_PENDING_INVITE_TOKEN)
      migrateField(prefs, Keys.LEGACY_PENDING_INVITE_RAW_URL, Keys.ENC_PENDING_INVITE_RAW_URL)
    }
  }

  private fun migrateField(
    prefs: MutablePreferences,
    legacyKey: Preferences.Key<String>,
    encKey: Preferences.Key<String>
  ) {
    val legacyVal = prefs[legacyKey]?.takeIf { it.isNotBlank() }
    if (legacyVal != null && !prefs.contains(encKey)) {
      prefs[encKey] = cipher.encrypt(legacyVal)
    }
    prefs.remove(legacyKey)
  }

  suspend fun clearCorruptedProtectedState(reason: String) {
    cipher.resetKey()
    context.sessionDataStore.edit { prefs ->
      prefs[Keys.AUTH_MODE] = AuthSessionMode.NONE.name
      prefs[Keys.EXPIRES_AT] = 0L
      prefs[Keys.RECOVERY_REASON] = reason
      removeAllSensitiveKeys(prefs)
    }
  }

  suspend fun saveLiveSession(
    sessionToken: String,
    accountScope: String = "",
    staffId: String = "",
    staffEmail: String = "",
    staffName: String = "",
    expiresAtMillis: Long,
    payLaterKeys: Map<String, String> = emptyMap()
  ) {
    context.sessionDataStore.edit { prefs ->
      prefs[Keys.ENC_PAY_LATER] = cipher.encrypt(org.json.JSONObject(payLaterKeys).toString())
      prefs[Keys.AUTH_MODE] = AuthSessionMode.RESTRO_LIVE.name
      prefs[Keys.ENC_SESSION_TOKEN] = cipher.encrypt(sessionToken)
      if (accountScope.isNotBlank()) prefs[Keys.ENC_ACCOUNT_SCOPE] = cipher.encrypt(accountScope) else prefs.remove(Keys.ENC_ACCOUNT_SCOPE)
      if (staffId.isNotBlank()) prefs[Keys.ENC_STAFF_ID] = cipher.encrypt(staffId) else prefs.remove(Keys.ENC_STAFF_ID)
      if (staffEmail.isNotBlank()) prefs[Keys.ENC_STAFF_EMAIL] = cipher.encrypt(staffEmail) else prefs.remove(Keys.ENC_STAFF_EMAIL)
      if (staffName.isNotBlank()) prefs[Keys.ENC_STAFF_NAME] = cipher.encrypt(staffName) else prefs.remove(Keys.ENC_STAFF_NAME)
      prefs[Keys.EXPIRES_AT] = expiresAtMillis
      prefs.remove(Keys.RECOVERY_REASON)
      removeLegacyPlaintextKeys(prefs)
    }
  }

  suspend fun addPayLaterKey(scope: String, slug: String, secret: String) {
    context.sessionDataStore.edit { prefs ->
      if (decodePreferencesStrict(prefs).accountScope != scope) return@edit
      val keys = org.json.JSONObject(prefs[Keys.ENC_PAY_LATER]?.let { cipher.decrypt(it) } ?: "{}")
      prefs[Keys.ENC_PAY_LATER] = cipher.encrypt(keys.put(slug, secret).toString())
    }
  }

  suspend fun payLaterKey(scope: String, slug: String): Pair<String, Long>? {
    val prefs = context.sessionDataStore.data.first()
    val session = decodePreferencesStrict(prefs)
    if (!session.isLiveAuthenticated || session.accountScope != scope || session.expiresAtMillis <= System.currentTimeMillis()) return null
    val encrypted = prefs[Keys.ENC_PAY_LATER] ?: return null
    val secret = org.json.JSONObject(cipher.decrypt(encrypted)).optString(slug)
    return secret.takeIf { it.length == 64 }?.let { it to session.expiresAtMillis }
  }

  suspend fun updateLiveToken(sessionToken: String, expiresAtMillis: Long) {
    context.sessionDataStore.edit { prefs ->
      prefs[Keys.ENC_SESSION_TOKEN] = cipher.encrypt(sessionToken)
      prefs[Keys.EXPIRES_AT] = expiresAtMillis
      prefs.remove(Keys.LEGACY_SESSION_TOKEN)
    }
  }

  suspend fun savePendingInvite(inviteToken: String, rawUrl: String) {
    context.sessionDataStore.edit { prefs ->
      prefs[Keys.ENC_PENDING_INVITE_TOKEN] = cipher.encrypt(inviteToken)
      prefs[Keys.ENC_PENDING_INVITE_RAW_URL] = cipher.encrypt(rawUrl)
      prefs.remove(Keys.LEGACY_PENDING_INVITE_TOKEN)
      prefs.remove(Keys.LEGACY_PENDING_INVITE_RAW_URL)
    }
  }

  suspend fun clearPendingInvite() {
    context.sessionDataStore.edit { prefs ->
      prefs.remove(Keys.ENC_PENDING_INVITE_TOKEN)
      prefs.remove(Keys.ENC_PENDING_INVITE_RAW_URL)
      prefs.remove(Keys.LEGACY_PENDING_INVITE_TOKEN)
      prefs.remove(Keys.LEGACY_PENDING_INVITE_RAW_URL)
    }
  }

  suspend fun clearAuthSessionKeepPendingInvite() {
    context.sessionDataStore.edit { prefs ->
      prefs[Keys.AUTH_MODE] = AuthSessionMode.NONE.name
      prefs[Keys.EXPIRES_AT] = 0L
      prefs.remove(Keys.RECOVERY_REASON)
      prefs.remove(Keys.ENC_PAY_LATER)
      prefs.remove(Keys.ENC_SESSION_TOKEN)
      prefs.remove(Keys.ENC_ACCOUNT_SCOPE)
      prefs.remove(Keys.ENC_STAFF_ID)
      prefs.remove(Keys.ENC_STAFF_EMAIL)
      prefs.remove(Keys.ENC_STAFF_NAME)
      prefs.remove(Keys.LEGACY_SESSION_TOKEN)
      prefs.remove(Keys.LEGACY_STAFF_ID)
      prefs.remove(Keys.LEGACY_STAFF_EMAIL)
      prefs.remove(Keys.LEGACY_STAFF_NAME)
    }
  }

  suspend fun clearRecoveryReason() {
    context.sessionDataStore.edit { prefs ->
      prefs.remove(Keys.RECOVERY_REASON)
    }
  }

  private fun decodePreferences(prefs: Preferences): StaffSessionState {
    return try {
      decodePreferencesStrict(prefs)
    } catch (_: SessionCipherException) {
      StaffSessionState(
        authMode = AuthSessionMode.NONE,
        recoveryReason = "Encrypted session could not be verified. Please sign in again."
      )
    }
  }

  private fun decodePreferencesStrict(prefs: Preferences): StaffSessionState {
    val mode = if (prefs[Keys.AUTH_MODE] == AuthSessionMode.RESTRO_LIVE.name) {
      AuthSessionMode.RESTRO_LIVE
    } else {
      AuthSessionMode.NONE
    }
    val sessionToken = readEncryptedOrLegacy(prefs, Keys.ENC_SESSION_TOKEN, Keys.LEGACY_SESSION_TOKEN)
    val accountScope = prefs[Keys.ENC_ACCOUNT_SCOPE]?.let { cipher.decrypt(it) }?.takeIf { it.isNotBlank() }
    val staffId = readEncryptedOrLegacy(prefs, Keys.ENC_STAFF_ID, Keys.LEGACY_STAFF_ID)
    val staffEmail = readEncryptedOrLegacy(prefs, Keys.ENC_STAFF_EMAIL, Keys.LEGACY_STAFF_EMAIL)
    val staffName = readEncryptedOrLegacy(prefs, Keys.ENC_STAFF_NAME, Keys.LEGACY_STAFF_NAME)
    val pendingInviteToken = readEncryptedOrLegacy(prefs, Keys.ENC_PENDING_INVITE_TOKEN, Keys.LEGACY_PENDING_INVITE_TOKEN)
    val pendingInviteRawUrl = readEncryptedOrLegacy(prefs, Keys.ENC_PENDING_INVITE_RAW_URL, Keys.LEGACY_PENDING_INVITE_RAW_URL)

    return StaffSessionState(
      authMode = if (sessionToken.isNullOrBlank()) AuthSessionMode.NONE else mode,
      sessionToken = sessionToken,
      accountScope = accountScope,
      staffId = staffId,
      staffEmail = staffEmail,
      staffName = staffName,
      expiresAtMillis = prefs[Keys.EXPIRES_AT] ?: 0L,
      pendingInviteToken = pendingInviteToken,
      pendingInviteRawUrl = pendingInviteRawUrl,
      recoveryReason = prefs[Keys.RECOVERY_REASON]
    )
  }

  private fun readEncryptedOrLegacy(
    prefs: Preferences,
    encKey: Preferences.Key<String>,
    legacyKey: Preferences.Key<String>
  ): String? {
    val enc = prefs[encKey]
    if (!enc.isNullOrBlank()) {
      return cipher.decrypt(enc).takeIf { it.isNotBlank() }
    }
    return prefs[legacyKey]?.takeIf { it.isNotBlank() }
  }

  private fun removeLegacyPlaintextKeys(prefs: MutablePreferences) {
    prefs.remove(Keys.LEGACY_SESSION_TOKEN)
    prefs.remove(Keys.LEGACY_STAFF_ID)
    prefs.remove(Keys.LEGACY_STAFF_EMAIL)
    prefs.remove(Keys.LEGACY_STAFF_NAME)
    prefs.remove(Keys.LEGACY_PENDING_INVITE_TOKEN)
    prefs.remove(Keys.LEGACY_PENDING_INVITE_RAW_URL)
  }

  private fun removeAllSensitiveKeys(prefs: MutablePreferences) {
    removeLegacyPlaintextKeys(prefs)
    prefs.remove(Keys.ENC_PAY_LATER)
    prefs.remove(Keys.ENC_SESSION_TOKEN)
    prefs.remove(Keys.ENC_ACCOUNT_SCOPE)
    prefs.remove(Keys.ENC_STAFF_ID)
    prefs.remove(Keys.ENC_STAFF_EMAIL)
    prefs.remove(Keys.ENC_STAFF_NAME)
    prefs.remove(Keys.ENC_PENDING_INVITE_TOKEN)
    prefs.remove(Keys.ENC_PENDING_INVITE_RAW_URL)
  }
}
