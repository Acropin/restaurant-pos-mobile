package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.QrOrderEntity
import com.example.data.local.RestaurantTableEntity
import com.example.data.model.AppLanguage
import com.example.data.model.DishItemStatus
import com.example.data.model.PaiseBillMath
import com.example.data.model.TableStatus
import com.example.i18n.UiStrings
import com.example.ui.components.DishStatusChip
import com.example.ui.components.QrCodeMatrix
import com.example.ui.components.TableMenuQrDialog
import com.example.ui.components.formatTimerMmSs
import com.example.ui.theme.IndigoFilterActive
import com.example.ui.theme.LocalServeDeskColors
import com.example.ui.theme.MonoTimerStyle
import com.example.ui.viewmodel.WaiterUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QrInboxScreen(
  uiState: WaiterUiState,
  strings: UiStrings,
  resolveMenuUrl: (RestaurantTableEntity) -> String?,
  onAcceptQr: (qrId: String, editedInstructions: String?) -> Unit,
  onRejectQr: (qrId: String) -> Unit,
  onOpenCheckoutApprovalQr: (tableId: String) -> Unit,
  onRetryMenuToken: (tableId: String) -> Unit,
  onEnsureFreshTableQr: (tableId: String) -> Unit = {},
  onOwnerRotateMenuToken: (tableId: String) -> Unit,
  onCopyMenuLinkMessage: (String) -> Unit
) {
  val c = LocalServeDeskColors.current
  val lang = uiState.settings.language
  var editingQr by remember { mutableStateOf<QrOrderEntity?>(null) }
  var previewCustomerTableId by remember { mutableStateOf<String?>(null) }
  var menuQrDialogTableId by remember { mutableStateOf<String?>(null) }

  val sortedTables = remember(uiState.tables) {
    uiState.tables.sortedWith(compareBy<RestaurantTableEntity> { it.tableNumber }.thenBy { it.tableNumberLabel })
  }
  var selectedTableId by remember {
    mutableStateOf(
      sortedTables.firstOrNull { it.status != TableStatus.EMPTY }?.id ?: sortedTables.firstOrNull()?.id.orEmpty()
    )
  }
  LaunchedEffect(sortedTables) {
    if (sortedTables.none { it.id == selectedTableId }) {
      selectedTableId = sortedTables.firstOrNull { it.status != TableStatus.EMPTY }?.id
        ?: sortedTables.firstOrNull()?.id.orEmpty()
    }
  }
  LaunchedEffect(uiState.activeRestaurant.id, uiState.isSignedOut) {
    menuQrDialogTableId = null
  }
  val selectedTable = sortedTables.firstOrNull { it.id == selectedTableId }
  val canCheckoutQr = uiState.activeRestaurant.supportsCheckoutApprovalQr &&
    uiState.supportsLiveAction("CHECKOUT_APPROVAL_QR")
  val canApproveRejectQr = uiState.supportsLiveAction("APPROVE_QR_ORDER") && !uiState.isSubmittingAction
  val isStaleOrOffline = uiState.isTableQrStale || uiState.syncStatus.isOfflineMode

  BoxWithConstraints(
    modifier = Modifier
      .fillMaxSize()
      .background(c.floorBackground)
  ) {
    val isTabletWide = maxWidth >= 760.dp
    val phoneQrSize = (maxWidth - 88.dp).coerceIn(210.dp, 276.dp)

    if (isTabletWide) {
      Row(
        modifier = Modifier
          .fillMaxSize()
          .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
      ) {
        Column(
          modifier = Modifier
            .weight(0.46f)
            .fillMaxHeight()
            .verticalScroll(rememberScrollState())
        ) {
          LiveMenuQrInboxCard(
            restaurantName = uiState.activeRestaurant.name,
            restaurantSlug = uiState.activeRestaurant.slug,
            tables = sortedTables,
            selectedTable = selectedTable,
            resolvedCustomerUrl = selectedTable?.let(resolveMenuUrl),
            supportsCheckoutApprovalQr = canCheckoutQr,
            isStaleOrOffline = isStaleOrOffline,
            qrSize = 248.dp,
            onSelectTable = { selectedTableId = it },
            onRetryMenuToken = { selectedTable?.let { onRetryMenuToken(it.id) } },
            onCopyMenuLinkMessage = onCopyMenuLinkMessage,
            onShowTableMenuQr = {
              selectedTable?.let {
                onEnsureFreshTableQr(it.id)
                menuQrDialogTableId = it.id
              }
            },
            onShowCheckoutApprovalQr = { selectedTable?.let { onOpenCheckoutApprovalQr(it.id) } }
          )
        }

        LazyColumn(
          modifier = Modifier
            .weight(0.54f)
            .fillMaxHeight(),
          contentPadding = PaddingValues(bottom = 16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          item {
            InboxSectionHeader(
              lang = lang,
              pendingCount = uiState.pendingQrCount,
              totalCount = uiState.qrOrders.size
            )
          }
          if (uiState.qrOrders.isEmpty()) {
            item { EmptyQrOrdersCard() }
          } else {
            items(uiState.qrOrders, key = { it.id }) { qr ->
              QrOrderCard(
                qr = qr,
                tableLabel = uiState.tables.firstOrNull { it.id == qr.tableId }?.tableNumberLabel ?: qr.tableNumber.toString(),
                nowMillis = uiState.nowMillis,
                canApproveOrReject = canApproveRejectQr,
                strings = strings,
                onAccept = { onAcceptQr(qr.id, null) },
                onEdit = { editingQr = qr },
                onReject = { onRejectQr(qr.id) },
                onPreviewGuest = { previewCustomerTableId = qr.tableId }
              )
            }
          }
        }
      }
    } else {
      LazyColumn(
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
          .fillMaxSize()
          .testTag("qr_inbox_list")
      ) {
        item {
          LiveMenuQrInboxCard(
            restaurantName = uiState.activeRestaurant.name,
            restaurantSlug = uiState.activeRestaurant.slug,
            tables = sortedTables,
            selectedTable = selectedTable,
            resolvedCustomerUrl = selectedTable?.let(resolveMenuUrl),
            supportsCheckoutApprovalQr = canCheckoutQr,
            isStaleOrOffline = isStaleOrOffline,
            qrSize = phoneQrSize,
            onSelectTable = { selectedTableId = it },
            onRetryMenuToken = { selectedTable?.let { onRetryMenuToken(it.id) } },
            onCopyMenuLinkMessage = onCopyMenuLinkMessage,
            onShowTableMenuQr = {
              selectedTable?.let {
                onEnsureFreshTableQr(it.id)
                menuQrDialogTableId = it.id
              }
            },
            onShowCheckoutApprovalQr = { selectedTable?.let { onOpenCheckoutApprovalQr(it.id) } }
          )
        }

        item {
          InboxSectionHeader(
            lang = lang,
            pendingCount = uiState.pendingQrCount,
            totalCount = uiState.qrOrders.size
          )
        }

        if (uiState.qrOrders.isEmpty()) {
          item { EmptyQrOrdersCard() }
        } else {
          items(uiState.qrOrders, key = { it.id }) { qr ->
            QrOrderCard(
              qr = qr,
              tableLabel = uiState.tables.firstOrNull { it.id == qr.tableId }?.tableNumberLabel ?: qr.tableNumber.toString(),
              nowMillis = uiState.nowMillis,
              canApproveOrReject = canApproveRejectQr,
              strings = strings,
              onAccept = { onAcceptQr(qr.id, null) },
              onEdit = { editingQr = qr },
              onReject = { onRejectQr(qr.id) },
              onPreviewGuest = { previewCustomerTableId = qr.tableId }
            )
          }
        }
      }
    }
  }

  editingQr?.let { qr ->
    var editedText by remember(qr.id) { mutableStateOf(qr.itemsSummary) }
    AlertDialog(
      onDismissRequest = { editingQr = null },
      title = { Text("Edit QR Order • Table ${qr.tableNumber}") },
      text = {
        OutlinedTextField(
          value = editedText,
          onValueChange = { editedText = it },
          label = { Text("Instructions / Notes") },
          modifier = Modifier.fillMaxWidth()
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onAcceptQr(qr.id, editedText)
            editingQr = null
          },
          enabled = canApproveRejectQr,
          modifier = Modifier.minimumInteractiveComponentSize()
        ) { Text("Save & Send to Kitchen") }
      },
      dismissButton = {
        TextButton(onClick = { editingQr = null }, modifier = Modifier.minimumInteractiveComponentSize()) {
          Text("Cancel")
        }
      }
    )
  }

  previewCustomerTableId?.let { tblId ->
    val tableLines = uiState.orderLines.filter { it.tableId == tblId && it.status != DishItemStatus.CANCELLED }
    val table = uiState.tables.firstOrNull { it.id == tblId }
    val tblLabel = table?.tableNumberLabel?.ifBlank { table.tableNumber.toString() } ?: ""
    AlertDialog(
      onDismissRequest = { previewCustomerTableId = null },
      title = { Text("Guest Live Status Page • Table $tblLabel", fontWeight = FontWeight.Bold) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = "Connected via ${uiState.activeRestaurant.customerWebDomain}",
            style = MaterialTheme.typography.labelMedium,
            color = c.statusReadyToServe
          )
          if (tableLines.isEmpty()) {
            Text("Awaiting waiter confirmation of guest QR order.")
          } else {
            tableLines.forEach { line ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Text("${line.quantityDelta}x ${line.dishNameEn}", modifier = Modifier.weight(1f))
                DishStatusChip(status = line.status, language = lang)
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { previewCustomerTableId = null }, modifier = Modifier.minimumInteractiveComponentSize()) {
          Text("Close")
        }
      }
    )
  }

  menuQrDialogTableId?.let { tblId ->
    val targetTable = uiState.tables.firstOrNull { it.id == tblId }
    if (targetTable != null) {
      TableMenuQrDialog(
        restaurant = uiState.activeRestaurant,
        table = targetTable,
        activeStaff = uiState.activeStaff,
        canRotateQrToken = uiState.canRotateQrToken,
        resolvedCustomerUrl = resolveMenuUrl(targetTable),
        isStaleOrOffline = isStaleOrOffline,
        onCopySuccess = onCopyMenuLinkMessage,
        onRetryFetchToken = { onRetryMenuToken(targetTable.id) },
        onOwnerRotateToken = { onOwnerRotateMenuToken(targetTable.id) },
        onDismiss = { menuQrDialogTableId = null }
      )
    }
  }
}

@Composable
private fun LiveMenuQrInboxCard(
  restaurantName: String,
  restaurantSlug: String,
  tables: List<RestaurantTableEntity>,
  selectedTable: RestaurantTableEntity?,
  resolvedCustomerUrl: String?,
  supportsCheckoutApprovalQr: Boolean,
  isStaleOrOffline: Boolean,
  qrSize: Dp,
  onSelectTable: (String) -> Unit,
  onRetryMenuToken: () -> Unit,
  onCopyMenuLinkMessage: (String) -> Unit,
  onShowTableMenuQr: () -> Unit,
  onShowCheckoutApprovalQr: () -> Unit
) {
  val c = LocalServeDeskColors.current
  val clipboardManager = LocalClipboardManager.current
  val selectedLabel = selectedTable?.let { it.tableNumberLabel.ifBlank { it.tableNumber.toString() } }

  Surface(
    shape = RoundedCornerShape(22.dp),
    color = c.cardSurface,
    shadowElevation = 3.dp,
    modifier = Modifier
      .fillMaxWidth()
      .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f), RoundedCornerShape(22.dp))
      .testTag("live_menu_qr_inbox_card")
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
      horizontalAlignment = Alignment.CenterHorizontally
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
          Text(
            text = restaurantName,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
          Text(
            text = if (selectedTable != null) {
              if (selectedTable.section.isNotBlank()) "Table $selectedLabel · ${selectedTable.section}"
              else "Table $selectedLabel"
            } else {
              "Select a Table"
            },
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.ExtraBold,
            color = c.inkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
        }

        Surface(
          shape = CircleShape,
          color = c.cardFooter,
          modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .border(1.dp, c.cardBorder, CircleShape)
            .clickable(enabled = selectedTable != null) { onRetryMenuToken() }
            .testTag("inbox_refresh_menu_token")
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              Icons.Rounded.Refresh,
              contentDescription = "Refresh confirmed table token",
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(20.dp)
            )
          }
        }
      }

      Row(
        modifier = Modifier
          .fillMaxWidth()
          .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        tables.forEach { tbl ->
          val isSelected = tbl.id == selectedTable?.id
          val isOccupied = tbl.hasAuthoritativeStatus && tbl.status != TableStatus.EMPTY
          val tblLabel = tbl.tableNumberLabel.ifBlank { tbl.tableNumber.toString() }
          Surface(
            shape = RoundedCornerShape(50),
            color = if (isSelected) IndigoFilterActive else c.cardFooter,
            modifier = Modifier
              .clip(RoundedCornerShape(50))
              .border(
                1.dp,
                if (isSelected) IndigoFilterActive else c.cardBorder,
                RoundedCornerShape(50)
              )
              .clickable { onSelectTable(tbl.id) }
              .testTag("qr_table_chip_$tblLabel")
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
              if (isOccupied) {
                Box(
                  modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) Color.White else c.statusReadyToServe)
                )
              }
              Text(
                text = if (tbl.section.isNotBlank()) "T$tblLabel · ${tbl.section}" else "T$tblLabel",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (isSelected) Color.White else c.inkPrimary,
                maxLines = 1
              )
            }
          }
        }
      }

      if (selectedTable != null && resolvedCustomerUrl != null) {
        if (isStaleOrOffline) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(10.dp))
              .background(c.warningYellowBg)
              .border(1.dp, c.warningYellow.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
              .padding(horizontal = 10.dp, vertical = 6.dp)
              .testTag("inbox_qr_stale_banner"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = c.warningYellow, modifier = Modifier.size(16.dp))
            Text(
              text = "Cached QR — tap Refresh to verify the latest server token.",
              style = MaterialTheme.typography.labelSmall,
              color = c.inkPrimary,
              modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onRetryMenuToken) {
              Text("Refresh", fontWeight = FontWeight.Bold)
            }
          }
        }

        QrCodeMatrix(
          payload = resolvedCustomerUrl,
          badgeText = "T$selectedLabel",
          accentColor = Color.Black,
          size = qrSize,
          blackOnWhite = true,
          showCenterBadge = false,
          modifier = Modifier.testTag("live_table_menu_qr_image")
        )

        Surface(
          shape = RoundedCornerShape(10.dp),
          color = c.cardFooter,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, c.cardBorder, RoundedCornerShape(10.dp))
        ) {
          Text(
            text = resolvedCustomerUrl,
            style = MaterialTheme.typography.labelSmall,
            color = c.inkPrimary,
            modifier = Modifier.padding(10.dp)
          )
        }

        OutlinedButton(
          onClick = {
            clipboardManager.setText(AnnotatedString(resolvedCustomerUrl))
            onCopyMenuLinkMessage("Menu link copied for Table $selectedLabel")
          },
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .testTag("inbox_copy_menu_link_button")
        ) {
          Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(17.dp))
          Spacer(Modifier.size(6.dp))
          Text("Copy Menu Link", fontWeight = FontWeight.Bold)
        }
      } else {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(c.urgentRedBg)
            .border(1.dp, c.urgentRed.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
            .padding(16.dp),
          contentAlignment = Alignment.Center
        ) {
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = c.urgentRed, modifier = Modifier.size(34.dp))
            Text(
              text = "No Server-Confirmed Table Token",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.ExtraBold,
              color = c.urgentRed,
              textAlign = TextAlign.Center
            )
            Text(
              text = if (selectedTable != null) {
                "Table $selectedLabel has no confirmed /browse/$restaurantSlug#t= token. Waiters never generate local fallback tokens."
              } else {
                "No tables available for this restaurant."
              },
              style = MaterialTheme.typography.labelMedium,
              color = c.inkSecondary,
              textAlign = TextAlign.Center
            )
            if (selectedTable != null) {
              Button(
                onClick = onRetryMenuToken,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("inbox_retry_menu_token_button")
              ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(6.dp))
                Text("Refresh / Retry")
              }
            }
          }
        }
      }

      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Button(
          onClick = onShowTableMenuQr,
          enabled = selectedTable != null,
          shape = RoundedCornerShape(14.dp),
          contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
          modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .testTag("inbox_show_table_menu_qr")
        ) {
          Text(
            text = "Show Table Menu QR",
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            textAlign = TextAlign.Center
          )
        }
        OutlinedButton(
          onClick = onShowCheckoutApprovalQr,
          enabled = selectedTable != null && supportsCheckoutApprovalQr,
          shape = RoundedCornerShape(14.dp),
          contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
          modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .testTag("inbox_show_checkout_approval_qr")
        ) {
          Text(
            text = if (supportsCheckoutApprovalQr) "Show Checkout Approval QR" else "Checkout Approval QR Unavailable",
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            textAlign = TextAlign.Center
          )
        }
      }
    }
  }
}

@Composable
private fun InboxSectionHeader(
  lang: AppLanguage,
  pendingCount: Int,
  totalCount: Int
) {
  val c = LocalServeDeskColors.current
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 2.dp, vertical = 2.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically
  ) {
    Column {
      Text(
        text = if (lang == AppLanguage.HINDI) "QR ऑर्डर इनबॉक्स ($totalCount)" else "Incoming QR Orders ($totalCount)",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.ExtraBold,
        color = c.inkPrimary
      )
      Text(
        text = "Waiter approval required before kitchen receives ticket",
        style = MaterialTheme.typography.labelMedium,
        color = c.inkSecondary
      )
    }

    if (pendingCount > 0) {
      Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.primary
      ) {
        Text(
          text = "$pendingCount Pending",
          color = Color.White,
          fontSize = 11.sp,
          fontWeight = FontWeight.ExtraBold,
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
      }
    }
  }
}

@Composable
private fun EmptyQrOrdersCard() {
  val c = LocalServeDeskColors.current
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = c.cardSurface,
    modifier = Modifier
      .fillMaxWidth()
      .border(1.dp, c.cardBorder, RoundedCornerShape(16.dp))
  ) {
    Column(
      modifier = Modifier.padding(20.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
      Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, tint = c.inkSecondary, modifier = Modifier.size(36.dp))
      Text("No incoming QR orders right now", style = MaterialTheme.typography.titleMedium, color = c.inkPrimary)
      Text(
        text = "Share 'Show Table Menu QR' above so guests can browse the menu and submit table orders.",
        style = MaterialTheme.typography.labelMedium,
        color = c.inkSecondary,
        textAlign = TextAlign.Center
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QrOrderCard(
  qr: QrOrderEntity,
  tableLabel: String,
  nowMillis: Long,
  canApproveOrReject: Boolean,
  strings: UiStrings,
  onAccept: () -> Unit,
  onEdit: () -> Unit,
  onReject: () -> Unit,
  onPreviewGuest: () -> Unit
) {
  val c = LocalServeDeskColors.current
  val isPending = qr.status == "PENDING"

  Surface(
    shape = RoundedCornerShape(16.dp),
    color = c.cardSurface,
    modifier = Modifier
      .fillMaxWidth()
      .border(
        width = if (isPending) 2.dp else 1.dp,
        color = if (isPending) MaterialTheme.colorScheme.primary else c.cardBorder,
        shape = RoundedCornerShape(16.dp)
      )
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.weight(1f).padding(end = 6.dp)
        ) {
          Text(
            text = "Table $tableLabel",
            fontSize = 19.sp,
            fontWeight = FontWeight.ExtraBold,
            color = c.inkPrimary,
            maxLines = 1
          )
          Row(
            modifier = Modifier
              .clip(RoundedCornerShape(6.dp))
              .background(c.statusReadyToServeTint)
              .padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
          ) {
            Icon(
              imageVector = Icons.Rounded.VerifiedUser,
              contentDescription = null,
              tint = c.statusReadyToServe,
              modifier = Modifier.size(13.dp)
            )
            Text(
              text = strings.verifiedCodeBadge,
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              color = c.statusReadyToServe,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
        }
        Text(
          text = formatTimerMmSs(nowMillis - qr.createdAtMillis),
          style = MonoTimerStyle,
          color = c.inkSecondary
        )
      }

      Text(
        text = buildString {
          append(qr.guestLabel)
          if (isPending) append(" · Joins table bill")
          if (qr.estimatedMinutes > 0) append(" · ETA ~${qr.estimatedMinutes}m")
        },
        style = MaterialTheme.typography.labelMedium,
        color = c.inkSecondary
      )
      Text(
        text = qr.itemsSummary,
        style = MaterialTheme.typography.bodyLarge,
        color = c.inkPrimary
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text(
          text = PaiseBillMath.formatInrFromPaise(qr.totalAmountPaise),
          fontWeight = FontWeight.ExtraBold,
          fontSize = 18.sp,
          color = MaterialTheme.colorScheme.primary
        )
        TextButton(onClick = onPreviewGuest, modifier = Modifier.minimumInteractiveComponentSize()) {
          Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.size(4.dp))
          Text("Guest Live Page")
        }
      }

      if (isPending) {
        FlowRow(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Button(
            onClick = onAccept,
            enabled = canApproveOrReject,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(containerColor = c.statusReadyToServe),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            modifier = Modifier.minimumInteractiveComponentSize().testTag("accept_qr_${qr.id}")
          ) {
            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(17.dp))
            Spacer(Modifier.size(4.dp))
            Text(strings.acceptToKitchen, fontWeight = FontWeight.Bold, maxLines = 1)
          }
          OutlinedButton(
            onClick = onEdit,
            enabled = canApproveOrReject,
            shape = RoundedCornerShape(50),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier.minimumInteractiveComponentSize()
          ) {
            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(4.dp))
            Text(strings.editOrder, maxLines = 1)
          }
          OutlinedButton(
            onClick = onReject,
            enabled = canApproveOrReject,
            shape = RoundedCornerShape(50),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier.minimumInteractiveComponentSize().testTag("reject_qr_${qr.id}")
          ) {
            Icon(Icons.Rounded.Close, contentDescription = null, tint = c.urgentRed, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(4.dp))
            Text(strings.rejectOrder, color = c.urgentRed, maxLines = 1)
          }
        }
      } else {
        Text(
          text = "Status: ${qr.status}",
          style = MaterialTheme.typography.labelLarge,
          color = if (qr.status == "REJECTED") c.urgentRed else c.statusReadyToServe
        )
      }
    }
  }
}
