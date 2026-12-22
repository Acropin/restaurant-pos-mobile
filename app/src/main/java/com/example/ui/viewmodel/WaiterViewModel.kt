package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ServeDeskApp
import com.example.data.local.AppSettings
import com.example.data.local.AuthSessionMode
import com.example.data.local.BillSettlementEntity
import com.example.data.local.CancellationLogEntity
import com.example.data.local.EnrolledDeviceEntity
import com.example.data.local.MenuItemEntity
import com.example.data.local.MenuModifierEntity
import com.example.data.local.OrderLineEntity
import com.example.data.local.QrOrderEntity
import com.example.data.local.RestaurantEntity
import com.example.data.local.RestaurantTableEntity
import com.example.data.local.ServiceAlertEntity
import com.example.data.local.StaffEntity
import com.example.data.local.StaffSessionState
import com.example.data.local.WaiterMembershipEntity
import com.example.data.model.AlertType
import com.example.data.model.AppLanguage
import com.example.data.model.BillSplitPart
import com.example.data.model.CourseType
import com.example.data.model.DishItemStatus
import com.example.data.model.PaiseBillMath
import com.example.data.model.PaymentMethod
import com.example.data.model.SplitMode
import com.example.data.model.StaffRole
import com.example.data.model.TableStatus
import com.example.data.remote.InviteLinkParser
import com.example.data.remote.RemoteBillQuoteDto
import com.example.data.remote.RemoteOrderDraftDto
import com.example.data.remote.RestroApiException
import com.example.data.remote.TablesResponse
import com.example.data.sync.OrderDraftItem
import com.example.data.sync.SyncStatus
import com.example.data.sync.TenantWriteGuard
import com.example.security.ApprovalToken
import com.example.security.PayLater
import com.example.security.GoogleSignInOutcome
import com.example.service.ServeDeskAlertService
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class MainTab { TABLES, QR_INBOX, ALERTS, MENU }

sealed interface SubDestination {
  data object None : SubDestination
  data class TableDetail(val tableId: String) : SubDestination
  data class OrderEntry(val tableId: String) : SubDestination
  data object ReportsAndHub : SubDestination
  data object FloorPlanEditor : SubDestination
  data class CheckoutApprovalQr(val tableId: String) : SubDestination
}

data class ActiveCheckoutProof(
  val token: ApprovalToken,
  val encodedProof: String
)

data class TableCartState(
  val tableId: String,
  val items: List<OrderDraftItem> = emptyList(),
  val draftSubmissionId: String = UUID.randomUUID().toString(),
  val submissionError: String? = null
)

data class DishBatchSummary(
  val menuItemId: String,
  val dishNameEn: String,
  val dishNameHi: String,
  val thumbnailKey: String,
  val totalQuantity: Int,
  val tableNumbers: List<Int>,
  val hasUrgent: Boolean,
  val tableLabels: List<String> = tableNumbers.map { it.toString() }
)

internal object AccountIdentityHelper {
  fun deriveAccountScope(googleIdToken: String?, fallbackEmail: String): String {
    val jwtSub = extractJwtSubject(googleIdToken)
    val seed = when {
      !jwtSub.isNullOrBlank() -> "sub:$jwtSub"
      fallbackEmail.isNotBlank() -> "email:${fallbackEmail.trim().lowercase()}"
      else -> "anon:${UUID.randomUUID()}"
    }
    val digest = MessageDigest.getInstance("SHA-256")
      .digest(seed.toByteArray(Charsets.UTF_8))
      .joinToString("") { "%02x".format(it) }
      .take(24)
    return "acct_$digest"
  }

  private fun extractJwtSubject(idToken: String?): String? {
    val clean = idToken?.trim() ?: return null
    val parts = clean.split('.')
    if (parts.size < 2) return null
    return runCatching {
      val payloadBytes = Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
      JSONObject(String(payloadBytes, Charsets.UTF_8)).optString("sub").trim().takeIf { it.isNotEmpty() }
    }.getOrNull()
  }
}

data class WaiterUiState(
  val settings: AppSettings = AppSettings(),
  val syncStatus: SyncStatus = SyncStatus(),
  val authMode: AuthSessionMode = AuthSessionMode.NONE,
  val sessionEmail: String? = null,
  val isAuthLoading: Boolean = false,
  val authErrorMessage: String? = null,
  val inviteFailureMessage: String? = null,
  val pendingInviteUrl: String? = null,
  val isSyncingTables: Boolean = false,
  val isSubmittingAction: Boolean = false,
  val tableSyncError: String? = null,
  val isRestroApiConfigured: Boolean = false,
  val isGoogleSignInConfigured: Boolean = false,
  val supportedLiveActions: Set<String> = emptySet(),
  val activeStaff: StaffEntity = StaffEntity("signed_out", "Waiter", StaffRole.WAITER, ""),
  val restaurants: List<RestaurantEntity> = emptyList(),
  val activeRestaurant: RestaurantEntity = RestaurantEntity(
    id = "",
    name = "No Assigned Restaurant",
    slug = "unassigned"
  ),
  val memberships: List<WaiterMembershipEntity> = emptyList(),
  val activeMembership: WaiterMembershipEntity? = null,
  val enrolledDevices: List<EnrolledDeviceEntity> = emptyList(),
  val hasActiveMembership: Boolean = false,
  val isSignedOut: Boolean = true,
  val tables: List<RestaurantTableEntity> = emptyList(),
  val menuItems: List<MenuItemEntity> = emptyList(),
  val modifiers: List<MenuModifierEntity> = emptyList(),
  val orderLines: List<OrderLineEntity> = emptyList(),
  val qrOrders: List<QrOrderEntity> = emptyList(),
  val alerts: List<ServiceAlertEntity> = emptyList(),
  val cancellations: List<CancellationLogEntity> = emptyList(),
  val settlements: List<BillSettlementEntity> = emptyList(),
  val dishBatches: List<DishBatchSummary> = emptyList(),
  val oldestActiveTableId: String? = null,
  val billQuote: RemoteBillQuoteDto? = null,
  val isLoadingBillQuote: Boolean = false,
  val nowMillis: Long = System.currentTimeMillis(),
  val cartByTable: Map<String, TableCartState> = emptyMap(),
  val lastTableSyncMillis: Long? = null,
  val isTableQrStale: Boolean = true
) {
  val isLiveRestroMode: Boolean get() = authMode == AuthSessionMode.RESTRO_LIVE
  val canManageStock: Boolean
    get() = activeMembership?.isActive == true &&
      activeMembership.role == StaffRole.WAITER &&
      activeMembership.canManageStock &&
      supportsLiveAction("MANAGE_MENU_STOCK")
  val canCancelCooked: Boolean
    get() = activeMembership?.isActive == true &&
      activeMembership.role == StaffRole.WAITER &&
      activeMembership.canCancelCooked
  // Token rotation is strictly owner-only; never enabled in Waiter APK.
  val canRotateQrToken: Boolean get() = false

  fun supportsLiveAction(action: String): Boolean = action.uppercase() in supportedLiveActions

  val activeAlertsCount: Int get() = alerts.count { it.resolvedAtMillis == null }
  val pendingQrCount: Int get() = qrOrders.count { it.status == "PENDING" }
  val unacceptedFoodReadyAlert: ServiceAlertEntity?
    get() = alerts.firstOrNull {
      it.resolvedAtMillis == null && it.acceptedAtMillis == null && it.type == AlertType.FOOD_READY
    }
}

class WaiterViewModel(application: Application) : AndroidViewModel(application) {
  private val app = application as ServeDeskApp
  private val repo = app.repository
  private val settingsStore = app.settingsDataStore
  private val sessionStore = app.sessionStore
  private val syncEngine = app.syncEngine
  private val restroApi = app.restroApi
  private val googleSignInGateway = app.googleSignInGateway

  private val _currentTab = MutableStateFlow(MainTab.TABLES)
  val currentTab: StateFlow<MainTab> = _currentTab.asStateFlow()

  private val _subDestination = MutableStateFlow<SubDestination>(SubDestination.None)
  val subDestination: StateFlow<SubDestination> = _subDestination.asStateFlow()

  private val _fullScreenReadyAlert = MutableStateFlow<ServiceAlertEntity?>(null)
  val fullScreenReadyAlert: StateFlow<ServiceAlertEntity?> = _fullScreenReadyAlert.asStateFlow()

  private val _checkoutProofState = MutableStateFlow<ActiveCheckoutProof?>(null)
  val checkoutProofState: StateFlow<ActiveCheckoutProof?> = _checkoutProofState.asStateFlow()

  private val _checkoutProofError = MutableStateFlow<String?>(null)
  val checkoutProofError: StateFlow<String?> = _checkoutProofError.asStateFlow()

  private val _billQuote = MutableStateFlow<RemoteBillQuoteDto?>(null)
  private val _isLoadingBillQuote = MutableStateFlow(false)
  private val _isSubmittingAction = MutableStateFlow(false)
  private val _cartByTable = MutableStateFlow<Map<String, TableCartState>>(emptyMap())
  private val _lastSyncByRestaurant = MutableStateFlow<Map<String, Long>>(emptyMap())

  // Fresh install starts signed out until a valid Restro live session is verified.
  private val _isSignedOut = MutableStateFlow(true)
  private val _authUiMeta = MutableStateFlow(AuthUiMeta())

  private val _snackMessages = MutableSharedFlow<String>(extraBufferCapacity = 16)
  val snackMessages: SharedFlow<String> = _snackMessages.asSharedFlow()

  private val _tickerMillis = MutableStateFlow(currentTimeMillis())

  // Guards against late async restaurant responses overwriting the active venue or account.
  @Volatile private var restaurantEpoch = 0L
  @Volatile private var activeAccountGuardScope = ""
  @Volatile private var activeRestaurantGuardId = ""
  @Volatile private var isAppInForeground = true

  private var restaurantFetchJob: Job? = null
  private var foregroundRevalidationJob: Job? = null
  private var pendingSignOutJob: Job? = null

  private val inviteAcceptMutex = Mutex()
  private class TableSyncFlight(val generation: Long) {
    val completion = CompletableDeferred<Result<TablesResponse>>()
  }

  private val inFlightSyncLock = Any()
  private val inFlightTableSync = HashMap<String, TableSyncFlight>()
  // Generation tracks when a read starts, not when it returns.
  private var lastStartedSyncGeneration = 0L
  private var lastCompletedSyncKey: String? = null
  private var lastCompletedSyncGeneration = 0L

  // Prevents duplicate execution from rapid double-taps on order/payment actions.
  private val inFlightActions = ConcurrentHashMap.newKeySet<String>()

  private fun currentTimeMillis(): Long = app.testClockMillis?.invoke() ?: System.currentTimeMillis()

  private suspend fun suspendBackoff(millis: Long) {
    val hook = app.testSleeper
    if (hook != null) hook(millis) else delay(millis)
  }

  private val coreDataFlow = combine(
    settingsStore.settingsFlow,
    syncEngine.syncStatus,
    repo.staffFlow,
    repo.tablesFlow,
    repo.menuItemsFlow
  ) { settings, sync, staff, tables, menu ->
    CoreTuple(settings, sync, staff, tables, menu)
  }

  private val opsDataFlow = combine(
    repo.modifiersFlow,
    repo.orderLinesFlow,
    repo.qrOrdersFlow,
    repo.alertsFlow,
    repo.cancellationsFlow
  ) { mods, orders, qr, alerts, cancels ->
    OpsTuple(mods, orders, qr, alerts, cancels)
  }

  private val tenantDataFlow = combine(
    repo.restaurantsFlow,
    repo.membershipsFlow,
    repo.enrolledDevicesFlow,
    repo.settlementsFlow,
    _isSignedOut
  ) { restaurants, memberships, devices, settlements, signedOut ->
    TenantTuple(restaurants, memberships, devices, settlements, signedOut)
  }

  private val authMetaCombinedFlow = combine(
    sessionStore.sessionFlow,
    _authUiMeta,
    _tickerMillis,
    _billQuote,
    _isLoadingBillQuote
  ) { session, authMeta, now, billQuote, isLoadingQuote ->
    AuthMetaTuple(session, authMeta, now, billQuote, isLoadingQuote)
  }

  private val uiExtrasFlow = combine(
    _isSubmittingAction,
    _cartByTable,
    _lastSyncByRestaurant
  ) { isSubmitting, carts, syncTimes ->
    UiExtrasTuple(isSubmitting, carts, syncTimes)
  }

  val uiState: StateFlow<WaiterUiState> = combine(
    coreDataFlow,
    opsDataFlow,
    tenantDataFlow,
    authMetaCombinedFlow,
    uiExtrasFlow
  ) { core, ops, tenant, meta, extras ->
    val session = meta.session
    val now = meta.now
    val signedOut = tenant.signedOut || session.authMode == AuthSessionMode.NONE

    val effectiveAccountScope = when {
      signedOut -> ""
      !session.accountScope.isNullOrBlank() -> session.accountScope
      !session.staffId.isNullOrBlank() -> session.staffId
      !session.staffEmail.isNullOrBlank() -> AccountIdentityHelper.deriveAccountScope(null, session.staffEmail)
      else -> core.staff.firstOrNull()?.id ?: ""
    }

    val staffMemberships = if (signedOut || effectiveAccountScope.isBlank()) {
      emptyList()
    } else {
      tenant.memberships.filter {
        it.staffId == effectiveAccountScope &&
          it.isActive &&
          it.role == StaffRole.WAITER
      }
    }
    val activeMembershipRestIds = staffMemberships.map { it.restaurantId }.toSet()

    val authorizedRestaurants = if (signedOut) {
      emptyList()
    } else {
      tenant.restaurants.filter { it.id in activeMembershipRestIds }
    }

    val activeRestaurant = authorizedRestaurants.firstOrNull { it.id == core.settings.activeRestaurantId }
      ?: authorizedRestaurants.firstOrNull()
      ?: RestaurantEntity(
        id = core.settings.activeRestaurantId,
        name = "No Assigned Restaurant",
        slug = "unassigned"
      )

    val membership = staffMemberships.firstOrNull { it.restaurantId == activeRestaurant.id }
    val hasActiveMembership = !signedOut && membership?.isActive == true && membership.role == StaffRole.WAITER

    val activeStaff = when {
      signedOut || effectiveAccountScope.isBlank() -> StaffEntity(
        id = "signed_out",
        name = "Waiter",
        role = StaffRole.WAITER,
        section = ""
      )
      else -> {
        val base = core.staff.firstOrNull { it.id == effectiveAccountScope }
        StaffEntity(
          id = effectiveAccountScope,
          name = base?.name ?: session.staffName ?: session.staffEmail ?: "Waiter",
          role = membership?.role ?: StaffRole.WAITER,
          section = base?.section ?: ""
        )
      }
    }

    val showTenantData = !signedOut && hasActiveMembership
    val restId = activeRestaurant.id

    val visibleTables = if (!showTenantData) emptyList() else core.tables.filter { it.restaurantId == restId }
    val visibleMenuItems = if (!showTenantData) emptyList() else core.menu.filter { it.restaurantId == restId }
    val visibleModifiers = if (!showTenantData) emptyList() else ops.mods.filter { it.restaurantId == restId }
    val visibleOrderLines = if (!showTenantData) emptyList() else ops.orders.filter { it.restaurantId == restId }
    val visibleQrOrders = if (!showTenantData) emptyList() else ops.qr.filter { it.restaurantId == restId }
    val visibleAlerts = if (!showTenantData) emptyList() else ops.alerts.filter { it.restaurantId == restId }
    val visibleCancellations = if (!showTenantData) emptyList() else ops.cancels.filter { it.restaurantId == restId }
    val visibleSettlements = if (!showTenantData) emptyList() else tenant.settlements.filter { it.restaurantId == restId }
    val visibleDevices = if (!showTenantData) emptyList() else tenant.devices.filter { it.restaurantId == restId }

    val tableLabelById = visibleTables.associate { it.id to it.tableNumberLabel }
    val activeLines = visibleOrderLines.filter {
      it.status != DishItemStatus.CANCELLED && it.status != DishItemStatus.SERVED
    }

    val batches = activeLines
      .groupBy { it.menuItemId }
      .map { (menuId, lines) ->
        val first = lines.first()
        val urgent = lines.any { ((now - it.createdAtMillis) / 60_000L) >= core.settings.redUrgentMinutes }
        DishBatchSummary(
          menuItemId = menuId,
          dishNameEn = first.dishNameEn,
          dishNameHi = first.dishNameHi,
          thumbnailKey = first.thumbnailKey,
          totalQuantity = lines.sumOf { it.quantityDelta },
          tableNumbers = lines.map { it.tableNumber }.distinct().sorted(),
          hasUrgent = urgent,
          tableLabels = lines.map { tableLabelById[it.tableId] ?: it.tableNumber.toString() }.distinct().sorted()
        )
      }
      .sortedByDescending { it.totalQuantity }

    val oldestTableId = visibleTables
      .filter { it.hasAuthoritativeStatus && it.status != TableStatus.EMPTY && it.seatedAtMillis != null }
      .minByOrNull { it.seatedAtMillis ?: Long.MAX_VALUE }
      ?.id

    val supportedActions = if (!showTenantData) {
      emptySet()
    } else {
      activeRestaurant.supportedActions +
        meta.authMeta.supportedActionsByRestaurant[restId].orEmpty()
    }

    val lastTableSync = if (restId.isBlank()) null else extras.syncTimes[restId] ?: core.sync.lastSyncedAtMillis
    val isQrStale = lastTableSync == null ||
      (now - lastTableSync) >= FOREGROUND_REVALIDATION_TTL_MS ||
      core.sync.isOfflineMode

    WaiterUiState(
      settings = core.settings,
      syncStatus = core.sync,
      authMode = session.authMode,
      sessionEmail = session.staffEmail,
      isAuthLoading = meta.authMeta.isAuthLoading,
      authErrorMessage = meta.authMeta.authErrorMessage,
      inviteFailureMessage = meta.authMeta.inviteFailureMessage,
      pendingInviteUrl = session.pendingInviteRawUrl,
      isSyncingTables = meta.authMeta.isSyncingTables,
      isSubmittingAction = extras.isSubmitting,
      tableSyncError = meta.authMeta.tableSyncError,
      isRestroApiConfigured = restroApi.isConfigured(),
      isGoogleSignInConfigured = googleSignInGateway.isConfigured(),
      supportedLiveActions = supportedActions,
      activeStaff = activeStaff,
      restaurants = authorizedRestaurants,
      activeRestaurant = activeRestaurant,
      memberships = staffMemberships,
      activeMembership = membership,
      enrolledDevices = visibleDevices,
      hasActiveMembership = hasActiveMembership,
      isSignedOut = signedOut,
      tables = visibleTables,
      menuItems = visibleMenuItems,
      modifiers = visibleModifiers,
      orderLines = visibleOrderLines,
      qrOrders = visibleQrOrders,
      alerts = visibleAlerts,
      cancellations = visibleCancellations,
      settlements = visibleSettlements,
      dishBatches = batches,
      oldestActiveTableId = oldestTableId,
      billQuote = meta.billQuote,
      isLoadingBillQuote = meta.isLoadingBillQuote,
      nowMillis = now,
      cartByTable = if (!showTenantData) emptyMap() else extras.carts,
      lastTableSyncMillis = lastTableSync,
      isTableQrStale = isQrStale
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.Eagerly,
    initialValue = WaiterUiState(isSignedOut = true)
  )

  private val foreground = MutableStateFlow(true)

  init {
    restoreSessionOnStartup()
    val signals = repo.realtimeSignalPort
    if (signals is com.example.data.sync.WaiterSignals && restroApi.isConfigured()) viewModelScope.launch {
      combine(uiState, sessionStore.sessionFlow, foreground) { state, session, visible ->
        val token = session.sessionToken
        if (visible && state.isLiveRestroMode && state.hasActiveMembership &&
          !state.isSignedOut && !token.isNullOrBlank() && state.activeRestaurant.id == activeRestaurantGuardId)
          Triple(state.activeRestaurant.id, token, session.expiresAtMillis) else null
      }.distinctUntilChanged().collectLatest { scope ->
        if (scope == null) return@collectLatest
        val (id, token, expires) = scope
        val epoch = restaurantEpoch
        val expiry = expires.takeIf { it > 0 }?.let { deadline ->
          launch {
            delay((deadline - currentTimeMillis()).coerceAtLeast(0))
            if (epoch == restaurantEpoch && sessionStore.getSessionSnapshot().sessionToken == token)
              handleSessionExpiredOrRevoked("Session expired. Sign in again.")
          }
        }
        var retry = 2000L
        var reconnect = false
        try {
          signals.events.onSubscription { signals.connect(token, id) }.collect { event ->
            if (event.restaurantId != id || epoch != restaurantEpoch) return@collect
            when (event.eventType) {
              "access:revoked" -> viewModelScope.launch {
                val snapshot = sessionStore.getSessionSnapshot()
                if (epoch == restaurantEpoch && snapshot.sessionToken == token) {
                  handleSingleRestaurantRevocation(token, snapshot.accountScope ?: activeAccountGuardScope,
                    snapshot.staffName ?: snapshot.staffEmail ?: "Waiter", id)
                }
              }
              "retry" -> {
                reconnect = true
                delay(retry)
                retry = (retry * 2).coerceAtMost(120000L)
                if (epoch == restaurantEpoch) signals.connect(token, id)
              }
              "ws:connected" -> {
                retry = 2000L
                if (reconnect) refreshActiveRestaurantTablesInternal(epoch, id, true, true)
                reconnect = false
              }
              else -> {
                if (event.eventType == "orders:changed") {
                  val previous = lastStartedSyncGeneration
                  delay(250)
                  // A mutation already started a fresh read after this event.
                  if (lastStartedSyncGeneration > previous && lastCompletedSyncKey == "$epoch:$id" &&
                    lastCompletedSyncGeneration > previous) return@collect
                }
                refreshActiveRestaurantTablesInternal(epoch, id, true, true)
              }
            }
          }
        } finally {
          expiry?.cancel()
          signals.disconnect()
        }
      }
    }
    syncEngine.startConnectivityMonitor(
      isForegroundProvider = { isAppInForeground },
      onRestored = {
        viewModelScope.launch {
          val state = uiState.value
          val restId = state.activeRestaurant.id
          if (!state.isSignedOut && state.hasActiveMembership && restId.isNotBlank()) {
            refreshActiveRestaurantTablesInternal(restaurantEpoch, restId, bypassTtl = false)
          }
        }
      }
    )
  }

  override fun onCleared() {
    syncEngine.stopConnectivityMonitor()
    repo.realtimeSignalPort.disconnect()
    restaurantFetchJob?.cancel()
    foregroundRevalidationJob?.cancel()
    super.onCleared()
  }

  fun onForegroundChanged(isForeground: Boolean) {
    isAppInForeground = isForeground
    foreground.value = isForeground
    if (!isForeground) {
      foregroundRevalidationJob?.cancel()
      foregroundRevalidationJob = null
      clearCheckoutApprovalQr()
      return
    }
    _tickerMillis.value = currentTimeMillis()
    syncEngine.refreshNetworkState()
    val state = uiState.value
    val restId = state.activeRestaurant.id
    if (!state.isSignedOut &&
      state.isLiveRestroMode &&
      state.hasActiveMembership &&
      restId.isNotBlank() &&
      !syncEngine.syncStatus.value.isOfflineMode &&
      restroApi.isConfigured()
    ) {
      val lastSync = _lastSyncByRestaurant.value[restId]
      val now = currentTimeMillis()
      if (lastSync == null || (now - lastSync) >= FOREGROUND_REVALIDATION_TTL_MS) {
        foregroundRevalidationJob?.cancel()
        foregroundRevalidationJob = viewModelScope.launch {
          refreshActiveRestaurantTablesInternal(restaurantEpoch, restId, bypassTtl = false)
        }
      }
    }
  }

  private fun restoreSessionOnStartup() {
    viewModelScope.launch {
      val snapshot = sessionStore.getSessionSnapshot()
      val now = currentTimeMillis()
      val recovery = snapshot.recoveryReason
      if (!recovery.isNullOrBlank()) {
        sessionStore.clearRecoveryReason()
        _isSignedOut.value = true
        _authUiMeta.value = _authUiMeta.value.copy(authErrorMessage = recovery)
        return@launch
      }
      when (snapshot.authMode) {
        AuthSessionMode.NONE -> {
          _isSignedOut.value = true
        }
        AuthSessionMode.RESTRO_LIVE -> {
          if (snapshot.sessionToken.isNullOrBlank() || snapshot.isExpiredAt(now)) {
            handleSessionExpiredOrRevoked("Your Restro session expired. Please sign in again.")
          } else {
            val resolvedScope = snapshot.accountScope
              ?: snapshot.staffId
              ?: snapshot.staffEmail?.takeIf { it.isNotBlank() }?.let { AccountIdentityHelper.deriveAccountScope(null, it) }
              ?: ""
            activeAccountGuardScope = resolvedScope
            activeRestaurantGuardId = uiState.value.settings.activeRestaurantId
            _isSignedOut.value = false
            if (!snapshot.pendingInviteToken.isNullOrBlank()) {
              acceptPendingInviteIfPossible(snapshot.sessionToken, null)
            } else {
              verifyMembershipsAndRefreshTables(snapshot)
            }
          }
        }
      }
    }
  }

  private suspend fun verifyMembershipsAndRefreshTables(snapshot: StaffSessionState) {
    val token = snapshot.sessionToken ?: return
    val accountScope = snapshot.accountScope
      ?: snapshot.staffId
      ?: snapshot.staffEmail?.takeIf { it.isNotBlank() }?.let { AccountIdentityHelper.deriveAccountScope(null, it) }
      ?: return
    val staffName = snapshot.staffName ?: snapshot.staffEmail ?: "Waiter"
    if (!restroApi.isConfigured()) return

    val expectedEpoch = restaurantEpoch
    val memRes = restroApi.fetchMemberships(token)
    memRes.onSuccess { (restaurants, memberships) ->
      val guard = buildTenantWriteGuard(expectedEpoch, accountScope, activeRestaurantGuardId)
      runCatching {
        repo.applyMembershipsToCache(accountScope, staffName, restaurants, memberships, guard)
      }.onFailure { err ->
        if (err is CancellationException) return@onSuccess
      }
      _authUiMeta.value = _authUiMeta.value.copy(
        supportedActionsByRestaurant = _authUiMeta.value.supportedActionsByRestaurant +
          restaurants.associate { it.id to it.supportedActions }
      )
      val activeWaiterRestIds = memberships.filter { repo.isAuthorizedWaiterMembership(it) }.map { it.restaurantId }
      if (activeWaiterRestIds.isEmpty()) {
        activeRestaurantGuardId = ""
        settingsStore.clearAccountSpecificOnLogout()
        _authUiMeta.value = _authUiMeta.value.copy(
          isSyncingTables = false,
          tableSyncError = "No active waiter restaurant membership assigned to this account."
        )
        return
      }
      val currentRestId = uiState.value.settings.activeRestaurantId
      val targetRestId = if (currentRestId in activeWaiterRestIds) currentRestId else activeWaiterRestIds.first()
      activeRestaurantGuardId = targetRestId
      if (targetRestId != currentRestId) {
        settingsStore.setActiveRestaurantId(targetRestId)
      }
      refreshActiveRestaurantTablesInternal(expectedEpoch, targetRestId, bypassTtl = true)
    }.onFailure { err ->
      when {
        err is RestroApiException.Unauthenticated -> {
          handleSessionExpiredOrRevoked(err.message ?: "Session expired. Sign in again.")
        }
        err is RestroApiException.Forbidden && isMembershipRevocationCode(err.code) -> {
          handleSessionExpiredOrRevoked(err.message ?: "Access revoked by restaurant.")
        }
        else -> {
          _authUiMeta.value = _authUiMeta.value.copy(
            isSyncingTables = false,
            tableSyncError = err.message ?: "Offline or slow network. Showing cached data."
          )
        }
      }
    }
  }

  // --- Google Sign-In & Private Staff Invite Flows ---

  fun signInWithGoogle(activityContext: Context) {
    if (_authUiMeta.value.isAuthLoading) return
    viewModelScope.launch {
      _authUiMeta.value = _authUiMeta.value.copy(isAuthLoading = true, authErrorMessage = null)
      pendingSignOutJob?.join()
      when (val outcome = googleSignInGateway.signIn(activityContext)) {
        is GoogleSignInOutcome.Cancelled -> {
          _authUiMeta.value = _authUiMeta.value.copy(isAuthLoading = false)
        }
        is GoogleSignInOutcome.Failure -> {
          _authUiMeta.value = _authUiMeta.value.copy(
            isAuthLoading = false,
            authErrorMessage = outcome.message
          )
        }
        is GoogleSignInOutcome.Success -> {
          completeRestroGoogleExchange(outcome.idToken, outcome.email, outcome.displayName)
        }
      }
    }
  }

  internal suspend fun completeRestroGoogleExchange(
    idToken: String,
    fallbackEmail: String = "",
    fallbackName: String = ""
  ) {
    val snapshot = sessionStore.getSessionSnapshot()
    val pendingInvite = snapshot.pendingInviteToken

    val sessionRes = restroApi.createStaffSession(googleIdToken = idToken)
    sessionRes.onFailure { err ->
      if (err is RestroApiException.Forbidden || err is RestroApiException.Unauthenticated) {
        googleSignInGateway.signOut(app)
      }
      _authUiMeta.value = _authUiMeta.value.copy(
        isAuthLoading = false,
        authErrorMessage = err.message ?: "Could not verify staff Google session."
      )
      return
    }

    val session = sessionRes.getOrThrow()
    val resolvedEmail = session.email.ifBlank { fallbackEmail }
    val resolvedName = session.name.ifBlank { fallbackName }.ifBlank { resolvedEmail }.ifBlank { "Waiter" }
    val accountScope = AccountIdentityHelper.deriveAccountScope(idToken, resolvedEmail)

    val epoch = ++restaurantEpoch
    activeAccountGuardScope = accountScope
    val firstActiveWaiterRest = session.memberships.firstOrNull { repo.isAuthorizedWaiterMembership(it) }?.restaurantId
      ?: session.activeRestaurantId?.takeIf { rid ->
        session.memberships.any { repo.isAuthorizedWaiterMembership(it) && it.restaurantId == rid }
      }
    activeRestaurantGuardId = firstActiveWaiterRest.orEmpty()

    sessionStore.saveLiveSession(
      sessionToken = session.sessionToken,
      accountScope = accountScope,
      staffId = session.staffId,
      staffEmail = resolvedEmail,
      staffName = resolvedName,
      expiresAtMillis = session.expiresAtMillis,
      payLaterKeys = session.restaurants.filter { it.payLaterSecret.length == 64 }.associate { it.id to it.payLaterSecret }
    )
    repo.applyLiveSessionToCache(
      accountScope = accountScope,
      staffDisplayName = resolvedName,
      session = session,
      guard = buildTenantWriteGuard(epoch, accountScope, activeRestaurantGuardId, requireSignedIn = false)
    )
    _authUiMeta.value = _authUiMeta.value.copy(
      supportedActionsByRestaurant = session.restaurants.associate { it.id to it.supportedActions }
    )

    if (!pendingInvite.isNullOrBlank()) {
      acceptPendingInviteIfPossible(session.sessionToken, idToken)
    } else {
      if (!firstActiveWaiterRest.isNullOrBlank()) {
        settingsStore.setActiveRestaurantId(firstActiveWaiterRest)
      } else {
        settingsStore.clearAccountSpecificOnLogout()
      }
      _isSignedOut.value = false
      _authUiMeta.value = _authUiMeta.value.copy(
        isAuthLoading = false,
        isSyncingTables = !firstActiveWaiterRest.isNullOrBlank(),
        authErrorMessage = null,
        inviteFailureMessage = null,
        tableSyncError = if (firstActiveWaiterRest.isNullOrBlank()) {
          "No active waiter restaurant membership assigned to this account."
        } else {
          null
        }
      )
      if (!firstActiveWaiterRest.isNullOrBlank()) {
        refreshActiveRestaurantTablesInternal(epoch, firstActiveWaiterRest, bypassTtl = true)
      }
      _snackMessages.tryEmit("Signed in as $resolvedName")
    }
  }

  fun handleIncomingInviteUri(rawUriOrToken: String?) {
    val configuredHost = app.appLinkHostProvider()
    val parsed = InviteLinkParser.parse(rawUriOrToken, configuredHost = configuredHost)
    if (parsed == null) {
      if (!rawUriOrToken.isNullOrBlank()) {
        _authUiMeta.value = _authUiMeta.value.copy(
          authErrorMessage = "Invalid invite link. Expected https://$configuredHost/staff/join/waiter#<token>."
        )
        _snackMessages.tryEmit("Invalid Waiter invite link")
      }
      return
    }
    viewModelScope.launch {
      pendingSignOutJob?.join()
      sessionStore.savePendingInvite(parsed.inviteToken, parsed.rawInput)
      _authUiMeta.value = _authUiMeta.value.copy(authErrorMessage = null, inviteFailureMessage = null)
      val snap = sessionStore.getSessionSnapshot()
      if (snap.isLiveAuthenticated && !snap.isExpiredAt(currentTimeMillis()) && restroApi.isConfigured()) {
        acceptPendingInviteIfPossible(snap.sessionToken, null)
      } else {
        _snackMessages.tryEmit("Waiter invite saved — sign in with Google to accept")
      }
    }
  }

  fun clearSavedInvite() = discardPendingInviteForNewOne()

  fun discardPendingInviteForNewOne() {
    viewModelScope.launch {
      sessionStore.clearPendingInvite()
      _authUiMeta.value = _authUiMeta.value.copy(inviteFailureMessage = null, authErrorMessage = null)
      _snackMessages.tryEmit("Invite cleared — open or paste a new waiter invite link")
    }
  }

  fun switchAccountForPendingInvite() {
    restaurantFetchJob?.cancel()
    foregroundRevalidationJob?.cancel()
    restaurantEpoch++
    activeAccountGuardScope = ""
    activeRestaurantGuardId = ""
    clearCheckoutApprovalQr()
    _billQuote.value = null
    _fullScreenReadyAlert.value = null
    _cartByTable.value = emptyMap()
    _lastSyncByRestaurant.value = emptyMap()
    _subDestination.value = SubDestination.None
    _currentTab.value = MainTab.TABLES
    _isSignedOut.value = true
    val prevSignOut = pendingSignOutJob
    pendingSignOutJob = viewModelScope.launch {
      prevSignOut?.join()
      withContext(NonCancellable) {
        googleSignInGateway.signOut(app)
        repo.wipeProtectedTenantCache()
        settingsStore.clearAccountSpecificOnLogout()
        sessionStore.clearAuthSessionKeepPendingInvite()
        _authUiMeta.value = _authUiMeta.value.copy(
          isAuthLoading = false,
          isSyncingTables = false,
          authErrorMessage = null,
          inviteFailureMessage = null,
          tableSyncError = null,
          supportedActionsByRestaurant = emptyMap()
        )
        _snackMessages.tryEmit("Signed out — sign in with another Google account to retry invite")
      }
    }
  }

  private suspend fun acceptPendingInviteIfPossible(sessionToken: String?, googleIdToken: String?) {
    inviteAcceptMutex.withLock {
      val snap = sessionStore.getSessionSnapshot()
      val inviteToken = snap.pendingInviteToken ?: run {
        _authUiMeta.value = _authUiMeta.value.copy(isAuthLoading = false)
        return
      }
      val res = restroApi.acceptPrivateInvite(
        sessionToken = sessionToken,
        googleIdToken = googleIdToken,
        inviteToken = inviteToken,
        requestedRole = "waiter"
      )
      res.onSuccess { accepted ->
        if (accepted.role != StaffRole.WAITER || !accepted.membershipActive) {
          val hasLiveAuth = sessionStore.getSessionSnapshot().isLiveAuthenticated
          _isSignedOut.value = !hasLiveAuth
          _authUiMeta.value = _authUiMeta.value.copy(
            isAuthLoading = false,
            inviteFailureMessage = "This invite could not be accepted as an active waiter membership. Switch accounts or get a new waiter invite."
          )
          return@onSuccess
        }

        if (!accepted.sessionToken.isNullOrBlank()) {
          sessionStore.updateLiveToken(
            sessionToken = accepted.sessionToken,
            expiresAtMillis = accepted.expiresAtMillis ?: snap.expiresAtMillis
          )
        }
        val accountScope = snap.accountScope
          ?: snap.staffId
          ?: snap.staffEmail?.takeIf { it.isNotBlank() }?.let { AccountIdentityHelper.deriveAccountScope(googleIdToken, it) }
          ?: AccountIdentityHelper.deriveAccountScope(googleIdToken, "")
        val staffName = snap.staffName ?: snap.staffEmail ?: "Waiter"

        val epoch = ++restaurantEpoch
        activeAccountGuardScope = accountScope
        activeRestaurantGuardId = accepted.restaurantId

        if (accepted.payLaterSecret.length == 64) {
          sessionStore.addPayLaterKey(accountScope, accepted.restaurantId, accepted.payLaterSecret)
        }
        repo.applyAcceptedInviteToCache(
          accountScope = accountScope,
          staffName = staffName,
          invite = accepted,
          guard = buildTenantWriteGuard(epoch, accountScope, accepted.restaurantId, requireSignedIn = false)
        )
        _authUiMeta.value = _authUiMeta.value.copy(
          supportedActionsByRestaurant = _authUiMeta.value.supportedActionsByRestaurant +
            (accepted.restaurantId to accepted.supportedActions)
        )

        sessionStore.clearPendingInvite()
        settingsStore.setActiveRestaurantId(accepted.restaurantId)
        _isSignedOut.value = false
        _authUiMeta.value = _authUiMeta.value.copy(
          isAuthLoading = false,
          isSyncingTables = true,
          authErrorMessage = null,
          inviteFailureMessage = null,
          tableSyncError = null
        )
        refreshActiveRestaurantTablesInternal(epoch, accepted.restaurantId, bypassTtl = true)
        _snackMessages.tryEmit("Joined ${accepted.restaurantName} as ${accepted.role.labelEn}")
      }.onFailure { err ->
        when (err) {
          is RestroApiException.InviteRejected, is RestroApiException.Forbidden -> {
            val hasLiveAuth = sessionStore.getSessionSnapshot().isLiveAuthenticated
            _isSignedOut.value = !hasLiveAuth
            _authUiMeta.value = _authUiMeta.value.copy(
              isAuthLoading = false,
              inviteFailureMessage = "This invite could not be accepted for the current Google account. You can switch accounts or get a new invite."
            )
          }
          is RestroApiException.Unauthenticated -> {
            handleSessionExpiredOrRevoked(err.message ?: "Session rejected while accepting invite.")
          }
          else -> {
            val hasLiveAuth = sessionStore.getSessionSnapshot().isLiveAuthenticated
            _isSignedOut.value = !hasLiveAuth
            _authUiMeta.value = _authUiMeta.value.copy(
              isAuthLoading = false,
              authErrorMessage = err.message ?: "Network error accepting invite. Your link is saved — retry when online."
            )
          }
        }
      }
    }
  }

  fun refreshActiveRestaurantTables() {
    val state = uiState.value
    if (state.isSignedOut || state.authMode != AuthSessionMode.RESTRO_LIVE || !state.hasActiveMembership) return
    val restId = state.activeRestaurant.id
    if (restId.isBlank()) return
    val epoch = restaurantEpoch
    restaurantFetchJob?.cancel()
    restaurantFetchJob = viewModelScope.launch {
      refreshActiveRestaurantTablesInternal(epoch, restId, bypassTtl = true)
    }
  }

  private fun buildTenantWriteGuard(
    expectedEpoch: Long,
    expectedAccountScope: String,
    expectedRestaurantId: String,
    requireSignedIn: Boolean = true
  ): TenantWriteGuard = TenantWriteGuard {
    expectedEpoch == restaurantEpoch &&
      (!requireSignedIn || !_isSignedOut.value) &&
      activeAccountGuardScope == expectedAccountScope &&
      (expectedRestaurantId.isBlank() || activeRestaurantGuardId == expectedRestaurantId)
  }

  private suspend fun refreshActiveRestaurantTablesInternal(
    expectedEpoch: Long,
    restaurantId: String,
    bypassTtl: Boolean = false,
    afterMutation: Boolean = false
  ) {
    // A confirmed mutation needs a read that started after its acknowledgement.
    val minimumGeneration = synchronized(inFlightSyncLock) {
      if (afterMutation) lastStartedSyncGeneration + 1L else 0L
    }
    val syncKey = "$expectedEpoch:$restaurantId"

    while (true) {
      currentCoroutineContext().ensureActive()
      if (expectedEpoch != restaurantEpoch || activeRestaurantGuardId != restaurantId || _isSignedOut.value) return
      val snap = sessionStore.getSessionSnapshot()
      val token = snap.sessionToken
      if (snap.authMode != AuthSessionMode.RESTRO_LIVE || token.isNullOrBlank()) return
      val accountScope = snap.accountScope ?: activeAccountGuardScope
      val guard = buildTenantWriteGuard(expectedEpoch, accountScope, restaurantId)
      if (!guard.isValid()) return
      if (snap.isExpiredAt(currentTimeMillis())) {
        handleSessionExpiredOrRevoked("Session expired. Sign in again to refresh tables.")
        return
      }
      if (!restroApi.isConfigured()) return

      if (!bypassTtl && !afterMutation) {
        val lastSync = _lastSyncByRestaurant.value[restaurantId]
        val now = currentTimeMillis()
        if (lastSync != null && (now - lastSync) < FOREGROUND_REVALIDATION_TTL_MS) return
      }

      val (flight, ownsFlight) = synchronized(inFlightSyncLock) {
        // A different caller may already have completed the required fresh read.
        if (afterMutation && lastCompletedSyncKey == syncKey &&
          lastCompletedSyncGeneration >= minimumGeneration) return
        val existing = inFlightTableSync[syncKey]
        if (existing != null && !existing.completion.isCompleted) {
          existing to false
        } else {
          val created = TableSyncFlight(++lastStartedSyncGeneration)
          inFlightTableSync[syncKey] = created
          created to true
        }
      }

      if (!ownsFlight) {
        try {
          flight.completion.await()
        } catch (cancelled: CancellationException) {
          // Retry only if this waiter itself is still active; recheck tenant.
          currentCoroutineContext().ensureActive()
          if (!afterMutation) throw cancelled
          continue
        }
        if (!afterMutation || flight.generation >= minimumGeneration) return
        // A pre-mutation read cannot satisfy a post-mutation refresh.
        continue
      }

      var outcome: Result<TablesResponse>? = null
      var failure: Throwable? = null
      _authUiMeta.value = _authUiMeta.value.copy(isSyncingTables = true, tableSyncError = null)
      try {
        val res = executeTablesSyncWithBackoff(token, restaurantId, guard)
        outcome = res

        // The epoch/account/restaurant guard is authoritative; combined UI flows may lag a persisted switch.
        if (!guard.isValid()) return

        res.onSuccess { payload ->
          val syncedAt = currentTimeMillis()
          _tickerMillis.value = syncedAt
          _lastSyncByRestaurant.update { it + (payload.restaurantId to syncedAt) }
          _authUiMeta.value = _authUiMeta.value.copy(
            isSyncingTables = false,
            tableSyncError = null,
            supportedActionsByRestaurant = _authUiMeta.value.supportedActionsByRestaurant +
              (payload.restaurantId to payload.supportedActions)
          )
        }.onFailure { err ->
          if (err is CancellationException) return@onFailure
          when {
            err is RestroApiException.Unauthenticated -> {
              handleSessionExpiredOrRevoked(err.message ?: "Session expired. Please sign in again.")
            }
            err is RestroApiException.Forbidden && isMembershipRevocationCode(err.code) -> {
              handleSingleRestaurantRevocation(token, accountScope, snap.staffName ?: snap.staffEmail ?: "Waiter", restaurantId)
            }
            else -> {
              _authUiMeta.value = _authUiMeta.value.copy(
                isSyncingTables = false,
                tableSyncError = err.message ?: "Network error syncing data — showing cached view."
              )
            }
          }
        }
      } catch (err: Throwable) {
        failure = err
        throw err
      } finally {
        // Do not release the flight until all cache writes and state updates end.
        synchronized(inFlightSyncLock) {
          if (inFlightTableSync[syncKey] === flight) {
            if (failure == null && outcome?.isSuccess == true && guard.isValid()) {
              lastCompletedSyncKey = syncKey
              lastCompletedSyncGeneration = flight.generation
            }
            inFlightTableSync.remove(syncKey)
          }
        }
        val error = failure
        when {
          error is CancellationException -> flight.completion.cancel(error)
          error != null -> flight.completion.completeExceptionally(error)
          else -> flight.completion.complete(checkNotNull(outcome))
        }
      }
      return
    }
  }

  private suspend fun executeTablesSyncWithBackoff(
    token: String,
    restaurantId: String,
    guard: TenantWriteGuard
  ): Result<TablesResponse> {
    var attempt = 0
    while (true) {
      if (!guard.isValid()) {
        return Result.failure(CancellationException("Tenant switched before sync"))
      }
      val res = repo.syncAllAuthorizedRestaurantData(token, restaurantId, guard)
      if (res.isSuccess) return res
      val err = res.exceptionOrNull()!!
      if (err is CancellationException) throw err
      val retryable = err is RestroApiException.RateLimited || err is RestroApiException.TransientNetwork
      if (!retryable || attempt >= MAX_SYNC_RETRIES) {
        return res
      }
      val waitMs = when (err) {
        is RestroApiException.RateLimited -> {
          (err.retryAfterMillis ?: ((1_000L shl attempt) + Random.nextLong(150L, 450L))).coerceIn(250L, 60_000L)
        }
        else -> ((1_000L shl attempt) + Random.nextLong(150L, 450L))
      }
      attempt++
      suspendBackoff(waitMs)
    }
  }

  private suspend fun handleSingleRestaurantRevocation(
    sessionToken: String,
    accountScope: String,
    staffName: String,
    revokedRestaurantId: String
  ) {
    if (_isSignedOut.value || activeAccountGuardScope != accountScope ||
      activeRestaurantGuardId != revokedRestaurantId) return

    // Invalidate old reads before removing the revoked tenant's data.
    val expectedEpoch = ++restaurantEpoch
    _fullScreenReadyAlert.value = null
    val revokedGuard = buildTenantWriteGuard(expectedEpoch, accountScope, revokedRestaurantId)
    _authUiMeta.value = _authUiMeta.value.copy(isSyncingTables = true, tableSyncError = null)
    repo.purgeSingleRestaurantCache(revokedRestaurantId, revokedGuard)
    if (!revokedGuard.isValid()) return
    _lastSyncByRestaurant.update { it - revokedRestaurantId }
    _cartByTable.value = emptyMap()

    val memRes = restroApi.fetchMemberships(sessionToken)
    if (!revokedGuard.isValid()) return
    memRes.onSuccess { (restaurants, memberships) ->
      val validWaiters = memberships.filter { repo.isAuthorizedWaiterMembership(it) && it.restaurantId != revokedRestaurantId }
      val nextRestId = validWaiters.firstOrNull()?.restaurantId.orEmpty()
      activeRestaurantGuardId = nextRestId
      val nextGuard = buildTenantWriteGuard(expectedEpoch, accountScope, nextRestId)
      repo.applyMembershipsToCache(
        accountScope = accountScope,
        staffName = staffName,
        restaurants = restaurants,
        memberships = validWaiters,
        guard = nextGuard
      )
      if (!nextGuard.isValid()) return
      _authUiMeta.value = _authUiMeta.value.copy(
        supportedActionsByRestaurant = restaurants.associate { it.id to it.supportedActions }
      )
      if (nextRestId.isNotBlank()) {
        // Keep syncing true until the selection is persisted and its fresh read finishes.
        settingsStore.setActiveRestaurantId(nextRestId)
        if (!nextGuard.isValid()) return
        val nextName = restaurants.firstOrNull { it.id == nextRestId }?.name ?: nextRestId
        _snackMessages.tryEmit("Access to previous restaurant removed — switched to $nextName")
        refreshActiveRestaurantTablesInternal(expectedEpoch, nextRestId, bypassTtl = true)
      } else {
        settingsStore.clearAccountSpecificOnLogout()
        if (!nextGuard.isValid()) return
        _authUiMeta.value = _authUiMeta.value.copy(
          isSyncingTables = false,
          tableSyncError = "No active waiter restaurant membership assigned to this account."
        )
      }
    }.onFailure { err ->
      if (!revokedGuard.isValid()) return@onFailure
      if (err is RestroApiException.Unauthenticated) {
        handleSessionExpiredOrRevoked(err.message ?: "Session expired. Sign in again.")
      } else {
        activeRestaurantGuardId = ""
        settingsStore.clearAccountSpecificOnLogout()
        if (expectedEpoch != restaurantEpoch || activeAccountGuardScope != accountScope) return@onFailure
        _authUiMeta.value = _authUiMeta.value.copy(
          isSyncingTables = false,
          tableSyncError = "Access revoked for this restaurant."
        )
      }
    }
  }

  private suspend fun handleSessionExpiredOrRevoked(reason: String) {
    withContext(NonCancellable) {
      val callerJob = coroutineContext[Job]
      val inFlightJob = restaurantFetchJob
      restaurantFetchJob = null
      if (inFlightJob != null && inFlightJob != callerJob) {
        inFlightJob.cancel()
      }
      foregroundRevalidationJob?.cancel()
      foregroundRevalidationJob = null
      restaurantEpoch++
      activeAccountGuardScope = ""
      activeRestaurantGuardId = ""
      clearCheckoutApprovalQr()
      _billQuote.value = null
      _fullScreenReadyAlert.value = null
      _cartByTable.value = emptyMap()
      _lastSyncByRestaurant.value = emptyMap()
      _subDestination.value = SubDestination.None
      _currentTab.value = MainTab.TABLES
      googleSignInGateway.signOut(app)
      repo.wipeProtectedTenantCache()
      settingsStore.clearAccountSpecificOnLogout()
      sessionStore.clearAuthSessionKeepPendingInvite()
      _isSignedOut.value = true
      _authUiMeta.value = _authUiMeta.value.copy(
        isAuthLoading = false,
        isSyncingTables = false,
        authErrorMessage = reason,
        inviteFailureMessage = null,
        tableSyncError = null,
        supportedActionsByRestaurant = emptyMap()
      )
    }
  }

  // --- Navigation & UI Settings ---

  fun selectTab(tab: MainTab) {
    _currentTab.value = tab
    _subDestination.value = SubDestination.None
    clearCheckoutApprovalQr()
  }

  fun openTableDetail(tableId: String) {
    _billQuote.value = null
    _subDestination.value = SubDestination.TableDetail(tableId)
  }

  fun openOrderEntry(tableId: String) {
    _subDestination.value = SubDestination.OrderEntry(tableId)
  }

  fun openReportsAndHub() {
    clearCheckoutApprovalQr()
    _subDestination.value = SubDestination.ReportsAndHub
  }

  fun openFloorPlanEditor() {
    _subDestination.value = SubDestination.FloorPlanEditor
  }

  fun openCheckoutApprovalQr(tableId: String) {
    _checkoutProofError.value = null
    _subDestination.value = SubDestination.CheckoutApprovalQr(tableId)
  }

  fun navigateBackFromSub() {
    val current = _subDestination.value
    clearCheckoutApprovalQr()
    _billQuote.value = null
    _subDestination.value = when (current) {
      is SubDestination.OrderEntry -> SubDestination.TableDetail(current.tableId)
      is SubDestination.CheckoutApprovalQr -> SubDestination.TableDetail(current.tableId)
      else -> SubDestination.None
    }
  }

  fun dismissFullScreenAlert() {
    _fullScreenReadyAlert.value = null
  }

  fun showFullScreenAlert(alert: ServiceAlertEntity) {
    _fullScreenReadyAlert.value = alert
    if (isAppInForeground) {
      ServeDeskAlertService.vibrateAndChime(app)
    }
  }

  fun toggleLanguage() {
    viewModelScope.launch {
      val next = if (uiState.value.settings.language == AppLanguage.ENGLISH) AppLanguage.HINDI else AppLanguage.ENGLISH
      settingsStore.setLanguage(next)
    }
  }

  fun setKitchenLanguage(lang: AppLanguage) {
    viewModelScope.launch { settingsStore.setKitchenLanguage(lang) }
  }

  fun setDarkTheme(enabled: Boolean) {
    viewModelScope.launch { settingsStore.setDarkTheme(enabled) }
  }

  fun switchRestaurant(restaurantId: String) {
    val current = uiState.value
    val hasActive = current.memberships.any {
      it.restaurantId == restaurantId &&
        it.staffId == current.activeStaff.id &&
        it.isActive &&
        it.role == StaffRole.WAITER
    }
    if (!hasActive) {
      _snackMessages.tryEmit("You do not have an active waiter membership for that restaurant")
      return
    }
    if (restaurantId == activeRestaurantGuardId && restaurantId == current.activeRestaurant.id) return
    _fullScreenReadyAlert.value = null
    val epoch = ++restaurantEpoch
    activeRestaurantGuardId = restaurantId
    restaurantFetchJob?.cancel()
    foregroundRevalidationJob?.cancel()
    clearCheckoutApprovalQr()
    _checkoutProofError.value = null
    _billQuote.value = null
    _cartByTable.value = emptyMap()
    _subDestination.value = SubDestination.None
    _currentTab.value = MainTab.TABLES
    _authUiMeta.value = _authUiMeta.value.copy(isSyncingTables = true, tableSyncError = null)

    restaurantFetchJob = viewModelScope.launch {
      settingsStore.setActiveRestaurantId(restaurantId)
      refreshActiveRestaurantTablesInternal(epoch, restaurantId, bypassTtl = true)
      if (epoch == restaurantEpoch) {
        _snackMessages.tryEmit("Switched restaurant")
      }
    }
  }

  fun signOut() {
    restaurantFetchJob?.cancel()
    foregroundRevalidationJob?.cancel()
    restaurantEpoch++
    activeAccountGuardScope = ""
    activeRestaurantGuardId = ""
    clearCheckoutApprovalQr()
    _checkoutProofError.value = null
    _billQuote.value = null
    _fullScreenReadyAlert.value = null
    _cartByTable.value = emptyMap()
    _lastSyncByRestaurant.value = emptyMap()
    _subDestination.value = SubDestination.None
    _currentTab.value = MainTab.TABLES
    _isSignedOut.value = true
    val prevSignOut = pendingSignOutJob
    pendingSignOutJob = viewModelScope.launch {
      prevSignOut?.join()
      withContext(NonCancellable) {
        googleSignInGateway.signOut(app)
        repo.wipeProtectedTenantCache()
        settingsStore.clearAccountSpecificOnLogout()
        sessionStore.clearAuthSessionKeepPendingInvite()
        _authUiMeta.value = AuthUiMeta()
        _snackMessages.tryEmit("Signed out • Approval QR & session cleared")
      }
    }
  }

  fun triggerManualSync() {
    if (!inFlightActions.add("manual_sync")) return
    viewModelScope.launch {
      try {
        val snap = sessionStore.getSessionSnapshot()
        if (snap.isLiveAuthenticated) {
          verifyMembershipsAndRefreshTables(snap)
        } else {
          syncEngine.refreshNetworkState()
        }
      } finally {
        inFlightActions.remove("manual_sync")
      }
    }
  }

  fun updateTimers(yellowMin: Int, redMin: Int, escalationSec: Int) {
    viewModelScope.launch {
      settingsStore.setTimers(yellowMin, redMin, escalationSec)
      _snackMessages.tryEmit("Alert & pacing timers updated")
    }
  }

  fun toggleGroupingSidePanel() {
    viewModelScope.launch {
      settingsStore.setShowGroupingSidePanel(!uiState.value.settings.showGroupingSidePanel)
    }
  }

  fun showSnackbarMessage(msg: String) {
    _snackMessages.tryEmit(msg)
  }

  // --- Per-Table ViewModel Cart Management ---

  fun addOrderDraftItem(tableId: String, draft: OrderDraftItem) {
    _cartByTable.update { map ->
      val current = map[tableId] ?: TableCartState(tableId = tableId)
      map + (tableId to current.copy(
        items = current.items + draft,
        submissionError = null
      ))
    }
  }

  fun updateOrderDraftItem(tableId: String, index: Int, updated: OrderDraftItem) {
    _cartByTable.update { map ->
      val current = map[tableId] ?: return@update map
      if (index !in current.items.indices) return@update map
      val mutable = current.items.toMutableList()
      if (updated.quantity <= 0) mutable.removeAt(index) else mutable[index] = updated
      map + (tableId to current.copy(items = mutable, submissionError = null))
    }
  }

  fun updateOrderDraftItemQuantity(tableId: String, index: Int, quantity: Int) {
    _cartByTable.update { map ->
      val current = map[tableId] ?: return@update map
      if (index !in current.items.indices) return@update map
      val mutable = current.items.toMutableList()
      if (quantity <= 0) {
        mutable.removeAt(index)
      } else {
        mutable[index] = mutable[index].copy(quantity = quantity)
      }
      map + (tableId to current.copy(items = mutable, submissionError = null))
    }
  }

  fun removeOrderDraftItem(tableId: String, index: Int) {
    _cartByTable.update { map ->
      val current = map[tableId] ?: return@update map
      if (index !in current.items.indices) return@update map
      val mutable = current.items.toMutableList()
      mutable.removeAt(index)
      map + (tableId to current.copy(items = mutable, submissionError = null))
    }
  }

  fun clearTableCart(tableId: String) {
    _cartByTable.update { map -> map - tableId }
  }

  // --- Customer Menu QR & Checkout Approval QR ---

  fun clearCheckoutApprovalQr() {
    _checkoutProofState.value = null
  }

  fun generateOrRefreshCheckoutApprovalQr(tableId: String) {
    val state = uiState.value
    if (state.isSignedOut || !state.hasActiveMembership) {
      clearCheckoutApprovalQr()
      _checkoutProofError.value = "Signed out. Sign in to generate approval QR."
      return
    }
    if (!state.activeRestaurant.supportsCheckoutApprovalQr) {
      clearCheckoutApprovalQr()
      _checkoutProofError.value = "Checkout Approval QR is disabled by restaurant policy for ${state.activeRestaurant.name}."
      return
    }
    val restaurant = state.activeRestaurant.id
    val table = state.tables.firstOrNull { it.id == tableId && it.restaurantId == restaurant } ?: return
    val epoch = restaurantEpoch
    viewModelScope.launch {
      val key = try {
        sessionStore.payLaterKey(state.activeStaff.id, restaurant)
      } catch (cancel: kotlinx.coroutines.CancellationException) {
        throw cancel
      } catch (_: Exception) { null }
      if (epoch != restaurantEpoch || _subDestination.value != SubDestination.CheckoutApprovalQr(tableId)) return@launch
      val now = System.currentTimeMillis()
      if (key == null || !key.first.matches(Regex("[a-f0-9]{64}")) || now >= key.second) {
        clearCheckoutApprovalQr()
        _checkoutProofError.value = "Sign in again to enable Pay Later."
        return@launch
      }
      val start = now / PayLater.STEP * PayLater.STEP
      val label = table.tableNumberLabel.ifBlank { table.tableNumber.toString() }
      val payload = PayLater.payload(key.first, restaurant, label, now)
      _checkoutProofError.value = null
      _checkoutProofState.value = ActiveCheckoutProof(
        ApprovalToken(restaurantId = restaurant, tableId = tableId, tableNumber = table.tableNumber,
          waiterId = state.activeStaff.id, deviceKeyId = "TOTP", issuedAtMillis = start,
          expiresAtMillis = minOf(start + PayLater.STEP, key.second), redemptionId = ""),
        payload
      )
    }
  }

  fun resolveCustomerMenuUrl(table: RestaurantTableEntity): String? {
    return repo.resolveCustomerMenuUrl(uiState.value.activeRestaurant, table)
  }

  fun ensureFreshTableQrIfNeeded(tableId: String) {
    val state = uiState.value
    val restId = state.activeRestaurant.id
    if (state.isSignedOut || !state.hasActiveMembership || restId.isBlank()) return
    val table = state.tables.firstOrNull { it.id == tableId } ?: return
    val lastSync = _lastSyncByRestaurant.value[restId]
    val now = currentTimeMillis()
    val isFresh = table.confirmedMenuPath != null &&
      lastSync != null &&
      (now - lastSync) < FOREGROUND_REVALIDATION_TTL_MS
    if (isFresh) return
    refreshTableMenuToken(tableId)
  }

  fun refreshTableMenuToken(tableId: String) {
    if (!inFlightActions.add("refresh_token:$tableId")) return
    viewModelScope.launch {
      try {
        val snap = sessionStore.getSessionSnapshot()
        val token = snap.sessionToken
        val restId = uiState.value.activeRestaurant.id
        if (token.isNullOrBlank() || restId.isBlank()) return@launch
        val epoch = restaurantEpoch
        val guard = buildTenantWriteGuard(epoch, snap.accountScope ?: activeAccountGuardScope, restId)
        val res = repo.refreshTableMenuTokenFromServer(restId, tableId, token, guard)
        res.onSuccess {
          val syncedAt = currentTimeMillis()
          _lastSyncByRestaurant.update { it + (restId to syncedAt) }
          _snackMessages.tryEmit("Confirmed customer menu URL loaded")
        }.onFailure { err ->
          if (err !is CancellationException) {
            handleApiFailure(err, restaurantId = restId, isTenantAction = true)
          }
        }
      } finally {
        inFlightActions.remove("refresh_token:$tableId")
      }
    }
  }

  fun rotateTableMenuTokenAsOwner(tableId: String) {
    if (!inFlightActions.add("rotate_menu:$tableId")) return
    viewModelScope.launch {
      try {
        val token = sessionStore.getSessionSnapshot().sessionToken
          ?: run {
            handleSessionExpiredOrRevoked("Session expired. Sign in again.")
            return@launch
          }
        val res = repo.rotateTableMenuTokenAsOwner(
          sessionToken = token,
          tableId = tableId,
          actor = uiState.value.activeStaff,
          idempotencyKey = UUID.randomUUID().toString()
        )
        res.onFailure { err ->
          handleApiFailure(err, restaurantId = uiState.value.activeRestaurant.id, isTenantAction = false)
        }
      } finally {
        inFlightActions.remove("rotate_menu:$tableId")
      }
    }
  }

  // --- Live Restro Floor, Ordering, Kitchen, Alerts, Menu & Billing Actions ---

  fun seatTable(tableId: String, guestCount: Int, openOrderAfter: Boolean = false) {
    if (!uiState.value.supportsLiveAction("SEAT_TABLE")) {
      _snackMessages.tryEmit("Table seating requires live backend support.")
      return
    }
    if (!inFlightActions.add("seat:$tableId")) return
    viewModelScope.launch {
      _isSubmittingAction.value = true
      try {
        val (token, restaurantId) = requireLiveSessionAndRestaurant() ?: return@launch
        val epoch = restaurantEpoch
        val res = restroApi.submitTableAction(
          sessionToken = token,
          restaurantId = restaurantId,
          tableId = tableId,
          action = "SEAT_TABLE",
          idempotencyKey = UUID.randomUUID().toString(),
          payloadJson = JSONObject().put("guestCount", guestCount.coerceIn(1, 20))
        )
        res.onSuccess {
          refreshActiveRestaurantTablesInternal(epoch, restaurantId, bypassTtl = true, afterMutation = true)
          _snackMessages.tryEmit("Table seated ($guestCount guests)")
          if (openOrderAfter) {
            _subDestination.value = SubDestination.OrderEntry(tableId)
          }
        }.onFailure { err ->
          handleApiFailure(err, restaurantId = restaurantId, isTenantAction = true)
        }
      } finally {
        _isSubmittingAction.value = false
        inFlightActions.remove("seat:$tableId")
      }
    }
  }

  fun moveOrder(fromTableId: String, toTableId: String) {
    if (!uiState.value.supportsLiveAction("MOVE_TABLE")) {
      _snackMessages.tryEmit("Move table is unavailable on this backend.")
      return
    }
    if (!inFlightActions.add("move:$fromTableId:$toTableId")) return
    viewModelScope.launch {
      _isSubmittingAction.value = true
      try {
        val (token, restaurantId) = requireLiveSessionAndRestaurant() ?: return@launch
        val epoch = restaurantEpoch
        val res = restroApi.submitTableAction(
          sessionToken = token,
          restaurantId = restaurantId,
          tableId = fromTableId,
          action = "MOVE_TABLE",
          idempotencyKey = UUID.randomUUID().toString(),
          payloadJson = JSONObject().put("targetTableId", toTableId)
        )
        res.onSuccess {
          refreshActiveRestaurantTablesInternal(epoch, restaurantId, bypassTtl = true, afterMutation = true)
          _snackMessages.tryEmit("Order moved to new table")
          _subDestination.value = SubDestination.TableDetail(toTableId)
        }.onFailure { err ->
          handleApiFailure(err, restaurantId = restaurantId, isTenantAction = true)
        }
      } finally {
        _isSubmittingAction.value = false
        inFlightActions.remove("move:$fromTableId:$toTableId")
      }
    }
  }

  fun mergeTables(primaryTableId: String, secondaryTableId: String) {
    if (!uiState.value.supportsLiveAction("MERGE_TABLES")) {
      _snackMessages.tryEmit("Merge tables is unavailable on this backend.")
      return
    }
    if (!inFlightActions.add("merge:$primaryTableId:$secondaryTableId")) return
    viewModelScope.launch {
      _isSubmittingAction.value = true
      try {
        val (token, restaurantId) = requireLiveSessionAndRestaurant() ?: return@launch
        val epoch = restaurantEpoch
        val res = restroApi.submitTableAction(
          sessionToken = token,
          restaurantId = restaurantId,
          tableId = secondaryTableId,
          action = "MERGE_TABLES",
          idempotencyKey = UUID.randomUUID().toString(),
          payloadJson = JSONObject().put("targetTableId", primaryTableId)
        )
        res.onSuccess {
          refreshActiveRestaurantTablesInternal(epoch, restaurantId, bypassTtl = true, afterMutation = true)
          _snackMessages.tryEmit("Tables merged into single bill")
        }.onFailure { err ->
          handleApiFailure(err, restaurantId = restaurantId, isTenantAction = true)
        }
      } finally {
        _isSubmittingAction.value = false
        inFlightActions.remove("merge:$primaryTableId:$secondaryTableId")
      }
    }
  }

  fun markBillPending(tableId: String) {
    if (!uiState.value.supportsLiveAction("MARK_BILL_PENDING")) {
      _snackMessages.tryEmit("Bill status updates are unavailable on this backend.")
      return
    }
    if (!inFlightActions.add("bill_pending:$tableId")) return
    viewModelScope.launch {
      _isSubmittingAction.value = true
      try {
        val (token, restaurantId) = requireLiveSessionAndRestaurant() ?: return@launch
        val epoch = restaurantEpoch
        val res = restroApi.submitTableAction(
          sessionToken = token,
          restaurantId = restaurantId,
          tableId = tableId,
          action = "MARK_BILL_PENDING",
          idempotencyKey = UUID.randomUUID().toString()
        )
        res.onSuccess {
          refreshActiveRestaurantTablesInternal(epoch, restaurantId, bypassTtl = true, afterMutation = true)
          _snackMessages.tryEmit("Table marked Bill Pending")
        }.onFailure { err ->
          handleApiFailure(err, restaurantId = restaurantId, isTenantAction = true)
        }
      } finally {
        _isSubmittingAction.value = false
        inFlightActions.remove("bill_pending:$tableId")
      }
    }
  }

  fun submitOrder(
    tableId: String,
    drafts: List<OrderDraftItem> = _cartByTable.value[tableId]?.items.orEmpty()
  ) {
    if (drafts.isEmpty()) return
    if (!uiState.value.supportsLiveAction("SUBMIT_ORDER")) {
      val msg = "Live order submission is unavailable until the backend order endpoint is enabled."
      _cartByTable.update { map ->
        val current = map[tableId] ?: TableCartState(tableId, drafts)
        map + (tableId to current.copy(submissionError = msg))
      }
      _snackMessages.tryEmit(msg)
      return
    }
    if (!inFlightActions.add("submit_order:$tableId")) return
    viewModelScope.launch {
      _isSubmittingAction.value = true
      try {
        val (token, restaurantId) = requireLiveSessionAndRestaurant() ?: return@launch
        val epoch = restaurantEpoch
        val existingCart = _cartByTable.value[tableId]
        val stableIdempotencyKey = existingCart?.draftSubmissionId ?: UUID.randomUUID().toString()
        val table = uiState.value.tables.firstOrNull { it.id == tableId }
        val guestCount = (table?.guestCount ?: 0).coerceAtLeast(1)

        val remoteDtos = drafts.map { draft ->
          val combinedNotes = listOfNotNull(
            draft.instructions.trim().takeIf { it.isNotEmpty() },
            draft.allergyFlags.trim().takeIf { it.isNotEmpty() }?.let { "Allergy: $it" }
          ).joinToString(" · ")
          RemoteOrderDraftDto(
            menuItemId = repo.rawBackendId(draft.menuItem.id, restaurantId),
            quantity = draft.quantity,
            seatNumber = draft.seatNumber,
            course = draft.menuItem.course,
            notes = combinedNotes,
            modifiers = draft.selectedModifiers,
            holdCourse = draft.holdCourse
          )
        }

        val submitRes = restroApi.submitOrder(
          sessionToken = token,
          restaurantId = restaurantId,
          tableId = tableId,
          guestCount = guestCount,
          holdOnSubmit = drafts.all { it.holdCourse },
          items = remoteDtos,
          idempotencyKey = stableIdempotencyKey
        )
        if (epoch != restaurantEpoch || activeRestaurantGuardId != restaurantId) return@launch
        submitRes.onSuccess {
          _cartByTable.update { map -> map - tableId }
          refreshActiveRestaurantTablesInternal(epoch, restaurantId, bypassTtl = true, afterMutation = true)
          _snackMessages.tryEmit("${drafts.sumOf { it.quantity }} dish(es) submitted")
          _subDestination.value = SubDestination.TableDetail(tableId)
        }.onFailure { err ->
          _cartByTable.update { map ->
            val current = map[tableId] ?: TableCartState(
              tableId = tableId,
              items = drafts,
              draftSubmissionId = stableIdempotencyKey
            )
            map + (tableId to current.copy(submissionError = err.message ?: "Order submission failed"))
          }
          handleApiFailure(err, restaurantId = restaurantId, isTenantAction = false)
        }
      } finally {
        _isSubmittingAction.value = false
        inFlightActions.remove("submit_order:$tableId")
      }
    }
  }

  fun fireHeldCourse(tableId: String, course: CourseType?) {
    if (!uiState.value.supportsLiveAction("FIRE_COURSE")) {
      _snackMessages.tryEmit("Fire course is unavailable on this backend.")
      return
    }
    val key = "fire_held:$tableId:${course?.name ?: "ALL"}"
    if (!inFlightActions.add(key)) return
    viewModelScope.launch {
      _isSubmittingAction.value = true
      try {
        val (token, restaurantId) = requireLiveSessionAndRestaurant() ?: return@launch
        val epoch = restaurantEpoch
        val targetCourses = if (course != null) {
          listOf(course)
        } else {
          uiState.value.orderLines
            .filter { it.tableId == tableId && it.status == DishItemStatus.HELD }
            .map { it.course }
            .distinct()
        }
        if (targetCourses.isEmpty()) {
          _snackMessages.tryEmit("No held dishes on this table")
          return@launch
        }
        var totalFired = 0
        for (c in targetCourses) {
          val res = restroApi.fireCourse(token, restaurantId, tableId, c)
          res.onSuccess { count -> totalFired += count }
            .onFailure { err ->
              handleApiFailure(err, restaurantId = restaurantId, isTenantAction = false)
              return@launch
            }
        }
        refreshActiveRestaurantTablesInternal(epoch, restaurantId, bypassTtl = true, afterMutation = true)
        _snackMessages.tryEmit("Fired $totalFired held dish(es) to kitchen")
      } finally {
        _isSubmittingAction.value = false
        inFlightActions.remove(key)
      }
    }
  }

  fun advanceDishStatus(orderLineId: String, nextStatus: DishItemStatus) {
    if (nextStatus != DishItemStatus.SERVED || !uiState.value.supportsLiveAction("SERVE_ORDER_LINE")) {
      _snackMessages.tryEmit("Order status updates are unavailable on this backend.")
      return
    }
    val key = "advance:$orderLineId:${nextStatus.name}"
    if (!inFlightActions.add(key)) return
    viewModelScope.launch {
      _isSubmittingAction.value = true
      try {
        val (token, restaurantId) = requireLiveSessionAndRestaurant() ?: return@launch
        val epoch = restaurantEpoch
        val res = restroApi.updateOrderItemStatus(token, restaurantId, orderLineId, nextStatus)
        res.onSuccess {
          refreshActiveRestaurantTablesInternal(epoch, restaurantId, bypassTtl = true, afterMutation = true)
          _snackMessages.tryEmit("Dish marked ${nextStatus.labelEn}")
        }.onFailure { err ->
          handleApiFailure(err, restaurantId = restaurantId, isTenantAction = false)
        }
      } finally {
        _isSubmittingAction.value = false
        inFlightActions.remove(key)
      }
    }
  }

  fun cancelOrderItem(orderLineId: String, reason: String) {
    if (!uiState.value.supportsLiveAction("CANCEL_ORDER_LINE")) {
      _snackMessages.tryEmit("Order item cancellation is unavailable on this backend.")
      return
    }
    if (!inFlightActions.add("cancel:$orderLineId")) return
    viewModelScope.launch {
      _isSubmittingAction.value = true
      try {
        val (token, restaurantId) = requireLiveSessionAndRestaurant() ?: return@launch
        val epoch = restaurantEpoch
        val cleanReason = reason.trim().ifEmpty { "Guest requested change" }
        val res = restroApi.cancelOrderItem(
          sessionToken = token,
          restaurantId = restaurantId,
          lineId = orderLineId,
          reason = cleanReason,
          idempotencyKey = UUID.randomUUID().toString()
        )
        res.onSuccess { wastagePaise ->
          refreshActiveRestaurantTablesInternal(epoch, restaurantId, bypassTtl = true, afterMutation = true)
          val msg = if (wastagePaise > 0L) {
            "Dish cancelled (wastage logged: ${PaiseBillMath.formatInrFromPaise(wastagePaise)})"
          } else {
            "Dish cancelled cleanly"
          }
          _snackMessages.tryEmit(msg)
        }.onFailure { err ->
          handleApiFailure(err, restaurantId = restaurantId, isTenantAction = false)
        }
      } finally {
        _isSubmittingAction.value = false
        inFlightActions.remove("cancel:$orderLineId")
      }
    }
  }

  fun quoteBill(
    tableId: String,
    splitMode: SplitMode,
    splitCount: Int,
    voluntaryTipPaise: Long
  ) {
    if (!uiState.value.supportsLiveAction("BILL_QUOTE")) {
      _snackMessages.tryEmit("Server bill quotes are unavailable on this backend.")
      return
    }
    viewModelScope.launch {
      _isLoadingBillQuote.value = true
      try {
        val (token, restaurantId) = requireLiveSessionAndRestaurant() ?: return@launch
        val res = restroApi.quoteBill(
          sessionToken = token,
          restaurantId = restaurantId,
          tableId = tableId,
          splitMode = splitMode.name,
          splitCount = splitCount.coerceIn(1, 12),
          voluntaryTipPaise = voluntaryTipPaise.coerceAtLeast(0L)
        )
        res.onSuccess { quote ->
          _billQuote.value = quote
        }.onFailure { err ->
          handleApiFailure(err, restaurantId = restaurantId, isTenantAction = false)
        }
      } finally {
        _isLoadingBillQuote.value = false
      }
    }
  }

  fun clearBillQuote() {
    _billQuote.value = null
  }

  fun settleBill(
    tableId: String,
    splitMode: SplitMode,
    splitParts: List<BillSplitPart>,
    voluntaryTipPaise: Long,
    paymentMethod: PaymentMethod
  ) {
    if (!inFlightActions.add("settle:$tableId")) return
    viewModelScope.launch {
      _isSubmittingAction.value = true
      try {
        repo.assertWaiterSettlementForbidden()
      } catch (err: Throwable) {
        handleApiFailure(err, restaurantId = uiState.value.activeRestaurant.id, isTenantAction = false)
      } finally {
        _isSubmittingAction.value = false
        inFlightActions.remove("settle:$tableId")
      }
    }
  }

  fun acceptQrOrder(qrOrderId: String, editedNotes: String? = null) {
    if (!uiState.value.supportsLiveAction("APPROVE_QR_ORDER")) {
      _snackMessages.tryEmit("QR inbox approval is unavailable on this backend.")
      return
    }
    if (!inFlightActions.add("accept_qr:$qrOrderId")) return
    viewModelScope.launch {
      _isSubmittingAction.value = true
      try {
        val (token, restaurantId) = requireLiveSessionAndRestaurant() ?: return@launch
        val epoch = restaurantEpoch
        val res = restroApi.approveQrOrder(
          sessionToken = token,
          restaurantId = restaurantId,
          qrOrderId = qrOrderId,
          editedNotes = editedNotes,
          idempotencyKey = UUID.randomUUID().toString()
        )
        res.onSuccess {
          refreshActiveRestaurantTablesInternal(epoch, restaurantId, bypassTtl = true, afterMutation = true)
          _snackMessages.tryEmit("QR order approved & sent to kitchen")
        }.onFailure { err ->
          handleApiFailure(err, restaurantId = restaurantId, isTenantAction = false)
        }
      } finally {
        _isSubmittingAction.value = false
        inFlightActions.remove("accept_qr:$qrOrderId")
      }
    }
  }

  fun rejectQrOrder(qrOrderId: String) {
    if (!uiState.value.supportsLiveAction("APPROVE_QR_ORDER")) {
      _snackMessages.tryEmit("QR inbox actions are unavailable on this backend.")
      return
    }
    if (!inFlightActions.add("reject_qr:$qrOrderId")) return
    viewModelScope.launch {
      _isSubmittingAction.value = true
      try {
        val (token, restaurantId) = requireLiveSessionAndRestaurant() ?: return@launch
        val epoch = restaurantEpoch
        val res = restroApi.rejectQrOrder(token, restaurantId, qrOrderId)
        res.onSuccess {
          refreshActiveRestaurantTablesInternal(epoch, restaurantId, bypassTtl = true, afterMutation = true)
          _snackMessages.tryEmit("QR order rejected")
        }.onFailure { err ->
          handleApiFailure(err, restaurantId = restaurantId, isTenantAction = false)
        }
      } finally {
        _isSubmittingAction.value = false
        inFlightActions.remove("reject_qr:$qrOrderId")
      }
    }
  }

  fun toggleSoldOut(menuItemId: String, soldOut: Boolean) {
    if (!uiState.value.canManageStock) {
      _snackMessages.tryEmit("Menu stock updates require restaurant permission.")
      return
    }
    if (!inFlightActions.add("sold_out:$menuItemId")) return
    viewModelScope.launch {
      try {
        val (token, restaurantId) = requireLiveSessionAndRestaurant() ?: return@launch
        val epoch = restaurantEpoch
        val item = uiState.value.menuItems.firstOrNull { it.id == menuItemId }
        val rawId = repo.rawBackendId(menuItemId, restaurantId)
        val res = restroApi.updateMenuItemStock(
          sessionToken = token,
          restaurantId = restaurantId,
          itemId = rawId,
          isSoldOut = soldOut,
          remainingQty = if (soldOut) 0 else item?.remainingQty,
          returnAtLabel = item?.scheduledReturnTime
        )
        res.onSuccess {
          refreshActiveRestaurantTablesInternal(epoch, restaurantId, bypassTtl = true, afterMutation = true)
          _snackMessages.tryEmit(if (soldOut) "Marked sold out on Waiter & QR menu" else "Dish restored to live menu")
        }.onFailure { err ->
          handleApiFailure(err, restaurantId = restaurantId, isTenantAction = false)
        }
      } finally {
        inFlightActions.remove("sold_out:$menuItemId")
      }
    }
  }

  fun updateStockAndReturn(menuItemId: String, qty: Int?, returnTime: String?) {
    if (!uiState.value.canManageStock) {
      _snackMessages.tryEmit("Menu stock updates require restaurant permission.")
      return
    }
    if (!inFlightActions.add("stock_update:$menuItemId")) return
    viewModelScope.launch {
      try {
        val (token, restaurantId) = requireLiveSessionAndRestaurant() ?: return@launch
        val epoch = restaurantEpoch
        val rawId = repo.rawBackendId(menuItemId, restaurantId)
        val soldOut = qty != null && qty <= 0
        val res = restroApi.updateMenuItemStock(
          sessionToken = token,
          restaurantId = restaurantId,
          itemId = rawId,
          isSoldOut = soldOut,
          remainingQty = qty,
          returnAtLabel = returnTime
        )
        res.onSuccess {
          refreshActiveRestaurantTablesInternal(epoch, restaurantId, bypassTtl = true, afterMutation = true)
          _snackMessages.tryEmit("Menu stock & schedule updated")
        }.onFailure { err ->
          handleApiFailure(err, restaurantId = restaurantId, isTenantAction = false)
        }
      } finally {
        inFlightActions.remove("stock_update:$menuItemId")
      }
    }
  }

  fun restoreAllSoldOutMenu() {
    if (!uiState.value.canManageStock) {
      _snackMessages.tryEmit("Menu stock updates require restaurant permission.")
      return
    }
    if (!inFlightActions.add("restore_all_menu")) return
    viewModelScope.launch {
      try {
        val (token, restaurantId) = requireLiveSessionAndRestaurant() ?: return@launch
        val epoch = restaurantEpoch
        val res = restroApi.restoreAllSoldOutMenu(token, restaurantId)
        res.onSuccess {
          refreshActiveRestaurantTablesInternal(epoch, restaurantId, bypassTtl = true, afterMutation = true)
          _snackMessages.tryEmit("Restored all sold-out dishes to Live")
        }.onFailure { err ->
          handleApiFailure(err, restaurantId = restaurantId, isTenantAction = false)
        }
      } finally {
        inFlightActions.remove("restore_all_menu")
      }
    }
  }

  fun toggleModifierSoldOut(mod: MenuModifierEntity) {
    if (!uiState.value.canManageStock) {
      _snackMessages.tryEmit("Menu modifier updates require restaurant permission.")
      return
    }
    if (!inFlightActions.add("mod_stock:${mod.id}")) return
    viewModelScope.launch {
      try {
        val (token, restaurantId) = requireLiveSessionAndRestaurant() ?: return@launch
        val epoch = restaurantEpoch
        val rawId = repo.rawBackendId(mod.id, restaurantId)
        val res = restroApi.updateModifierStock(token, restaurantId, rawId, !mod.isSoldOut)
        res.onSuccess {
          refreshActiveRestaurantTablesInternal(epoch, restaurantId, bypassTtl = true, afterMutation = true)
          _snackMessages.tryEmit("${mod.nameEn} marked ${if (!mod.isSoldOut) "sold out" else "available"}")
        }.onFailure { err ->
          handleApiFailure(err, restaurantId = restaurantId, isTenantAction = false)
        }
      } finally {
        inFlightActions.remove("mod_stock:${mod.id}")
      }
    }
  }

  fun acceptAlert(alertId: String) {
    if (!uiState.value.supportsLiveAction("ALERTS")) {
      _snackMessages.tryEmit("Alerts are unavailable on this backend.")
      return
    }
    if (!inFlightActions.add("accept_alert:$alertId")) return
    viewModelScope.launch {
      try {
        val (token, restaurantId) = requireLiveSessionAndRestaurant() ?: return@launch
        val epoch = restaurantEpoch
        val res = restroApi.ackAlert(token, restaurantId, alertId)
        res.onSuccess {
          if (_fullScreenReadyAlert.value?.id == alertId) {
            _fullScreenReadyAlert.value = null
          }
          refreshActiveRestaurantTablesInternal(epoch, restaurantId, bypassTtl = true, afterMutation = true)
          _snackMessages.tryEmit("Alert acknowledged")
        }.onFailure { err ->
          handleApiFailure(err, restaurantId = restaurantId, isTenantAction = false)
        }
      } finally {
        inFlightActions.remove("accept_alert:$alertId")
      }
    }
  }

  fun resolveAlert(alertId: String) {
    if (!uiState.value.supportsLiveAction("ALERTS")) {
      _snackMessages.tryEmit("Alerts are unavailable on this backend.")
      return
    }
    if (!inFlightActions.add("resolve_alert:$alertId")) return
    viewModelScope.launch {
      try {
        val (token, restaurantId) = requireLiveSessionAndRestaurant() ?: return@launch
        val epoch = restaurantEpoch
        val res = restroApi.resolveAlert(token, restaurantId, alertId)
        res.onSuccess {
          if (_fullScreenReadyAlert.value?.id == alertId) {
            _fullScreenReadyAlert.value = null
          }
          refreshActiveRestaurantTablesInternal(epoch, restaurantId, bypassTtl = true, afterMutation = true)
          _snackMessages.tryEmit("Alert resolved")
        }.onFailure { err ->
          handleApiFailure(err, restaurantId = restaurantId, isTenantAction = false)
        }
      } finally {
        inFlightActions.remove("resolve_alert:$alertId")
      }
    }
  }

  // --- Helpers ---

  private suspend fun requireLiveSessionAndRestaurant(): Pair<String, String>? {
    val snap = sessionStore.getSessionSnapshot()
    val token = snap.sessionToken
    if (snap.authMode != AuthSessionMode.RESTRO_LIVE || token.isNullOrBlank()) {
      _snackMessages.tryEmit("Please sign in with Google first.")
      return null
    }
    if (snap.isExpiredAt(currentTimeMillis())) {
      handleSessionExpiredOrRevoked("Your session expired. Sign in again.")
      return null
    }
    if (!restroApi.isConfigured()) {
      _snackMessages.tryEmit("Server endpoint is not configured.")
      return null
    }
    val restaurantId = uiState.value.activeRestaurant.id
    if (restaurantId.isBlank() || !uiState.value.hasActiveMembership) {
      _snackMessages.tryEmit("No active restaurant membership selected.")
      return null
    }
    return token to restaurantId
  }

  private fun isMembershipRevocationCode(code: String): Boolean {
    return code.uppercase() !in ACTION_LEVEL_FORBIDDEN_CODES
  }

  private suspend fun handleApiFailure(
    err: Throwable,
    restaurantId: String,
    isTenantAction: Boolean
  ) {
    when (err) {
      is RestroApiException.Unauthenticated -> {
        handleSessionExpiredOrRevoked(err.message ?: "Session expired. Please sign in again.")
      }
      is RestroApiException.Forbidden -> {
        if (isTenantAction && isMembershipRevocationCode(err.code) && restaurantId.isNotBlank()) {
          val snap = sessionStore.getSessionSnapshot()
          val token = snap.sessionToken
          if (!token.isNullOrBlank()) {
            handleSingleRestaurantRevocation(
              sessionToken = token,
              accountScope = snap.accountScope ?: activeAccountGuardScope,
              staffName = snap.staffName ?: snap.staffEmail ?: "Waiter",
              revokedRestaurantId = restaurantId
            )
          } else {
            handleSessionExpiredOrRevoked(err.message ?: "Access revoked by restaurant.")
          }
        } else {
          _snackMessages.tryEmit(err.message ?: "Action not permitted for your role")
        }
      }
      else -> {
        _snackMessages.tryEmit(err.message ?: "Request failed")
      }
    }
  }

  private data class AuthUiMeta(
    val isAuthLoading: Boolean = false,
    val authErrorMessage: String? = null,
    val inviteFailureMessage: String? = null,
    val isSyncingTables: Boolean = false,
    val tableSyncError: String? = null,
    val supportedActionsByRestaurant: Map<String, Set<String>> = emptyMap()
  )

  private data class CoreTuple(
    val settings: AppSettings,
    val sync: SyncStatus,
    val staff: List<StaffEntity>,
    val tables: List<RestaurantTableEntity>,
    val menu: List<MenuItemEntity>
  )

  private data class OpsTuple(
    val mods: List<MenuModifierEntity>,
    val orders: List<OrderLineEntity>,
    val qr: List<QrOrderEntity>,
    val alerts: List<ServiceAlertEntity>,
    val cancels: List<CancellationLogEntity>
  )

  private data class TenantTuple(
    val restaurants: List<RestaurantEntity>,
    val memberships: List<WaiterMembershipEntity>,
    val devices: List<EnrolledDeviceEntity>,
    val settlements: List<BillSettlementEntity>,
    val signedOut: Boolean
  )

  private data class AuthMetaTuple(
    val session: StaffSessionState,
    val authMeta: AuthUiMeta,
    val now: Long,
    val billQuote: RemoteBillQuoteDto?,
    val isLoadingBillQuote: Boolean
  )

  private data class UiExtrasTuple(
    val isSubmitting: Boolean,
    val carts: Map<String, TableCartState>,
    val syncTimes: Map<String, Long>
  )

  companion object {
    const val FOREGROUND_REVALIDATION_TTL_MS = 120_000L
    const val MAX_SYNC_RETRIES = 2

    private val ACTION_LEVEL_FORBIDDEN_CODES = setOf(
      "KITCHEN_PREP_FORBIDDEN",
      "CANCEL_APPROVAL_REQUIRED",
      "OWNER_ONLY",
      "PERMISSION_DENIED",
      "CHECKOUT_APPROVAL_DISABLED",
      "INVITE_FORBIDDEN",
      "WAITER_SETTLEMENT_FORBIDDEN"
    )
  }
}
