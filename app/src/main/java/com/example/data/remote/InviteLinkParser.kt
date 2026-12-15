package com.example.data.remote

import android.net.Uri
import com.example.BuildConfig

data class ParsedInviteLink(
  val rawInput: String,
  val inviteToken: String
)

/**
 * Parses owner-issued Waiter invite links in the exact format:
 *   https://<configured-invite-host>/staff/join/waiter#<64-char-lowercase-hex-token>
 *
 * Security checks:
 * - Requires HTTPS scheme
 * - Verifies exact match against configured invite host (`RESTRO_APP_LINK_HOST`)
 * - Verifies exact Waiter path (`/staff/join/waiter`) so kitchen/owner/arbitrary paths are rejected
 * - Rejects unexpected query parameters
 * - Requires a strict 64-character lowercase hexadecimal token in the URL fragment (`#<token>`)
 */
object InviteLinkParser {
  const val WAITER_INVITE_PATH = "/staff/join/waiter"
  val HEX_64_TOKEN_REGEX = Regex("^[0-9a-f]{64}$")

  fun isValidInviteToken(token: String?): Boolean {
    if (token.isNullOrEmpty()) return false
    return HEX_64_TOKEN_REGEX.matches(token)
  }

  fun normalizeConfiguredHost(rawHostOrOrigin: String?): String? {
    val clean = rawHostOrOrigin?.trim()?.takeIf {
      it.isNotEmpty() &&
        !it.equals("UNCONFIGURED", ignoreCase = true) &&
        !it.equals("unconfigured.invalid", ignoreCase = true)
    } ?: return null
    val parsedHost = if (clean.contains("://")) {
      runCatching { Uri.parse(clean).host }.getOrNull()
    } else {
      clean.substringBefore("/").substringBefore("?").substringBefore("#")
    }
    return parsedHost?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
  }

  fun parse(
    rawUrl: String?,
    configuredHost: String = BuildConfig.RESTRO_APP_LINK_HOST
  ): ParsedInviteLink? {
    val trimmed = rawUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val expectedHost = normalizeConfiguredHost(configuredHost) ?: return null
    val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null

    if (!uri.scheme.equals("https", ignoreCase = true)) return null
    val linkHost = uri.host?.trim()?.lowercase() ?: return null
    if (linkHost != expectedHost) return null
    if (uri.port != -1) return null
    if (uri.userInfo != null) return null
    if (!uri.encodedQuery.isNullOrEmpty()) return null
    if (uri.path != WAITER_INVITE_PATH) return null

    // Reject trailing whitespace or multiple `#` delimiters
    val hashCount = trimmed.count { it == '#' }
    if (hashCount != 1) return null

    val rawFragment = uri.encodedFragment ?: return null
    if (!HEX_64_TOKEN_REGEX.matches(rawFragment)) return null
    val decodedToken = Uri.decode(rawFragment)
    if (!HEX_64_TOKEN_REGEX.matches(decodedToken)) return null

    return ParsedInviteLink(
      rawInput = trimmed,
      inviteToken = decodedToken
    )
  }
}
