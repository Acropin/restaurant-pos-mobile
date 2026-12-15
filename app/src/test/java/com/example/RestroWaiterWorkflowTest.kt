package com.example

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AuthSessionMode
import com.example.data.model.AlertType
import com.example.data.model.BillSplitPart
import com.example.data.model.CourseType
import com.example.data.model.DishItemStatus
import com.example.data.model.KitchenStation
import com.example.data.model.PaiseBillMath
import com.example.data.model.PaymentMethod
import com.example.data.model.SplitMode
import com.example.data.model.StaffRole
import com.example.data.model.TableStatus
import com.example.data.remote.InviteAcceptResponse
import com.example.data.remote.InviteFailureReason
import com.example.data.remote.InviteLinkParser
import com.example.data.remote.RemoteAlertDto
import com.example.data.remote.RemoteBillQuoteDto
import com.example.data.remote.RemoteCancellationDto
import com.example.data.remote.RemoteMembershipDto
import com.example.data.remote.RemoteMenuItemDto
import com.example.data.remote.RemoteMenuModifierDto
import com.example.data.remote.RemoteMenuResponse
import com.example.data.remote.RemoteOrderDraftDto
import com.example.data.remote.RemoteOrderLineDto
import com.example.data.remote.RemoteQrOrderDto
import com.example.data.remote.RemoteReportsResponse
import com.example.data.remote.RemoteRestaurantDto
import com.example.data.remote.RemoteSettlementDto
import com.example.data.remote.RemoteTableDto
import com.example.data.remote.RestroApiException
import com.example.data.remote.RestroStaffApi
import com.example.data.remote.StaffSessionResponse
import com.example.data.remote.TablesResponse
import com.example.data.sync.LocalHubSyncEngine
import com.example.data.sync.OrderDraftItem
import com.example.data.sync.ServeDeskRepository
import com.example.security.GoogleSignInGateway
import com.example.security.GoogleSignInOutcome
import com.example.ui.viewmodel.SubDestination
import com.example.ui.viewmodel.WaiterUiState
import com.example.ui.viewmodel.WaiterViewModel
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RestroWaiterWorkflowTest {

  private lateinit var app: ServeDeskApp
  private lateinit var fakeApi: FakeRestroStaffApi
  private lateinit var fakeGoogle: FakeGoogleSignInGateway
  private val storesToClear = mutableListOf<ViewModelStore>()

  @Before
  fun setup() {
    app = ApplicationProvider.getApplicationContext()
    app.testClockMillis = null
    app.testSleeper = null
    app.appLinkHostProvider = { BuildConfig.RESTRO_APP_LINK_HOST }
    fakeApi = FakeRestroStaffApi()
    fakeGoogle = FakeGoogleSignInGateway()
    runBlocking {
      app.sessionStore.clearAuthSessionKeepPendingInvite()
      app.sessionStore.clearPendingInvite()
      app.settingsDataStore.clearAccountSpecificOnLogout()
      app.repository.wipeProtectedTenantCache()
    }
    app.restroApi = fakeApi
    app.googleSignInGateway = fakeGoogle
    app.repository = ServeDeskRepository(app.database, app.database.waiterDao(), app.syncEngine, fakeApi)
    val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    cm.activeNetwork?.let { net ->
      cm.getNetworkCapabilities(net)?.let { caps ->
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
      }
    }
    app.syncEngine.refreshNetworkState()
  }

  @After
  fun tearDown() {
    app.testClockMillis = null
    app.testSleeper = null
    app.appLinkHostProvider = { BuildConfig.RESTRO_APP_LINK_HOST }
    storesToClear.forEach { it.clear() }
    storesToClear.clear()
  }

  private fun createVm(): WaiterViewModel {
    val vm = WaiterViewModel(app)
    val store = ViewModelStore()
    store.put("vm_${storesToClear.size}", vm)
    storesToClear.add(store)
    return vm
  }

  private fun awaitState(
    vm: WaiterViewModel,
    timeoutMs: Long = 5_000L,
    predicate: (WaiterUiState) -> Boolean
  ): WaiterUiState {
    val collectorScope = CoroutineScope(Dispatchers.Main.immediate + Job())
    val collectJob = collectorScope.launch {
      vm.uiState.collect { }
    }
    try {
      val deadline = System.currentTimeMillis() + timeoutMs
      while (System.currentTimeMillis() < deadline) {
        shadowOf(Looper.getMainLooper()).idle()
        val current = vm.uiState.value
        if (predicate(current)) return current
        Thread.sleep(20)
      }
      shadowOf(Looper.getMainLooper()).idle()
      val finalState = vm.uiState.value
      assertTrue(
        "Timed out after ${timeoutMs}ms waiting for WaiterUiState (signedOut=${finalState.isSignedOut}, rest=${finalState.activeRestaurant.id}, syncing=${finalState.isSyncingTables}, tables=${finalState.tables.size}, menu=${finalState.menuItems.size}, mems=${finalState.memberships.size}, hasMem=${finalState.hasActiveMembership}, sessCalls=${fakeApi.createSessionCalls}, tblCalls=${fakeApi.fetchTablesCalls}, unsupCalls=${fakeApi.unsupportedEndpointCalls}, err=${finalState.authErrorMessage}, syncErr=${finalState.tableSyncError})",
        predicate(finalState)
      )
      return finalState
    } finally {
      collectJob.cancel()
    }
  }

  private fun pumpMain(ms: Long = 100L) {
    val deadline = System.currentTimeMillis() + ms
    while (System.currentTimeMillis() < deadline) {
      shadowOf(Looper.getMainLooper()).idle()
      Thread.sleep(15)
    }
    shadowOf(Looper.getMainLooper()).idle()
  }

  @Test
  fun freshInstallStartsSignedOutWithZeroLeakage_andSignInLoadsAuthorizedDataAndExpiresOnRestart() {
    val vmFresh = createVm()
    val initial = awaitState(vmFresh) { !it.isAuthLoading }
    assertTrue(initial.isSignedOut)
    assertEquals(AuthSessionMode.NONE, initial.authMode)
    assertTrue(initial.tables.isEmpty())
    assertTrue(initial.menuItems.isEmpty())
    assertNull(vmFresh.checkoutProofState.value)

    fakeGoogle.nextOutcome = GoogleSignInOutcome.Success("gid_tok_1", "waiter@acropin.com", "Aarav Restro")
    vmFresh.signInWithGoogle(app)
    val liveState = awaitState(vmFresh) {
      !it.isSignedOut && !it.isSyncingTables && it.tables.isNotEmpty() && it.menuItems.isNotEmpty()
    }

    assertEquals(AuthSessionMode.RESTRO_LIVE, liveState.authMode)
    assertEquals("waiter@acropin.com", liveState.sessionEmail)
    assertTrue(liveState.hasActiveMembership)
    assertEquals(2, liveState.tables.size)
    assertEquals("rest_alpha", liveState.activeRestaurant.id)
    assertEquals(
      "https://customer.acropin.test/browse/alpha-bistro#t=tok_a1",
      vmFresh.resolveCustomerMenuUrl(liveState.tables.first { it.id == "a_t1" })
    )
    assertFalse(liveState.activeRestaurant.supportsCheckoutApprovalQr)

    // Sign out wipes protected cache and clears account-specific settings
    vmFresh.signOut()
    val afterSignOut = awaitState(vmFresh) { it.isSignedOut }
    pumpMain()
    assertTrue(afterSignOut.isSignedOut)
    assertTrue(afterSignOut.tables.isEmpty())
    runBlocking {
      assertTrue(app.database.waiterDao().getAllTablesOnce().isEmpty())
      assertEquals("", app.settingsDataStore.settingsFlow.first().activeRestaurantId)
      app.sessionStore.saveLiveSession(
        sessionToken = "stale_tok",
        staffId = "st_live_1",
        staffEmail = "waiter@acropin.com",
        staffName = "Aarav Restro",
        expiresAtMillis = System.currentTimeMillis() - 10_000L
      )
    }

    val vmRestart = createVm()
    val expiredState = awaitState(vmRestart) { it.authErrorMessage != null }
    assertTrue(expiredState.isSignedOut)
    assertTrue(expiredState.authErrorMessage!!.contains("expired", ignoreCase = true))
  }

  @Test
  fun auth_googleCancellation_wrongAccount_andAccountSwitching_isolateData() {
    val vm = createVm()
    awaitState(vm) { !it.isAuthLoading }

    // Google sign-in cancellation makes zero backend session calls
    fakeGoogle.nextOutcome = GoogleSignInOutcome.Cancelled
    vm.signInWithGoogle(app)
    pumpMain()
    assertTrue(vm.uiState.value.isSignedOut)
    assertEquals(0, fakeApi.createSessionCalls)

    // Account A signs in with rest_alpha
    fakeGoogle.nextOutcome = GoogleSignInOutcome.Success("gid_a", "acct_a@acropin.com", "Account A")
    vm.signInWithGoogle(app)
    awaitState(vm) { !it.isSignedOut && !it.isSyncingTables && it.tables.any { t -> t.id == "a_t1" } }

    // Switch to wrong/unassigned Account B (empty memberships)
    fakeApi.nextSessionMemberships = emptyList()
    fakeApi.nextSessionRestaurants = emptyList()
    fakeApi.nextSessionActiveRestaurantId = null
    vm.signOut()
    awaitState(vm) { it.isSignedOut }
    pumpMain()

    fakeGoogle.nextOutcome = GoogleSignInOutcome.Success("gid_b", "wrong_b@gmail.com", "Account B")
    vm.signInWithGoogle(app)
    val accountBState = awaitState(vm) { !it.isSignedOut && !it.isAuthLoading && it.tableSyncError != null }
    assertFalse(accountBState.hasActiveMembership)
    assertTrue(accountBState.tables.isEmpty())
    runBlocking {
      assertTrue(app.database.waiterDao().getAllTablesOnce().isEmpty())
    }
  }

  @Test
  fun inviteLinkParsing_expiredRevokedForwardedRepeated_andRestartRecovery() {
    val host = "invites.acropin.test"
    app.appLinkHostProvider = { host }
    val validHex64 = "0123456789abcdef".repeat(4)
    val secondHex64 = "fedcba9876543210".repeat(4)

    val p1 = InviteLinkParser.parse("https://$host/staff/join/waiter#$validHex64", configuredHost = host)
    assertNotNull(p1)
    assertEquals(validHex64, p1!!.inviteToken)

    // Placeholder/unconfigured hosts, non-64-hex, encoded, wrong path, and HTTP links must be rejected
    assertNull(InviteLinkParser.parse("https://unconfigured.invalid/staff/join/waiter#$validHex64", configuredHost = "unconfigured.invalid"))
    assertNull(InviteLinkParser.parse("https://unconfigured.invalid/staff/join/waiter#$validHex64", configuredHost = "UNCONFIGURED"))
    assertNull(InviteLinkParser.parse("https://$host/staff/join/waiter#inv_frag_999", configuredHost = host))
    assertNull(InviteLinkParser.parse("https://$host/staff/join/waiter#inv%2Babc_123", configuredHost = host))
    assertNull(InviteLinkParser.parse("https://$host/staff/join/waiter#${validHex64.uppercase()}", configuredHost = host))
    assertNull(InviteLinkParser.parse("https://evil.com/staff/join/waiter#$validHex64", configuredHost = host))
    assertNull(InviteLinkParser.parse("http://$host/staff/join/waiter#$validHex64", configuredHost = host))
    assertNull(InviteLinkParser.parse("https://$host/staff/join/kitchen#$validHex64", configuredHost = host))
    assertNull(InviteLinkParser.parse("https://$host/staff/invite?token=$validHex64", configuredHost = host))
    assertNull(InviteLinkParser.parse("restro://staff/invite#token=$validHex64", configuredHost = host))
    assertNull(InviteLinkParser.parse("https://$host/staff/join/waiter", configuredHost = host))
    assertNull(InviteLinkParser.parse(validHex64, configuredHost = host))

    val vm = createVm()
    awaitState(vm) { !it.isAuthLoading }
    val validInvite = "https://$host/staff/join/waiter#$secondHex64"
    vm.handleIncomingInviteUri(validInvite)
    awaitState(vm) { it.pendingInviteUrl == validInvite }

    // App restart preserves pending invite encrypted in StaffSessionStore
    val vmAfterRestart = createVm()
    val restoredInviteState = awaitState(vmAfterRestart) { it.pendingInviteUrl == validInvite }
    assertTrue(restoredInviteState.isSignedOut)

    // Generic 403 (covers expired/revoked/forwarded/wrong-account without guessing cause)
    fakeApi.nextSessionMemberships = emptyList()
    fakeApi.nextSessionRestaurants = emptyList()
    fakeApi.nextSessionActiveRestaurantId = null
    fakeApi.nextInviteError = RestroApiException.InviteRejected(
      "Forbidden",
      InviteFailureReason.GENERIC_REJECTED
    )
    fakeGoogle.nextOutcome = GoogleSignInOutcome.Success("gid_wrong", "wrong@gmail.com", "Wrong User")
    vmAfterRestart.signInWithGoogle(app)
    val rejectedState = awaitState(vmAfterRestart) { !it.isAuthLoading && it.inviteFailureMessage != null }
    assertFalse(rejectedState.hasActiveMembership)
    assertTrue(rejectedState.tables.isEmpty())
    val msg = rejectedState.inviteFailureMessage!!
    assertFalse(msg.contains("expired", ignoreCase = true))
    assertFalse(msg.contains("revoked", ignoreCase = true))
    assertFalse(msg.contains("wrong@gmail.com", ignoreCase = true))
    assertTrue(msg.contains("switch", ignoreCase = true))
    assertTrue(msg.contains("new invite", ignoreCase = true))

    vmAfterRestart.switchAccountForPendingInvite()
    val switchedState = awaitState(vmAfterRestart) { it.isSignedOut && it.pendingInviteUrl == validInvite }
    assertTrue(switchedState.tables.isEmpty())
    assertTrue(fakeGoogle.signOutCalls >= 1)

    // Successful acceptance clears pending invite and activates waiter membership
    fakeApi.resetSessionDefaults(includeBetaWaiter = false)
    fakeApi.nextInviteError = null
    fakeGoogle.nextOutcome = GoogleSignInOutcome.Success("gid_invited", "invited@acropin.com", "Invited Waiter")
    vmAfterRestart.signInWithGoogle(app)
    val joinedState = awaitState(vmAfterRestart) { !it.isSignedOut && it.activeRestaurant.id == "rest_beta" && !it.isSyncingTables }
    assertEquals("Waiter", joinedState.activeStaff.role.labelEn)
    assertEquals("waiter", fakeApi.lastRequestedInviteRole)
    assertTrue(joinedState.hasActiveMembership)
    assertNull(joinedState.inviteFailureMessage)
    assertNull(joinedState.pendingInviteUrl)

    // Repeated acceptance while signed in handles server 403 cleanly or updates without corruption
    vmAfterRestart.handleIncomingInviteUri(validInvite)
    awaitState(vmAfterRestart) { !it.isSyncingTables }
    assertEquals("rest_beta", vmAfterRestart.uiState.value.activeRestaurant.id)

    // Sign-in persistence across another VM instance restart
    fakeApi.nextSessionRestaurants = listOf(fakeApi.restAlpha, fakeApi.restBeta)
    fakeApi.nextSessionMemberships = listOf(
      RemoteMembershipDto("m_a", "rest_alpha", "st_live_1", StaffRole.WAITER, isActive = true),
      RemoteMembershipDto("m_b", "rest_beta", "st_live_1", StaffRole.WAITER, isActive = true)
    )
    val vmRestartLive = createVm()
    val persistedLive = awaitState(vmRestartLive) { !it.isSignedOut && !it.isSyncingTables && it.tables.isNotEmpty() }
    assertEquals(AuthSessionMode.RESTRO_LIVE, persistedLive.authMode)
    assertTrue(persistedLive.hasActiveMembership)
  }

  @Test
  fun qrApprovalDuringStaleInboxReadRequiresNewServerSnapshot() {
    assertQrMutationRefreshesStaleInbox(approve = true)
  }

  @Test
  fun qrRejectionDuringStaleInboxReadRequiresNewServerSnapshot() {
    assertQrMutationRefreshesStaleInbox(approve = false)
  }

  @Test
  fun overlappingQrMutationsShareOneFreshReadAfterStaleSnapshot() {
    val vm = createVm()
    fakeGoogle.nextOutcome = GoogleSignInOutcome.Success("gid_qr_overlap", "waiter@acropin.com", "Aarav Restro")
    vm.signInWithGoogle(app)
    awaitState(vm) { state ->
      !state.isSignedOut && state.activeRestaurant.id == "rest_alpha" &&
        !state.isSyncingTables && state.qrOrders.count { it.status == "PENDING" } == 2
    }
    val initialInboxCalls = fakeApi.qrInboxCalls
    val staleGate = QrInboxReadGate()
    val freshGate = QrInboxReadGate()
    fakeApi.nextQrInboxReadGate = staleGate
    vm.refreshActiveRestaurantTables()
    try {
      awaitState(vm) { staleGate.captured.isCompleted }
      vm.acceptQrOrder("qr_1", "No onion")
      vm.rejectQrOrder("qr_2")
      awaitState(vm) { fakeApi.qrApprovalCalls == 1 && fakeApi.qrRejectionCalls == 1 }
      pumpMain(150L)
      assertEquals(initialInboxCalls + 1, fakeApi.qrInboxCalls)
      fakeApi.nextQrInboxReadGate = freshGate
      staleGate.release.complete(Unit)
      awaitState(vm) { freshGate.captured.isCompleted }
      pumpMain(100L)
      assertEquals(initialInboxCalls + 2, fakeApi.qrInboxCalls)
    } finally {
      staleGate.release.complete(Unit)
      freshGate.release.complete(Unit)
    }
    awaitState(vm) { state ->
      !state.isSyncingTables && !state.isSubmittingAction &&
        state.qrOrders.any { it.id == "qr_1" && it.status == "ACCEPTED" } &&
        state.qrOrders.any { it.id == "qr_2" && it.status == "REJECTED" }
    }
    assertEquals(initialInboxCalls + 2, fakeApi.qrInboxCalls)
    assertEquals(1, fakeApi.qrApprovalCalls)
    assertEquals(1, fakeApi.qrRejectionCalls)
  }

  private fun assertQrMutationRefreshesStaleInbox(approve: Boolean) {
    val vm = createVm()
    fakeGoogle.nextOutcome = GoogleSignInOutcome.Success("gid_qr_race", "waiter@acropin.com", "Aarav Restro")
    vm.signInWithGoogle(app)
    awaitState(vm) { state ->
      !state.isSignedOut && state.activeRestaurant.id == "rest_alpha" &&
        !state.isSyncingTables && state.qrOrders.any { it.id == "qr_1" && it.status == "PENDING" }
    }
    val initialInboxCalls = fakeApi.qrInboxCalls
    val gate = QrInboxReadGate()
    fakeApi.nextQrInboxReadGate = gate
    vm.refreshActiveRestaurantTables()
    try {
      awaitState(vm) { gate.captured.isCompleted }
      if (approve) vm.acceptQrOrder("qr_1", "No onion") else vm.rejectQrOrder("qr_1")
      awaitState(vm) {
        if (approve) fakeApi.qrApprovalCalls == 1 else fakeApi.qrRejectionCalls == 1
      }
      pumpMain(150L)
      assertEquals(initialInboxCalls + 1, fakeApi.qrInboxCalls)
      assertEquals("PENDING", vm.uiState.value.qrOrders.first { it.id == "qr_1" }.status)
    } finally {
      gate.release.complete(Unit)
    }
    val expectedStatus = if (approve) "ACCEPTED" else "REJECTED"
    awaitState(vm) { state ->
      !state.isSyncingTables && !state.isSubmittingAction &&
        state.qrOrders.any { it.id == "qr_1" && it.status == expectedStatus }
    }
    assertEquals("Exactly one additional read after the stale snapshot", initialInboxCalls + 2, fakeApi.qrInboxCalls)
    assertEquals(if (approve) 1 else 0, fakeApi.qrApprovalCalls)
    assertEquals(if (approve) 0 else 1, fakeApi.qrRejectionCalls)
  }

  @Test
  fun endToEndWaiterLiveWorkflow_seatOrderFireServeCancelQrAlertsMenuQuoteAndBlocksSettlement() {
    val vm = createVm()
    fakeGoogle.nextOutcome = GoogleSignInOutcome.Success("gid_ops", "waiter@acropin.com", "Aarav Restro")
    vm.signInWithGoogle(app)
    val alphaState = awaitState(vm) {
      !it.isSignedOut && it.activeRestaurant.id == "rest_alpha" && !it.isSyncingTables && it.menuItems.isNotEmpty()
    }

    // Waiter role cannot rotate menu QR tokens (owner-only) & no device enrollment occurred on sign-in
    assertFalse(alphaState.canRotateQrToken)
    assertEquals(0, fakeApi.enrollDeviceKeyCalls)
    vm.rotateTableMenuTokenAsOwner("a_t1")
    pumpMain()
    assertFalse("ROTATE_MENU_TOKEN" in fakeApi.submittedActions)

    // Seat empty table a_t2 and open OrderEntry
    vm.seatTable("a_t2", guestCount = 4, openOrderAfter = true)
    awaitState(vm) {
      it.tables.firstOrNull { t -> t.id == "a_t2" }?.status == TableStatus.ORDER_PLACED &&
        vm.subDestination.value == SubDestination.OrderEntry("a_t2")
    }
    assertEquals(SubDestination.OrderEntry("a_t2"), vm.subDestination.value)
    assertEquals("SEAT_TABLE", fakeApi.submittedActions.first())

    // Submit mixed fired item + held item with modifiers via cart helpers
    val paneer = vm.uiState.value.menuItems.first { it.id == "rest_alpha:m_paneer" }
    val naan = vm.uiState.value.menuItems.first { it.id == "rest_alpha:m_naan" }
    vm.addOrderDraftItem("a_t2", OrderDraftItem(paneer, quantity = 2, seatNumber = 1, instructions = "Less Spicy", allergyFlags = "", holdCourse = false, selectedModifiers = listOf("Extra Butter")))
    vm.addOrderDraftItem("a_t2", OrderDraftItem(naan, quantity = 1, seatNumber = 2, instructions = "", allergyFlags = "", holdCourse = true))
    vm.submitOrder("a_t2")
    awaitState(vm) { state ->
      state.orderLines.count { it.tableId == "a_t2" } == 2 && !state.isSubmittingAction
    }
    assertEquals(SubDestination.TableDetail("a_t2"), vm.subDestination.value)
    assertTrue(fakeApi.lastSubmittedDrafts.any { !it.holdCourse } && fakeApi.lastSubmittedDrafts.any { it.holdCourse })

    // Fire held course
    vm.fireHeldCourse("a_t2", CourseType.MAIN)
    awaitState(vm) { state ->
      state.orderLines.filter { it.tableId == "a_t2" }.none { it.status == DishItemStatus.HELD }
    }

    // Approve QR order & reject second QR order
    vm.acceptQrOrder("qr_1", "No onion")
    awaitState(vm) { state -> state.qrOrders.firstOrNull { it.id == "qr_1" }?.status == "ACCEPTED" }
    vm.rejectQrOrder("qr_2")
    awaitState(vm) { state -> state.qrOrders.firstOrNull { it.id == "qr_2" }?.status == "REJECTED" }

    // Acknowledge & resolve alert
    vm.acceptAlert("alt_1")
    awaitState(vm) { state -> state.alerts.firstOrNull { it.id == "alt_1" }?.acceptedAtMillis != null }
    vm.resolveAlert("alt_1")
    awaitState(vm) { state -> state.alerts.firstOrNull { it.id == "alt_1" }?.resolvedAtMillis != null }

    // Stock toggle
    vm.toggleSoldOut("rest_alpha:m_naan", soldOut = true)
    awaitState(vm) { state -> state.menuItems.firstOrNull { it.id == "rest_alpha:m_naan" }?.isSoldOut == true }

    // Quote bill succeeds, but Waiter settleBill is blocked (WAITER_SETTLEMENT_FORBIDDEN)
    vm.quoteBill("a_t2", SplitMode.EQUAL, splitCount = 2, voluntaryTipPaise = 2000L)
    val quotedState = awaitState(vm) { it.billQuote != null }
    val quote = quotedState.billQuote!!
    val parts = PaiseBillMath.allocateEvenSplit(quote.totalBeforeTipPaise, 2)
    vm.settleBill("a_t2", SplitMode.EQUAL, parts, voluntaryTipPaise = 2000L, paymentMethod = PaymentMethod.UPI)
    pumpMain(120)
    assertEquals(0, fakeApi.settleBillCalls)
    assertFalse(vm.uiState.value.tables.first { it.id == "a_t2" }.status == TableStatus.EMPTY)
    assertTrue(vm.uiState.value.settlements.isEmpty())
  }

  @Test
  fun failedServerSettle_neverMarksBillPaidInRoom_andMultiRestaurantSwitchGuardsRoomAndUiState() {
    val vm = createVm()
    fakeGoogle.nextOutcome = GoogleSignInOutcome.Success("gid_multi", "waiter@acropin.com", "Aarav Multi")
    vm.signInWithGoogle(app)
    awaitState(vm) { !it.isSignedOut && it.activeRestaurant.id == "rest_alpha" && !it.isSyncingTables }

    // Blocking waiter settlement must never mutate Room or add BillSettlementEntity
    vm.settleBill(
      tableId = "a_t1",
      splitMode = SplitMode.EQUAL,
      splitParts = listOf(BillSplitPart("Guest 1", 30000L)),
      voluntaryTipPaise = 0L,
      paymentMethod = PaymentMethod.UPI
    )
    pumpMain(150)
    runBlocking {
      val dao = app.database.waiterDao()
      assertEquals(TableStatus.READY_TO_SERVE, dao.getTableById("a_t1")!!.status)
      assertTrue(dao.observeBillSettlements().first().isEmpty())
    }

    // Multi-restaurant switch epoch guard with delayed response from Restaurant A
    val slowAlphaGate = CompletableDeferred<Unit>()
    fakeApi.tableGates["rest_alpha"] = slowAlphaGate
    vm.refreshActiveRestaurantTables()
    awaitState(vm) { it.isSyncingTables && !fakeApi.tableGates.containsKey("rest_alpha") }

    vm.switchRestaurant("rest_beta")
    val betaState = awaitState(vm) {
      it.activeRestaurant.id == "rest_beta" && !it.isSyncingTables && it.tables.any { t -> t.id == "b_t10" }
    }
    assertEquals("rest_beta", betaState.activeRestaurant.id)
    assertFalse("Token rotation always false on Waiter APK", betaState.canRotateQrToken)

    // Mutate alphaTables in fake server before completing delayed response to test DB isolation
    fakeApi.alphaTables.add(RemoteTableDto("a_t99", 99, "", 4, 0, TableStatus.EMPTY, confirmedMenuPath = "/browse/alpha-bistro#t=tok_99"))
    slowAlphaGate.complete(Unit)
    pumpMain(150)

    // Both UI state AND actual Room DB rows must reflect rest_beta untouched by stale rest_alpha response
    assertEquals("rest_beta", vm.uiState.value.activeRestaurant.id)
    assertEquals(listOf("b_t10"), vm.uiState.value.tables.map { it.id })
    runBlocking {
      val dao = app.database.waiterDao()
      assertNull(dao.getTableByIdForRestaurant("rest_alpha", "a_t99"))
      assertEquals(listOf("b_t10"), dao.getTablesForRestaurant("rest_beta").map { it.id })
    }

    // Same-account single-restaurant membership revocation switches cleanly to remaining Waiter restaurant & purges revoked tenant
    fakeApi.nextSessionMemberships = listOf(
      RemoteMembershipDto("m_a", "rest_alpha", "st_live_1", StaffRole.WAITER, isActive = true)
    )
    fakeApi.nextSessionRestaurants = listOf(fakeApi.restAlpha)
    fakeApi.nextTablesError = RestroApiException.Forbidden("Membership revoked", code = "MEMBERSHIP_REVOKED")
    val membershipGate = QrInboxReadGate()
    val fallbackGate = CompletableDeferred<Unit>()
    fakeApi.nextMembershipReadGate = membershipGate
    fakeApi.tableGates["rest_alpha"] = fallbackGate
    vm.refreshActiveRestaurantTables()
    try {
      awaitState(vm) { membershipGate.captured.isCompleted }
      assertTrue("Revocation recovery must remain syncing", vm.uiState.value.isSyncingTables)
      runBlocking {
        assertTrue(app.database.waiterDao().getTablesForRestaurant("rest_beta").isEmpty())
      }
      membershipGate.release.complete(Unit)
      awaitState(vm) {
        it.activeRestaurant.id == "rest_alpha" &&
          !fakeApi.tableGates.containsKey("rest_alpha")
      }
      assertTrue("Fallback server read is still blocked; sync must not report completion",
        vm.uiState.value.isSyncingTables)
      runBlocking {
        assertEquals("rest_alpha", app.settingsDataStore.settingsFlow.first().activeRestaurantId)
      }
    } finally {
      membershipGate.release.complete(Unit)
      fallbackGate.complete(Unit)
    }
    val switchedAfterRevoke = awaitState(vm) {
      !it.isSignedOut && it.activeRestaurant.id == "rest_alpha" && !it.isSyncingTables
    }
    assertEquals("rest_alpha", switchedAfterRevoke.activeRestaurant.id)
    runBlocking {
      assertTrue(app.database.waiterDao().getTablesForRestaurant("rest_beta").isEmpty())
      assertEquals("rest_alpha", app.settingsDataStore.settingsFlow.first().activeRestaurantId)
    }
  }

  @Test
  fun multitenancy_kitchenOnlyAndUnknownRolesAreRejected() {
    fakeApi.nextSessionRestaurants = listOf(fakeApi.restAlpha, fakeApi.restBeta)
    fakeApi.nextSessionMemberships = listOf(
      RemoteMembershipDto("m_k", "rest_alpha", "st_k", StaffRole.KITCHEN, isActive = true),
      RemoteMembershipDto("m_u", "rest_beta", "st_k", StaffRole.UNKNOWN, isActive = true)
    )
    fakeApi.nextSessionActiveRestaurantId = "rest_alpha"

    val vm = createVm()
    fakeGoogle.nextOutcome = GoogleSignInOutcome.Success("gid_k", "kitchen@acropin.com", "Kitchen Staff")
    vm.signInWithGoogle(app)
    val state = awaitState(vm) { !it.isSignedOut && !it.isAuthLoading && it.tableSyncError != null }

    assertFalse(state.hasActiveMembership)
    assertTrue(state.memberships.isEmpty())
    assertTrue(state.tables.isEmpty())
  }

  @Test
  fun qrLifecycle_deletedTableRemoved_checkoutDisabled_andTtlAvoidsRedundantFetch() {
    var fakeNow = 1_700_000_000_000L
    app.testClockMillis = { fakeNow }

    val vm = createVm()
    fakeGoogle.nextOutcome = GoogleSignInOutcome.Success("gid_qr", "waiter@acropin.com", "Qr Waiter")
    vm.signInWithGoogle(app)
    awaitState(vm) { !it.isSignedOut && !it.isSyncingTables && it.tables.size == 2 }

    // 0 device enrollments during ordinary sign-in
    assertEquals(0, fakeApi.enrollDeviceKeyCalls)

    // Checkout approval disabled on rest_alpha
    vm.generateOrRefreshCheckoutApprovalQr("a_t1")
    pumpMain()
    assertNull(vm.checkoutProofState.value)
    assertNotNull(vm.checkoutProofError.value)
    assertEquals(0, fakeApi.enrollDeviceKeyCalls)

    // Fresh table QR open makes 0 HTTP requests within 120s TTL
    val fetchesBeforeQrOpen = fakeApi.fetchTablesCalls
    vm.ensureFreshTableQrIfNeeded("a_t1")
    pumpMain(60)
    assertEquals(fetchesBeforeQrOpen, fakeApi.fetchTablesCalls)

    // Advancing clock beyond 120s triggers 1 refresh & removes deleted table a_t2
    fakeNow += 125_000L
    fakeApi.alphaTables.removeAll { it.id == "a_t2" }
    vm.ensureFreshTableQrIfNeeded("a_t1")
    awaitState(vm) { it.tables.size == 1 && !it.isTableQrStale }
    assertEquals(fetchesBeforeQrOpen + 1, fakeApi.fetchTablesCalls)
    assertEquals(listOf("a_t1"), vm.uiState.value.tables.map { it.id })
  }

  @Test
  fun orderCart_doubleTapProtection_stableIdempotencyKey_andFailedSubmitPreservesCartWithNoFakeSync() {
    val vm = createVm()
    fakeGoogle.nextOutcome = GoogleSignInOutcome.Success("gid_ord", "waiter@acropin.com", "Order Waiter")
    vm.signInWithGoogle(app)
    awaitState(vm) { !it.isSignedOut && !it.isSyncingTables && it.menuItems.isNotEmpty() }

    val paneer = vm.uiState.value.menuItems.first { it.id == "rest_alpha:m_paneer" }
    val naan = vm.uiState.value.menuItems.first { it.id == "rest_alpha:m_naan" }
    vm.addOrderDraftItem("a_t1", OrderDraftItem(paneer, 1, 1, "", "", false))
    vm.addOrderDraftItem("a_t1", OrderDraftItem(naan, 2, 1, "", "", true))
    vm.updateOrderDraftItemQuantity("a_t1", 1, 3)
    val updatedCart = awaitState(vm) { it.cartByTable["a_t1"]?.items?.size == 2 && it.cartByTable["a_t1"]?.items?.get(1)?.quantity == 3 }
    assertEquals(3, updatedCart.cartByTable["a_t1"]!!.items[1].quantity)
    vm.removeOrderDraftItem("a_t1", 1)
    val trimmedCart = awaitState(vm) { it.cartByTable["a_t1"]?.items?.size == 1 }
    assertEquals(1, trimmedCart.cartByTable["a_t1"]!!.items.size)

    // Fail first order submission -> cart stays intact, submissionError set, 0 fake local lines created
    val gate = CompletableDeferred<Unit>()
    fakeApi.submitOrderGate = gate
    fakeApi.nextSubmitOrderError = RestroApiException.TransientNetwork("Server 503")

    // Double-tap submit -> only 1 in-flight request executed
    vm.submitOrder("a_t1")
    vm.submitOrder("a_t1")
    pumpMain(50)
    assertEquals(1, fakeApi.submitOrderCalls)
    gate.complete(Unit)

    val failedCart = awaitState(vm) { it.cartByTable["a_t1"]?.submissionError != null && !it.isSubmittingAction }
      .cartByTable["a_t1"]!!
    assertEquals(1, failedCart.items.size)
    val firstIdemKey = fakeApi.lastOrderIdempotencyKey!!
    assertTrue(vm.uiState.value.orderLines.none { it.tableId == "a_t1" })

    // Retry the failed draft -> reuses the EXACT same idempotencyKey
    fakeApi.nextSubmitOrderError = null
    vm.submitOrder("a_t1")
    awaitState(vm) { !it.isSubmittingAction && it.cartByTable["a_t1"] == null && it.orderLines.any { l -> l.tableId == "a_t1" } }
    assertEquals(2, fakeApi.submitOrderCalls)
    assertEquals(firstIdemKey, fakeApi.lastOrderIdempotencyKey)
  }

  @Test
  fun performance_minimalRequestCounts_noPolling_dedup_reconnectDebounce_and429Backoff() {
    var fakeNow = 1_700_000_000_000L
    val recordedSleeps = mutableListOf<Long>()
    app.testClockMillis = { fakeNow }
    app.testSleeper = { ms -> recordedSleeps.add(ms) }

    // Use minimal 2fd987f restaurant (no proposed endpoints enabled)
    fakeApi.nextSessionRestaurants = listOf(
      RemoteRestaurantDto("rest_min", "Minimal Bistro", "minimal-bistro", "https://customer.acropin.test", false, supportedActions = emptySet())
    )
    fakeApi.nextSessionMemberships = listOf(
      RemoteMembershipDto("m_min", "rest_min", "st_live_1", StaffRole.WAITER, true),
      RemoteMembershipDto("m_min2", "rest_min_2", "st_live_1", StaffRole.WAITER, true)
    )
    fakeApi.nextSessionActiveRestaurantId = "rest_min"

    // 1. Startup signed-out -> 0 API requests
    val vm = createVm()
    awaitState(vm) { !it.isAuthLoading }
    assertEquals(0, fakeApi.totalHttpCalls())

    // 2. Sign-in with minimal contract -> 2 API requests (POST /session + GET /tables); 0 unsupported endpoint calls
    fakeGoogle.nextOutcome = GoogleSignInOutcome.Success("gid_perf", "perf@acropin.com", "Perf")
    vm.signInWithGoogle(app)
    awaitState(vm) { !it.isSignedOut && !it.isSyncingTables }
    assertEquals(1, fakeApi.createSessionCalls)
    assertEquals(1, fakeApi.fetchTablesCalls)
    assertEquals(0, fakeApi.unsupportedEndpointCalls)
    assertEquals(0, fakeApi.enrollDeviceKeyCalls)

    // 3. No 15s polling / background polling while idle
    val beforeIdleCalls = fakeApi.totalHttpCalls()
    pumpMain(250)
    assertEquals(beforeIdleCalls, fakeApi.totalHttpCalls())

    // 4. Foreground resume within 120s -> 0 requests; after 121s -> 1 request (respecting 429 Retry-After)
    vm.onForegroundChanged(true)
    pumpMain(50)
    assertEquals(beforeIdleCalls, fakeApi.totalHttpCalls())

    fakeNow += 121_000L
    fakeApi.nextTablesError = RestroApiException.RateLimited(3_000L, "Rate limited")
    vm.onForegroundChanged(true)
    awaitState(vm) { !it.isSyncingTables && fakeApi.fetchTablesCalls >= 3 }
    assertTrue("HTTP 429 must honor Retry-After duration", recordedSleeps.contains(3_000L))
    assertEquals(beforeIdleCalls + 2, fakeApi.totalHttpCalls()) // 429 attempt + successful retry

    // 5. Restaurant switch -> 1 table fetch (0 unsupported endpoints)
    val callsBeforeSwitch = fakeApi.totalHttpCalls()
    vm.switchRestaurant("rest_min_2")
    awaitState(vm) { it.activeRestaurant.id == "rest_min_2" && !it.isSyncingTables }
    assertEquals(callsBeforeSwitch + 1, fakeApi.totalHttpCalls())
    assertEquals(0, fakeApi.unsupportedEndpointCalls)

    // 6. Connectivity recovery debounce in LocalHubSyncEngine ignores background & debounces bursts
    val restoredCount = AtomicInteger(0)
    var inForeground = false
    val engine = LocalHubSyncEngine(app, app.database.waiterDao(), debounceMillis = 80L)
    engine.startConnectivityMonitor(isForegroundProvider = { inForeground }) {
      restoredCount.incrementAndGet()
    }
    engine.markOfflineForTest()
    engine.handleNetworkAvailable() // ignored while backgrounded
    Thread.sleep(120)
    assertEquals(0, restoredCount.get())

    inForeground = true
    engine.markOfflineForTest()
    engine.handleNetworkAvailable()
    Thread.sleep(150)
    assertEquals(1, restoredCount.get())
    engine.stopConnectivityMonitor()
  }

  private class FakeGoogleSignInGateway : GoogleSignInGateway {
    var nextOutcome: GoogleSignInOutcome = GoogleSignInOutcome.Cancelled
    var signOutCalls = 0
    override fun isConfigured(): Boolean = true
    override suspend fun signIn(activityContext: Context): GoogleSignInOutcome = nextOutcome
    override suspend fun signOut(context: Context) {
      signOutCalls++
    }
  }

  private class QrInboxReadGate {
    val captured = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
  }

  private class FakeRestroStaffApi : RestroStaffApi {
    var nextQrInboxReadGate: QrInboxReadGate? = null
    var nextMembershipReadGate: QrInboxReadGate? = null
    var qrApprovalCalls = 0
    var qrRejectionCalls = 0
    var qrInboxCalls = 0
    var nextInviteError: RestroApiException? = null
    var nextTablesError: RestroApiException? = null
    var nextSubmitOrderError: RestroApiException? = null
    var lastRequestedInviteRole: String? = null
    var lastOrderIdempotencyKey: String? = null
    var lastSubmittedDrafts: List<RemoteOrderDraftDto> = emptyList()
    val submittedActions = mutableListOf<String>()
    val tableGates = mutableMapOf<String, CompletableDeferred<Unit>>()
    var submitOrderGate: CompletableDeferred<Unit>? = null

    var createSessionCalls = 0
    var fetchTablesCalls = 0
    var enrollDeviceKeyCalls = 0
    var submitOrderCalls = 0
    var settleBillCalls = 0
    var unsupportedEndpointCalls = 0

    fun totalHttpCalls(): Int = createSessionCalls + fetchTablesCalls + enrollDeviceKeyCalls + submitOrderCalls + settleBillCalls + unsupportedEndpointCalls

    private val fullCaps = setOf(
      "SEAT_TABLE", "MOVE_TABLE", "MERGE_TABLES", "MARK_BILL_PENDING", "MANAGE_MENU_STOCK",
      "SUBMIT_ORDER", "FIRE_COURSE", "SERVE_ORDER_LINE", "CANCEL_ORDER_LINE", "CANCEL_ITEM",
      "QR_INBOX", "APPROVE_QR_ORDER", "ALERTS", "BILL_QUOTE", "CHECKOUT_APPROVAL_QR",
      "TABLE_MENU_QR", "REPORTS", "MENU", "ORDERS"
    )

    val restAlpha = RemoteRestaurantDto(
      id = "rest_alpha",
      name = "Alpha Bistro",
      slug = "alpha-bistro",
      customerWebDomain = "https://customer.acropin.test",
      checkoutApprovalEnabled = false,
      gstEnabled = true,
      serviceChargeEnabled = false,
      serviceChargeBps = 0,
      supportedActions = fullCaps
    )
    val restBeta = RemoteRestaurantDto(
      id = "rest_beta",
      name = "Beta Terrace",
      slug = "beta-terrace",
      customerWebDomain = "https://customer.acropin.test",
      checkoutApprovalEnabled = true,
      gstEnabled = true,
      serviceChargeEnabled = false,
      serviceChargeBps = 0,
      supportedActions = fullCaps
    )

    var nextSessionRestaurants: List<RemoteRestaurantDto> = listOf(restAlpha, restBeta)
    var nextSessionMemberships: List<RemoteMembershipDto> = listOf(
      RemoteMembershipDto("m_a", "rest_alpha", "st_live_1", StaffRole.WAITER, isActive = true, canManageStock = true),
      RemoteMembershipDto("m_b", "rest_beta", "st_live_1", StaffRole.WAITER, isActive = true, canManageStock = true)
    )
    var nextSessionActiveRestaurantId: String? = "rest_alpha"

    val alphaTables = mutableListOf(
      RemoteTableDto("a_t1", 1, "Indoor", 4, 4, TableStatus.READY_TO_SERVE, "st_live_1", "Aarav Restro", runningTotalPaise = 28000L, confirmedMenuPath = "/browse/alpha-bistro#t=tok_a1"),
      RemoteTableDto("a_t2", 2, "Patio", 4, 0, TableStatus.EMPTY, null, null, confirmedMenuPath = "/browse/alpha-bistro#t=tok_a2")
    )
    val betaTables = mutableListOf(
      RemoteTableDto("b_t10", 10, "Rooftop", 4, 2, TableStatus.ORDER_PLACED, "st_live_1", "Aarav Restro", runningTotalPaise = 56000L, confirmedMenuPath = "/browse/beta-terrace#t=tok_b10")
    )

    private val alphaMenu = mutableListOf(
      RemoteMenuItemDto("m_paneer", "Paneer Tikka", "Starters", KitchenStation.TANDOOR, CourseType.STARTER, 28000L, 500, isVeg = true, isJain = false, isFavorite = false, isSoldOut = false, remainingQty = 10, returnAtLabel = null),
      RemoteMenuItemDto("m_naan", "Garlic Naan", "Breads", KitchenStation.TANDOOR, CourseType.MAIN, 8500L, 500, isVeg = true, isJain = false, isFavorite = false, isSoldOut = false, remainingQty = 5, returnAtLabel = null)
    )
    private val alphaModifiers = mutableListOf(
      RemoteMenuModifierDto("mod_butter", "Extra Butter", 2500L, isSoldOut = false, groupName = "Extras")
    )
    private val alphaOrders = mutableListOf<RemoteOrderLineDto>()
    private val alphaQr = mutableListOf(
      RemoteQrOrderDto("qr_1", "a_t1", "Table 1 Guest", "1x Paneer Tikka", "[]", 28000L, "", "PENDING", System.currentTimeMillis()),
      RemoteQrOrderDto("qr_2", "a_t1", "Table 1 Guest", "1x Garlic Naan", "[]", 8500L, "", "PENDING", System.currentTimeMillis())
    )
    private val alphaAlerts = mutableListOf(
      RemoteAlertDto("alt_1", "a_t1", AlertType.FOOD_READY, "Paneer Tikka ready at Tandoor", "Aarav Restro", null, isAcknowledged = false, isResolved = false, createdAtMillis = System.currentTimeMillis())
    )
    private val alphaSettlements = mutableListOf<RemoteSettlementDto>()

    fun resetSessionDefaults(includeBetaWaiter: Boolean = true) {
      nextSessionRestaurants = if (includeBetaWaiter) listOf(restAlpha, restBeta) else listOf(restAlpha)
      nextSessionMemberships = buildList {
        add(RemoteMembershipDto("m_a", "rest_alpha", "st_live_1", StaffRole.WAITER, isActive = true, canManageStock = true))
        if (includeBetaWaiter) {
          add(RemoteMembershipDto("m_b", "rest_beta", "st_live_1", StaffRole.WAITER, isActive = true, canManageStock = true))
        }
      }
      nextSessionActiveRestaurantId = "rest_alpha"
    }

    override fun isConfigured(): Boolean = true

    override suspend fun createStaffSession(googleIdToken: String, deviceKeyId: String?, publicKeyBase64: String?): Result<StaffSessionResponse> {
      createSessionCalls++
      return Result.success(
        StaffSessionResponse(
          staffId = "st_live_1",
          email = "waiter@acropin.com",
          name = "Aarav Restro",
          sessionToken = "live_sess_tok",
          expiresAtMillis = System.currentTimeMillis() + 3_600_000L,
          activeRestaurantId = nextSessionActiveRestaurantId,
          restaurants = nextSessionRestaurants,
          memberships = nextSessionMemberships
        )
      )
    }

    override suspend fun enrollDeviceKey(sessionToken: String, restaurantId: String, deviceKeyId: String, publicKeyBase64: String): Result<Unit> {
      enrollDeviceKeyCalls++
      return Result.success(Unit)
    }

    override suspend fun acceptPrivateInvite(
      sessionToken: String?,
      googleIdToken: String?,
      inviteToken: String,
      requestedRole: String,
      deviceKeyId: String?,
      publicKeyBase64: String?
    ): Result<InviteAcceptResponse> {
      lastRequestedInviteRole = requestedRole
      nextInviteError?.let { return Result.failure(it) }
      return Result.success(
        InviteAcceptResponse(
          restaurantId = "rest_beta",
          restaurantName = "Beta Terrace",
          restaurantSlug = "beta-terrace",
          customerWebDomain = "https://customer.acropin.test",
          role = StaffRole.WAITER,
          membershipActive = true,
          checkoutApprovalEnabled = true,
          supportedActions = fullCaps
        )
      )
    }

    override suspend fun fetchMemberships(sessionToken: String): Result<Pair<List<RemoteRestaurantDto>, List<RemoteMembershipDto>>> {
      nextMembershipReadGate?.let { gate ->
        nextMembershipReadGate = null
        gate.captured.complete(Unit)
        gate.release.await()
      }
      return Result.success(nextSessionRestaurants to nextSessionMemberships)
    }

    override suspend fun fetchAuthorizedTables(sessionToken: String, restaurantId: String): Result<TablesResponse> {
      fetchTablesCalls++
      tableGates.remove(restaurantId)?.await()
      nextTablesError?.let {
        nextTablesError = null
        return Result.failure(it)
      }
      return when (restaurantId) {
        "rest_beta" -> Result.success(TablesResponse("rest_beta", "Beta Terrace", "beta-terrace", "https://customer.acropin.test", true, true, false, 0, betaTables.toList(), restBeta.supportedActions))
        "rest_min" -> Result.success(TablesResponse("rest_min", "Minimal Bistro", "minimal-bistro", "https://customer.acropin.test", false, true, false, 0, alphaTables.take(1), emptySet()))
        "rest_min_2" -> Result.success(TablesResponse("rest_min_2", "Minimal Two", "minimal-two", "https://customer.acropin.test", false, true, false, 0, betaTables.toList(), emptySet()))
        else -> Result.success(TablesResponse("rest_alpha", "Alpha Bistro", "alpha-bistro", "https://customer.acropin.test", false, true, false, 0, alphaTables.toList(), restAlpha.supportedActions))
      }
    }

    override suspend fun submitTableAction(
      sessionToken: String,
      restaurantId: String,
      tableId: String,
      action: String,
      idempotencyKey: String,
      payloadJson: JSONObject
    ): Result<TablesResponse?> {
      submittedActions.add(action)
      if (action == "SEAT_TABLE") {
        val idx = alphaTables.indexOfFirst { it.id == tableId }
        if (idx >= 0) {
          val guests = payloadJson.optInt("guestCount", 2)
          alphaTables[idx] = alphaTables[idx].copy(status = TableStatus.ORDER_PLACED, guestCount = guests, seatedAtMillis = System.currentTimeMillis())
        }
      }
      return Result.success(null)
    }

    override suspend fun fetchMenu(sessionToken: String, restaurantId: String): Result<RemoteMenuResponse> {
      unsupportedEndpointCalls++
      return Result.success(RemoteMenuResponse(restaurantId, alphaMenu.toList(), alphaModifiers.toList()))
    }

    override suspend fun updateMenuItemStock(sessionToken: String, restaurantId: String, itemId: String, isSoldOut: Boolean, remainingQty: Int?, returnAtLabel: String?): Result<Unit> {
      val idx = alphaMenu.indexOfFirst { it.id == itemId }
      if (idx >= 0) {
        alphaMenu[idx] = alphaMenu[idx].copy(isSoldOut = isSoldOut, remainingQty = remainingQty, returnAtLabel = returnAtLabel)
      }
      return Result.success(Unit)
    }

    override suspend fun updateModifierStock(sessionToken: String, restaurantId: String, modifierId: String, isSoldOut: Boolean): Result<Unit> = Result.success(Unit)
    override suspend fun restoreAllSoldOutMenu(sessionToken: String, restaurantId: String): Result<Unit> = Result.success(Unit)

    override suspend fun fetchOrders(sessionToken: String, restaurantId: String): Result<List<RemoteOrderLineDto>> {
      unsupportedEndpointCalls++
      return Result.success(alphaOrders.toList())
    }

    override suspend fun submitOrder(
      sessionToken: String,
      restaurantId: String,
      tableId: String,
      guestCount: Int,
      holdOnSubmit: Boolean,
      items: List<RemoteOrderDraftDto>,
      idempotencyKey: String
    ): Result<Unit> {
      submitOrderCalls++
      lastOrderIdempotencyKey = idempotencyKey
      lastSubmittedDrafts = items
      submitOrderGate?.let {
        submitOrderGate = null
        it.await()
      }
      nextSubmitOrderError?.let { return Result.failure(it) }
      items.forEachIndexed { i, d ->
        val dish = alphaMenu.first { it.id == d.menuItemId }
        val status = if (d.holdCourse || holdOnSubmit) DishItemStatus.HELD else DishItemStatus.RECEIVED
        alphaOrders.add(
          RemoteOrderLineDto(
            id = "ol_${alphaOrders.size + i + 1}",
            tableId = tableId,
            menuItemId = d.menuItemId,
            itemName = dish.name,
            station = dish.station,
            course = d.course,
            seatNumber = d.seatNumber,
            quantity = d.quantity,
            unitPricePaise = dish.pricePaise,
            gstBps = dish.gstBps,
            modifiersSummary = d.modifiers.joinToString(", "),
            notes = d.notes,
            status = status,
            createdAtMillis = System.currentTimeMillis(),
            firedAtMillis = null,
            readyAtMillis = null,
            servedAtMillis = null
          )
        )
      }
      return Result.success(Unit)
    }

    override suspend fun fireCourse(sessionToken: String, restaurantId: String, tableId: String, course: CourseType): Result<Int> {
      var count = 0
      alphaOrders.forEachIndexed { idx, line ->
        if (line.tableId == tableId && line.course == course && line.status == DishItemStatus.HELD) {
          alphaOrders[idx] = line.copy(status = DishItemStatus.RECEIVED)
          count++
        }
      }
      return Result.success(count)
    }

    override suspend fun updateOrderItemStatus(sessionToken: String, restaurantId: String, lineId: String, status: DishItemStatus): Result<Unit> = Result.success(Unit)
    override suspend fun cancelOrderItem(sessionToken: String, restaurantId: String, lineId: String, reason: String, idempotencyKey: String): Result<Long> = Result.success(0L)

    override suspend fun fetchQrInbox(sessionToken: String, restaurantId: String): Result<List<RemoteQrOrderDto>> {
      unsupportedEndpointCalls++
      qrInboxCalls++
      val snapshot = alphaQr.toList()
      nextQrInboxReadGate?.let { gate ->
        nextQrInboxReadGate = null
        gate.captured.complete(Unit)
        gate.release.await()
      }
      return Result.success(snapshot)
    }

    override suspend fun approveQrOrder(sessionToken: String, restaurantId: String, qrOrderId: String, editedNotes: String?, idempotencyKey: String): Result<Unit> {
      qrApprovalCalls++
      val idx = alphaQr.indexOfFirst { it.id == qrOrderId }
      if (idx >= 0) alphaQr[idx] = alphaQr[idx].copy(status = "ACCEPTED")
      return Result.success(Unit)
    }

    override suspend fun rejectQrOrder(sessionToken: String, restaurantId: String, qrOrderId: String): Result<Unit> {
      qrRejectionCalls++
      val idx = alphaQr.indexOfFirst { it.id == qrOrderId }
      if (idx >= 0) alphaQr[idx] = alphaQr[idx].copy(status = "REJECTED")
      return Result.success(Unit)
    }

    override suspend fun fetchAlerts(sessionToken: String, restaurantId: String): Result<List<RemoteAlertDto>> {
      unsupportedEndpointCalls++
      return Result.success(alphaAlerts.toList())
    }

    override suspend fun ackAlert(sessionToken: String, restaurantId: String, alertId: String): Result<Unit> {
      val idx = alphaAlerts.indexOfFirst { it.id == alertId }
      if (idx >= 0) alphaAlerts[idx] = alphaAlerts[idx].copy(isAcknowledged = true)
      return Result.success(Unit)
    }

    override suspend fun resolveAlert(sessionToken: String, restaurantId: String, alertId: String): Result<Unit> {
      val idx = alphaAlerts.indexOfFirst { it.id == alertId }
      if (idx >= 0) alphaAlerts[idx] = alphaAlerts[idx].copy(isResolved = true)
      return Result.success(Unit)
    }

    override suspend fun quoteBill(
      sessionToken: String,
      restaurantId: String,
      tableId: String,
      splitMode: String,
      splitCount: Int,
      voluntaryTipPaise: Long
    ): Result<RemoteBillQuoteDto> {
      val tableLines = alphaOrders.filter { it.tableId == tableId }
      val sub = tableLines.sumOf { it.unitPricePaise * it.quantity }
      val gst = tableLines.sumOf { (it.unitPricePaise * it.quantity * it.gstBps) / 10000L }
      val beforeTip = sub + gst
      val parts = PaiseBillMath.allocateEvenSplit(beforeTip, splitCount)
      return Result.success(
        RemoteBillQuoteDto(restaurantId, tableId, sub, gst, 0L, voluntaryTipPaise, beforeTip, beforeTip + voluntaryTipPaise, splitMode, parts)
      )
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
    ): Result<RemoteSettlementDto> {
      settleBillCalls++
      return Result.failure(RestroApiException.Forbidden("Forbidden", code = "WAITER_SETTLEMENT_FORBIDDEN"))
    }

    override suspend fun fetchReports(sessionToken: String, restaurantId: String): Result<RemoteReportsResponse> {
      unsupportedEndpointCalls++
      return Result.success(RemoteReportsResponse(restaurantId, alphaSettlements.toList(), emptyList<RemoteCancellationDto>()))
    }
  }
}
