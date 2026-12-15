package com.example.security

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.example.BuildConfig
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import java.security.MessageDigest
import java.util.UUID

sealed class GoogleSignInOutcome {
  data class Success(val idToken: String, val email: String, val displayName: String) : GoogleSignInOutcome()
  data object Cancelled : GoogleSignInOutcome()
  data class Failure(val message: String, val isConfigurationMissing: Boolean = false) : GoogleSignInOutcome()
}

interface GoogleSignInGateway {
  fun isConfigured(): Boolean
  suspend fun signIn(activityContext: Context): GoogleSignInOutcome
  suspend fun signOut(context: Context)
}

class CredentialManagerGoogleSignInGateway(
  private val webClientIdProvider: () -> String = { BuildConfig.GOOGLE_WEB_CLIENT_ID }
) : GoogleSignInGateway {

  override fun isConfigured(): Boolean {
    val value = webClientIdProvider().trim()
    return value.isNotBlank() && !value.equals("UNCONFIGURED", ignoreCase = true)
  }

  override suspend fun signIn(activityContext: Context): GoogleSignInOutcome {
    val clientId = webClientIdProvider().trim()
    if (clientId.isBlank() || clientId.equals("UNCONFIGURED", ignoreCase = true)) {
      return GoogleSignInOutcome.Failure(
        message = "Google Sign-In client ID (GOOGLE_WEB_CLIENT_ID) is not configured for this build.",
        isConfigurationMissing = true
      )
    }
    return try {
      val credentialManager = CredentialManager.create(activityContext)
      val rawNonce = UUID.randomUUID().toString()
      val nonceDigest = MessageDigest.getInstance("SHA-256")
        .digest(rawNonce.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

      val signInWithGoogle = GetSignInWithGoogleOption.Builder(clientId)
        .setNonce(nonceDigest)
        .build()

      val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInWithGoogle)
        .build()

      val result = credentialManager.getCredential(
        context = activityContext,
        request = request
      )
      val googleCred = GoogleIdTokenCredential.createFrom(result.credential.data)
      val idToken = googleCred.idToken
      if (idToken.isBlank()) {
        GoogleSignInOutcome.Failure("Google account did not return an ID token.")
      } else {
        GoogleSignInOutcome.Success(
          idToken = idToken,
          email = googleCred.id,
          displayName = googleCred.displayName ?: googleCred.id
        )
      }
    } catch (_: GetCredentialCancellationException) {
      GoogleSignInOutcome.Cancelled
    } catch (_: NoCredentialException) {
      GoogleSignInOutcome.Failure("No Google account available on this device. Add a Google account or check Play Services.")
    } catch (e: Exception) {
      GoogleSignInOutcome.Failure(e.message ?: "Google Sign-In failed")
    }
  }

  override suspend fun signOut(context: Context) {
    runCatching {
      CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
    }
  }
}
