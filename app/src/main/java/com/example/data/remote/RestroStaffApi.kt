package com.example.data.remote

import com.example.data.model.AlertType
import com.example.data.model.BillSplitPart
import com.example.data.model.CourseType
import com.example.data.model.DishItemStatus
import com.example.data.model.KitchenStation
import com.example.data.model.StaffRole
import com.example.data.model.TableStatus
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

enum class InviteFailureReason {
  GENERIC_REJECTED,
  REJECTED
}

sealed class RestroApiException(message: String) : Exception(message) {
  class NotConfigured(message: String) : RestroApiException(message)
  class Unauthenticated(message: String) : RestroApiException(message)
  class Forbidden(message: String, val code: String = "FORBIDDEN") : RestroApiException(message)
  class InviteRejected(message: String, val reason: InviteFailureReason = InviteFailureReason.GENERIC_REJECTED) : RestroApiException(message)
  class Conflict(message: String) : RestroApiException(message)
  class NotFound(message: String) : RestroApiException(message)
  class RateLimited(val retryAfterMillis: Long?, message: String) : RestroApiException(message)
  class TransientNetwork(message: String, val isTimeout: Boolean = false) : RestroApiException(message)
  class UnsupportedByBackend(message: String) : RestroApiException(message)
  class BadResponse(message: String) : RestroApiException(message)
}

data class RemoteRestaurantDto(
  val id: String,
  val name: String,
  val slug: String,
  val customerWebDomain: String,
  val checkoutApprovalEnabled: Boolean,
  val gstEnabled: Boolean = true,
  val serviceChargeEnabled: Boolean = false,
  val serviceChargeBps: Int = 0,
  val supportedActions: Set<String> = emptySet(),
  val payLaterSecret: String = ""
)

data class RemoteMembershipDto(
  val id: String,
  val restaurantId: String,
  val staffId: String,
  val role: StaffRole,
  val isActive: Boolean,
  val canManageStock: Boolean = false,
  val canCancelCooked: Boolean = false,
  val canRotateQrToken: Boolean = false
)

data class StaffSessionResponse(
  val staffId: String,
  val email: String,
  val name: String,
  val sessionToken: String,
  val expiresAtMillis: Long,
  val activeRestaurantId: String?,
  val restaurants: List<RemoteRestaurantDto>,
  val memberships: List<RemoteMembershipDto>
)

data class InviteAcceptResponse(
  val restaurantId: String,
  val restaurantName: String,
  val restaurantSlug: String,
  val customerWebDomain: String,
  val role: StaffRole,
  val membershipActive: Boolean,
  val checkoutApprovalEnabled: Boolean,
  val gstEnabled: Boolean = true,
  val serviceChargeEnabled: Boolean = false,
  val serviceChargeBps: Int = 0,
  val canManageStock: Boolean = false,
  val canCancelCooked: Boolean = false,
  val canRotateQrToken: Boolean = false,
  val sessionToken: String? = null,
  val expiresAtMillis: Long? = null,
  val supportedActions: Set<String> = emptySet(),
  val payLaterSecret: String = ""
)

data class RemoteTableDto(
  val id: String,
  val tableNumber: Int,
  val section: String = "",
  val capacity: Int = 0,
  val guestCount: Int = 0,
  val status: TableStatus = TableStatus.EMPTY,
  val ownerWaiterId: String? = null,
  val ownerWaiterName: String? = null,
  val shape: String = "SQUARE",
  val posX: Float = -1f,
  val posY: Float = -1f,
  val runningTotalPaise: Long = 0L,
  val activeCourse: CourseType = CourseType.STARTER,
  val currentItemSummary: String = "",
  val seatedAtMillis: Long? = null,
  val updatedAtMillis: Long = System.currentTimeMillis(),
  val confirmedMenuPath: String? = null,
  val tableNumberLabel: String = tableNumber.toString(),
  val hasAuthoritativeStatus: Boolean = true
)

data class TablesResponse(
  val restaurantId: String,
  val restaurantName: String,
  val restaurantSlug: String,
  val customerWebDomain: String,
  val checkoutApprovalEnabled: Boolean,
  val gstEnabled: Boolean = true,
  val serviceChargeEnabled: Boolean = false,
  val serviceChargeBps: Int = 0,
  val tables: List<RemoteTableDto>,
  val supportedActions: Set<String> = emptySet(),
  val menuVersion: String? = null,
  val boardOrders: List<RemoteOrderLineDto>? = null,
  val boardQr: List<RemoteQrOrderDto>? = null,
  val boardAlerts: List<RemoteAlertDto>? = null,
)

data class RemoteMenuItemDto(
  val id: String,
  val name: String,
  val category: String,
  val station: KitchenStation,
  val course: CourseType,
  val pricePaise: Long,
  val gstBps: Int,
  val isVeg: Boolean,
  val isJain: Boolean,
  val isFavorite: Boolean,
  val isSoldOut: Boolean,
  val remainingQty: Int?,
  val returnAtLabel: String?,
  val allergens: String = "",
  val pairingHint: String = "",
  val imageUrl: String? = null,
  val thumbUrl: String? = null
)

data class RemoteMenuModifierDto(
  val id: String,
  val name: String,
  val pricePaise: Long,
  val isSoldOut: Boolean,
  val groupName: String
)

data class RemoteMenuResponse(
  val restaurantId: String,
  val items: List<RemoteMenuItemDto>,
  val modifiers: List<RemoteMenuModifierDto>
)

data class RemoteOrderLineDto(
  val id: String,
  val tableId: String,
  val menuItemId: String,
  val itemName: String,
  val station: KitchenStation,
  val course: CourseType,
  val seatNumber: Int,
  val quantity: Int,
  val unitPricePaise: Long,
  val gstBps: Int,
  val modifiersSummary: String,
  val notes: String,
  val status: DishItemStatus,
  val createdAtMillis: Long,
  val firedAtMillis: Long?,
  val readyAtMillis: Long?,
  val servedAtMillis: Long?
)

data class RemoteOrderDraftDto(
  val menuItemId: String,
  val quantity: Int,
  val seatNumber: Int,
  val course: CourseType,
  val notes: String,
  val modifiers: List<String> = emptyList(),
  val holdCourse: Boolean = false
)

data class RemoteQrOrderDto(
  val id: String,
  val tableId: String,
  val guestLabel: String,
  val itemsSummary: String,
  val serializedItems: String,
  val totalAmountPaise: Long,
  val notes: String,
  val status: String,
  val receivedAtMillis: Long
)

data class RemoteAlertDto(
  val id: String,
  val tableId: String,
  val type: AlertType,
  val message: String,
  val assignedWaiterName: String?,
  val escalatedTo: String?,
  val isAcknowledged: Boolean,
  val isResolved: Boolean,
  val createdAtMillis: Long
)

data class RemoteBillQuoteDto(
  val restaurantId: String,
  val tableId: String,
  val subtotalPaise: Long,
  val gstPaise: Long,
  val serviceChargePaise: Long,
  val voluntaryTipPaise: Long,
  val totalBeforeTipPaise: Long,
  val totalWithTipPaise: Long,
  val splitMode: String,
  val splitParts: List<BillSplitPart>
)

data class RemoteSettlementDto(
  val id: String,
  val tableId: String,
  val splitSummary: String,
  val subtotalPaise: Long,
  val gstPaise: Long,
  val serviceChargePaise: Long,
  val voluntaryTipPaise: Long,
  val totalPaidPaise: Long,
  val paymentMethod: String,
  val settledAtMillis: Long
)

data class RemoteCancellationDto(
  val id: String,
  val tableId: String,
  val itemName: String,
  val quantity: Int,
  val wastageCostPaise: Long,
  val reason: String,
  val approvedBy: String,
  val cancelledAtMillis: Long
)

data class RemoteReportsResponse(
  val restaurantId: String,
  val settlements: List<RemoteSettlementDto>,
  val cancellations: List<RemoteCancellationDto>
)

interface RestroStaffApi {
  fun isConfigured(): Boolean

  suspend fun createStaffSession(
    googleIdToken: String,
    deviceKeyId: String? = null,
    publicKeyBase64: String? = null
  ): Result<StaffSessionResponse>

  suspend fun enrollDeviceKey(
    sessionToken: String,
    restaurantId: String,
    deviceKeyId: String,
    publicKeyBase64: String
  ): Result<Unit>

  suspend fun acceptPrivateInvite(
    sessionToken: String?,
    googleIdToken: String?,
    inviteToken: String,
    requestedRole: String = "waiter",
    deviceKeyId: String? = null,
    publicKeyBase64: String? = null
  ): Result<InviteAcceptResponse>

  suspend fun fetchMemberships(sessionToken: String): Result<Pair<List<RemoteRestaurantDto>, List<RemoteMembershipDto>>>

  suspend fun fetchAuthorizedTables(sessionToken: String, restaurantId: String): Result<TablesResponse>

  suspend fun submitTableAction(
    sessionToken: String,
    restaurantId: String,
    tableId: String,
    action: String,
    idempotencyKey: String,
    payloadJson: JSONObject = JSONObject()
  ): Result<TablesResponse?>

  suspend fun fetchMenu(sessionToken: String, restaurantId: String): Result<RemoteMenuResponse>

  suspend fun updateMenuItemStock(
    sessionToken: String,
    restaurantId: String,
    itemId: String,
    isSoldOut: Boolean,
    remainingQty: Int?,
    returnAtLabel: String?
  ): Result<Unit>

  suspend fun updateModifierStock(
    sessionToken: String,
    restaurantId: String,
    modifierId: String,
    isSoldOut: Boolean
  ): Result<Unit>

  suspend fun restoreAllSoldOutMenu(sessionToken: String, restaurantId: String): Result<Unit>

  suspend fun fetchOrders(sessionToken: String, restaurantId: String): Result<List<RemoteOrderLineDto>>

  suspend fun submitOrder(
    sessionToken: String,
    restaurantId: String,
    tableId: String,
    guestCount: Int,
    holdOnSubmit: Boolean,
    items: List<RemoteOrderDraftDto>,
    idempotencyKey: String
  ): Result<Unit>

  suspend fun fireCourse(
    sessionToken: String,
    restaurantId: String,
    tableId: String,
    course: CourseType
  ): Result<Int>

  suspend fun updateOrderItemStatus(
    sessionToken: String,
    restaurantId: String,
    lineId: String,
    status: DishItemStatus
  ): Result<Unit>

  suspend fun cancelOrderItem(
    sessionToken: String,
    restaurantId: String,
    lineId: String,
    reason: String,
    idempotencyKey: String
  ): Result<Long>

  suspend fun fetchQrInbox(sessionToken: String, restaurantId: String): Result<List<RemoteQrOrderDto>>

  suspend fun approveQrOrder(
    sessionToken: String,
    restaurantId: String,
    qrOrderId: String,
    editedNotes: String?,
    idempotencyKey: String
  ): Result<Unit>

  suspend fun rejectQrOrder(
    sessionToken: String,
    restaurantId: String,
    qrOrderId: String
  ): Result<Unit>

  suspend fun fetchAlerts(sessionToken: String, restaurantId: String): Result<List<RemoteAlertDto>>

  suspend fun ackAlert(sessionToken: String, restaurantId: String, alertId: String): Result<Unit>

  suspend fun resolveAlert(sessionToken: String, restaurantId: String, alertId: String): Result<Unit>

  suspend fun quoteBill(
    sessionToken: String,
    restaurantId: String,
    tableId: String,
    splitMode: String,
    splitCount: Int,
    voluntaryTipPaise: Long
  ): Result<RemoteBillQuoteDto>

  suspend fun settleBill(
    sessionToken: String,
    restaurantId: String,
    tableId: String,
    splitMode: String,
    splitParts: List<BillSplitPart>,
    voluntaryTipPaise: Long,
    paymentMethod: String,
    idempotencyKey: String
  ): Result<RemoteSettlementDto>

  suspend fun fetchReports(sessionToken: String, restaurantId: String): Result<RemoteReportsResponse>
}

class HttpRestroStaffApi(
  private val baseUrlProvider: () -> String,
  private val defaultCustomerOriginProvider: () -> String,
  private val client: OkHttpClient = defaultOkHttpClient()
) : RestroStaffApi {

  companion object {
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
      .connectTimeout(10, TimeUnit.SECONDS)
      .readTimeout(15, TimeUnit.SECONDS)
      .writeTimeout(15, TimeUnit.SECONDS)
      .retryOnConnectionFailure(false)
      .build()

    fun humanizeRestaurantSlug(slug: String): String {
      return slug.split('-', '_')
        .filter { it.isNotBlank() }
        .joinToString(" ") { part ->
          part.replaceFirstChar { ch -> ch.titlecase(Locale.ROOT) }
        }
        .ifBlank { slug }
    }

    fun validateAndNormalizeBrowsePath(
      rawPath: String?,
      restaurantSlug: String,
      allowedCustomerOrigin: String? = null
    ): String? {
      val clean = rawPath?.trim()?.takeIf { it.isNotEmpty() } ?: return null
      if (clean.startsWith("//") || clean.any { it.isWhitespace() }) return null

      val expectedPrefix = "/browse/$restaurantSlug"
      val normalized: String = if (clean.startsWith("/")) {
        clean
      } else {
        // Only permit absolute URLs if their origin matches the configured customer web origin
        val expectedOrigin = allowedCustomerOrigin?.trim()?.trimEnd('/')
          ?.takeIf { it.startsWith("https://") }
          ?: return null
        val uri = runCatching { URI(clean) }.getOrNull() ?: return null
        val originUri = runCatching { URI(expectedOrigin) }.getOrNull() ?: return null
        if (!uri.scheme.equals(originUri.scheme, ignoreCase = true)) return null
        if (!uri.host.equals(originUri.host, ignoreCase = true)) return null
        val p = uri.rawPath ?: return null
        val f = uri.rawFragment ?: return null
        "$p#$f"
      }

      val hashIdx = normalized.indexOf('#')
      if (hashIdx <= 0) return null
      val pathOnly = normalized.substring(0, hashIdx)
      val fragOnly = normalized.substring(hashIdx + 1)
      if (pathOnly != expectedPrefix) return null
      if (!fragOnly.startsWith("t=")) return null
      val opaqueToken = fragOnly.removePrefix("t=")
      if (opaqueToken.isBlank() || opaqueToken.contains('#') || opaqueToken.any { it.isWhitespace() }) {
        return null
      }
      return "$expectedPrefix#t=$opaqueToken"
    }

    internal fun parseRetryAfterMillis(headerValue: String?, nowMillis: Long = System.currentTimeMillis()): Long? {
      val raw = headerValue?.trim()?.takeIf { it.isNotEmpty() } ?: return null
      raw.toLongOrNull()?.let { seconds ->
        return (seconds.coerceIn(1L, 300L)) * 1_000L
      }
      return runCatching {
        val fmt = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z", Locale.US).apply {
          timeZone = TimeZone.getTimeZone("GMT")
        }
        val date = fmt.parse(raw) ?: return null
        (date.time - nowMillis).coerceIn(1_000L, 300_000L)
      }.getOrNull()
    }

    fun resolveVerifiedCustomerMenuUrl(
      rawPathOrUrl: String?,
      expectedSlug: String,
      customerOrigin: String
    ): String? {
      val cleanOrigin = customerOrigin.trim().trimEnd('/')
      if (!cleanOrigin.startsWith("https://")) return null
      val validatedPath = validateAndNormalizeBrowsePath(
        rawPath = rawPathOrUrl,
        restaurantSlug = expectedSlug,
        allowedCustomerOrigin = cleanOrigin
      ) ?: return null
      return "$cleanOrigin$validatedPath"
    }

    internal fun parseExpiresAtMillis(json: JSONObject, key: String = "expiresAt"): Long {
      if (!json.has(key) || json.isNull(key)) return -1L
      val raw = json.opt(key) ?: return -1L
      when (raw) {
        is Number -> {
          val v = raw.toLong()
          return if (v > 0L) v else -1L
        }
        is String -> {
          val s = raw.trim()
          if (s.isEmpty()) return -1L
          s.toLongOrNull()?.let { num -> return if (num > 0L) num else -1L }
          // ISO-8601 UTC / Offset parsing
          runCatching {
            val tz = TimeZone.getTimeZone("UTC")
            val patterns = listOf(
              "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
              "yyyy-MM-dd'T'HH:mm:ss'Z'",
              "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
              "yyyy-MM-dd'T'HH:mm:ssZ"
            )
            // Normalize +05:30 -> +0530 for SimpleDateFormat compatibility across JVM/Android
            val normalizedIso = s.replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2")
            for (pattern in patterns) {
              val fmt = SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                timeZone = tz
              }
              val parsed = runCatching { fmt.parse(normalizedIso) }.getOrNull()
              if (parsed != null && parsed.time > 0L) return parsed.time
            }
          }
          return -1L
        }
        else -> return -1L
      }
    }
  }

  private fun normalizedBaseUrl(): String = baseUrlProvider().trim().trimEnd('/')

  override fun isConfigured(): Boolean {
    val base = normalizedBaseUrl()
    return base.startsWith("https://") || base.startsWith("http://127.0.0.1") || base.startsWith("http://localhost")
  }

  private fun ensureConfigured(): Result<String> {
    val base = normalizedBaseUrl()
    return if (isConfigured()) Result.success(base)
    else Result.failure(RestroApiException.NotConfigured("Restro API base URL is not configured"))
  }

  /**
   * Authoritative 2fd987f contract:
   * POST /api/staff/session
   * Body strictly: { "idToken": "<Google ID token>" }
   * Response: { "token": "...", "expiresAt": 1790000000000, "memberships": [{ "restaurant": "slug", "role": "waiter" }] }
   */
  override suspend fun createStaffSession(
    googleIdToken: String,
    deviceKeyId: String?,
    publicKeyBase64: String?
  ): Result<StaffSessionResponse> = withContext(Dispatchers.IO) {
    val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
    val bodyObj = JSONObject().put("idToken", googleIdToken)
    val req = Request.Builder()
      .url("$base/api/staff/session")
      .post(bodyObj.toString().toRequestBody(JSON_MEDIA))
      .build()

    executeJson(req) { json ->
      val sessionToken = json.optString("token").trim()
      if (sessionToken.isBlank()) {
        throw RestroApiException.BadResponse("Missing required 'token' in /api/staff/session response")
      }
      val expiresAt = parseExpiresAtMillis(json, "expiresAt")
      if (expiresAt <= 0L) {
        throw RestroApiException.BadResponse("Missing or invalid 'expiresAt' in /api/staff/session response")
      }
      val staffObj = json.optJSONObject("staff")
      val staffId = staffObj?.optString("id").orEmpty()
      val email = staffObj?.optString("email").orEmpty()
      val name = staffObj?.optString("name").orEmpty().ifBlank { email }
      val restaurants = parseRestaurants(json.optJSONArray("restaurants"))
      val memberships = parseMemberships(json.optJSONArray("memberships"), staffId)
      StaffSessionResponse(
        staffId = staffId,
        email = email,
        name = name,
        sessionToken = sessionToken,
        expiresAtMillis = expiresAt,
        activeRestaurantId = json.optString("activeRestaurantId").takeIf { it.isNotBlank() },
        restaurants = restaurants,
        memberships = memberships
      )
    }
  }

  override suspend fun enrollDeviceKey(
    sessionToken: String,
    restaurantId: String,
    deviceKeyId: String,
    publicKeyBase64: String
  ): Result<Unit> = withContext(Dispatchers.IO) {
    val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
    val body = JSONObject().apply {
      put("restaurantId", restaurantId)
      put("deviceKeyId", deviceKeyId)
      put("publicKeyBase64", publicKeyBase64)
    }
    val req = Request.Builder()
      .url("$base/api/staff/device-keys")
      .header("Authorization", "Bearer $sessionToken")
      .post(body.toString().toRequestBody(JSON_MEDIA))
      .build()
    executeJson(req, allowNotImplementedAsUnsupported = true) { Unit }
  }

  /**
   * Authoritative 2fd987f contract:
   * POST /api/staff/invites/accept
   * Authorization: Bearer <staff-session-token>
   * Body strictly: { "token": "<64-char hex invite token>", "role": "waiter" }
   * Response: { "membership": { "restaurant": "delhi-spice", "role": "waiter" } }
   */
  override suspend fun acceptPrivateInvite(
    sessionToken: String?,
    googleIdToken: String?,
    inviteToken: String,
    requestedRole: String,
    deviceKeyId: String?,
    publicKeyBase64: String?
  ): Result<InviteAcceptResponse> = withContext(Dispatchers.IO) {
    val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
    val bearer = sessionToken?.trim()?.takeIf { it.isNotEmpty() }
      ?: return@withContext Result.failure(RestroApiException.Unauthenticated("Staff session required before accepting an invite."))

    val bodyObj = JSONObject().apply {
      put("token", inviteToken)
      put("role", "waiter")
    }
    val req = Request.Builder()
      .url("$base/api/staff/invites/accept")
      .header("Authorization", "Bearer $bearer")
      .post(bodyObj.toString().toRequestBody(JSON_MEDIA))
      .build()

    executeJson(req, isInviteEndpoint = true) { json ->
      val memObj = json.optJSONObject("membership")
        ?: throw RestroApiException.BadResponse("Missing 'membership' in /api/staff/invites/accept response")
      val restObj = json.optJSONObject("restaurant")
      val restaurantSlug = memObj.optString("restaurant").trim()
        .ifBlank { restObj?.optString("slug").orEmpty().trim() }
        .ifBlank { restObj?.optString("id").orEmpty().trim() }
      if (restaurantSlug.isBlank()) {
        throw RestroApiException.BadResponse("Missing 'membership.restaurant' in invite acceptance response")
      }
      val roleRaw = memObj.optString("role", "")
      val role = parseStaffRole(roleRaw)
      if (role != StaffRole.WAITER) {
        throw RestroApiException.InviteRejected(
          message = "This invitation is not authorized for the Waiter app.",
          reason = InviteFailureReason.GENERIC_REJECTED
        )
      }
      val restaurantId = restObj?.optString("id")?.trim()?.takeIf { it.isNotEmpty() } ?: restaurantSlug
      val restaurantName = restObj?.optString("name")?.trim()?.takeIf { it.isNotEmpty() }
        ?: humanizeRestaurantSlug(restaurantSlug)
      val customerWebDomain = restObj?.optString("customerWebDomain")?.trim()?.takeIf { it.isNotEmpty() }
        ?: defaultCustomerOriginProvider()
      val active = if (memObj.has("active") || memObj.has("isActive")) {
        memObj.optBoolean("active", memObj.optBoolean("isActive", true))
      } else true
      val checkoutApproval = restObj?.optBoolean("checkoutApprovalEnabled", false) ?: false

      InviteAcceptResponse(
        restaurantId = restaurantId,
        restaurantName = restaurantName,
        restaurantSlug = restaurantSlug,
        customerWebDomain = customerWebDomain,
        role = role,
        membershipActive = active,
        checkoutApprovalEnabled = checkoutApproval,
        payLaterSecret = restObj?.optString("payLaterSecret").orEmpty(),
        gstEnabled = restObj?.optBoolean("gstEnabled", true) ?: true,
        serviceChargeEnabled = restObj?.optBoolean("serviceChargeEnabled", false) ?: false,
        serviceChargeBps = restObj?.optInt("serviceChargeBps", 0) ?: 0,
        canManageStock = memObj.optBoolean("canManageStock", false),
        canCancelCooked = memObj.optBoolean("canCancelCooked", false),
        canRotateQrToken = false,
        sessionToken = json.optString("token").takeIf { it.isNotBlank() },
        expiresAtMillis = parseExpiresAtMillis(json, "expiresAt").takeIf { it > 0L },
        supportedActions = parseSupportedActions(
          restObj?.optJSONArray("supportedActions") ?: json.optJSONArray("supportedActions")
        )
      )
    }
  }

  /**
   * Authoritative 2fd987f contract:
   * GET /api/staff/memberships
   * Response: { "memberships": [ { "restaurant": "delhi-spice", "role": "waiter" } ] }
   */
  override suspend fun fetchMemberships(
    sessionToken: String
  ): Result<Pair<List<RemoteRestaurantDto>, List<RemoteMembershipDto>>> = withContext(Dispatchers.IO) {
    val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
    val req = Request.Builder()
      .url("$base/api/staff/memberships")
      .header("Authorization", "Bearer $sessionToken")
      .get()
      .build()

    executeJson(req) { json ->
      if (!json.has("memberships") || json.optJSONArray("memberships") == null) {
        throw RestroApiException.BadResponse("Missing 'memberships' array in /api/staff/memberships response")
      }
      val restaurants = parseRestaurants(json.optJSONArray("restaurants"))
      val memberships = parseMemberships(json.optJSONArray("memberships"), json.optString("staffId"))
      restaurants to memberships
    }
  }

  /**
   * Authoritative 2fd987f contract:
   * GET /api/staff/{restaurant}/tables
   * Response: { "tables": [ { "id": "tbl_01", "number": "10", "qrPath": "/browse/delhi-spice#t=..." } ], "checkoutApprovalEnabled": false }
   */
  override suspend fun fetchAuthorizedTables(
    sessionToken: String,
    restaurantId: String
  ): Result<TablesResponse> = withContext(Dispatchers.IO) {
    val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
    val req = Request.Builder()
      .url("$base/api/staff/$restaurantId/tables")
      .header("X-Restro-Workspace", "1")
      .header("Authorization", "Bearer $sessionToken")
      .get()
      .build()

    executeJson(req) { json -> parseTablesResponse(json, restaurantId) }
  }

  override suspend fun submitTableAction(
    sessionToken: String,
    restaurantId: String,
    tableId: String,
    action: String,
    idempotencyKey: String,
    payloadJson: JSONObject
  ): Result<TablesResponse?> = withContext(Dispatchers.IO) {
    val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
    val body = JSONObject(payloadJson.toString()).apply {
      put("action", action)
      put("idempotencyKey", idempotencyKey)
    }
    val req = Request.Builder()
      .url("$base/api/staff/$restaurantId/tables/$tableId/actions")
      .header("Authorization", "Bearer $sessionToken")
      .header("Idempotency-Key", idempotencyKey)
      .post(body.toString().toRequestBody(JSON_MEDIA))
      .build()

    executeJson(req, allowNotImplementedAsUnsupported = true) { json ->
      if (json.has("tables")) parseTablesResponse(json, restaurantId) else null
    }
  }

  override suspend fun fetchMenu(sessionToken: String, restaurantId: String): Result<RemoteMenuResponse> =
    withContext(Dispatchers.IO) {
      val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
      val req = Request.Builder()
        .url("$base/api/staff/$restaurantId/menu")
        .header("Authorization", "Bearer $sessionToken")
        .get()
        .build()

      executeJson(req, allowNotImplementedAsUnsupported = true) { json ->
        if (json.optString("restaurantId",restaurantId) != restaurantId) throw RestroApiException.BadResponse("Restaurant mismatch")
        val itemsArr = json.optJSONArray("items") ?: throw RestroApiException.BadResponse("Missing items")
        val items = buildList {
          for (i in 0 until itemsArr.length()) {
            val o = itemsArr.optJSONObject(i) ?: continue
            val category = o.optString("category", "Mains")
            val station = parseStation(o.optString("station"))
            val course = parseCourseFromCategoryOrField(o.optString("course"), category, station)
            add(
              RemoteMenuItemDto(
                id = o.optString("id"),
                name = o.optString("name"),
                category = category,
                station = station,
                course = course,
                pricePaise = o.optLong("pricePaise", 0L),
                gstBps = o.optInt("gstBps", 500),
                isVeg = o.optBoolean("isVeg", true),
                isJain = o.optBoolean("isJain", false),
                isFavorite = o.optBoolean("isFavorite", false),
                isSoldOut = o.optBoolean("isSoldOut", false),
                remainingQty = if (o.isNull("remainingQty") || !o.has("remainingQty")) null else o.optInt("remainingQty"),
                returnAtLabel = o.optString("returnAtLabel").takeIf { it.isNotBlank() && it != "null" },
                allergens = o.optString("allergens"),
                pairingHint = o.optString("pairingHint"),
                imageUrl = o.optString("imageUrl").takeIf { it.isNotBlank() && it != "null" },
                thumbUrl = o.optString("thumbUrl").takeIf { it.isNotBlank() && it != "null" }
              )
            )
          }
        }
        val modsArr = json.optJSONArray("modifiers") ?: JSONArray()
        val mods = buildList {
          for (i in 0 until modsArr.length()) {
            val o = modsArr.optJSONObject(i) ?: continue
            add(
              RemoteMenuModifierDto(
                id = o.optString("id"),
                name = o.optString("name"),
                pricePaise = o.optLong("pricePaise", 0L),
                isSoldOut = o.optBoolean("isSoldOut", false),
                groupName = o.optString("groupName", "Add-ons")
              )
            )
          }
        }
        RemoteMenuResponse(restaurantId = json.optString("restaurantId", restaurantId), items = items, modifiers = mods)
      }
    }

  override suspend fun updateMenuItemStock(
    sessionToken: String,
    restaurantId: String,
    itemId: String,
    isSoldOut: Boolean,
    remainingQty: Int?,
    returnAtLabel: String?
  ): Result<Unit> = withContext(Dispatchers.IO) {
    val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
    val body = JSONObject().apply {
      put("isSoldOut", isSoldOut)
      if (remainingQty != null) put("remainingQty", remainingQty) else put("remainingQty", JSONObject.NULL)
      if (!returnAtLabel.isNullOrBlank()) put("returnAtLabel", returnAtLabel) else put("returnAtLabel", JSONObject.NULL)
    }
    val req = Request.Builder()
      .url("$base/api/staff/$restaurantId/menu/$itemId/stock")
      .header("Authorization", "Bearer $sessionToken")
      .patch(body.toString().toRequestBody(JSON_MEDIA))
      .build()
    executeJson(req, allowNotImplementedAsUnsupported = true) { Unit }
  }

  override suspend fun updateModifierStock(
    sessionToken: String,
    restaurantId: String,
    modifierId: String,
    isSoldOut: Boolean
  ): Result<Unit> = withContext(Dispatchers.IO) {
    val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
    val body = JSONObject().put("isSoldOut", isSoldOut)
    val req = Request.Builder()
      .url("$base/api/staff/$restaurantId/menu/modifiers/$modifierId/stock")
      .header("Authorization", "Bearer $sessionToken")
      .patch(body.toString().toRequestBody(JSON_MEDIA))
      .build()
    executeJson(req, allowNotImplementedAsUnsupported = true) { Unit }
  }

  override suspend fun restoreAllSoldOutMenu(sessionToken: String, restaurantId: String): Result<Unit> =
    withContext(Dispatchers.IO) {
      val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
      val req = Request.Builder()
        .url("$base/api/staff/$restaurantId/menu/restore-all")
        .header("Authorization", "Bearer $sessionToken")
        .post("{}".toRequestBody(JSON_MEDIA))
        .build()
      executeJson(req, allowNotImplementedAsUnsupported = true) { Unit }
    }

  override suspend fun fetchOrders(sessionToken: String, restaurantId: String): Result<List<RemoteOrderLineDto>> =
    withContext(Dispatchers.IO) {
      val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
      val req = Request.Builder()
        .url("$base/api/staff/$restaurantId/orders")
        .header("Authorization", "Bearer $sessionToken")
        .get()
        .build()

      executeJson(req, allowNotImplementedAsUnsupported = true) { json ->
        parseOrders(json)
      }
    }

  override suspend fun submitOrder(
    sessionToken: String,
    restaurantId: String,
    tableId: String,
    guestCount: Int,
    holdOnSubmit: Boolean,
    items: List<RemoteOrderDraftDto>,
    idempotencyKey: String
  ): Result<Unit> = withContext(Dispatchers.IO) {
    val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
    val arr = JSONArray()
    items.forEach { d ->
      arr.put(
        JSONObject().apply {
          put("menuItemId", d.menuItemId)
          put("quantity", d.quantity)
          put("seatNumber", d.seatNumber)
          put("course", d.course.name)
          put("notes", d.notes)
          put("modifiers", JSONArray(d.modifiers))
          put("holdCourse", d.holdCourse || holdOnSubmit)
        }
      )
    }
    val body = JSONObject().apply {
      put("guestCount", guestCount)
      put("holdOnSubmit", holdOnSubmit)
      put("items", arr)
    }
    val req = Request.Builder()
      .url("$base/api/staff/$restaurantId/tables/$tableId/orders")
      .header("Authorization", "Bearer $sessionToken")
      .header("Idempotency-Key", idempotencyKey)
      .post(body.toString().toRequestBody(JSON_MEDIA))
      .build()
    executeJson(req, allowNotImplementedAsUnsupported = true) { Unit }
  }

  override suspend fun fireCourse(
    sessionToken: String,
    restaurantId: String,
    tableId: String,
    course: CourseType
  ): Result<Int> = withContext(Dispatchers.IO) {
    val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
    val body = JSONObject().put("course", course.name)
    val req = Request.Builder()
      .url("$base/api/staff/$restaurantId/tables/$tableId/orders/fire-course")
      .header("Authorization", "Bearer $sessionToken")
      .post(body.toString().toRequestBody(JSON_MEDIA))
      .build()
    executeJson(req, allowNotImplementedAsUnsupported = true) { json -> json.optInt("firedCount", 0) }
  }

  override suspend fun updateOrderItemStatus(
    sessionToken: String,
    restaurantId: String,
    lineId: String,
    status: DishItemStatus
  ): Result<Unit> = withContext(Dispatchers.IO) {
    val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
    val body = JSONObject().put("status", status.name)
    val req = Request.Builder()
      .url("$base/api/staff/$restaurantId/orders/items/$lineId/status")
      .header("Authorization", "Bearer $sessionToken")
      .patch(body.toString().toRequestBody(JSON_MEDIA))
      .build()
    executeJson(req, allowNotImplementedAsUnsupported = true) { Unit }
  }

  override suspend fun cancelOrderItem(
    sessionToken: String,
    restaurantId: String,
    lineId: String,
    reason: String,
    idempotencyKey: String
  ): Result<Long> = withContext(Dispatchers.IO) {
    val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
    val body = JSONObject().put("reason", reason)
    val req = Request.Builder()
      .url("$base/api/staff/$restaurantId/orders/items/$lineId/cancel")
      .header("Authorization", "Bearer $sessionToken")
      .header("Idempotency-Key", idempotencyKey)
      .post(body.toString().toRequestBody(JSON_MEDIA))
      .build()
    executeJson(req, allowNotImplementedAsUnsupported = true) { json -> json.optLong("wastageCostPaise", 0L) }
  }

  override suspend fun fetchQrInbox(sessionToken: String, restaurantId: String): Result<List<RemoteQrOrderDto>> =
    withContext(Dispatchers.IO) {
      val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
      val req = Request.Builder()
        .url("$base/api/staff/$restaurantId/qr-inbox")
        .header("Authorization", "Bearer $sessionToken")
        .get()
        .build()

      executeJson(req, allowNotImplementedAsUnsupported = true) { json ->
        parseQrOrders(json)
      }
    }

  override suspend fun approveQrOrder(
    sessionToken: String,
    restaurantId: String,
    qrOrderId: String,
    editedNotes: String?,
    idempotencyKey: String
  ): Result<Unit> = withContext(Dispatchers.IO) {
    val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
    val body = JSONObject().apply {
      if (editedNotes != null) put("editedNotes", editedNotes)
    }
    val req = Request.Builder()
      .url("$base/api/staff/$restaurantId/qr-inbox/$qrOrderId/approve")
      .header("Authorization", "Bearer $sessionToken")
      .header("Idempotency-Key", idempotencyKey)
      .post(body.toString().toRequestBody(JSON_MEDIA))
      .build()
    executeJson(req, allowNotImplementedAsUnsupported = true) { Unit }
  }

  override suspend fun rejectQrOrder(
    sessionToken: String,
    restaurantId: String,
    qrOrderId: String
  ): Result<Unit> = withContext(Dispatchers.IO) {
    val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
    val req = Request.Builder()
      .url("$base/api/staff/$restaurantId/qr-inbox/$qrOrderId/reject")
      .header("Authorization", "Bearer $sessionToken")
      .post("{}".toRequestBody(JSON_MEDIA))
      .build()
    executeJson(req, allowNotImplementedAsUnsupported = true) { Unit }
  }

  override suspend fun fetchAlerts(sessionToken: String, restaurantId: String): Result<List<RemoteAlertDto>> =
    withContext(Dispatchers.IO) {
      val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
      val req = Request.Builder()
        .url("$base/api/staff/$restaurantId/alerts")
        .header("Authorization", "Bearer $sessionToken")
        .get()
        .build()

      executeJson(req, allowNotImplementedAsUnsupported = true) { json ->
        parseAlerts(json)
      }
    }

  override suspend fun ackAlert(sessionToken: String, restaurantId: String, alertId: String): Result<Unit> =
    withContext(Dispatchers.IO) {
      val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
      val req = Request.Builder()
        .url("$base/api/staff/$restaurantId/alerts/$alertId/ack")
        .header("Authorization", "Bearer $sessionToken")
        .post("{}".toRequestBody(JSON_MEDIA))
        .build()
      executeJson(req, allowNotImplementedAsUnsupported = true) { Unit }
    }

  override suspend fun resolveAlert(sessionToken: String, restaurantId: String, alertId: String): Result<Unit> =
    withContext(Dispatchers.IO) {
      val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
      val req = Request.Builder()
        .url("$base/api/staff/$restaurantId/alerts/$alertId/resolve")
        .header("Authorization", "Bearer $sessionToken")
        .post("{}".toRequestBody(JSON_MEDIA))
        .build()
      executeJson(req, allowNotImplementedAsUnsupported = true) { Unit }
    }

  override suspend fun quoteBill(
    sessionToken: String,
    restaurantId: String,
    tableId: String,
    splitMode: String,
    splitCount: Int,
    voluntaryTipPaise: Long
  ): Result<RemoteBillQuoteDto> = withContext(Dispatchers.IO) {
    val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
    val body = JSONObject().apply {
      put("splitMode", splitMode)
      put("splitCount", splitCount)
      put("voluntaryTipPaise", voluntaryTipPaise)
    }
    val req = Request.Builder()
      .url("$base/api/staff/$restaurantId/tables/$tableId/bill/quote")
      .header("Authorization", "Bearer $sessionToken")
      .post(body.toString().toRequestBody(JSON_MEDIA))
      .build()

    executeJson(req, allowNotImplementedAsUnsupported = true) { json ->
      val partsArr = json.optJSONArray("splitParts") ?: JSONArray()
      val parts = buildList {
        for (i in 0 until partsArr.length()) {
          val p = partsArr.optJSONObject(i) ?: continue
          add(BillSplitPart(p.optString("label"), p.optLong("amountPaise", 0L)))
        }
      }
      RemoteBillQuoteDto(
        restaurantId = json.optString("restaurantId", restaurantId),
        tableId = json.optString("tableId", tableId),
        subtotalPaise = json.optLong("subtotalPaise", 0L),
        gstPaise = json.optLong("gstPaise", 0L),
        serviceChargePaise = json.optLong("serviceChargePaise", 0L),
        voluntaryTipPaise = json.optLong("voluntaryTipPaise", 0L),
        totalBeforeTipPaise = json.optLong("totalBeforeTipPaise", 0L),
        totalWithTipPaise = json.optLong("totalWithTipPaise", 0L),
        splitMode = json.optString("splitMode", splitMode),
        splitParts = parts
      )
    }
  }

  override suspend fun settleBill(
    sessionToken: String,
    restaurantId: String,
    tableId: String,
    splitMode: String,
    splitParts: List<BillSplitPart>,
    voluntaryTipPaise: Long,
    paymentMethod: String,
    idempotencyKey: String
  ): Result<RemoteSettlementDto> = Result.failure(
    RestroApiException.Forbidden(
      "Waiter role is not authorized to settle bills in Acropin Restro.",
      code = "WAITER_SETTLEMENT_FORBIDDEN"
    )
  )

  override suspend fun fetchReports(sessionToken: String, restaurantId: String): Result<RemoteReportsResponse> =
    withContext(Dispatchers.IO) {
      val base = ensureConfigured().getOrElse { return@withContext Result.failure(it) }
      val req = Request.Builder()
        .url("$base/api/staff/$restaurantId/reports")
        .header("Authorization", "Bearer $sessionToken")
        .get()
        .build()

      executeJson(req, allowNotImplementedAsUnsupported = true) { json ->
        val setArr = json.optJSONArray("settlements") ?: JSONArray()
        val settlements = buildList {
          for (i in 0 until setArr.length()) {
            val s = setArr.optJSONObject(i) ?: continue
            add(
              RemoteSettlementDto(
                id = s.optString("id"),
                tableId = s.optString("tableId"),
                splitSummary = s.optString("splitSummary"),
                subtotalPaise = s.optLong("subtotalPaise", 0L),
                gstPaise = s.optLong("gstPaise", 0L),
                serviceChargePaise = s.optLong("serviceChargePaise", 0L),
                voluntaryTipPaise = s.optLong("voluntaryTipPaise", 0L),
                totalPaidPaise = s.optLong("totalPaidPaise", 0L),
                paymentMethod = s.optString("paymentMethod", "UPI"),
                settledAtMillis = s.optLong("settledAtMillis", System.currentTimeMillis())
              )
            )
          }
        }
        val canArr = json.optJSONArray("cancellations") ?: JSONArray()
        val cancellations = buildList {
          for (i in 0 until canArr.length()) {
            val c = canArr.optJSONObject(i) ?: continue
            add(
              RemoteCancellationDto(
                id = c.optString("id"),
                tableId = c.optString("tableId"),
                itemName = c.optString("itemName"),
                quantity = c.optInt("quantity", 1),
                wastageCostPaise = c.optLong("wastageCostPaise", 0L),
                reason = c.optString("reason"),
                approvedBy = c.optString("approvedBy"),
                cancelledAtMillis = c.optLong("cancelledAtMillis", System.currentTimeMillis())
              )
            )
          }
        }
        RemoteReportsResponse(
          restaurantId = json.optString("restaurantId", restaurantId),
          settlements = settlements,
          cancellations = cancellations
        )
      }
    }

  private fun parseQrOrders(json: JSONObject): List<RemoteQrOrderDto> {
    val arr = json.optJSONArray("qrOrders") ?: throw RestroApiException.BadResponse("Missing qrOrders")
    return buildList {
          for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            add(
              RemoteQrOrderDto(
                id = o.optString("id"),
                tableId = o.optString("tableId"),
                guestLabel = o.optString("guestLabel", "Guest"),
                itemsSummary = o.optString("itemsSummary"),
                serializedItems = o.optString("itemsJson"),
                totalAmountPaise = o.optLong("totalAmountPaise", 0L),
                notes = o.optString("notes"),
                status = o.optString("status", "PENDING"),
                receivedAtMillis = o.optLong("receivedAtMillis", System.currentTimeMillis())
              )
            )
          }
        }
  }

  private fun parseOrders(json: JSONObject): List<RemoteOrderLineDto> {
        val arr = json.optJSONArray("orders") ?: throw RestroApiException.BadResponse("Invalid orders")
        return buildList {
          for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            add(
              RemoteOrderLineDto(
                id = o.optString("id"),
                tableId = o.optString("tableId"),
                menuItemId = o.optString("menuItemId"),
                itemName = o.optString("itemName"),
                station = parseStation(o.optString("station")),
                course = parseCourse(o.optString("course")),
                seatNumber = o.optInt("seatNumber", 1),
                quantity = o.optInt("quantity", 1),
                unitPricePaise = o.optLong("unitPricePaise", 0L),
                gstBps = o.optInt("gstBps", 500),
                modifiersSummary = o.optString("modifiersSummary"),
                notes = o.optString("notes"),
                status = parseDishStatus(o.optString("status")),
                createdAtMillis = o.optLong("createdAtMillis", System.currentTimeMillis()),
                firedAtMillis = if (o.isNull("firedAtMillis") || !o.has("firedAtMillis")) null else o.optLong("firedAtMillis"),
                readyAtMillis = if (o.isNull("readyAtMillis") || !o.has("readyAtMillis")) null else o.optLong("readyAtMillis"),
                servedAtMillis = if (o.isNull("servedAtMillis") || !o.has("servedAtMillis")) null else o.optLong("servedAtMillis")
              )
            )
          }
        }
  }

  private fun parseAlerts(json: JSONObject): List<RemoteAlertDto> {
        val arr = json.optJSONArray("alerts") ?: throw RestroApiException.BadResponse("Invalid alerts")
        return buildList {
          for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            add(
              RemoteAlertDto(
                id = o.optString("id"),
                tableId = o.optString("tableId"),
                type = parseAlertType(o.optString("type")),
                message = o.optString("message"),
                assignedWaiterName = o.optString("assignedWaiterName").takeIf { it.isNotBlank() && it != "null" },
                escalatedTo = o.optString("escalatedTo").takeIf { it.isNotBlank() && it != "null" },
                isAcknowledged = o.optBoolean("isAcknowledged", false),
                isResolved = o.optBoolean("isResolved", false),
                createdAtMillis = o.optLong("createdAtMillis", System.currentTimeMillis())
              )
            )
          }
        }
  }

  private fun parseTablesResponse(json: JSONObject, fallbackRestaurantId: String): TablesResponse {
    if (!json.has("tables") || json.optJSONArray("tables") == null) {
      throw RestroApiException.BadResponse("Missing 'tables' array in /api/staff/$fallbackRestaurantId/tables response")
    }
    val restObj = json.optJSONObject("restaurant")
    val restId = restObj?.optString("id")?.trim()?.takeIf { it.isNotEmpty() }
      ?: json.optString("restaurantId", fallbackRestaurantId).ifBlank { fallbackRestaurantId }
    val restSlug = restObj?.optString("slug")?.trim()?.takeIf { it.isNotEmpty() }
      ?: json.optString("restaurantSlug", restId).ifBlank { restId }
    if (restId != fallbackRestaurantId || restSlug != fallbackRestaurantId) throw RestroApiException.BadResponse("Restaurant mismatch")
    val restName = restObj?.optString("name")?.trim()?.takeIf { it.isNotEmpty() }
      ?: json.optString("restaurantName", "").trim().ifBlank { humanizeRestaurantSlug(restSlug) }
    val customerOrigin = restObj?.optString("customerWebDomain")?.trim()?.takeIf { it.isNotEmpty() }
      ?: json.optString("customerWebDomain").trim().takeIf { it.isNotEmpty() }
      ?: defaultCustomerOriginProvider()
    val checkoutApproval = json.optBoolean(
      "checkoutApprovalEnabled",
      restObj?.optBoolean("checkoutApprovalEnabled", false) ?: false
    )
    val gstEnabled = restObj?.optBoolean("gstEnabled", true) ?: json.optBoolean("gstEnabled", true)
    val scEnabled = restObj?.optBoolean("serviceChargeEnabled", false) ?: json.optBoolean("serviceChargeEnabled", false)
    val scBps = restObj?.optInt("serviceChargeBps", 0) ?: json.optInt("serviceChargeBps", 0)
    val arr = json.optJSONArray("tables") ?: JSONArray()
    val tables = buildList {
      for (i in 0 until arr.length()) {
        val t = arr.optJSONObject(i) ?: continue
        val tableId = t.optString("id").trim().ifBlank { t.optString("tableId").trim() }
        val numberRaw = t.opt("number")
          ?.takeIf { it != JSONObject.NULL }
          ?.toString()
          ?.trim()
          ?.takeIf { it.isNotEmpty() }
          ?: t.opt("tableNumber")
            ?.takeIf { it != JSONObject.NULL }
            ?.toString()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
          ?: ""
        if (tableId.isBlank() || numberRaw.isBlank()) {
          throw RestroApiException.BadResponse("Table entry missing required 'id' or 'number'")
        }
        val rawPath = t.optString("qrPath").ifBlank {
          t.optString("confirmedMenuPath").ifBlank { t.optString("menuPath") }
        }.takeIf { it.isNotBlank() }

        val hasStatus = t.has("status") && !t.isNull("status") && t.optString("status").isNotBlank()
        val hasX = t.has("xPos") && !t.isNull("xPos")
        val hasY = t.has("yPos") && !t.isNull("yPos")
        val sortNumeric = numberRaw.toIntOrNull() ?: Int.MAX_VALUE
        add(
          RemoteTableDto(
            id = tableId,
            tableNumber = sortNumeric,
            tableNumberLabel = numberRaw,
            section = t.optString("section", "").trim(),
            capacity = if (t.has("capacity") && !t.isNull("capacity")) t.optInt("capacity", 0).coerceIn(0, 50) else 0,
            guestCount = if (t.has("guestCount") && !t.isNull("guestCount")) t.optInt("guestCount", 0).coerceAtLeast(0) else 0,
            status = if (hasStatus) parseTableStatus(t.optString("status")) else TableStatus.EMPTY,
            hasAuthoritativeStatus = hasStatus,
            ownerWaiterId = t.optString("ownerWaiterId").takeIf { it.isNotBlank() && it != "null" },
            ownerWaiterName = t.optString("ownerWaiterName").takeIf { it.isNotBlank() && it != "null" },
            shape = t.optString("shape", "SQUARE").ifBlank { "SQUARE" },
            posX = if (hasX) t.optDouble("xPos", -1.0).toFloat() else -1f,
            posY = if (hasY) t.optDouble("yPos", -1.0).toFloat() else -1f,
            runningTotalPaise = t.optLong("runningTotalPaise", 0L),
            activeCourse = parseCourse(t.optString("activeCourse")),
            currentItemSummary = t.optString("currentItemSummary"),
            seatedAtMillis = if (t.isNull("seatedAtMillis") || !t.has("seatedAtMillis")) null else t.optLong("seatedAtMillis"),
            updatedAtMillis = t.optLong("updatedAtMillis", System.currentTimeMillis()),
            confirmedMenuPath = validateAndNormalizeBrowsePath(rawPath, restSlug, customerOrigin)
          )
        )
      }
    }
    return TablesResponse(
      restaurantId = restId,
      restaurantName = restName,
      restaurantSlug = restSlug,
      customerWebDomain = customerOrigin,
      checkoutApprovalEnabled = checkoutApproval,
      gstEnabled = gstEnabled,
      serviceChargeEnabled = scEnabled,
      serviceChargeBps = scBps,
      tables = tables,
      menuVersion = json.optString("menuVersion").takeIf { it.isNotBlank() },
      boardOrders = if (json.has("orders")) parseOrders(json) else null,
      boardQr = if (json.has("qrOrders")) parseQrOrders(json) else null,
      boardAlerts = if (json.has("alerts")) parseAlerts(json) else null,
      supportedActions = parseSupportedActions(
        json.optJSONArray("supportedActions") ?: restObj?.optJSONArray("supportedActions")
      )
    )
  }

  private fun <T> executeJson(
    request: Request,
    isInviteEndpoint: Boolean = false,
    allowNotImplementedAsUnsupported: Boolean = false,
    parser: (JSONObject) -> T
  ): Result<T> {
    return try {
      client.newCall(request).execute().use { response ->
        val rawBody = response.body?.string().orEmpty()
        if (response.isSuccessful && response.code != 204 && runCatching { JSONObject(rawBody) }.isFailure) return Result.failure(RestroApiException.BadResponse("Invalid JSON response"))
        val json = runCatching { JSONObject(rawBody.ifBlank { "{}" }) }.getOrDefault(JSONObject())
        val serverMsg = json.optString("error").ifBlank { json.optString("message") }
        val serverCode = json.optString("code").ifBlank { "" }.uppercase()

        if (!response.isSuccessful) {
          val err: RestroApiException = when {
            isInviteEndpoint && response.code in listOf(403, 404, 409, 410) -> {
              RestroApiException.InviteRejected(
                message = "Could not accept this invite with the current account. Try switching Google accounts or getting a new invite.",
                reason = InviteFailureReason.GENERIC_REJECTED
              )
            }
            response.code == 400 -> RestroApiException.BadResponse(serverMsg.ifBlank { "Invalid request (400)" })
            response.code == 401 -> RestroApiException.Unauthenticated(serverMsg.ifBlank { "Session expired. Please sign in again." })
            response.code == 403 -> RestroApiException.Forbidden(serverMsg.ifBlank { "Access denied." }, serverCode.ifBlank { "FORBIDDEN" })
            response.code == 404 -> {
              if (allowNotImplementedAsUnsupported) {
                RestroApiException.UnsupportedByBackend("Backend endpoint ${request.url.encodedPath} is not enabled on server")
              } else {
                RestroApiException.NotFound(serverMsg.ifBlank { "Resource not found (404)" })
              }
            }
            response.code == 405 || response.code == 501 ->
              RestroApiException.UnsupportedByBackend("Backend endpoint ${request.url.encodedPath} is not enabled on server")
            response.code == 409 -> RestroApiException.Conflict(serverMsg.ifBlank { "Conflict with current server state." })
            response.code == 429 -> {
              val retryAfter = parseRetryAfterMillis(response.header("Retry-After"))
              RestroApiException.RateLimited(
                retryAfterMillis = retryAfter,
                message = serverMsg.ifBlank { "Rate limited by server (429). Please retry shortly." }
              )
            }
            response.code >= 500 ->
              RestroApiException.TransientNetwork(serverMsg.ifBlank { "Server temporarily unavailable (${response.code})" })
            else -> RestroApiException.BadResponse(serverMsg.ifBlank { "Request failed (${response.code})" })
          }
          return Result.failure(err)
        }
        Result.success(parser(json))
      }
    } catch (timeout: SocketTimeoutException) {
      Result.failure(RestroApiException.TransientNetwork("Request timed out: ${timeout.message ?: "timeout"}", isTimeout = true))
    } catch (io: IOException) {
      Result.failure(RestroApiException.TransientNetwork("Network error: ${io.message ?: "connection dropped"}", isTimeout = false))
    } catch (e: RestroApiException) {
      Result.failure(e)
    } catch (e: Exception) {
      Result.failure(RestroApiException.BadResponse("Invalid server payload: ${e.message}"))
    }
  }

  private fun parseRestaurants(arr: JSONArray?): List<RemoteRestaurantDto> {
    if (arr == null) return emptyList()
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val id = obj.optString("id").trim().ifBlank { obj.optString("restaurantId").trim() }
        if (id.isBlank()) continue
        val slug = obj.optString("slug", id).ifBlank { id }
        add(
          RemoteRestaurantDto(
            id = id,
            name = obj.optString("name", "").trim().ifBlank { humanizeRestaurantSlug(slug) },
            slug = slug,
            customerWebDomain = obj.optString("customerWebDomain").trim().ifBlank { defaultCustomerOriginProvider() },
            payLaterSecret = obj.optString("payLaterSecret"),
            checkoutApprovalEnabled = obj.optBoolean("checkoutApprovalEnabled", false),
            gstEnabled = obj.optBoolean("gstEnabled", true),
            serviceChargeEnabled = obj.optBoolean("serviceChargeEnabled", false),
            serviceChargeBps = obj.optInt("serviceChargeBps", 0),
            supportedActions = parseSupportedActions(obj.optJSONArray("supportedActions"))
          )
        )
      }
    }
  }

  private fun parseSupportedActions(arr: JSONArray?): Set<String> {
    if (arr == null) return emptySet()
    val set = LinkedHashSet<String>()
    for (i in 0 until arr.length()) {
      val item = arr.optString(i).trim().uppercase()
      if (item.isNotEmpty()) set.add(item)
    }
    return set
  }

  private fun parseMemberships(arr: JSONArray?, defaultStaffId: String): List<RemoteMembershipDto> {
    if (arr == null) return emptyList()
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val restId = obj.optString("restaurant").trim().ifBlank { obj.optString("restaurantId").trim() }
        if (restId.isBlank()) continue
        val staffId = obj.optString("staffId").trim().ifBlank { defaultStaffId }
        val role = parseStaffRole(obj.optString("role", ""))
        val isActive = if (obj.has("active") || obj.has("isActive")) {
          obj.optBoolean("active", obj.optBoolean("isActive", true))
        } else true
        add(
          RemoteMembershipDto(
            id = obj.optString("id").trim().ifBlank { "mem_${restId}_${staffId.ifBlank { "acct" }}" },
            restaurantId = restId,
            staffId = staffId,
            role = role,
            isActive = isActive,
            canManageStock = obj.optBoolean("canManageStock", false),
            canCancelCooked = obj.optBoolean("canCancelCooked", false),
            canRotateQrToken = false
          )
        )
      }
    }
  }

  private fun parseStaffRole(raw: String): StaffRole = when (raw.trim().uppercase()) {
    "WAITER" -> StaffRole.WAITER
    "OWNER" -> StaffRole.OWNER
    "ADMIN", "MANAGER" -> StaffRole.MANAGER
    "CAPTAIN" -> StaffRole.CAPTAIN
    "KITCHEN" -> StaffRole.KITCHEN
    "CASHIER" -> StaffRole.CASHIER
    else -> StaffRole.UNKNOWN
  }

  private fun parseTableStatus(raw: String): TableStatus = when (raw.trim().uppercase()) {
    "READY_TO_SERVE", "READY" -> TableStatus.READY_TO_SERVE
    "BEING_COOKED", "COOKING" -> TableStatus.BEING_COOKED
    "ORDER_PLACED", "OCCUPIED", "ACTIVE", "SEATED" -> TableStatus.ORDER_PLACED
    "BILL_PENDING" -> TableStatus.BILL_PENDING
    else -> TableStatus.EMPTY
  }

  private fun parseDishStatus(raw: String): DishItemStatus = when (raw.trim().uppercase()) {
    "HELD" -> DishItemStatus.HELD
    "COOKING" -> DishItemStatus.COOKING
    "READY" -> DishItemStatus.READY
    "SERVED" -> DishItemStatus.SERVED
    "CANCELLED" -> DishItemStatus.CANCELLED
    else -> DishItemStatus.RECEIVED
  }

  private fun parseStation(raw: String): KitchenStation = when (raw.trim().uppercase()) {
    "INDIAN_CURRY", "CURRY" -> KitchenStation.INDIAN_CURRY
    "CHINESE" -> KitchenStation.CHINESE
    "BAR" -> KitchenStation.BAR
    "DESSERT_BAR", "DESSERT" -> KitchenStation.DESSERT_BAR
    else -> KitchenStation.TANDOOR
  }

  private fun parseCourse(raw: String): CourseType = when (raw.trim().uppercase()) {
    "STARTER", "STARTERS" -> CourseType.STARTER
    "BEVERAGE", "BEVERAGES" -> CourseType.BEVERAGE
    "DESSERT", "DESSERTS" -> CourseType.DESSERT
    else -> CourseType.MAIN
  }

  private fun parseCourseFromCategoryOrField(courseField: String, category: String, station: KitchenStation): CourseType {
    if (courseField.isNotBlank()) return parseCourse(courseField)
    val c = category.lowercase()
    return when {
      c.contains("starter") || c.contains("appetizer") -> CourseType.STARTER
      c.contains("beverage") || c.contains("drink") || station == KitchenStation.BAR -> CourseType.BEVERAGE
      c.contains("dessert") || c.contains("sweet") || station == KitchenStation.DESSERT_BAR -> CourseType.DESSERT
      else -> CourseType.MAIN
    }
  }

  private fun parseAlertType(raw: String): AlertType = when (raw.trim().uppercase()) {
    "FOOD_READY" -> AlertType.FOOD_READY
    "WATER" -> AlertType.WATER
    "BILL_REQUEST" -> AlertType.BILL_REQUEST
    "CUTLERY" -> AlertType.CUTLERY
    "ALLERGY_HELP" -> AlertType.ALLERGY_HELP
    "CALL_MANAGER" -> AlertType.CALL_MANAGER
    "PHYSICAL_BUTTON" -> AlertType.PHYSICAL_BUTTON
    "PACING_WARNING" -> AlertType.PACING_WARNING
    else -> AlertType.CALL_WAITER
  }
}
