package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.MenuModifierEntity
import com.example.data.model.AppLanguage
import com.example.data.model.PaiseBillMath
import com.example.i18n.UiStrings
import com.example.ui.components.DietaryMark
import com.example.ui.components.DishThumbnail
import com.example.ui.theme.IndigoFilterActive
import com.example.ui.theme.LocalServeDeskColors
import com.example.ui.viewmodel.WaiterUiState

private enum class MenuControlFilter { ALL, LIVE, SOLD_OUT, LOW_STOCK }

private fun isLowStockMenuItem(item: com.example.data.local.MenuItemEntity): Boolean =
  !item.isSoldOut && item.remainingQty != null && item.remainingQty in 1..5

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MenuControlScreen(
  uiState: WaiterUiState,
  strings: UiStrings,
  onToggleSoldOut: (menuItemId: String, soldOut: Boolean) -> Unit,
  onUpdateStockAndReturn: (menuItemId: String, qty: Int?, returnTime: String?) -> Unit,
  onRestoreAllSoldOut: () -> Unit,
  onToggleModifierSoldOut: (MenuModifierEntity) -> Unit
) {
  val c = LocalServeDeskColors.current
  val lang = uiState.settings.language
  val canEditStock = uiState.canManageStock && uiState.supportsLiveAction("MANAGE_MENU_STOCK")
  var filter by remember { mutableStateOf(MenuControlFilter.ALL) }
  var searchQuery by remember { mutableStateOf("") }
  val returnOptions = listOf("+30 min", "+1 hour", "Next Shift", "Tomorrow")

  val liveCount = remember(uiState.menuItems) { uiState.menuItems.count { !it.isSoldOut } }
  val soldOutCount = remember(uiState.menuItems) { uiState.menuItems.count { it.isSoldOut } }
  val lowStockCount = remember(uiState.menuItems) {
    uiState.menuItems.count { isLowStockMenuItem(it) }
  }

  val filteredMenu = remember(uiState.menuItems, filter, searchQuery) {
    uiState.menuItems.filter { item ->
      val matchesSearch = searchQuery.isBlank() ||
        item.nameEn.contains(searchQuery, ignoreCase = true) ||
        item.nameHi.contains(searchQuery, ignoreCase = true) ||
        item.category.contains(searchQuery, ignoreCase = true)
      val matchesFilter = when (filter) {
        MenuControlFilter.ALL -> true
        MenuControlFilter.LIVE -> !item.isSoldOut
        MenuControlFilter.SOLD_OUT -> item.isSoldOut
        MenuControlFilter.LOW_STOCK -> isLowStockMenuItem(item)
      }
      matchesSearch && matchesFilter
    }
  }

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .background(c.floorBackground),
    contentPadding = PaddingValues(12.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    item {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
              text = if (lang == AppLanguage.HINDI) "लाइव मेनू नियंत्रण (वेटर + QR)" else "Live Menu Control (Waiter + QR)",
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.ExtraBold,
              color = c.inkPrimary
            )
            Text(
              text = "Syncs with Waiter Order Entry and Customer QR Menu.",
              style = MaterialTheme.typography.labelMedium,
              color = c.inkSecondary
            )
          }
          if (soldOutCount > 0 && canEditStock) {
            Surface(
              shape = RoundedCornerShape(50),
              color = c.statusReadyToServeTint,
              modifier = Modifier
                .clip(RoundedCornerShape(50))
                .border(1.dp, c.statusReadyToServe.copy(alpha = 0.4f), RoundedCornerShape(50))
                .clickable { onRestoreAllSoldOut() }
                .testTag("restore_all_menu_button")
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
              ) {
                Icon(Icons.Rounded.Restore, contentDescription = null, tint = c.statusReadyToServe, modifier = Modifier.size(16.dp))
                Text("Restore All ($soldOutCount)", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = c.statusReadyToServe)
              }
            }
          }
        }

        if (!canEditStock) {
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = c.cardFooter,
            modifier = Modifier
              .fillMaxWidth()
              .border(1.dp, c.cardBorder, RoundedCornerShape(12.dp))
              .testTag("menu_read_only_banner")
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Icon(Icons.Rounded.Lock, contentDescription = null, tint = c.inkSecondary, modifier = Modifier.size(16.dp))
              Text(
                text = "Read-only menu view — stock edits require stock permission from Owner or Manager.",
                style = MaterialTheme.typography.labelMedium,
                color = c.inkSecondary
              )
            }
          }
        }

        OutlinedTextField(
          value = searchQuery,
          onValueChange = { searchQuery = it },
          placeholder = { Text("Search dishes or category...") },
          leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
          trailingIcon = {
            if (searchQuery.isNotEmpty()) {
              IconButton(onClick = { searchQuery = "" }) {
                Icon(Icons.Rounded.Close, contentDescription = "Clear search")
              }
            }
          },
          singleLine = true,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth()
        )

        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          MenuFilterPill("All (${uiState.menuItems.size})", filter == MenuControlFilter.ALL) {
            filter = MenuControlFilter.ALL
          }
          MenuFilterPill("Live ($liveCount)", filter == MenuControlFilter.LIVE) {
            filter = MenuControlFilter.LIVE
          }
          MenuFilterPill("Sold Out ($soldOutCount)", filter == MenuControlFilter.SOLD_OUT) {
            filter = MenuControlFilter.SOLD_OUT
          }
          MenuFilterPill("Limited ($lowStockCount)", filter == MenuControlFilter.LOW_STOCK) {
            filter = MenuControlFilter.LOW_STOCK
          }
        }

        if (uiState.menuItems.isEmpty()) {
          Surface(
            shape = RoundedCornerShape(16.dp),
            color = c.cardSurface,
            modifier = Modifier
              .fillMaxWidth()
              .border(1.dp, c.cardBorder, RoundedCornerShape(16.dp))
              .testTag("empty_menu_banner")
          ) {
            Column(
              modifier = Modifier.padding(16.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              Text(
                text = "No menu items synced yet",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold,
                color = c.inkPrimary
              )
              Text(
                text = "Menu items and 86'd stock for ${uiState.activeRestaurant.name} load automatically when Restro sync finishes.",
                style = MaterialTheme.typography.bodySmall,
                color = c.inkSecondary
              )
            }
          }
        }
      }
    }

    items(filteredMenu, key = { it.id }) { item ->
      val dishName = if (lang == AppLanguage.HINDI) item.nameHi else item.nameEn
      val qty = item.remainingQty
      val showReturnSchedule = item.isSoldOut || isLowStockMenuItem(item)

      Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.cardSurface,
        modifier = Modifier
          .fillMaxWidth()
          .alpha(if (item.isSoldOut) 0.85f else 1f)
          .border(1.dp, if (item.isSoldOut) c.urgentRed.copy(alpha = 0.55f) else c.cardBorder, RoundedCornerShape(16.dp))
      ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            DishThumbnail(
              thumbnailKey = item.thumbnailKey,
              imageUrl = item.thumbUrl ?: item.imageUrl,
              contentDescription = dishName,
              size = 46.dp
            )
            Column(modifier = Modifier.weight(1f)) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DietaryMark(isVeg = item.isVeg, isJain = item.isJainAvailable)
                Text(
                  text = dishName,
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                  color = c.inkPrimary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }
              Text(
                text = "${PaiseBillMath.formatInrFromPaise(item.pricePaise)} · ${item.station.labelEn} · ${item.category}",
                style = MaterialTheme.typography.labelMedium,
                color = c.inkSecondary
              )
            }
            Column(horizontalAlignment = Alignment.End) {
              Text(
                text = if (item.isSoldOut) "Sold Out" else "Live",
                style = MaterialTheme.typography.labelMedium,
                color = if (item.isSoldOut) c.urgentRed else c.statusReadyToServe,
                fontWeight = FontWeight.ExtraBold
              )
              Switch(
                checked = !item.isSoldOut,
                enabled = canEditStock,
                onCheckedChange = { isLive -> onToggleSoldOut(item.id, !isLive) },
                modifier = Modifier.testTag("sold_out_switch_${item.id}")
              )
            }
          }

          FlowRow(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(12.dp))
              .background(c.cardFooter)
              .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            Row(
              modifier = Modifier.align(Alignment.CenterVertically),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              Icon(
                imageVector = if (qty == null) Icons.Rounded.AllInclusive else Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = if (item.isSoldOut) c.urgentRed else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
              )
              Text(
                text = if (qty == null) "Unlimited stock" else "Remaining: $qty",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = if (item.isSoldOut) c.urgentRed else c.inkPrimary
              )
            }

            if (canEditStock) {
              if (qty == null) {
                FilterChip(
                  selected = false,
                  onClick = { onUpdateStockAndReturn(item.id, 10, item.scheduledReturnTime) },
                  label = { Text("Limit to 10", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                  modifier = Modifier.testTag("limit_stock_${item.id}")
                )
              } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  Surface(
                    shape = CircleShape,
                    color = c.cardSurface,
                    modifier = Modifier
                      .size(40.dp)
                      .border(1.dp, c.cardBorder, CircleShape)
                      .clip(CircleShape)
                      .clickable { onUpdateStockAndReturn(item.id, (qty - 1).coerceAtLeast(0), item.scheduledReturnTime) }
                      .testTag("dec_stock_${item.id}")
                  ) {
                    Box(contentAlignment = Alignment.Center) {
                      Icon(Icons.Rounded.Remove, contentDescription = "Decrease stock", modifier = Modifier.size(18.dp))
                    }
                  }

                  Text(
                    text = "$qty",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                    color = c.inkPrimary,
                    modifier = Modifier.padding(horizontal = 4.dp)
                  )

                  Surface(
                    shape = CircleShape,
                    color = c.cardSurface,
                    modifier = Modifier
                      .size(40.dp)
                      .border(1.dp, c.cardBorder, CircleShape)
                      .clip(CircleShape)
                      .clickable { onUpdateStockAndReturn(item.id, qty + 1, item.scheduledReturnTime) }
                      .testTag("inc_stock_${item.id}")
                  ) {
                    Box(contentAlignment = Alignment.Center) {
                      Icon(Icons.Rounded.Add, contentDescription = "Increase stock", modifier = Modifier.size(18.dp))
                    }
                  }

                  TextButton(
                    onClick = { onUpdateStockAndReturn(item.id, null, null) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("unlimited_stock_${item.id}")
                  ) {
                    Text("Unlimited", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                  }
                }
              }
            }
          }

          if (showReturnSchedule) {
            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              Icon(Icons.Rounded.Schedule, contentDescription = null, tint = c.inkSecondary, modifier = Modifier.size(15.dp))
              Text("Back in:", style = MaterialTheme.typography.labelMedium, color = c.inkSecondary, fontWeight = FontWeight.Bold)
              returnOptions.forEach { slot ->
                FilterChip(
                  selected = item.scheduledReturnTime == slot,
                  enabled = canEditStock,
                  onClick = {
                    val toggled = if (item.scheduledReturnTime == slot) null else slot
                    onUpdateStockAndReturn(item.id, item.remainingQty, toggled)
                  },
                  label = { Text(slot, fontSize = 11.sp) }
                )
              }
            }
          }
        }
      }
    }

    if (uiState.modifiers.isNotEmpty()) {
      item {
        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
        Text("Add-ons & Modifiers Availability", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = c.inkPrimary)
      }

      items(uiState.modifiers, key = { it.id }) { mod ->
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = c.cardSurface,
          modifier = Modifier.fillMaxWidth().border(1.dp, c.cardBorder, RoundedCornerShape(12.dp))
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
              Text(if (lang == AppLanguage.HINDI) mod.nameHi else mod.nameEn, fontWeight = FontWeight.Bold)
              Text(
                PaiseBillMath.formatInrFromPaise(mod.pricePaise),
                style = MaterialTheme.typography.labelMedium,
                color = c.inkSecondary
              )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(
                text = if (mod.isSoldOut) "Sold Out" else "Live",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (mod.isSoldOut) c.urgentRed else c.statusReadyToServe
              )
              Switch(
                checked = !mod.isSoldOut,
                enabled = canEditStock,
                onCheckedChange = { onToggleModifierSoldOut(mod) },
                modifier = Modifier.testTag("modifier_switch_${mod.id}")
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun MenuFilterPill(
  label: String,
  selected: Boolean,
  onClick: () -> Unit
) {
  val c = LocalServeDeskColors.current
  Surface(
    shape = RoundedCornerShape(50),
    color = if (selected) IndigoFilterActive else c.cardSurface,
    modifier = Modifier
      .clip(RoundedCornerShape(50))
      .border(1.dp, if (selected) IndigoFilterActive else c.cardBorder, RoundedCornerShape(50))
      .clickable { onClick() }
  ) {
    Text(
      text = label,
      color = if (selected) Color.White else c.inkPrimary,
      fontSize = 12.sp,
      fontWeight = FontWeight.Bold,
      modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp)
    )
  }
}
