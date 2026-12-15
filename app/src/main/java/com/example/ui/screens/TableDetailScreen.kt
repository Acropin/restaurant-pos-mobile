package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.OrderLineEntity
import com.example.data.local.RestaurantTableEntity
import com.example.data.model.AppLanguage
import com.example.data.model.BillSplitPart
import com.example.data.model.CourseType
import com.example.data.model.DishItemStatus
import com.example.data.model.PaiseBillMath
import com.example.data.model.PaymentMethod
import com.example.data.model.SplitMode
import com.example.data.model.TableStatus
import com.example.i18n.UiStrings
import com.example.ui.components.DishStatusChip
import com.example.ui.components.DishThumbnail
import com.example.ui.components.TableMenuQrDialog
import com.example.ui.components.formatTimerMmSs
import com.example.ui.theme.LocalServeDeskColors
import com.example.ui.theme.MonoTimerStyle
import com.example.ui.theme.QuantityBadgeStyle
import com.example.ui.viewmodel.WaiterUiState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TableDetailScreen(
  tableId: String,
  uiState: WaiterUiState,
  strings: UiStrings,
  resolveMenuUrl: (RestaurantTableEntity) -> String?,
  onBack: () -> Unit,
  onAddDishes: () -> Unit,
  onFireHeld: (CourseType?) -> Unit,
  onAdvanceDishStatus: (orderLineId: String, DishItemStatus) -> Unit,
  onCancelDish: (orderLineId: String, reason: String) -> Unit,
  onMoveTable: (toTableId: String) -> Unit,
  onMergeTable: (secondaryTableId: String) -> Unit,
  onQuoteBill: (SplitMode, Int, Long) -> Unit,
  onClearBillQuote: () -> Unit,
  onSettleBill: (SplitMode, List<BillSplitPart>, Long, PaymentMethod) -> Unit,
  onOpenCheckoutApprovalQr: () -> Unit,
  onEnsureFreshTableQr: () -> Unit = {},
  onRetryMenuToken: () -> Unit,
  onOwnerRotateMenuToken: () -> Unit,
  onCopyMenuLinkMessage: (String) -> Unit
) {
  BackHandler { onBack() }

  val c = LocalServeDeskColors.current
  val lang = uiState.settings.language
  val restaurant = uiState.activeRestaurant
  val table = uiState.tables.firstOrNull { it.id == tableId }
  LaunchedEffect(table, uiState.isSignedOut) {
    if (table == null && !uiState.isSignedOut) {
      onBack()
    }
  }
  if (table == null) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
      CircularProgressIndicator()
    }
    return
  }

  val tableLabel = table.tableNumberLabel.ifBlank { table.tableNumber.toString() }
  val lines = remember(uiState.orderLines, tableId) {
    uiState.orderLines.filter { it.tableId == tableId && it.status != DishItemStatus.CANCELLED }
  }
  val heldCount = lines.count { it.status == DishItemStatus.HELD }
  val billSummary = remember(
    lines,
    restaurant.gstEnabled,
    restaurant.serviceChargeEnabled,
    restaurant.serviceChargeBps
  ) {
    PaiseBillMath.computeBill(
      lines = lines,
      gstEnabled = restaurant.gstEnabled,
      serviceChargeEnabled = restaurant.serviceChargeEnabled,
      serviceChargeBps = restaurant.serviceChargeBps
    )
  }
  val displayTotalPaise = if (lines.isNotEmpty()) billSummary.totalBeforeTipPaise else table.runningTotalPaise

  var showBillSplitDialog by remember { mutableStateOf(false) }
  var showMoveDialog by remember { mutableStateOf(false) }
  var showMergeDialog by remember { mutableStateOf(false) }
  var showTableMenuQrDialog by remember { mutableStateOf(false) }
  var cancelTargetLine by remember { mutableStateOf<OrderLineEntity?>(null) }

  LaunchedEffect(showTableMenuQrDialog, tableId) {
    if (showTableMenuQrDialog) {
      onEnsureFreshTableQr()
    }
  }

  val canSubmitOrder = uiState.supportsLiveAction("SUBMIT_ORDER") && !uiState.isSubmittingAction
  val canSettleBill = uiState.supportsLiveAction("BILL_SETTLE") && !uiState.isSubmittingAction
  val canFireCourse = uiState.supportsLiveAction("FIRE_COURSE") && !uiState.isSubmittingAction
  val canServeLine = uiState.supportsLiveAction("SERVE_ORDER_LINE") && !uiState.isSubmittingAction
  val canCancelItem = uiState.supportsLiveAction("CANCEL_ITEM") && !uiState.isSubmittingAction
  val canMoveTable = uiState.supportsLiveAction("MOVE_TABLE") && !uiState.isSubmittingAction
  val canMergeTable = uiState.supportsLiveAction("MERGE_TABLES") && !uiState.isSubmittingAction
  val canCheckoutQr = restaurant.supportsCheckoutApprovalQr && uiState.supportsLiveAction("CHECKOUT_APPROVAL_QR")

  Scaffold(
    containerColor = c.floorBackground,
    topBar = {
      TopAppBar(
        title = {
          Column {
            val sectionSuffix = if (table.section.isNotBlank()) " • ${table.section}" else ""
            Text(
              text = "Table $tableLabel$sectionSuffix",
              fontWeight = FontWeight.ExtraBold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
            val subtitle = if (table.hasAuthoritativeStatus) {
              "${table.guestCount} ${strings.guestsLabel} · Staff: ${table.ownerWaiterName ?: uiState.activeStaff.name}"
            } else {
              "${restaurant.name} · Table Menu QR"
            }
            Text(
              text = subtitle,
              style = MaterialTheme.typography.labelMedium,
              color = c.inkSecondary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
        },
        navigationIcon = {
          IconButton(onClick = onBack, modifier = Modifier.minimumInteractiveComponentSize()) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
          }
        },
        actions = {
          if (table.hasAuthoritativeStatus && table.seatedAtMillis != null) {
            val elapsed = (uiState.nowMillis - table.seatedAtMillis).coerceAtLeast(0L)
            Text(
              text = formatTimerMmSs(elapsed),
              style = MonoTimerStyle,
              color = MaterialTheme.colorScheme.primary,
              modifier = Modifier.padding(end = 14.dp)
            )
          }
        }
      )
    }
  ) { padding ->
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(padding),
      contentPadding = PaddingValues(12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      item {
        Surface(
          shape = RoundedCornerShape(16.dp),
          color = c.cardSurface,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, c.cardBorder, RoundedCornerShape(16.dp))
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (table.hasAuthoritativeStatus || lines.isNotEmpty() || displayTotalPaise > 0L) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column {
                  Text(strings.runningBill, style = MaterialTheme.typography.labelMedium, color = c.inkSecondary)
                  Text(
                    text = PaiseBillMath.formatInrFromPaise(displayTotalPaise),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = c.inkPrimary
                  )
                  Text(
                    text = "Sub ${PaiseBillMath.formatInrFromPaise(billSummary.subtotalPaise)} + GST ${PaiseBillMath.formatInrFromPaise(billSummary.gstPaise)}" +
                      if (billSummary.serviceChargePaise > 0L) {
                        " + Svc ${PaiseBillMath.formatInrFromPaise(billSummary.serviceChargePaise)}"
                      } else {
                        ""
                      },
                    style = MaterialTheme.typography.labelMedium,
                    color = c.inkSecondary
                  )
                }
              }
            }

            if (!uiState.supportsLiveAction("SUBMIT_ORDER") && !uiState.supportsLiveAction("BILL_SETTLE")) {
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = c.cardFooter,
                modifier = Modifier.fillMaxWidth().testTag("live_mutations_unavailable_banner")
              ) {
                Text(
                  text = "Table Menu QR is ready. Live floor order placement and payment settlement require additional backend support.",
                  style = MaterialTheme.typography.labelMedium,
                  color = c.inkSecondary,
                  modifier = Modifier.padding(10.dp)
                )
              }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Button(
                onClick = onAddDishes,
                enabled = canSubmitOrder,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("add_dishes_button")
              ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.size(4.dp))
                Text(strings.addItems, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
              }

              Button(
                onClick = { showBillSplitDialog = true },
                enabled = lines.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = c.statusBillPending),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("bill_split_button")
              ) {
                Icon(Icons.AutoMirrored.Rounded.ReceiptLong, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.size(4.dp))
                Text(
                  text = if (canSettleBill) strings.billAndSplit else "View Bill Summary",
                  fontWeight = FontWeight.Bold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              if (heldCount > 0) {
                Button(
                  onClick = { onFireHeld(null) },
                  enabled = canFireCourse,
                  colors = ButtonDefaults.buttonColors(containerColor = c.statusBeingCooked),
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                  modifier = Modifier.weight(1.3f).minimumInteractiveComponentSize().testTag("fire_held_button")
                ) {
                  Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null, modifier = Modifier.size(17.dp))
                  Spacer(Modifier.size(4.dp))
                  Text("${strings.fireHeldCourse} ($heldCount)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
              }
              OutlinedButton(
                onClick = { showMoveDialog = true },
                enabled = canMoveTable && table.hasAuthoritativeStatus && table.status != TableStatus.EMPTY,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("move_table_button")
              ) {
                Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text(strings.moveOrder, maxLines = 1, overflow = TextOverflow.Ellipsis)
              }
              OutlinedButton(
                onClick = { showMergeDialog = true },
                enabled = canMergeTable && table.hasAuthoritativeStatus && table.status != TableStatus.EMPTY,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("merge_table_button")
              ) {
                Icon(Icons.AutoMirrored.Rounded.MergeType, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text(strings.mergeTables, maxLines = 1, overflow = TextOverflow.Ellipsis)
              }
            }

            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedButton(
                onClick = { showTableMenuQrDialog = true },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier
                  .fillMaxWidth()
                  .minimumInteractiveComponentSize()
                  .testTag("show_table_menu_qr_button")
              ) {
                Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.size(6.dp))
                Text("Show Table Menu QR", fontWeight = FontWeight.Bold, fontSize = 13.sp)
              }

              OutlinedButton(
                onClick = onOpenCheckoutApprovalQr,
                enabled = canCheckoutQr,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier
                  .fillMaxWidth()
                  .minimumInteractiveComponentSize()
                  .testTag("show_checkout_approval_qr_button")
              ) {
                Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.size(6.dp))
                Text(
                  text = if (canCheckoutQr) {
                    "Show Checkout Approval QR"
                  } else {
                    "Checkout Approval QR Unavailable"
                  },
                  fontWeight = FontWeight.Bold,
                  fontSize = 13.sp
                )
              }
            }
          }
        }
      }

      if (lines.isEmpty()) {
        item {
          Surface(
            shape = RoundedCornerShape(16.dp),
            color = c.cardSurface,
            modifier = Modifier
              .fillMaxWidth()
              .border(1.dp, c.cardBorder, RoundedCornerShape(16.dp))
          ) {
            Column(
              modifier = Modifier.padding(24.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Text("No active dishes on Table $tableLabel", style = MaterialTheme.typography.titleMedium)
              Text(
                text = "Tap 'Show Table Menu QR' so guests can browse the menu on ${restaurant.customerWebDomain.ifBlank { "your restaurant menu site" }}.",
                color = c.inkSecondary
              )
            }
          }
        }
      } else {
        items(lines, key = { it.id }) { line ->
          OrderLineCard(
            line = line,
            language = lang,
            canFire = canFireCourse,
            canServe = canServeLine,
            canCancel = canCancelItem,
            onAdvanceStatus = { next -> onAdvanceDishStatus(line.id, next) },
            onCancelClick = { cancelTargetLine = line }
          )
        }
      }
    }
  }

  if (showBillSplitDialog) {
    BillSplitDialog(
      restaurant = restaurant,
      table = table,
      lines = lines,
      billQuote = uiState.billQuote,
      isLoadingQuote = uiState.isLoadingBillQuote,
      isSubmitting = uiState.isSubmittingAction,
      canSettle = canSettleBill,
      canRequestQuote = uiState.supportsLiveAction("BILL_QUOTE"),
      strings = strings,
      language = lang,
      onRequestQuote = onQuoteBill,
      onClearQuote = onClearBillQuote,
      onDismiss = {
        onClearBillQuote()
        showBillSplitDialog = false
      },
      onSettle = { mode, parts, tipPaise, method ->
        showBillSplitDialog = false
        onSettleBill(mode, parts, tipPaise, method)
      }
    )
  }

  if (showMoveDialog) {
    val targets = uiState.tables.filter { it.id != table.id && it.status == TableStatus.EMPTY }
    TablePickerDialog(
      title = "${strings.moveOrder} (T$tableLabel → ?)",
      tables = targets,
      emptyText = "No empty tables available",
      onDismiss = { showMoveDialog = false },
      onPick = { chosen ->
        showMoveDialog = false
        onMoveTable(chosen.id)
      }
    )
  }

  if (showMergeDialog) {
    val activeOthers = uiState.tables.filter { it.id != table.id && it.status != TableStatus.EMPTY }
    TablePickerDialog(
      title = "${strings.mergeTables} into T$tableLabel",
      tables = activeOthers,
      emptyText = "No other active tables to merge",
      onDismiss = { showMergeDialog = false },
      onPick = { chosen ->
        showMergeDialog = false
        onMergeTable(chosen.id)
      }
    )
  }

  cancelTargetLine?.let { target ->
    CancellationDialog(
      line = target,
      canCancelCooked = uiState.canCancelCooked,
      isSubmitting = uiState.isSubmittingAction,
      strings = strings,
      onDismiss = { cancelTargetLine = null },
      onConfirmCancel = { reason ->
        cancelTargetLine = null
        onCancelDish(target.id, reason)
      }
    )
  }

  if (showTableMenuQrDialog) {
    TableMenuQrDialog(
      restaurant = restaurant,
      table = table,
      activeStaff = uiState.activeStaff,
      canRotateQrToken = uiState.canRotateQrToken,
      resolvedCustomerUrl = resolveMenuUrl(table),
      isStaleOrOffline = uiState.isTableQrStale || uiState.syncStatus.isOfflineMode,
      onCopySuccess = onCopyMenuLinkMessage,
      onRetryFetchToken = onRetryMenuToken,
      onOwnerRotateToken = onOwnerRotateMenuToken,
      onDismiss = { showTableMenuQrDialog = false }
    )
  }
}

@Composable
private fun OrderLineCard(
  line: OrderLineEntity,
  language: AppLanguage,
  canFire: Boolean,
  canServe: Boolean,
  canCancel: Boolean,
  onAdvanceStatus: (DishItemStatus) -> Unit,
  onCancelClick: () -> Unit
) {
  val c = LocalServeDeskColors.current
  val dishName = if (language == AppLanguage.HINDI) line.dishNameHi else line.dishNameEn
  val nextStep = when (line.status) {
    DishItemStatus.HELD -> if (canFire) DishItemStatus.RECEIVED to "Fire" else null
    DishItemStatus.READY -> if (canServe) DishItemStatus.SERVED to "Serve" else null
    else -> null
  }
  val lineTotalPaise = line.unitPricePaise * line.quantityDelta.coerceAtLeast(0)

  Surface(
    shape = RoundedCornerShape(14.dp),
    color = c.cardSurface,
    modifier = Modifier
      .fillMaxWidth()
      .border(1.dp, c.cardBorder, RoundedCornerShape(14.dp))
  ) {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        DishThumbnail(thumbnailKey = line.thumbnailKey, size = 44.dp)
        Column(modifier = Modifier.weight(1f)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
              text = "${line.quantityDelta}x",
              style = QuantityBadgeStyle,
              color = MaterialTheme.colorScheme.primary
            )
            Text(
              text = dishName,
              style = MaterialTheme.typography.titleMedium,
              color = c.inkPrimary
            )
          }
          Text(
            text = "Seat ${line.seatNumber} · ${line.station.labelEn} · ${line.course.labelEn} · ${PaiseBillMath.formatInrFromPaise(lineTotalPaise)}",
            style = MaterialTheme.typography.labelMedium,
            color = c.inkSecondary
          )
          if (line.modifiersSummary.isNotBlank()) {
            Text(
              text = "Modifiers: ${line.modifiersSummary}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary
            )
          }
          if (line.instructions.isNotBlank() || line.allergyFlags.isNotBlank()) {
            Text(
              text = listOfNotNull(
                line.instructions.takeIf { it.isNotBlank() },
                line.allergyFlags.takeIf { it.isNotBlank() }?.let { "Allergy: $it" }
              ).joinToString(" • "),
              style = MaterialTheme.typography.labelMedium,
              color = c.statusBeingCooked,
              fontWeight = FontWeight.Bold
            )
          }
        }
        DishStatusChip(status = line.status, language = language)
      }

      if (canCancel || nextStep != null) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          if (canCancel) {
            TextButton(
              onClick = onCancelClick,
              modifier = Modifier.minimumInteractiveComponentSize().testTag("cancel_item_${line.id}")
            ) {
              Icon(Icons.Rounded.Cancel, contentDescription = "Cancel item", tint = c.urgentRed, modifier = Modifier.size(16.dp))
              Spacer(Modifier.size(4.dp))
              Text("Cancel", color = c.urgentRed)
            }
          } else {
            Spacer(Modifier.size(1.dp))
          }

          if (nextStep != null) {
            Button(
              onClick = { onAdvanceStatus(nextStep.first) },
              contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
              modifier = Modifier.minimumInteractiveComponentSize().testTag("advance_line_${line.id}")
            ) {
              Text(nextStep.second, fontWeight = FontWeight.Bold)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun TablePickerDialog(
  title: String,
  tables: List<RestaurantTableEntity>,
  emptyText: String,
  onDismiss: () -> Unit,
  onPick: (RestaurantTableEntity) -> Unit
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title, fontWeight = FontWeight.Bold) },
    text = {
      if (tables.isEmpty()) {
        Text(emptyText)
      } else {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          tables.forEach { tbl ->
            val lbl = tbl.tableNumberLabel.ifBlank { tbl.tableNumber.toString() }
            OutlinedButton(
              onClick = { onPick(tbl) },
              modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
            ) {
              Text("Table $lbl (${tbl.section.ifBlank { "Main" }} · ${tbl.status.labelEn})")
            }
          }
        }
      }
    },
    confirmButton = {},
    dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CancellationDialog(
  line: OrderLineEntity,
  canCancelCooked: Boolean,
  isSubmitting: Boolean,
  strings: UiStrings,
  onDismiss: () -> Unit,
  onConfirmCancel: (reason: String) -> Unit
) {
  val c = LocalServeDeskColors.current
  val cookingStarted = line.status == DishItemStatus.COOKING ||
    line.status == DishItemStatus.READY ||
    line.status == DishItemStatus.SERVED
  val blockedByRole = cookingStarted && !canCancelCooked
  var reason by remember { mutableStateOf("Guest changed mind") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("${strings.cancelItemTitle}: ${line.quantityDelta}x ${line.dishNameEn}", fontWeight = FontWeight.ExtraBold) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (cookingStarted) c.urgentRedBg else c.statusReadyToServeTint)
            .padding(10.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          Icon(
            Icons.Rounded.WarningAmber,
            contentDescription = null,
            tint = if (cookingStarted) c.urgentRed else c.statusReadyToServe
          )
          Text(
            text = when {
              blockedByRole -> "Cooking already started — only an Owner or Manager with cooked-cancel permission can cancel this item."
              cookingStarted -> strings.managerApprovalRequired
              else -> strings.waiterFreeCancel
            },
            style = MaterialTheme.typography.labelLarge,
            color = if (cookingStarted) c.urgentRed else c.statusReadyToServe
          )
        }

        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          listOf("Guest changed mind", "Too slow", "Wrong entry").forEach { preset ->
            FilterChip(
              selected = reason == preset,
              onClick = { reason = preset },
              label = { Text(preset, fontSize = 11.sp) }
            )
          }
        }
        OutlinedTextField(
          value = reason,
          onValueChange = { reason = it },
          label = { Text("Cancellation Reason") },
          modifier = Modifier.fillMaxWidth()
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirmCancel(reason) },
        enabled = !isSubmitting && !blockedByRole && reason.isNotBlank(),
        colors = ButtonDefaults.buttonColors(containerColor = c.urgentRed),
        modifier = Modifier.minimumInteractiveComponentSize().testTag("confirm_cancel_item_button")
      ) {
        Text("Confirm Cancel")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.minimumInteractiveComponentSize()) {
        Text("Keep Dish")
      }
    }
  )
}
