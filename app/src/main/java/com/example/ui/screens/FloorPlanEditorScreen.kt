package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.TableRestaurant
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.RestaurantTableEntity
import com.example.data.model.AppLanguage
import com.example.data.model.DishItemStatus
import com.example.data.model.PaiseBillMath
import com.example.data.model.TableStatus
import com.example.ui.components.tableStatusVisuals
import com.example.ui.theme.IndigoFilterActive
import com.example.ui.theme.LocalServeDeskColors
import com.example.ui.viewmodel.WaiterUiState
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FloorPlanEditorScreen(
  uiState: WaiterUiState,
  onBack: () -> Unit,
  onOpenTable: (RestaurantTableEntity) -> Unit,
  onSeatTableAndOpen: (tableId: String, guests: Int) -> Unit
) {
  BackHandler { onBack() }

  val c = LocalServeDeskColors.current
  val lang = uiState.settings.language
  val allSections = remember(uiState.tables) {
    uiState.tables
      .mapNotNull { it.section.trim().takeIf { s -> s.isNotEmpty() } }
      .distinct()
  }

  var selectedSection by remember(allSections) {
    mutableStateOf(allSections.firstOrNull().orEmpty())
  }
  LaunchedEffect(allSections) {
    if (allSections.isNotEmpty() && allSections.none { it.equals(selectedSection, ignoreCase = true) }) {
      selectedSection = allSections.first()
    } else if (allSections.isEmpty()) {
      selectedSection = ""
    }
  }

  var seatingEmptyTable by remember { mutableStateOf<RestaurantTableEntity?>(null) }

  val sectionTables = remember(uiState.tables, allSections, selectedSection) {
    val list = if (allSections.isEmpty() || selectedSection.isBlank()) {
      uiState.tables
    } else {
      uiState.tables.filter { it.section.trim().equals(selectedSection, ignoreCase = true) }
    }
    list.sortedWith(compareBy<RestaurantTableEntity> { it.tableNumber }.thenBy { it.tableNumberLabel })
  }

  val activeBillsPaiseByTable = remember(
    uiState.orderLines,
    uiState.activeRestaurant.gstEnabled,
    uiState.activeRestaurant.serviceChargeEnabled,
    uiState.activeRestaurant.serviceChargeBps
  ) {
    uiState.orderLines
      .filter { it.status != DishItemStatus.CANCELLED && !it.tableId.contains("_paid_") }
      .groupBy { it.tableId }
      .mapValues { (_, list) ->
        PaiseBillMath.computeBill(
          lines = list,
          gstEnabled = uiState.activeRestaurant.gstEnabled,
          serviceChargeEnabled = uiState.activeRestaurant.serviceChargeEnabled,
          serviceChargeBps = uiState.activeRestaurant.serviceChargeBps
        ).totalBeforeTipPaise
      }
  }

  Scaffold(
    containerColor = c.floorBackground,
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(
              text = if (lang == AppLanguage.HINDI) "फ्लोर प्लान मैप" else "Live Floor Map",
              fontWeight = FontWeight.ExtraBold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
            Text(
              text = "${uiState.activeRestaurant.name} · Read-only layout",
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
        }
      )
    }
  ) { padding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(padding)
    ) {
      if (allSections.isNotEmpty()) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .background(c.cardSurface)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          allSections.forEach { section ->
            val count = uiState.tables.count { it.section.trim().equals(section, ignoreCase = true) }
            val selected = section.equals(selectedSection, ignoreCase = true)
            Surface(
              shape = RoundedCornerShape(50),
              color = if (selected) IndigoFilterActive else c.cardSurface,
              modifier = Modifier
                .clip(RoundedCornerShape(50))
                .border(1.dp, if (selected) IndigoFilterActive else c.cardBorder, RoundedCornerShape(50))
                .clickable { selectedSection = section }
                .testTag("section_tab_$section")
            ) {
              Text(
                text = "$section ($count)",
                color = if (selected) Color.White else c.inkPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
              )
            }
          }
        }
      }

      // Section Info Strip
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(
          modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(c.cardSurface)
            .border(1.dp, c.cardBorder, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
          Icon(
            imageVector = Icons.Rounded.Visibility,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(14.dp)
          )
          Text(
            text = if (selectedSection.isNotBlank()) "$selectedSection · Tap table" else "Tap table to view",
            style = MaterialTheme.typography.labelMedium,
            color = c.inkSecondary,
            fontWeight = FontWeight.Bold
          )
        }
        Text(
          text = "Read-only · Owner edits floor",
          style = MaterialTheme.typography.labelMedium,
          color = c.inkSecondary,
          fontWeight = FontWeight.Bold
        )
      }

      // Read-only Spatial Floor Canvas with automatic collision-free grid fallback
      BoxWithConstraints(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth()
          .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
          .clip(RoundedCornerShape(20.dp))
          .background(c.cardSurface)
          .border(1.5.dp, c.cardBorder, RoundedCornerShape(20.dp))
      ) {
        val density = LocalDensity.current
        val canvasWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val canvasHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val gridLineColor = c.cardBorder.copy(alpha = 0.35f)

        val positionedNodes = remember(sectionTables, canvasWidthPx, canvasHeightPx, density) {
          data class NodeBox(
            val table: RestaurantTableEntity,
            val widthDp: androidx.compose.ui.unit.Dp,
            val heightDp: androidx.compose.ui.unit.Dp,
            val leftPx: Float,
            val topPx: Float,
            val rightPx: Float,
            val bottomPx: Float
          )
          val boxes = sectionTables.map { table ->
            val wDp = if (table.shape == "RECTANGLE") 126.dp else 92.dp
            val hDp = if (table.shape == "RECTANGLE") 80.dp else 92.dp
            val wPx = with(density) { wDp.toPx() }
            val hPx = with(density) { hDp.toPx() }
            val maxX = (canvasWidthPx - wPx - 8f).coerceAtLeast(8f)
            val maxY = (canvasHeightPx - hPx - 8f).coerceAtLeast(8f)
            val x = (table.posX * canvasWidthPx).coerceIn(8f, maxX)
            val y = (table.posY * canvasHeightPx).coerceIn(8f, maxY)
            NodeBox(table, wDp, hDp, x, y, x + wPx, y + hPx)
          }
          val hasInvalidCoords = sectionTables.any { it.posX < 0f || it.posY < 0f || it.posX > 1f || it.posY > 1f }
          val hasOverlap = hasInvalidCoords || boxes.indices.any { i ->
            val a = boxes[i]
            (i + 1 until boxes.size).any { j ->
              val b = boxes[j]
              a.leftPx < b.rightPx && a.rightPx > b.leftPx && a.topPx < b.bottomPx && a.bottomPx > b.topPx
            }
          }
          hasOverlap to boxes
        }

        val useAdaptiveGridFallback = positionedNodes.first

        if (sectionTables.isEmpty()) {
          Column(
            modifier = Modifier.align(Alignment.Center).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Icon(Icons.Rounded.TableRestaurant, contentDescription = null, tint = c.inkSecondary, modifier = Modifier.size(48.dp))
            Text(
              text = if (selectedSection.isNotBlank()) "No tables in $selectedSection" else "No tables synced yet",
              style = MaterialTheme.typography.titleMedium,
              color = c.inkPrimary
            )
          }
        } else if (useAdaptiveGridFallback) {
          LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 112.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize().testTag("floor_grid_fallback")
          ) {
            items(sectionTables, key = { it.id }) { table ->
              FloorTableBadgeNode(
                table = table,
                nowMillis = uiState.nowMillis,
                redUrgentMinutes = uiState.settings.redUrgentMinutes,
                billPaise = activeBillsPaiseByTable[table.id] ?: table.runningTotalPaise,
                modifier = Modifier
                  .fillMaxWidth()
                  .size(width = 112.dp, height = 94.dp),
                onClick = {
                  if (table.hasAuthoritativeStatus && table.status == TableStatus.EMPTY && uiState.supportsLiveAction("SEAT_TABLE")) {
                    seatingEmptyTable = table
                  } else {
                    onOpenTable(table)
                  }
                }
              )
            }
          }
        } else {
          Canvas(modifier = Modifier.fillMaxSize()) {
            val cols = 10
            val rows = 12
            for (i in 1 until cols) {
              val x = size.width * (i / cols.toFloat())
              drawLine(gridLineColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.5f)
            }
            for (j in 1 until rows) {
              val y = size.height * (j / rows.toFloat())
              drawLine(gridLineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5f)
            }
          }

          positionedNodes.second.forEach { box ->
            val table = box.table
            FloorTableBadgeNode(
              table = table,
              nowMillis = uiState.nowMillis,
              redUrgentMinutes = uiState.settings.redUrgentMinutes,
              billPaise = activeBillsPaiseByTable[table.id] ?: table.runningTotalPaise,
              modifier = Modifier
                .offset { IntOffset(box.leftPx.roundToInt(), box.topPx.roundToInt()) }
                .size(width = box.widthDp, height = box.heightDp),
              onClick = {
                if (table.hasAuthoritativeStatus && table.status == TableStatus.EMPTY && uiState.supportsLiveAction("SEAT_TABLE")) {
                  seatingEmptyTable = table
                } else {
                  onOpenTable(table)
                }
              }
            )
          }
        }
      }
    }
  }

  seatingEmptyTable?.let { target ->
    val targetLabel = target.tableNumberLabel.ifBlank { target.tableNumber.toString() }
    val cap = target.capacity.coerceAtLeast(1)
    var guests by remember(target.id) { mutableIntStateOf(2.coerceAtMost(cap)) }
    AlertDialog(
      onDismissRequest = { seatingEmptyTable = null },
      title = { Text("Seat Guests • T$targetLabel", fontWeight = FontWeight.ExtraBold) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text(listOfNotNull(target.section.takeIf { it.isNotBlank() }, "Capacity $cap").joinToString(" · "))
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            OutlinedButton(
              onClick = { if (guests > 1) guests-- },
              modifier = Modifier.minimumInteractiveComponentSize()
            ) { Text("-") }
            Text("$guests Guests", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            OutlinedButton(
              onClick = { if (guests < cap + 2) guests++ },
              modifier = Modifier.minimumInteractiveComponentSize()
            ) { Text("+") }
          }
        }
      },
      confirmButton = {
        Button(onClick = {
          seatingEmptyTable = null
          onSeatTableAndOpen(target.id, guests)
        }) { Text("Seat & Add Dishes") }
      },
      dismissButton = {
        Row {
          TextButton(onClick = {
            seatingEmptyTable = null
            onOpenTable(target)
          }) { Text("Open Table") }
          TextButton(onClick = { seatingEmptyTable = null }) { Text("Cancel") }
        }
      }
    )
  }
}

@Composable
private fun FloorTableBadgeNode(
  table: RestaurantTableEntity,
  nowMillis: Long,
  redUrgentMinutes: Int,
  billPaise: Long,
  modifier: Modifier,
  onClick: () -> Unit
) {
  val c = LocalServeDeskColors.current
  val tableLabel = table.tableNumberLabel.ifBlank { table.tableNumber.toString() }
  val (statusColor, statusTint, _) = tableStatusVisuals(table.status)
  val elapsedMin = table.seatedAtMillis?.let { (nowMillis - it) / 60_000L } ?: 0L
  val isUrgent = table.hasAuthoritativeStatus && table.status != TableStatus.EMPTY && elapsedMin >= redUrgentMinutes
  val nodeBorderColor = when {
    !table.hasAuthoritativeStatus -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    isUrgent -> c.urgentRed
    else -> statusColor
  }
  val nodeBgColor = when {
    !table.hasAuthoritativeStatus -> c.cardFooter
    table.status == TableStatus.EMPTY -> c.cardFooter
    else -> statusTint
  }
  val nodeShape = when (table.shape) {
    "ROUND" -> CircleShape
    else -> RoundedCornerShape(18.dp)
  }

  Surface(
    shape = nodeShape,
    color = nodeBgColor,
    shadowElevation = 3.dp,
    modifier = modifier
      .border(2.dp, nodeBorderColor, nodeShape)
      .clip(nodeShape)
      .clickable { onClick() }
      .testTag("floor_node_$tableLabel")
  ) {
    Column(
      modifier = Modifier.fillMaxSize().padding(6.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center
    ) {
      Text(
        text = "T$tableLabel",
        fontSize = 19.sp,
        fontWeight = FontWeight.ExtraBold,
        color = c.inkPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
      )
      if (!table.hasAuthoritativeStatus) {
        Text(
          text = if (table.confirmedMenuPath != null) "QR Ready" else "Synced",
          fontSize = 11.sp,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.primary,
          maxLines = 1
        )
      } else {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
          Icon(Icons.Rounded.Group, contentDescription = null, tint = c.inkSecondary, modifier = Modifier.size(12.dp))
          Text(
            text = if (table.status == TableStatus.EMPTY) "${table.capacity}P" else "${table.guestCount}/${table.capacity}",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = c.inkSecondary
          )
        }
        if (table.status != TableStatus.EMPTY) {
          Text(
            text = PaiseBillMath.formatInrFromPaise(billPaise),
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            color = nodeBorderColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
        } else {
          Text(
            text = "Empty",
            fontSize = 10.sp,
            color = c.inkSecondary
          )
        }
      }
    }
  }
}
