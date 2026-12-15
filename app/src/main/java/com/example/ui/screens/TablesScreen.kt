package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EventSeat
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LocalBar
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SoupKitchen
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.OrderLineEntity
import com.example.data.local.RestaurantTableEntity
import com.example.data.model.AppLanguage
import com.example.data.model.CourseType
import com.example.data.model.DishItemStatus
import com.example.data.model.PaiseBillMath
import com.example.data.model.StaffRole
import com.example.data.model.TableStatus
import com.example.i18n.UiStrings
import com.example.ui.components.DishGroupingPanel
import com.example.ui.components.DishThumbnail
import com.example.ui.components.formatTimerMmSs
import com.example.ui.components.tableStatusVisuals
import com.example.ui.theme.IndigoFilterActive
import com.example.ui.theme.LocalServeDeskColors
import com.example.ui.theme.MonoTimerStyle
import com.example.ui.theme.QuantityBadgeStyle
import com.example.ui.viewmodel.WaiterUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private enum class TableFilter { ALL, MY_TABLES, READY, LATE }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TablesScreen(
  uiState: WaiterUiState,
  strings: UiStrings,
  showBatchBottomSheet: Boolean,
  onDismissBatchSheet: () -> Unit,
  onTableClick: (RestaurantTableEntity) -> Unit,
  onSeatAndOrder: (tableId: String, guests: Int, openOrderEntry: Boolean) -> Unit,
  onOpenFloorPlanEditor: () -> Unit
) {
  val c = LocalServeDeskColors.current
  val lang = uiState.settings.language
  var filter by remember { mutableStateOf(TableFilter.ALL) }
  var selectedSection by remember { mutableStateOf<String?>(null) }
  var seatingTargetTable by remember { mutableStateOf<RestaurantTableEntity?>(null) }

  // Derive section zones strictly from backend-confirmed tables (never invent default zones).
  val allSections = remember(uiState.tables) {
    uiState.tables.map { it.section.trim() }.filter { it.isNotEmpty() }.distinct()
  }
  LaunchedEffect(allSections) {
    if (selectedSection != null && allSections.none { it.equals(selectedSection, ignoreCase = true) }) {
      selectedSection = null
    }
  }

  val activeOrdersByTable = remember(uiState.orderLines) {
    uiState.orderLines
      .filter { it.status != DishItemStatus.CANCELLED && !it.tableId.contains("_paid_") }
      .groupBy { it.tableId }
  }

  val myTablesCount = remember(uiState.tables, uiState.activeStaff.id) {
    uiState.tables.count { it.hasAuthoritativeStatus && it.ownerWaiterId == uiState.activeStaff.id }
  }
  val readyCount = remember(uiState.tables) {
    uiState.tables.count { it.hasAuthoritativeStatus && it.status == TableStatus.READY_TO_SERVE }
  }
  val lateCount = remember(uiState.tables, uiState.nowMillis, uiState.settings) {
    uiState.tables.count { table ->
      val elapsedMin = table.seatedAtMillis?.let { (uiState.nowMillis - it) / 60_000L } ?: 0L
      table.hasAuthoritativeStatus && table.status != TableStatus.EMPTY && elapsedMin >= uiState.settings.yellowWarningMinutes
    }
  }

  val filteredTables = remember(uiState.tables, filter, selectedSection, uiState.activeStaff.id, uiState.nowMillis, uiState.settings) {
    uiState.tables.filter { table ->
      val matchesSection = selectedSection == null || table.section.equals(selectedSection, ignoreCase = true)
      val elapsedMin = table.seatedAtMillis?.let { (uiState.nowMillis - it) / 60_000L } ?: 0L
      val matchesFilter = when (filter) {
        TableFilter.ALL -> true
        TableFilter.MY_TABLES -> table.hasAuthoritativeStatus && table.ownerWaiterId == uiState.activeStaff.id
        TableFilter.READY -> table.hasAuthoritativeStatus && table.status == TableStatus.READY_TO_SERVE
        TableFilter.LATE -> table.hasAuthoritativeStatus && table.status != TableStatus.EMPTY && elapsedMin >= uiState.settings.yellowWarningMinutes
      }
      matchesSection && matchesFilter
    }
  }

  BoxWithConstraints(
    modifier = Modifier
      .fillMaxSize()
      .background(c.floorBackground)
  ) {
    val isTabletWide = maxWidth >= 760.dp
    val gridColumns = when {
      maxWidth >= 1050.dp -> 3
      else -> 2
    }

    Row(modifier = Modifier.fillMaxSize()) {
      Column(modifier = Modifier.weight(1f).fillMaxSize()) {
        // Pill-Shaped Status Filter Row + Floor Plan Map Button
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = if (allSections.isEmpty()) 8.dp else 4.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier
              .clip(RoundedCornerShape(50))
              .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(50))
              .clickable { onOpenFloorPlanEditor() }
              .testTag("open_floor_plan_button")
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
              Icon(Icons.Rounded.Map, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
              Text(
                text = if (lang == AppLanguage.HINDI) "फ्लोर प्लान" else "Floor Plan",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.ExtraBold
              )
            }
          }
          TableFilterPill(
            label = if (lang == AppLanguage.HINDI) "सभी (${uiState.tables.size})" else "All (${uiState.tables.size})",
            selected = filter == TableFilter.ALL,
            onClick = { filter = TableFilter.ALL }
          )
          TableFilterPill(
            label = if (lang == AppLanguage.HINDI) "मेरी ($myTablesCount)" else "My Tables ($myTablesCount)",
            selected = filter == TableFilter.MY_TABLES,
            onClick = { filter = TableFilter.MY_TABLES }
          )
          TableFilterPill(
            label = if (lang == AppLanguage.HINDI) "तैयार ($readyCount)" else "Ready ($readyCount)",
            selected = filter == TableFilter.READY,
            onClick = { filter = TableFilter.READY }
          )
          TableFilterPill(
            label = if (lang == AppLanguage.HINDI) "धीमी / देर ($lateCount)" else if (lateCount > 0) "Slow / Late ($lateCount)" else "Slow / Late",
            selected = filter == TableFilter.LATE,
            onClick = { filter = TableFilter.LATE }
          )
        }

        if (allSections.isNotEmpty()) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState())
              .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            SectionChip(
              label = if (lang == AppLanguage.HINDI) "सभी ज़ोन" else "All Zones",
              selected = selectedSection == null,
              onClick = { selectedSection = null }
            )
            allSections.forEach { sec ->
              SectionChip(
                label = sec,
                selected = selectedSection.equals(sec, ignoreCase = true),
                onClick = { selectedSection = if (selectedSection.equals(sec, ignoreCase = true)) null else sec }
              )
            }
          }
        }

        LazyVerticalGrid(
          columns = GridCells.Fixed(gridColumns),
          contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          modifier = Modifier.fillMaxSize()
        ) {
          items(filteredTables, key = { it.id }) { table ->
            val tableLines = activeOrdersByTable[table.id].orEmpty()
            TableFloorCard(
              table = table,
              lines = tableLines,
              gstEnabled = uiState.activeRestaurant.gstEnabled,
              serviceChargeEnabled = uiState.activeRestaurant.serviceChargeEnabled,
              serviceChargeBps = uiState.activeRestaurant.serviceChargeBps,
              isFirstOrder = table.id == uiState.oldestActiveTableId,
              yellowMin = uiState.settings.yellowWarningMinutes,
              redMin = uiState.settings.redUrgentMinutes,
              initialNowMillis = uiState.nowMillis,
              activeWaiterId = uiState.activeStaff.id,
              activeRole = uiState.activeStaff.role,
              language = lang,
              strings = strings,
              canSeatTable = uiState.supportsLiveAction("SEAT_TABLE"),
              onClick = {
                if (table.hasAuthoritativeStatus && table.status == TableStatus.EMPTY && uiState.supportsLiveAction("SEAT_TABLE")) {
                  seatingTargetTable = table
                } else {
                  onTableClick(table)
                }
              }
            )
          }
        }
      }

      if (isTabletWide && uiState.settings.showGroupingSidePanel) {
        DishGroupingPanel(
          batches = uiState.dishBatches,
          strings = strings,
          language = lang,
          modifier = Modifier
            .width(290.dp)
            .padding(top = 10.dp, end = 12.dp, bottom = 12.dp)
        )
      }
    }
  }

  if (showBatchBottomSheet) {
    ModalBottomSheet(onDismissRequest = onDismissBatchSheet) {
      DishGroupingPanel(
        batches = uiState.dishBatches,
        strings = strings,
        language = lang,
        modifier = Modifier
          .fillMaxWidth()
          .height(420.dp)
          .padding(horizontal = 12.dp, vertical = 8.dp)
      )
    }
  }

  seatingTargetTable?.let { target ->
    val targetLabel = target.tableNumberLabel.ifBlank { target.tableNumber.toString() }
    val cap = target.capacity.coerceAtLeast(1)
    var guests by remember(target.id) { mutableIntStateOf(2.coerceAtMost(cap)) }
    AlertDialog(
      onDismissRequest = { seatingTargetTable = null },
      title = { Text("${strings.seatTable} • T$targetLabel", fontWeight = FontWeight.ExtraBold) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          val metaParts = listOfNotNull(
            target.section.takeIf { it.isNotBlank() },
            if (target.capacity > 0) "Capacity ${target.capacity}" else null
          )
          if (metaParts.isNotEmpty()) {
            Text(metaParts.joinToString(" • "), color = c.inkSecondary)
          }
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
          ) {
            OutlinedButton(
              onClick = { if (guests > 1) guests-- },
              modifier = Modifier.minimumInteractiveComponentSize()
            ) {
              Icon(Icons.Rounded.Remove, contentDescription = "Decrease guests")
            }
            Text("$guests ${strings.guestsLabel}", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
            OutlinedButton(
              onClick = { if (guests < cap + 2) guests++ },
              modifier = Modifier.minimumInteractiveComponentSize()
            ) {
              Icon(Icons.Rounded.Add, contentDescription = "Increase guests")
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            seatingTargetTable = null
            onSeatAndOrder(target.id, guests, true)
          },
          modifier = Modifier.testTag("seat_and_order_button")
        ) {
          Text(strings.addItems)
        }
      },
      dismissButton = {
        TextButton(
          onClick = {
            seatingTargetTable = null
            onSeatAndOrder(target.id, guests, false)
          }
        ) {
          Text(strings.seatTable)
        }
      }
    )
  }
}

@Composable
private fun SectionChip(
  label: String,
  selected: Boolean,
  onClick: () -> Unit
) {
  val c = LocalServeDeskColors.current
  Surface(
    shape = RoundedCornerShape(50),
    color = if (selected) c.inkPrimary else c.cardSurface,
    modifier = Modifier
      .clip(RoundedCornerShape(50))
      .border(1.dp, if (selected) c.inkPrimary else c.cardBorder, RoundedCornerShape(50))
      .clickable { onClick() }
  ) {
    Text(
      text = label,
      color = if (selected) c.cardSurface else c.inkSecondary,
      fontSize = 12.sp,
      fontWeight = FontWeight.Bold,
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
    )
  }
}

@Composable
private fun TableFilterPill(
  label: String,
  selected: Boolean,
  onClick: () -> Unit
) {
  val c = LocalServeDeskColors.current
  Surface(
    shape = RoundedCornerShape(50),
    color = if (selected) IndigoFilterActive else c.cardSurface,
    shadowElevation = if (selected) 2.dp else 0.dp,
    modifier = Modifier
      .clip(RoundedCornerShape(50))
      .border(1.dp, if (selected) IndigoFilterActive else c.cardBorder, RoundedCornerShape(50))
      .clickable { onClick() }
  ) {
    Text(
      text = label,
      color = if (selected) Color.White else c.inkPrimary,
      style = MaterialTheme.typography.labelLarge,
      fontWeight = FontWeight.Bold,
      modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
    )
  }
}

@Composable
private fun TableElapsedTimerText(
  seatedAtMillis: Long?,
  initialNowMillis: Long
) {
  var localNow by remember(seatedAtMillis, initialNowMillis) { mutableLongStateOf(initialNowMillis) }
  LaunchedEffect(seatedAtMillis) {
    if (seatedAtMillis == null) return@LaunchedEffect
    while (isActive) {
      delay(10_000L)
      localNow = System.currentTimeMillis()
    }
  }
  val elapsedMillis = seatedAtMillis?.let { (localNow - it).coerceAtLeast(0L) } ?: 0L
  Text(
    text = formatTimerMmSs(elapsedMillis),
    color = Color.White,
    style = MonoTimerStyle.copy(fontSize = 12.sp)
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TableFloorCard(
  table: RestaurantTableEntity,
  lines: List<OrderLineEntity>,
  gstEnabled: Boolean,
  serviceChargeEnabled: Boolean,
  serviceChargeBps: Int,
  isFirstOrder: Boolean,
  yellowMin: Int,
  redMin: Int,
  initialNowMillis: Long,
  activeWaiterId: String,
  activeRole: StaffRole,
  language: AppLanguage,
  strings: UiStrings,
  canSeatTable: Boolean,
  onClick: () -> Unit
) {
  val c = LocalServeDeskColors.current
  val tableLabel = table.tableNumberLabel.ifBlank { table.tableNumber.toString() }

  // When backend only returned QR metadata (no floor status fields), render neutral honest card.
  if (!table.hasAuthoritativeStatus) {
    val hasToken = !table.confirmedMenuPath.isNullOrBlank()
    Surface(
      modifier = Modifier
        .fillMaxWidth()
        .testTag("table_card_$tableLabel")
        .clip(RoundedCornerShape(18.dp))
        .border(1.dp, c.cardBorder, RoundedCornerShape(18.dp))
        .clickable { onClick() },
      shape = RoundedCornerShape(18.dp),
      color = c.cardSurface,
      shadowElevation = 2.dp
    ) {
      Column {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .background(if (hasToken) MaterialTheme.colorScheme.primary else c.statusEmpty)
            .padding(horizontal = 10.dp, vertical = 7.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.weight(1f)
          ) {
            Icon(
              Icons.Rounded.QrCode2,
              contentDescription = null,
              tint = Color.White,
              modifier = Modifier.size(14.dp)
            )
            Text(
              text = if (hasToken) "Menu QR Ready" else "QR Token Pending",
              color = Color.White,
              fontSize = 12.sp,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
        }
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 11.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          Text(
            text = "T$tableLabel",
            fontSize = 23.sp,
            fontWeight = FontWeight.ExtraBold,
            color = c.inkPrimary
          )
          if (table.section.isNotBlank()) {
            Text(
              text = table.section,
              style = MaterialTheme.typography.labelMedium,
              color = c.inkSecondary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
          Text(
            text = if (hasToken) "Tap to show Table Menu QR" else "Tap to refresh table token",
            style = MaterialTheme.typography.labelMedium,
            color = c.inkSecondary
          )
        }
      }
    }
    return
  }

  val (baseStatusColor, statusTint, baseStatusIcon) = tableStatusVisuals(table.status)
  val elapsedMillis = table.seatedAtMillis?.let { (initialNowMillis - it).coerceAtLeast(0L) } ?: 0L
  val elapsedMin = elapsedMillis / 60_000L
  val isLateRed = table.status != TableStatus.EMPTY && elapsedMin >= redMin
  val isSlowYellow = table.status != TableStatus.EMPTY && !isLateRed && elapsedMin >= yellowMin

  val accentColor by animateColorAsState(
    targetValue = when {
      isLateRed -> c.urgentRed
      isSlowYellow -> c.warningYellow
      else -> baseStatusColor
    },
    label = "tableAccentColor"
  )
  val headerIcon = when {
    isLateRed -> Icons.Rounded.WarningAmber
    table.status == TableStatus.BEING_COOKED -> Icons.Rounded.SoupKitchen
    table.status == TableStatus.ORDER_PLACED -> Icons.Rounded.CheckCircle
    table.status == TableStatus.EMPTY -> Icons.Rounded.EventSeat
    else -> baseStatusIcon
  }

  val statusLabel = if (language == AppLanguage.HINDI) table.status.labelHi else table.status.labelEn
  val courseLabel = if (language == AppLanguage.HINDI) table.activeCourse.labelHi else table.activeCourse.labelEn
  val runningBillPaise = if (lines.isNotEmpty()) {
    PaiseBillMath.computeBill(
      lines = lines,
      gstEnabled = gstEnabled,
      serviceChargeEnabled = serviceChargeEnabled,
      serviceChargeBps = serviceChargeBps
    ).totalBeforeTipPaise
  } else {
    table.runningTotalPaise
  }
  val previewDish = lines.firstOrNull { it.status != DishItemStatus.SERVED } ?: lines.firstOrNull()
  val isLockedForOther = table.ownerWaiterId != null &&
    table.ownerWaiterId != activeWaiterId &&
    activeRole == StaffRole.WAITER

  val previewBg = when {
    isLateRed -> c.urgentRedBg.copy(alpha = 0.65f)
    isSlowYellow -> c.warningYellowBg.copy(alpha = 0.7f)
    else -> statusTint
  }

  Surface(
    modifier = Modifier
      .fillMaxWidth()
      .testTag("table_card_$tableLabel")
      .clip(RoundedCornerShape(18.dp))
      .border(
        width = if (table.status == TableStatus.EMPTY) 1.dp else 1.8.dp,
        color = if (table.status == TableStatus.EMPTY) c.cardBorder else accentColor,
        shape = RoundedCornerShape(18.dp)
      )
      .clickable { onClick() },
    shape = RoundedCornerShape(18.dp),
    color = c.cardSurface,
    shadowElevation = 2.dp
  ) {
    Column {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(accentColor)
          .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          modifier = Modifier.weight(1f).padding(end = 6.dp)
        ) {
          Icon(
            imageVector = headerIcon,
            contentDescription = statusLabel,
            tint = Color.White,
            modifier = Modifier.size(14.dp)
          )
          Text(
            text = statusLabel,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
        }
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
          if (table.status != TableStatus.EMPTY) {
            Icon(
              Icons.Rounded.Schedule,
              contentDescription = null,
              tint = Color.White.copy(alpha = 0.92f),
              modifier = Modifier.size(13.dp)
            )
            TableElapsedTimerText(
              seatedAtMillis = table.seatedAtMillis,
              initialNowMillis = initialNowMillis
            )
          } else if (table.capacity > 0) {
            Text(
              text = "${table.capacity}P",
              color = Color.White.copy(alpha = 0.95f),
              style = MonoTimerStyle.copy(fontSize = 12.sp)
            )
          }
        }
      }

      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 11.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.Top
        ) {
          Column(modifier = Modifier.weight(1f).padding(end = 4.dp)) {
            FlowRow(
              verticalArrangement = Arrangement.spacedBy(4.dp),
              horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              Text(
                text = "T$tableLabel",
                fontSize = 23.sp,
                fontWeight = FontWeight.ExtraBold,
                color = c.inkPrimary,
                modifier = Modifier.align(Alignment.CenterVertically)
              )
              if (isFirstOrder) {
                Box(modifier = Modifier.align(Alignment.CenterVertically)) {
                  InlineBadgePill(text = strings.firstTag, bg = c.urgentRed, showTriangle = false)
                }
              } else if (isLateRed) {
                Box(modifier = Modifier.align(Alignment.CenterVertically)) {
                  InlineBadgePill(text = strings.urgentTag, bg = c.urgentRed, showTriangle = true)
                }
              } else if (isSlowYellow) {
                Box(modifier = Modifier.align(Alignment.CenterVertically)) {
                  InlineBadgePill(text = strings.warningSlow, bg = c.firstBadgeBg, showTriangle = false)
                }
              }
            }
            if (table.section.isNotBlank()) {
              Text(
                text = table.section,
                style = MaterialTheme.typography.labelMedium,
                color = c.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }
          }

          if (table.status != TableStatus.EMPTY) {
            Column(horizontalAlignment = Alignment.End) {
              Text(
                text = PaiseBillMath.formatInrFromPaise(runningBillPaise),
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
                color = c.inkPrimary
              )
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
              ) {
                Icon(
                  Icons.Rounded.Group,
                  contentDescription = strings.guestsLabel,
                  tint = c.inkSecondary,
                  modifier = Modifier.size(14.dp)
                )
                Text(
                  text = "${table.guestCount}",
                  style = MaterialTheme.typography.labelLarge,
                  color = c.inkPrimary,
                  fontWeight = FontWeight.Bold
                )
              }
            }
          }
        }

        if (table.status == TableStatus.EMPTY) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(top = 6.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Icon(Icons.Rounded.Restaurant, contentDescription = null, tint = c.statusEmpty, modifier = Modifier.size(20.dp))
            Text(
              text = if (canSeatTable) strings.seatTable else "Table Menu QR",
              style = MaterialTheme.typography.bodyLarge,
              color = c.inkSecondary,
              fontWeight = FontWeight.Bold
            )
          }
        } else {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Row(
              modifier = Modifier.weight(1f),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              val courseIcon = when (table.activeCourse) {
                CourseType.DESSERT -> Icons.Rounded.Cake
                CourseType.BEVERAGE -> Icons.Rounded.LocalBar
                else -> Icons.Rounded.PlayArrow
              }
              Icon(courseIcon, contentDescription = null, tint = accentColor, modifier = Modifier.size(14.dp))
              Text(
                text = courseLabel,
                style = MaterialTheme.typography.labelMedium,
                color = accentColor,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }

            if (!table.ownerWaiterName.isNullOrBlank()) {
              VerticalDivider(
                modifier = Modifier
                  .height(14.dp)
                  .padding(horizontal = 6.dp),
                color = c.cardBorder
              )

              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
              ) {
                Icon(
                  imageVector = if (isLockedForOther) Icons.Rounded.Lock else Icons.Rounded.Person,
                  contentDescription = if (isLockedForOther) "Owner locked" else "Waiter",
                  tint = if (isLockedForOther) c.warningYellow else c.inkSecondary,
                  modifier = Modifier.size(13.dp)
                )
                Text(
                  text = table.ownerWaiterName.substringBefore(" "),
                  style = MaterialTheme.typography.labelMedium,
                  color = c.inkSecondary,
                  maxLines = 1
                )
              }
            }
          }

          if (previewDish != null) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(previewBg)
                .padding(horizontal = 8.dp, vertical = 7.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              DishThumbnail(thumbnailKey = previewDish.thumbnailKey, size = 28.dp)
              Text(
                text = if (language == AppLanguage.HINDI) previewDish.dishNameHi else previewDish.dishNameEn,
                style = MaterialTheme.typography.labelLarge,
                color = c.inkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
              )
              Text(
                text = "${previewDish.quantityDelta}x",
                style = QuantityBadgeStyle.copy(fontSize = 18.sp),
                color = accentColor
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun InlineBadgePill(text: String, bg: Color, showTriangle: Boolean) {
  Row(
    modifier = Modifier
      .clip(RoundedCornerShape(50))
      .background(bg)
      .padding(horizontal = 7.dp, vertical = 3.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(3.dp)
  ) {
    if (showTriangle) {
      Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = Color.White, modifier = Modifier.size(11.dp))
    }
    Text(
      text = text,
      color = Color.White,
      fontSize = 10.sp,
      fontWeight = FontWeight.ExtraBold,
      maxLines = 1
    )
  }
}
