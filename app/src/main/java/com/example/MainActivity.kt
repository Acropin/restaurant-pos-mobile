package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LockPerson
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestaurantMenu
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.TableRestaurant
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.local.AuthSessionMode
import com.example.i18n.AppStrings
import com.example.ui.components.TopStatusBar
import com.example.ui.screens.AlertsScreen
import com.example.ui.screens.CheckoutApprovalQrScreen
import com.example.ui.screens.FloorPlanEditorScreen
import com.example.ui.screens.FullScreenReadyAlertOverlay
import com.example.ui.screens.MenuControlScreen
import com.example.ui.screens.OrderEntryScreen
import com.example.ui.screens.QrInboxScreen
import com.example.ui.screens.ReportsAndHubScreen
import com.example.ui.screens.TableDetailScreen
import com.example.ui.screens.TablesScreen
import com.example.ui.theme.LocalServeDeskColors
import com.example.ui.theme.ServeDeskTheme
import com.example.ui.viewmodel.MainTab
import com.example.ui.viewmodel.SubDestination
import com.example.ui.viewmodel.WaiterUiState
import com.example.ui.viewmodel.WaiterViewModel
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
  private val incomingInviteFlow = MutableStateFlow<String?>(null)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    captureInviteFromIntent(intent)
    setContent {
      val viewModel: WaiterViewModel = viewModel()
      val pendingDeepLink by incomingInviteFlow.collectAsStateWithLifecycle()
      LaunchedEffect(pendingDeepLink) {
        val raw = pendingDeepLink
        if (!raw.isNullOrBlank()) {
          incomingInviteFlow.value = null
          viewModel.handleIncomingInviteUri(raw)
        }
      }
      ServeDeskRoot(viewModel = viewModel)
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    captureInviteFromIntent(intent)
  }

  private fun captureInviteFromIntent(intent: Intent?) {
    val data = intent?.dataString
    if (!data.isNullOrBlank()) {
      incomingInviteFlow.value = data
    }
  }
}

@Composable
private fun ServeDeskRoot(viewModel: WaiterViewModel) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val currentTab by viewModel.currentTab.collectAsStateWithLifecycle()
  val subDestination by viewModel.subDestination.collectAsStateWithLifecycle()
  val fullScreenAlert by viewModel.fullScreenReadyAlert.collectAsStateWithLifecycle()
  val checkoutProof by viewModel.checkoutProofState.collectAsStateWithLifecycle()
  val checkoutProofError by viewModel.checkoutProofError.collectAsStateWithLifecycle()

  val snackbarHostState = remember { SnackbarHostState() }
  val strings = AppStrings.forLang(uiState.settings.language)
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  var showInviteDialog by remember { mutableStateOf(false) }
  var showBatchBottomSheet by remember { mutableStateOf(false) }

  DisposableEffect(lifecycleOwner, viewModel) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_START -> viewModel.onForegroundChanged(true)
        Lifecycle.Event.ON_STOP -> viewModel.onForegroundChanged(false)
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  LaunchedEffect(uiState.isSignedOut, uiState.activeRestaurant.id, uiState.hasActiveMembership) {
    if (uiState.isSignedOut) {
      showInviteDialog = false
    }
    showBatchBottomSheet = false
  }

  // Show only fresh, unacknowledged ready tickets from this restaurant.
  // Dismissing the overlay must not replay the chime on every refresh.
  val ready = uiState.unacceptedFoodReadyAlert
  LaunchedEffect(uiState.activeRestaurant.id, ready?.id, uiState.isTableQrStale) {
    if (ready == null || uiState.isTableQrStale || !uiState.hasActiveMembership) {
      viewModel.dismissFullScreenAlert()
    } else if (ready.id != fullScreenAlert?.id && uiState.supportsLiveAction("ALERTS")) {
      viewModel.showFullScreenAlert(ready)
    }
  }

  LaunchedEffect(Unit) {
    viewModel.snackMessages.collect { msg ->
      snackbarHostState.showSnackbar(msg)
    }
  }

  ServeDeskTheme(darkTheme = uiState.settings.darkTheme) {
    if (uiState.isSignedOut) {
      StaffSignInGate(
        uiState = uiState,
        onGoogleSignIn = { viewModel.signInWithGoogle(context) },
        onOpenPasteInvite = { showInviteDialog = true },
        onGetNewInvite = { viewModel.discardPendingInviteForNewOne() }
      )
    } else {
      val effectiveSub = if (uiState.hasActiveMembership) subDestination else SubDestination.None
      when (val sub = effectiveSub) {
        is SubDestination.TableDetail -> {
          TableDetailScreen(
            tableId = sub.tableId,
            uiState = uiState,
            strings = strings,
            resolveMenuUrl = { tbl -> viewModel.resolveCustomerMenuUrl(tbl) },
            onBack = { viewModel.navigateBackFromSub() },
            onAddDishes = { viewModel.openOrderEntry(sub.tableId) },
            onFireHeld = { course -> viewModel.fireHeldCourse(sub.tableId, course) },
            onAdvanceDishStatus = { lineId, next -> viewModel.advanceDishStatus(lineId, next) },
            onCancelDish = { lineId, reason -> viewModel.cancelOrderItem(lineId, reason) },
            onMoveTable = { toId -> viewModel.moveOrder(sub.tableId, toId) },
            onMergeTable = { secId -> viewModel.mergeTables(sub.tableId, secId) },
            onQuoteBill = { mode, count, tipPaise -> viewModel.quoteBill(sub.tableId, mode, count, tipPaise) },
            onClearBillQuote = { viewModel.clearBillQuote() },
            onSettleBill = { mode, parts, tipPaise, method ->
              viewModel.settleBill(sub.tableId, mode, parts, tipPaise, method)
            },
            onOpenCheckoutApprovalQr = { viewModel.openCheckoutApprovalQr(sub.tableId) },
            onRetryMenuToken = { viewModel.refreshTableMenuToken(sub.tableId) },
            onEnsureFreshTableQr = { viewModel.ensureFreshTableQrIfNeeded(sub.tableId) },
            onOwnerRotateMenuToken = { viewModel.rotateTableMenuTokenAsOwner(sub.tableId) },
            onCopyMenuLinkMessage = { msg -> viewModel.showSnackbarMessage(msg) }
          )
        }

        is SubDestination.CheckoutApprovalQr -> {
          CheckoutApprovalQrScreen(
            tableId = sub.tableId,
            uiState = uiState,
            activeProof = checkoutProof,
            proofError = checkoutProofError,
            onRequestFreshProof = { viewModel.generateOrRefreshCheckoutApprovalQr(sub.tableId) },
            onClearProof = { viewModel.clearCheckoutApprovalQr() },
            onBack = { viewModel.navigateBackFromSub() }
          )
        }

        is SubDestination.OrderEntry -> {
          OrderEntryScreen(
            tableId = sub.tableId,
            uiState = uiState,
            strings = strings,
            onBack = { viewModel.navigateBackFromSub() },
            onAddCartItem = { draft -> viewModel.addOrderDraftItem(sub.tableId, draft) },
            onUpdateCartItemQty = { idx, qty -> viewModel.updateOrderDraftItemQuantity(sub.tableId, idx, qty) },
            onUpdateCartItem = { idx, updated -> viewModel.updateOrderDraftItem(sub.tableId, idx, updated) },
            onRemoveCartItem = { idx -> viewModel.removeOrderDraftItem(sub.tableId, idx) },
            onClearCart = { viewModel.clearTableCart(sub.tableId) },
            onSubmitOrder = { drafts -> viewModel.submitOrder(sub.tableId, drafts) },
            onQuickToggleSoldOut = { id, soldOut -> viewModel.toggleSoldOut(id, soldOut) }
          )
        }

        is SubDestination.ReportsAndHub -> {
          ReportsAndHubScreen(
            uiState = uiState,
            strings = strings,
            onBack = { viewModel.navigateBackFromSub() },
            onSwitchRestaurant = { viewModel.switchRestaurant(it) },
            onManualSync = { viewModel.triggerManualSync() },
            onSetDarkTheme = { viewModel.setDarkTheme(it) },
            onSetKitchenLanguage = { viewModel.setKitchenLanguage(it) },
            onUpdateTimers = { y, r, e -> viewModel.updateTimers(y, r, e) },
            onOpenInviteDialog = { showInviteDialog = true },
            onSignOut = { viewModel.signOut() }
          )
        }

        is SubDestination.FloorPlanEditor -> {
          FloorPlanEditorScreen(
            uiState = uiState,
            onBack = { viewModel.navigateBackFromSub() },
            onOpenTable = { viewModel.openTableDetail(it.id) },
            onSeatTableAndOpen = { tblId, guests ->
              viewModel.seatTable(tblId, guests, openOrderAfter = true)
            }
          )
        }

        SubDestination.None -> {
          BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isExpanded = maxWidth >= 760.dp

            Scaffold(
              contentWindowInsets = WindowInsets(0, 0, 0, 0),
              snackbarHost = { SnackbarHost(snackbarHostState) },
              topBar = {
                TopStatusBar(
                  strings = strings,
                  language = uiState.settings.language,
                  darkTheme = uiState.settings.darkTheme,
                  activeStaff = uiState.activeStaff,
                  activeRestaurant = uiState.activeRestaurant,
                  restaurants = uiState.restaurants,
                  syncStatus = uiState.syncStatus,
                  showBatchButton = uiState.hasActiveMembership && currentTab == MainTab.TABLES,
                  hasActiveMembership = uiState.hasActiveMembership,
                  sessionEmail = uiState.sessionEmail,
                  onToggleLanguage = { viewModel.toggleLanguage() },
                  onToggleTheme = { viewModel.setDarkTheme(!uiState.settings.darkTheme) },
                  onOpenReportsAndHub = { viewModel.openReportsAndHub() },
                  onOpenFloorPlanEditor = { viewModel.openFloorPlanEditor() },
                  onSwitchRestaurant = { viewModel.switchRestaurant(it) },
                  onSignOut = { viewModel.signOut() },
                  onToggleBatchPanel = {
                    if (isExpanded) viewModel.toggleGroupingSidePanel()
                    else showBatchBottomSheet = true
                  },
                  onEnterInviteLink = { showInviteDialog = true },
                  onRefreshTables = { viewModel.refreshActiveRestaurantTables() }
                )
              },
              bottomBar = {
                if (!isExpanded) {
                  NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 4.dp
                  ) {
                    NavigationBarItem(
                      selected = currentTab == MainTab.TABLES,
                      onClick = { viewModel.selectTab(MainTab.TABLES) },
                      icon = { Icon(Icons.Rounded.TableRestaurant, contentDescription = strings.tabTables) },
                      label = { Text(strings.tabTables, maxLines = 1) },
                      modifier = Modifier.testTag("tab_tables")
                    )
                    NavigationBarItem(
                      selected = currentTab == MainTab.QR_INBOX,
                      onClick = { viewModel.selectTab(MainTab.QR_INBOX) },
                      icon = {
                        BadgedBox(badge = {
                          if (uiState.pendingQrCount > 0) Badge { Text("${uiState.pendingQrCount}") }
                        }) {
                          Icon(Icons.Rounded.QrCode2, contentDescription = strings.tabQrInbox)
                        }
                      },
                      label = { Text(strings.tabQrInbox, maxLines = 1) },
                      modifier = Modifier.testTag("tab_qr_inbox")
                    )
                    NavigationBarItem(
                      selected = currentTab == MainTab.ALERTS,
                      onClick = { viewModel.selectTab(MainTab.ALERTS) },
                      icon = {
                        BadgedBox(badge = {
                          if (uiState.activeAlertsCount > 0) Badge { Text("${uiState.activeAlertsCount}") }
                        }) {
                          Icon(Icons.Rounded.NotificationsActive, contentDescription = strings.tabAlerts)
                        }
                      },
                      label = { Text(strings.tabAlerts, maxLines = 1) },
                      modifier = Modifier.testTag("tab_alerts")
                    )
                    NavigationBarItem(
                      selected = currentTab == MainTab.MENU,
                      onClick = { viewModel.selectTab(MainTab.MENU) },
                      icon = { Icon(Icons.Rounded.RestaurantMenu, contentDescription = strings.tabMenu) },
                      label = { Text(strings.tabMenu, maxLines = 1) },
                      modifier = Modifier.testTag("tab_menu")
                    )
                  }
                }
              }
            ) { innerPadding ->
              Column(
                modifier = Modifier
                  .fillMaxSize()
                  .padding(innerPadding)
              ) {
                if (uiState.authMode == AuthSessionMode.RESTRO_LIVE) {
                  AnimatedVisibility(visible = uiState.isSyncingTables || uiState.tableSyncError != null) {
                    LiveTableSyncBanner(
                      isSyncing = uiState.isSyncingTables,
                      errorMessage = uiState.tableSyncError,
                      onRetry = { viewModel.refreshActiveRestaurantTables() }
                    )
                  }
                }
                if (uiState.hasActiveMembership && !uiState.inviteFailureMessage.isNullOrBlank()) {
                  InviteFailureBanner(
                    message = uiState.inviteFailureMessage!!,
                    onSwitchAccount = { viewModel.switchAccountForPendingInvite() },
                    onGetNewInvite = { viewModel.discardPendingInviteForNewOne() }
                  )
                }

                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                  if (isExpanded) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                      NavigationRailItem(
                        selected = currentTab == MainTab.TABLES,
                        onClick = { viewModel.selectTab(MainTab.TABLES) },
                        icon = { Icon(Icons.Rounded.TableRestaurant, contentDescription = strings.tabTables) },
                        label = { Text(strings.tabTables) }
                      )
                      NavigationRailItem(
                        selected = currentTab == MainTab.QR_INBOX,
                        onClick = { viewModel.selectTab(MainTab.QR_INBOX) },
                        icon = {
                          BadgedBox(badge = {
                            if (uiState.pendingQrCount > 0) Badge { Text("${uiState.pendingQrCount}") }
                          }) {
                            Icon(Icons.Rounded.QrCode2, contentDescription = strings.tabQrInbox)
                          }
                        },
                        label = { Text(strings.tabQrInbox) }
                      )
                      NavigationRailItem(
                        selected = currentTab == MainTab.ALERTS,
                        onClick = { viewModel.selectTab(MainTab.ALERTS) },
                        icon = {
                          BadgedBox(badge = {
                            if (uiState.activeAlertsCount > 0) Badge { Text("${uiState.activeAlertsCount}") }
                          }) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = strings.tabAlerts)
                          }
                        },
                        label = { Text(strings.tabAlerts) }
                      )
                      NavigationRailItem(
                        selected = currentTab == MainTab.MENU,
                        onClick = { viewModel.selectTab(MainTab.MENU) },
                        icon = { Icon(Icons.Rounded.RestaurantMenu, contentDescription = strings.tabMenu) },
                        label = { Text(strings.tabMenu) }
                      )
                    }
                  }

                  Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    if (!uiState.hasActiveMembership) {
                      NoMembershipNotice(
                        restaurantName = uiState.activeRestaurant.name,
                        staffName = uiState.activeStaff.name,
                        inviteFailureMessage = uiState.inviteFailureMessage,
                        hasPendingInvite = !uiState.pendingInviteUrl.isNullOrBlank(),
                        onPasteInvite = { showInviteDialog = true },
                        onSwitchAccount = { viewModel.switchAccountForPendingInvite() },
                        onGetNewInvite = { viewModel.discardPendingInviteForNewOne() },
                        onSignOut = { viewModel.signOut() }
                      )
                    } else {
                      when (currentTab) {
                        MainTab.TABLES -> TablesScreen(
                          uiState = uiState,
                          strings = strings,
                          showBatchBottomSheet = showBatchBottomSheet,
                          onDismissBatchSheet = { showBatchBottomSheet = false },
                          onTableClick = { viewModel.openTableDetail(it.id) },
                          onSeatAndOrder = { tblId, guests, openOrder ->
                            viewModel.seatTable(tblId, guests, openOrderAfter = openOrder)
                          },
                          onOpenFloorPlanEditor = { viewModel.openFloorPlanEditor() }
                        )

                        MainTab.QR_INBOX -> QrInboxScreen(
                          uiState = uiState,
                          strings = strings,
                          resolveMenuUrl = { tbl -> viewModel.resolveCustomerMenuUrl(tbl) },
                          onAcceptQr = { id, edited -> viewModel.acceptQrOrder(id, edited) },
                          onRejectQr = { id -> viewModel.rejectQrOrder(id) },
                          onOpenCheckoutApprovalQr = { tblId -> viewModel.openCheckoutApprovalQr(tblId) },
                          onRetryMenuToken = { tblId -> viewModel.refreshTableMenuToken(tblId) },
                          onEnsureFreshTableQr = { tblId -> viewModel.ensureFreshTableQrIfNeeded(tblId) },
                          onOwnerRotateMenuToken = { tblId -> viewModel.rotateTableMenuTokenAsOwner(tblId) },
                          onCopyMenuLinkMessage = { msg -> viewModel.showSnackbarMessage(msg) }
                        )

                        MainTab.ALERTS -> AlertsScreen(
                          uiState = uiState,
                          strings = strings,
                          onAcceptAlert = { viewModel.acceptAlert(it) },
                          onResolveAlert = { viewModel.resolveAlert(it) },
                          onShowFullScreenAlert = { viewModel.showFullScreenAlert(it) }
                        )

                        MainTab.MENU -> MenuControlScreen(
                          uiState = uiState,
                          strings = strings,
                          onToggleSoldOut = { id, soldOut -> viewModel.toggleSoldOut(id, soldOut) },
                          onUpdateStockAndReturn = { id, qty, ret -> viewModel.updateStockAndReturn(id, qty, ret) },
                          onRestoreAllSoldOut = { viewModel.restoreAllSoldOutMenu() },
                          onToggleModifierSoldOut = { mod -> viewModel.toggleModifierSoldOut(mod) }
                        )
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }

      fullScreenAlert?.takeIf { alert ->
        uiState.hasActiveMembership && alert.restaurantId == uiState.activeRestaurant.id &&
          uiState.alerts.any { it.id == alert.id && it.resolvedAtMillis == null && it.acceptedAtMillis == null }
      }?.let { alert ->
        FullScreenReadyAlertOverlay(
          alert = alert,
          strings = strings,
          language = uiState.settings.language,
          onAccept = { viewModel.acceptAlert(alert.id) },
          onDismiss = { viewModel.dismissFullScreenAlert() }
        )
      }
    }

    if (showInviteDialog) {
      PasteInviteDialog(
        initialValue = uiState.pendingInviteUrl.orEmpty(),
        onDismiss = { showInviteDialog = false },
        onSubmit = { raw ->
          showInviteDialog = false
          viewModel.handleIncomingInviteUri(raw)
        }
      )
    }
  }
}

@Composable
private fun LiveTableSyncBanner(
  isSyncing: Boolean,
  errorMessage: String?,
  onRetry: () -> Unit
) {
  val c = LocalServeDeskColors.current
  Column(modifier = Modifier.fillMaxWidth()) {
    if (isSyncing) {
      LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
    if (!errorMessage.isNullOrBlank()) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(c.warningYellowBg)
          .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = c.warningYellow, modifier = Modifier.size(18.dp))
        Text(
          text = errorMessage,
          style = MaterialTheme.typography.labelMedium,
          color = c.inkPrimary,
          modifier = Modifier.weight(1f)
        )
        TextButton(
          onClick = onRetry,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("retry_tables_sync_button")
        ) {
          Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.size(4.dp))
          Text("Retry", fontWeight = FontWeight.Bold)
        }
      }
    }
  }
}

@Composable
private fun InviteFailureBanner(
  message: String,
  onSwitchAccount: () -> Unit,
  onGetNewInvite: () -> Unit
) {
  val c = LocalServeDeskColors.current
  Surface(
    color = c.warningYellowBg,
    modifier = Modifier.fillMaxWidth().testTag("invite_failure_banner")
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = c.warningYellow, modifier = Modifier.size(18.dp))
        Text(
          text = message,
          style = MaterialTheme.typography.labelMedium,
          color = c.inkPrimary
        )
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        OutlinedButton(
          onClick = onSwitchAccount,
          modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("invite_switch_account_button")
        ) {
          Text("Switch account", fontWeight = FontWeight.Bold)
        }
        Button(
          onClick = onGetNewInvite,
          modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("invite_get_new_button")
        ) {
          Text("Get a new invite", fontWeight = FontWeight.Bold)
        }
      }
    }
  }
}

@Composable
private fun StaffSignInGate(
  uiState: WaiterUiState,
  onGoogleSignIn: () -> Unit,
  onOpenPasteInvite: () -> Unit,
  onGetNewInvite: () -> Unit
) {
  val c = LocalServeDeskColors.current
  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(c.floorBackground)
      .statusBarsPadding()
      .padding(20.dp),
    contentAlignment = Alignment.Center
  ) {
    Surface(
      shape = RoundedCornerShape(22.dp),
      color = c.cardSurface,
      modifier = Modifier
        .fillMaxWidth()
        .border(1.dp, c.cardBorder, RoundedCornerShape(22.dp))
    ) {
      Column(
        modifier = Modifier
          .padding(20.dp)
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Icon(Icons.Rounded.Storefront, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Text("Acropin Restro Waiter Sign-In", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
        }
        Text(
          text = "Sign in with Google to verify your staff membership and load authorized restaurant tables.",
          style = MaterialTheme.typography.bodySmall,
          color = c.inkSecondary
        )

        if (!uiState.pendingInviteUrl.isNullOrBlank()) {
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = c.statusReadyToServeTint,
            modifier = Modifier.fillMaxWidth().testTag("pending_invite_banner")
          ) {
            Row(
              modifier = Modifier.padding(10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Icon(Icons.Rounded.Link, contentDescription = null, tint = c.statusReadyToServe)
              Column(modifier = Modifier.weight(1f)) {
                Text("Waiter invite attached", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = c.statusReadyToServe)
                Text("Sign in with Google to accept this invite automatically.", style = MaterialTheme.typography.labelSmall, color = c.inkSecondary)
              }
              TextButton(onClick = onGetNewInvite, modifier = Modifier.testTag("invite_get_new_button")) {
                Text("Get a new invite")
              }
            }
          }
        }

        if (!uiState.inviteFailureMessage.isNullOrBlank()) {
          InviteFailureBanner(
            message = uiState.inviteFailureMessage,
            onSwitchAccount = onGoogleSignIn,
            onGetNewInvite = onGetNewInvite
          )
        }

        if (!uiState.authErrorMessage.isNullOrBlank()) {
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = c.urgentRedBg,
            modifier = Modifier.fillMaxWidth().testTag("auth_error_banner")
          ) {
            Row(
              modifier = Modifier.padding(10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = c.urgentRed)
              Text(
                text = uiState.authErrorMessage,
                style = MaterialTheme.typography.labelMedium,
                color = c.urgentRed
              )
            }
          }
        }

        Button(
          onClick = onGoogleSignIn,
          enabled = !uiState.isAuthLoading,
          modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .testTag("google_sign_in_button")
        ) {
          if (uiState.isAuthLoading) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.size(8.dp))
            Text("Signing in...", fontWeight = FontWeight.Bold)
          } else {
            Icon(Icons.Rounded.AccountCircle, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text("Sign in with Google", fontWeight = FontWeight.Bold)
          }
        }

        OutlinedButton(
          onClick = onOpenPasteInvite,
          enabled = !uiState.isAuthLoading,
          modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .testTag("open_paste_invite_button")
        ) {
          Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.size(8.dp))
          Text("Paste Waiter Invite Link", fontWeight = FontWeight.Bold)
        }

        if (!uiState.isRestroApiConfigured || !uiState.isGoogleSignInConfigured) {
          Text(
            text = "Ask an administrator to configure the Restro server URL and Google Sign-In settings for this build.",
            style = MaterialTheme.typography.labelSmall,
            color = c.inkSecondary
          )
        }
      }
    }
  }
}

@Composable
private fun PasteInviteDialog(
  initialValue: String,
  onDismiss: () -> Unit,
  onSubmit: (String) -> Unit
) {
  var inviteInput by remember { mutableStateOf(initialValue) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Accept Waiter Invite", fontWeight = FontWeight.ExtraBold) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = "Paste your owner invite link (https://${BuildConfig.RESTRO_APP_LINK_HOST}/staff/join/waiter#<token>). The server assigns your restaurant after Google Sign-In.",
          style = MaterialTheme.typography.bodySmall
        )
        OutlinedTextField(
          value = inviteInput,
          onValueChange = { inviteInput = it },
          label = { Text("Waiter Invite Link") },
          singleLine = false,
          maxLines = 3,
          modifier = Modifier.fillMaxWidth().testTag("invite_link_input")
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onSubmit(inviteInput.trim()) },
        enabled = inviteInput.isNotBlank(),
        modifier = Modifier.testTag("submit_invite_link_button")
      ) {
        Text("Continue")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    }
  )
}

@Composable
private fun NoMembershipNotice(
  restaurantName: String,
  staffName: String,
  inviteFailureMessage: String?,
  hasPendingInvite: Boolean,
  onPasteInvite: () -> Unit,
  onSwitchAccount: () -> Unit,
  onGetNewInvite: () -> Unit,
  onSignOut: () -> Unit
) {
  val c = LocalServeDeskColors.current
  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(c.floorBackground)
      .padding(24.dp),
    contentAlignment = Alignment.Center
  ) {
    Surface(
      shape = RoundedCornerShape(18.dp),
      color = c.cardSurface,
      modifier = Modifier
        .fillMaxWidth()
        .border(1.dp, c.urgentRed.copy(alpha = 0.4f), RoundedCornerShape(18.dp))
    ) {
      Column(
        modifier = Modifier
          .padding(20.dp)
          .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Icon(Icons.Rounded.LockPerson, contentDescription = null, tint = c.urgentRed, modifier = Modifier.size(40.dp))
        Text("No Active Restaurant Membership", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, color = c.urgentRed)
        Text(
          text = "$staffName has no active staff membership for $restaurantName, so tables remain hidden.",
          style = MaterialTheme.typography.bodySmall,
          color = c.inkSecondary
        )
        if (!inviteFailureMessage.isNullOrBlank() || hasPendingInvite) {
          InviteFailureBanner(
            message = inviteFailureMessage ?: "A saved waiter invite is still available for another Google account.",
            onSwitchAccount = onSwitchAccount,
            onGetNewInvite = onGetNewInvite
          )
        }
        Spacer(Modifier.size(4.dp))
        Button(onClick = onPasteInvite, modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()) {
          Text("Paste Waiter Invite Link")
        }
        OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()) {
          Text("Sign Out", color = c.urgentRed)
        }
      }
    }
  }
}
