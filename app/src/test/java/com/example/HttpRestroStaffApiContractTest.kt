package com.example

import com.example.data.model.StaffRole
import com.example.data.model.TableStatus
import com.example.data.remote.HttpRestroStaffApi
import com.example.data.remote.InviteFailureReason
import com.example.data.remote.RestroApiException
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HttpRestroStaffApiContractTest {

  private data class RecordedHttpRequest(
    val method: String,
    val path: String,
    val authorization: String?,
    val workspace: String?,
    val idempotencyKey: String?,
    val body: String
  )

  private lateinit var server: HttpServer
  private lateinit var api: HttpRestroStaffApi
  private val recorded = mutableListOf<RecordedHttpRequest>()
  private var nextHandler: (RecordedHttpRequest) -> Triple<Int, Map<String, String>, String> =
    { Triple(200, emptyMap(), "{}") }

  @Before
  fun setUp() {
    recorded.clear()
    server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/") { exchange ->
      val body = exchange.requestBody.bufferedReader(Charsets.UTF_8).readText()
      val rec = RecordedHttpRequest(
        method = exchange.requestMethod,
        path = exchange.requestURI.rawPath,
        authorization = exchange.requestHeaders.getFirst("Authorization"),
        workspace = exchange.requestHeaders.getFirst("X-Restro-Workspace"),
        idempotencyKey = exchange.requestHeaders.getFirst("Idempotency-Key"),
        body = body
      )
      recorded.add(rec)
      val (code, headers, respBody) = nextHandler(rec)
      headers.forEach { (k, v) -> exchange.responseHeaders.add(k, v) }
      exchange.responseHeaders.add("Content-Type", "application/json")
      val bytes = respBody.toByteArray(Charsets.UTF_8)
      exchange.sendResponseHeaders(code, bytes.size.toLong())
      exchange.responseBody.use { it.write(bytes) }
    }
    server.start()
    val baseUrl = "http://127.0.0.1:${server.address.port}"
    api = HttpRestroStaffApi(
      baseUrlProvider = { baseUrl },
      defaultCustomerOriginProvider = { "https://customer.acropin.test" }
    )
  }

  @After
  fun tearDown() {
    server.stop(0)
  }

  @Test
  fun createStaffSession_sendsOnlyIdToken_andParsesNumericAndIsoExpiresAtAndEmptyMemberships() = runBlocking {
    nextHandler = {
      Triple(
        200,
        emptyMap(),
        """
        {
          "token": "sess_tok_live_1",
          "expiresAt": 1790000000000,
          "staff": { "id": "st_1", "email": "aarav@acropin.in", "name": "Aarav" },
          "memberships": []
        }
        """.trimIndent()
      )
    }

    val res1 = api.createStaffSession("google_jwt_123", deviceKeyId = "ignored_dk", publicKeyBase64 = "ignored_pk")
    assertTrue(res1.isSuccess)
    val req1 = recorded.single()
    assertEquals("POST", req1.method)
    assertEquals("/api/staff/session", req1.path)
    val reqJson = JSONObject(req1.body)
    assertEquals(listOf("idToken"), reqJson.keys().asSequence().toList())
    assertEquals("google_jwt_123", reqJson.getString("idToken"))

    val body1 = res1.getOrThrow()
    assertEquals("sess_tok_live_1", body1.sessionToken)
    assertEquals(1790000000000L, body1.expiresAtMillis)
    assertTrue(body1.memberships.isEmpty())

    // ISO-8601 expiresAt parsing
    nextHandler = {
      Triple(
        200,
        emptyMap(),
        """
        {
          "token": "sess_tok_iso",
          "expiresAt": "2027-01-15T12:30:00Z",
          "memberships": [{ "restaurant": "delhi-spice", "role": "waiter" }]
        }
        """.trimIndent()
      )
    }
    val res2 = api.createStaffSession("google_jwt_iso")
    assertTrue(res2.isSuccess)
    val body2 = res2.getOrThrow()
    assertEquals("sess_tok_iso", body2.sessionToken)
    assertTrue(body2.expiresAtMillis > 1700000000000L)
    assertEquals(1, body2.memberships.size)
    assertEquals(StaffRole.WAITER, body2.memberships.single().role)
    assertEquals("delhi-spice", body2.memberships.single().restaurantId)
  }

  @Test
  fun createStaffSession_missingTokenOrUnauthorizedOr429RetryAfter_failExplicitly() = runBlocking {
    nextHandler = {
      Triple(200, emptyMap(), """{ "expiresAt": 1790000000000, "memberships": [] }""")
    }
    val missingTokenRes = api.createStaffSession("gid_1")
    assertTrue(missingTokenRes.isFailure)
    assertTrue(missingTokenRes.exceptionOrNull() is RestroApiException.BadResponse)

    nextHandler = {
      Triple(401, emptyMap(), """{ "error": "Invalid Google token" }""")
    }
    val unauthRes = api.createStaffSession("gid_bad")
    assertTrue(unauthRes.isFailure)
    assertTrue(unauthRes.exceptionOrNull() is RestroApiException.Unauthenticated)

    nextHandler = {
      Triple(429, mapOf("Retry-After" to "3"), """{ "error": "Slow down" }""")
    }
    val rateLimitRes = api.createStaffSession("gid_rl")
    assertTrue(rateLimitRes.isFailure)
    val rl = rateLimitRes.exceptionOrNull() as RestroApiException.RateLimited
    assertEquals(3000L, rl.retryAfterMillis)
  }

  @Test
  fun acceptPrivateInvite_sendsTokenAndWaiterRole_handlesValidKitchenAndNeutral403() = runBlocking {
    nextHandler = {
      Triple(
        200,
        emptyMap(),
        """
        {
          "membership": { "restaurant": "delhi-spice", "role": "waiter", "active": true }
        }
        """.trimIndent()
      )
    }

    val okRes = api.acceptPrivateInvite(
      sessionToken = "sess_tok_1",
      googleIdToken = null,
      inviteToken = "inv_64hex_token",
      requestedRole = "waiter"
    )
    assertTrue(okRes.isSuccess)
    val req = recorded.single()
    assertEquals("POST", req.method)
    assertEquals("/api/staff/invites/accept", req.path)
    assertEquals("Bearer sess_tok_1", req.authorization)
    val reqJson = JSONObject(req.body)
    assertEquals("inv_64hex_token", reqJson.getString("token"))
    assertEquals("waiter", reqJson.getString("role"))

    val accepted = okRes.getOrThrow()
    assertEquals("delhi-spice", accepted.restaurantSlug)
    assertEquals(StaffRole.WAITER, accepted.role)
    assertFalse(accepted.canRotateQrToken)

    // Kitchen role invite response rejected cleanly by Waiter client
    nextHandler = {
      Triple(200, emptyMap(), """{ "membership": { "restaurant": "delhi-spice", "role": "kitchen" } }""")
    }
    val kitchenRes = api.acceptPrivateInvite("sess_tok_1", null, "inv_kitchen", "waiter")
    assertTrue(kitchenRes.isFailure)
    assertTrue(kitchenRes.exceptionOrNull() is RestroApiException.InviteRejected)

    // Generic 403 returns neutral InviteRejected
    nextHandler = {
      Triple(403, emptyMap(), """{ "error": "Forbidden" }""")
    }
    val forbiddenRes = api.acceptPrivateInvite("sess_tok_1", null, "inv_403", "waiter")
    assertTrue(forbiddenRes.isFailure)
    val rej = forbiddenRes.exceptionOrNull() as RestroApiException.InviteRejected
    assertEquals(InviteFailureReason.GENERIC_REJECTED, rej.reason)
  }

  @Test
  fun fetchMemberships_parsesMultipleRestaurantsAndNonWaiterAndUnknownRoles() = runBlocking {
    nextHandler = {
      Triple(
        200,
        emptyMap(),
        """
        {
          "staffId": "st_multi",
          "restaurants": [
            { "id": "delhi-spice", "name": "Delhi Spice", "slug": "delhi-spice", "checkoutApprovalEnabled": false },
            { "id": "mumbai-coast", "name": "Mumbai Coast", "slug": "mumbai-coast", "checkoutApprovalEnabled": true }
          ],
          "memberships": [
            { "restaurant": "delhi-spice", "role": "waiter", "active": true },
            { "restaurant": "mumbai-coast", "role": "waiter", "active": true },
            { "restaurant": "kitchen-only", "role": "kitchen", "active": true },
            { "restaurant": "alien-role", "role": "sommelier", "active": true }
          ]
        }
        """.trimIndent()
      )
    }
    val res = api.fetchMemberships("sess_multi")
    assertTrue(res.isSuccess)
    val (restaurants, memberships) = res.getOrThrow()
    assertEquals(2, restaurants.size)
    assertEquals(4, memberships.size)
    assertEquals(StaffRole.KITCHEN, memberships[2].role)
    assertEquals(StaffRole.UNKNOWN, memberships[3].role)
  }

  @Test
  fun fetchAuthorizedTables_parsesStringNonSequentialLeadingZeroAlphanumericAndRejectsInvalidQrPaths() = runBlocking {
    nextHandler = {
      Triple(
        200,
        emptyMap(),
        """
        {
          "checkoutApprovalEnabled": false,
          "restaurant": {
            "id": "delhi-spice",
            "slug": "delhi-spice",
            "name": "Delhi Spice",
            "customerWebDomain": "https://customer.acropin.test"
          },
          "tables": [
            { "id": "t_01", "number": "01", "qrPath": "/browse/delhi-spice#t=tok_leading_zero" },
            { "id": "t_str4", "number": "4", "qrPath": "https://customer.acropin.test/browse/delhi-spice#t=tok_abs_url", "status": "OCCUPIED" },
            { "id": "t_nonseq12", "number": 12, "qrPath": "/browse/wrong-slug#t=tok_bad_slug" },
            { "id": "t_alpha", "number": "A1", "qrPath": "javascript:alert(1)#t=bad" },
            { "id": "t_vip", "number": "VIP-2", "qrPath": "//evil.example/browse/delhi-spice#t=bad" }
          ]
        }
        """.trimIndent()
      )
    }

    val res = api.fetchAuthorizedTables("sess_tok", "delhi-spice")
    assertTrue(res.isSuccess)
    val req = recorded.single()
    assertEquals("GET", req.method)
    assertEquals("/api/staff/delhi-spice/tables", req.path)
    assertEquals("Bearer sess_tok", req.authorization)

    val parsed = res.getOrThrow()
    assertFalse(parsed.checkoutApprovalEnabled)
    assertEquals(5, parsed.tables.size)

    val t01 = parsed.tables.first { it.id == "t_01" }
    assertEquals("01", t01.tableNumberLabel)
    assertFalse(t01.hasAuthoritativeStatus)
    assertEquals("/browse/delhi-spice#t=tok_leading_zero", t01.confirmedMenuPath)

    val t4 = parsed.tables.first { it.id == "t_str4" }
    assertEquals("4", t4.tableNumberLabel)
    assertTrue(t4.hasAuthoritativeStatus)
    assertEquals(TableStatus.ORDER_PLACED, t4.status)
    assertEquals("/browse/delhi-spice#t=tok_abs_url", t4.confirmedMenuPath)

    // Wrong slug & malformed paths are stripped to null instead of generating spoofed QRs
    assertNull(parsed.tables.first { it.id == "t_nonseq12" }.confirmedMenuPath)
    assertNull(parsed.tables.first { it.id == "t_alpha" }.confirmedMenuPath)
    assertNull(parsed.tables.first { it.id == "t_vip" }.confirmedMenuPath)
    assertEquals("A1", parsed.tables.first { it.id == "t_alpha" }.tableNumberLabel)
    assertEquals("VIP-2", parsed.tables.first { it.id == "t_vip" }.tableNumberLabel)
  }

  @Test
  fun proposedEndpointsReturnUnsupportedOn404_andSettleBillIsBlockedWithoutHttpCall() = runBlocking {
    nextHandler = {
      Triple(404, emptyMap(), """{ "error": "Not found" }""")
    }
    val menuRes = api.fetchMenu("sess_tok", "delhi-spice")
    assertTrue(menuRes.isFailure)
    assertTrue(menuRes.exceptionOrNull() is RestroApiException.UnsupportedByBackend)

    recorded.clear()
    val settleRes = api.settleBill(
      sessionToken = "sess_tok",
      restaurantId = "delhi-spice",
      tableId = "t_01",
      splitMode = "EQUAL",
      splitParts = emptyList(),
      voluntaryTipPaise = 0L,
      paymentMethod = "UPI",
      idempotencyKey = "idem_1"
    )
    assertTrue(settleRes.isFailure)
    val forbidden = settleRes.exceptionOrNull() as RestroApiException.Forbidden
    assertEquals("WAITER_SETTLEMENT_FORBIDDEN", forbidden.code)
    assertTrue("No HTTP call may be issued for blocked waiter settlement", recorded.isEmpty())
  }

  @Test
  fun sharedFloorBoard_andOrderSubmission_useOneTenant() = runBlocking {
    nextHandler = { Triple(200, emptyMap(), """
      {"restaurantId":"green-bowl","menuVersion":"v1","supportedActions":["SUBMIT_ORDER","ALERTS"],
       "tables":[{"id":"patio","number":"Patio 42","status":"READY"}],
       "orders":[{"id":"ord_a_0","tableId":"patio","itemName":"Dal","status":"READY"}],
       "alerts":[{"id":"ord_a","tableId":"patio","message":"Dal","type":"FOOD_READY"}]}
    """.trimIndent()) }
    val board = api.fetchAuthorizedTables("session", "green-bowl").getOrThrow()
    assertEquals("1", recorded.single().workspace)
    assertEquals("v1", board.menuVersion)
    assertEquals("Dal", board.boardOrders!!.single().itemName)
    assertEquals("ord_a", board.boardAlerts!!.single().id)
    assertEquals(TableStatus.READY_TO_SERVE, board.tables.single().status)
    assertTrue(api.fetchAuthorizedTables("session", "another").isFailure)
    nextHandler = { Triple(201, emptyMap(), """{"id":"ord_a"}""") }
    val line = com.example.data.remote.RemoteOrderDraftDto("sku", 1, 1,
      com.example.data.model.CourseType.MAIN, "No chilli", listOf("Butter"))
    api.submitOrder("session","green-bowl","patio",2,false,listOf(line),"stable").getOrThrow()
    val request = recorded.last()
    assertEquals("/api/staff/green-bowl/tables/patio/orders", request.path)
    assertEquals("Bearer session", request.authorization)
    assertEquals("stable", request.idempotencyKey)
    assertEquals("sku", JSONObject(request.body).getJSONArray("items").getJSONObject(0).getString("menuItemId"))
  }
}
