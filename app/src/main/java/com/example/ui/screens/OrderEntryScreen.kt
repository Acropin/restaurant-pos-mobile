package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.MenuItemEntity
import com.example.data.local.MenuModifierEntity
import com.example.data.model.AppLanguage
import com.example.data.model.KitchenStation
import com.example.data.model.PaiseBillMath
import com.example.data.sync.OrderDraftItem
import com.example.i18n.UiStrings
import com.example.ui.components.DietaryMark
import com.example.ui.components.DishThumbnail
import com.example.ui.theme.LocalServeDeskColors
import com.example.ui.viewmodel.WaiterUiState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OrderEntryScreen(
  tableId: String,
  uiState: WaiterUiState,
  strings: UiStrings,
  onBack: () -> Unit,
  onAddCartItem: (OrderDraftItem) -> Unit,
  onUpdateCartItemQty: (index: Int, quantity: Int) -> Unit,
  onUpdateCartItem: (index: Int, updated: OrderDraftItem) -> Unit,
  onRemoveCartItem: (index: Int) -> Unit,
  onClearCart: () -> Unit,
  onSubmitOrder: (List<OrderDraftItem>) -> Unit,
  onQuickToggleSoldOut: (menuItemId: String, soldOut: Boolean) -> Unit
) {
  BackHandler { onBack() }

  val c = LocalServeDeskColors.current
  val lang = uiState.settings.language
  val table = uiState.tables.firstOrNull { it.id == tableId }
  val tableLabel = table?.tableNumberLabel?.ifBlank { table.tableNumber.toString() } ?: ""
  val canManageStock = uiState.canManageStock && uiState.supportsLiveAction("MANAGE_MENU_STOCK")
  val canHold = uiState.supportsLiveAction("FIRE_COURSE")
  val canSubmitOrder = uiState.supportsLiveAction("SUBMIT_ORDER") && !uiState.isSubmittingAction

  var searchQuery by remember { mutableStateOf("") }
  var selectedStation by remember { mutableStateOf<KitchenStation?>(null) }
  var selectedSeat by remember { mutableIntStateOf(1) }
  var holdCourse by remember { mutableStateOf(false) }

  val cartState = uiState.cartByTable[tableId]
  val cart = cartState?.items.orEmpty()
  val submissionError = cartState?.submissionError
  var customizingDish by remember { mutableStateOf<MenuItemEntity?>(null) }
  var showQuickTextHelper by remember { mutableStateOf(false) }
  var showCartReviewDialog by remember { mutableStateOf(false) }

  val modifierPricesByName = remember(uiState.modifiers) {
    uiState.modifiers.associate {
      val prefix = if (it.groupName.startsWith("sku:")) it.groupName.removePrefix("sku:") + ":" else ""
      (prefix + it.nameEn) to it.pricePaise
    }
  }
  val totalCartPaise = remember(cart, modifierPricesByName) {
    calculateCartTotalPaise(cart, modifierPricesByName)
  }

  val filteredMenu = remember(uiState.menuItems, searchQuery, selectedStation) {
    uiState.menuItems.filter { item ->
      val matchesSearch = searchQuery.isBlank() ||
        item.nameEn.contains(searchQuery, ignoreCase = true) ||
        item.nameHi.contains(searchQuery, ignoreCase = true) ||
        item.category.contains(searchQuery, ignoreCase = true)
      val matchesStation = selectedStation == null || item.station == selectedStation
      matchesSearch && matchesStation
    }
  }

  Scaffold(
    containerColor = c.floorBackground,
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(
              text = "Order • Table $tableLabel",
              fontWeight = FontWeight.ExtraBold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
            Text(
              text = "Seat $selectedSeat · Kitchen Ticket: ${uiState.settings.kitchenLanguage.label}",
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
          if (cart.isNotEmpty()) {
            IconButton(
              onClick = { showCartReviewDialog = true },
              modifier = Modifier.minimumInteractiveComponentSize().testTag("review_cart_icon_button")
            ) {
              Icon(Icons.Rounded.ShoppingCart, contentDescription = "Review Cart")
            }
          }
          IconButton(onClick = { showQuickTextHelper = true }, modifier = Modifier.minimumInteractiveComponentSize()) {
            Icon(Icons.Rounded.EditNote, contentDescription = "Quick Text Order Entry")
          }
        }
      )
    },
    bottomBar = {
      if (cart.isNotEmpty()) {
        Surface(
          color = c.cardSurface,
          shadowElevation = 6.dp,
          modifier = Modifier.fillMaxWidth().border(1.dp, c.cardBorder)
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .navigationBarsPadding()
              .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            if (!submissionError.isNullOrBlank()) {
              Text(
                text = submissionError,
                style = MaterialTheme.typography.labelMedium,
                color = c.urgentRed,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(8.dp))
                  .background(c.urgentRedBg)
                  .padding(8.dp)
                  .testTag("order_submission_error_banner")
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                val totalCount = cart.sumOf { it.quantity }
                Text(
                  text = "$totalCount items · ${PaiseBillMath.formatInrFromPaise(totalCartPaise)}",
                  fontWeight = FontWeight.ExtraBold,
                  fontSize = 17.sp,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.testTag("cart_summary_text")
                )
                Text(
                  text = cart.groupBy { it.menuItem.station.labelEn }.keys.joinToString(" + ") + " tickets",
                  style = MaterialTheme.typography.labelMedium,
                  color = c.inkSecondary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }

              OutlinedButton(
                onClick = { showCartReviewDialog = true },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier.minimumInteractiveComponentSize().testTag("review_cart_button")
              ) {
                Text("Review (${cart.size})", fontWeight = FontWeight.Bold)
              }

              Spacer(Modifier.size(8.dp))

              Button(
                onClick = { onSubmitOrder(cart) },
                enabled = canSubmitOrder,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("submit_order_button")
              ) {
                if (uiState.isSubmittingAction) {
                  CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                  Spacer(Modifier.size(6.dp))
                } else {
                  Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(Modifier.size(6.dp))
                }
                Text(strings.sendToKitchen, fontWeight = FontWeight.Bold, maxLines = 1)
              }
            }
          }
        }
      }
    }
  ) { padding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(padding)
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .background(c.cardSurface)
          .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        OutlinedTextField(
          value = searchQuery,
          onValueChange = { searchQuery = it },
          placeholder = { Text(if (lang == AppLanguage.HINDI) "डिश खोजें..." else "Search dishes (e.g. Paneer, Biryani)...") },
          leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )

        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          FilterChip(
            selected = !holdCourse,
            onClick = { holdCourse = false },
            leadingIcon = { Icon(Icons.Rounded.LocalFireDepartment, contentDescription = null, modifier = Modifier.size(16.dp)) },
            label = { Text(strings.fireNow) }
          )
          if (canHold) FilterChip(
            selected = holdCourse,
            onClick = { holdCourse = true },
            leadingIcon = { Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(16.dp)) },
            label = { Text(strings.holdForLater) }
          )
          (1..4).forEach { seat ->
            FilterChip(
              selected = selectedSeat == seat,
              onClick = { selectedSeat = seat },
              label = { Text("Seat $seat") }
            )
          }
        }

        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          FilterChip(
            selected = selectedStation == null,
            onClick = { selectedStation = null },
            label = { Text("All Stations") }
          )
          KitchenStation.entries.forEach { st ->
            FilterChip(
              selected = selectedStation == st,
              onClick = { selectedStation = if (selectedStation == st) null else st },
              label = { Text(st.labelEn) }
            )
          }
        }
      }

      LazyColumn(
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize()
      ) {
        if (!uiState.supportsLiveAction("SUBMIT_ORDER")) {
          item {
            Surface(
              shape = RoundedCornerShape(14.dp),
              color = c.cardSurface,
              modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, c.cardBorder, RoundedCornerShape(14.dp))
                .testTag("live_order_entry_unavailable_banner")
            ) {
              Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                  text = "Live order entry is unavailable",
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.ExtraBold,
                  color = c.inkPrimary
                )
                Text(
                  text = "Your account or venue configuration does not currently permit submitting live table orders.",
                  style = MaterialTheme.typography.labelMedium,
                  color = c.inkSecondary
                )
              }
            }
          }
        }

        if (filteredMenu.isEmpty()) {
          item {
            Surface(
              shape = RoundedCornerShape(14.dp),
              color = c.cardSurface,
              modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, c.cardBorder, RoundedCornerShape(14.dp))
            ) {
              Text(
                text = "No dishes match your current filter.",
                style = MaterialTheme.typography.bodyMedium,
                color = c.inkSecondary,
                modifier = Modifier.padding(16.dp)
              )
            }
          }
        } else {
          items(filteredMenu, key = { it.id }) { dish ->
            val dishName = if (lang == AppLanguage.HINDI) dish.nameHi else dish.nameEn
            val isAvailable = !dish.isSoldOut && (dish.remainingQty == null || dish.remainingQty > 0)
            Surface(
              shape = RoundedCornerShape(14.dp),
              color = c.cardSurface,
              modifier = Modifier
                .fillMaxWidth()
                .alpha(if (!isAvailable) 0.55f else 1f)
                .border(1.dp, c.cardBorder, RoundedCornerShape(14.dp))
                .clickable(enabled = isAvailable) { customizingDish = dish }
            ) {
              Row(
                modifier = Modifier.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
              ) {
                DishThumbnail(
                  thumbnailKey = dish.thumbnailKey,
                  size = 48.dp,
                  imageUrl = dish.thumbUrl ?: dish.imageUrl,
                  contentDescription = dishName
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DietaryMark(isVeg = dish.isVeg, isJain = dish.isJainAvailable)
                    Text(dishName, style = MaterialTheme.typography.titleMedium, color = c.inkPrimary)
                  }
                  Text(
                    text = "${PaiseBillMath.formatInrFromPaise(dish.pricePaise)} · ${dish.station.labelEn} · ${dish.course.labelEn}",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.inkSecondary
                  )
                  if (dish.pairingHint.isNotBlank()) {
                    Text(
                      text = "Pairing: ${dish.pairingHint}",
                      style = MaterialTheme.typography.labelMedium,
                      color = MaterialTheme.colorScheme.primary
                    )
                  }
                  if (!isAvailable) {
                    Text(strings.soldOutToday, style = MaterialTheme.typography.labelLarge, color = c.urgentRed)
                  } else if (dish.remainingQty != null) {
                    Text("${strings.remainingStock}: ${dish.remainingQty}", style = MaterialTheme.typography.labelMedium, color = c.warningYellow)
                  }
                }

                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  if (canManageStock) {
                    IconButton(
                      onClick = { onQuickToggleSoldOut(dish.id, !dish.isSoldOut) },
                      modifier = Modifier.size(44.dp).minimumInteractiveComponentSize()
                    ) {
                      Icon(
                        Icons.Rounded.Block,
                        contentDescription = strings.markSoldOutQuick,
                        tint = if (dish.isSoldOut) c.urgentRed else c.inkSecondary,
                        modifier = Modifier.size(20.dp)
                      )
                    }
                  }
                  if (isAvailable) {
                    Button(
                      onClick = { customizingDish = dish },
                      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                      modifier = Modifier.minimumInteractiveComponentSize().testTag("add_dish_${dish.id}")
                    ) {
                      Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                      Text("Add")
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
  }

  customizingDish?.let { dish ->
    val maxQty = (dish.remainingQty ?: 99).coerceAtLeast(1)
    var qty by remember(dish.id) { mutableIntStateOf(1) }
    val selectedChips = remember(dish.id) { mutableStateListOf<String>() }
    val selectedModifiers = remember(dish.id) { mutableStateListOf<String>() }
    val selectedAllergies = remember(dish.id) {
      mutableStateListOf<String>().apply {
        if (dish.allergens.isNotBlank() && dish.allergens != "None") add(dish.allergens)
      }
    }
    var customNote by remember(dish.id) { mutableStateOf("") }
    var itemHold by remember(dish.id) { mutableStateOf(holdCourse) }

    val instrPresets = listOf("Less Spicy", "No Onion", "No Garlic", "Jain", "Extra Crisp", "Less Ice")
    val allergyPresets = listOf("No Peanuts", "No Dairy", "Jain Strict", "Extra Mild")
    val availableModifiers = remember(uiState.modifiers, dish.id) {
      uiState.modifiers.filter {
        !it.isSoldOut && (!it.groupName.startsWith("sku:") || it.groupName == "sku:" + dish.id.substringAfter(":"))
      }
    }

    AlertDialog(
      onDismissRequest = { customizingDish = null },
      title = { Text(if (lang == AppLanguage.HINDI) dish.nameHi else dish.nameEn, fontWeight = FontWeight.ExtraBold) },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              OutlinedButton(
                onClick = { if (qty > 1) qty-- },
                enabled = qty > 1,
                modifier = Modifier.minimumInteractiveComponentSize()
              ) {
                Icon(Icons.Rounded.Remove, contentDescription = "Less")
              }
              Text("${qty}x", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
              OutlinedButton(
                onClick = { if (qty < maxQty) qty++ },
                enabled = qty < maxQty,
                modifier = Modifier.minimumInteractiveComponentSize()
              ) {
                Icon(Icons.Rounded.Add, contentDescription = "More")
              }
            }
            if (canHold) FilterChip(
              selected = itemHold,
              onClick = { itemHold = !itemHold },
              label = { Text(if (itemHold) "HOLD" else "FIRE") }
            )
          }

          if (dish.remainingQty != null) {
            Text(
              text = "Max available: $maxQty",
              style = MaterialTheme.typography.labelSmall,
              color = c.warningYellow
            )
          }

          if (availableModifiers.isNotEmpty()) {
            Text("Modifiers:", style = MaterialTheme.typography.labelLarge)
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              availableModifiers.forEach { mod ->
                val modName = if (lang == AppLanguage.HINDI) mod.nameHi else mod.nameEn
                val active = selectedModifiers.contains(mod.nameEn)
                FilterChip(
                  selected = active,
                  onClick = {
                    if (active) selectedModifiers.remove(mod.nameEn) else selectedModifiers.add(mod.nameEn)
                  },
                  label = {
                    val priceSuffix = if (mod.pricePaise > 0L) " (+${PaiseBillMath.formatInrFromPaise(mod.pricePaise)})" else ""
                    Text("$modName$priceSuffix", fontSize = 11.sp)
                  },
                  modifier = Modifier.testTag("modifier_chip_${mod.id}")
                )
              }
            }
          }

          Text("Kitchen Instructions (Chips):", style = MaterialTheme.typography.labelLarge)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            instrPresets.forEach { chip ->
              val active = selectedChips.contains(chip)
              FilterChip(
                selected = active,
                onClick = { if (active) selectedChips.remove(chip) else selectedChips.add(chip) },
                label = { Text(chip, fontSize = 11.sp) }
              )
            }
          }

          Text("Allergy & Diet Flags (to Kitchen Ticket):", style = MaterialTheme.typography.labelLarge)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            allergyPresets.forEach { flag ->
              val active = selectedAllergies.contains(flag)
              FilterChip(
                selected = active,
                onClick = { if (active) selectedAllergies.remove(flag) else selectedAllergies.add(flag) },
                label = { Text(flag, fontSize = 11.sp) }
              )
            }
          }

          OutlinedTextField(
            value = customNote,
            onValueChange = { customNote = it },
            label = { Text("Free text note") },
            modifier = Modifier.fillMaxWidth()
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            val allInstr = (selectedChips + listOfNotNull(customNote.takeIf { it.isNotBlank() })).joinToString(", ")
            val allAllergies = selectedAllergies.joinToString(", ")
            onAddCartItem(
              OrderDraftItem(
                menuItem = dish,
                quantity = qty,
                seatNumber = selectedSeat,
                instructions = allInstr,
                allergyFlags = allAllergies,
                holdCourse = itemHold,
                selectedModifiers = selectedModifiers.toList()
              )
            )
            customizingDish = null
          },
          modifier = Modifier.minimumInteractiveComponentSize().testTag("confirm_add_dish_button")
        ) {
          Text("Add ${qty}x to Order")
        }
      },
      dismissButton = {
        TextButton(onClick = { customizingDish = null }, modifier = Modifier.minimumInteractiveComponentSize()) {
          Text("Cancel")
        }
      }
    )
  }

  if (showCartReviewDialog) {
    AlertDialog(
      onDismissRequest = { showCartReviewDialog = false },
      title = { Text("Review Cart · Table $tableLabel", fontWeight = FontWeight.ExtraBold) },
      text = {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 420.dp)
            .verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          if (cart.isEmpty()) {
            Text("Your cart is empty.", color = c.inkSecondary)
          } else {
            cart.forEachIndexed { index, item ->
              val unitTotalPaise = calculateDraftUnitPaise(item, modifierPricesByName)
              val lineTotalPaise = unitTotalPaise * item.quantity
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(12.dp))
                  .border(1.dp, c.cardBorder, RoundedCornerShape(12.dp))
                  .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = if (lang == AppLanguage.HINDI) item.menuItem.nameHi else item.menuItem.nameEn,
                      fontWeight = FontWeight.Bold,
                      color = c.inkPrimary
                    )
                    Text(
                      text = "Seat ${item.seatNumber} · ${PaiseBillMath.formatInrFromPaise(lineTotalPaise)}",
                      style = MaterialTheme.typography.labelSmall,
                      color = c.inkSecondary
                    )
                    if (item.selectedModifiers.isNotEmpty()) {
                      Text(
                        text = item.selectedModifiers.joinToString(", "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                      )
                    }
                  }
                  IconButton(
                    onClick = { onRemoveCartItem(index) },
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("remove_cart_item_$index")
                  ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove item", tint = c.urgentRed)
                  }
                }
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                      onClick = { onUpdateCartItemQty(index, item.quantity - 1) },
                      contentPadding = PaddingValues(horizontal = 8.dp),
                      modifier = Modifier.minimumInteractiveComponentSize().testTag("dec_cart_qty_$index")
                    ) { Text("-") }
                    Text("${item.quantity}x", fontWeight = FontWeight.ExtraBold)
                    OutlinedButton(
                      onClick = { onUpdateCartItemQty(index, item.quantity + 1) },
                      contentPadding = PaddingValues(horizontal = 8.dp),
                      modifier = Modifier.minimumInteractiveComponentSize().testTag("inc_cart_qty_$index")
                    ) { Text("+") }
                  }
                  if (canHold) FilterChip(
                    selected = item.holdCourse,
                    onClick = { onUpdateCartItem(index, item.copy(holdCourse = !item.holdCourse)) },
                    label = { Text(if (item.holdCourse) "HOLD" else "FIRE", fontSize = 11.sp) },
                    modifier = Modifier.testTag("toggle_cart_hold_$index")
                  )
                }
              }
            }
            HorizontalDivider()
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text("Cart Total", fontWeight = FontWeight.ExtraBold)
              Text(
                text = PaiseBillMath.formatInrFromPaise(totalCartPaise),
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.primary
              )
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            showCartReviewDialog = false
            onSubmitOrder(cart)
          },
          enabled = canSubmitOrder && cart.isNotEmpty(),
          modifier = Modifier.testTag("review_submit_order_button")
        ) {
          Text(strings.sendToKitchen, fontWeight = FontWeight.Bold)
        }
      },
      dismissButton = {
        Row {
          if (cart.isNotEmpty()) {
            TextButton(onClick = {
              onClearCart()
              showCartReviewDialog = false
            }) {
              Text("Clear Cart", color = c.urgentRed)
            }
          }
          TextButton(onClick = { showCartReviewDialog = false }) { Text("Close") }
        }
      }
    )
  }

  if (showQuickTextHelper) {
    var transcript by remember { mutableStateOf("") }
    AlertDialog(
      onDismissRequest = { showQuickTextHelper = false },
      title = { Text("Quick Order Text Parser", fontWeight = FontWeight.Bold) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = "Enter comma-separated items from the live menu (e.g. '2 paneer, 1 naan less spicy').",
            style = MaterialTheme.typography.labelMedium,
            color = c.inkSecondary
          )
          OutlinedTextField(
            value = transcript,
            onValueChange = { transcript = it },
            label = { Text("Order text") },
            placeholder = { Text("e.g. 2 paneer tikka less spicy") },
            modifier = Modifier.fillMaxWidth()
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            val tokens = transcript.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            tokens.forEach { token ->
              val match = uiState.menuItems.firstOrNull {
                !it.isSoldOut &&
                  (it.remainingQty == null || it.remainingQty > 0) &&
                  token.contains(it.nameEn.substringBefore(" "), ignoreCase = true)
              }
              if (match != null) {
                val maxCap = (match.remainingQty ?: 99).coerceAtLeast(1)
                val qtyMatch = (Regex("^(\\d+)").find(token)?.groupValues?.get(1)?.toIntOrNull() ?: 1)
                  .coerceIn(1, maxCap)
                onAddCartItem(
                  OrderDraftItem(
                    menuItem = match,
                    quantity = qtyMatch,
                    seatNumber = selectedSeat,
                    instructions = if (token.contains("less spicy", true)) "Less Spicy" else "",
                    allergyFlags = match.allergens,
                    holdCourse = false
                  )
                )
              }
            }
            showQuickTextHelper = false
          },
          enabled = transcript.isNotBlank(),
          modifier = Modifier.minimumInteractiveComponentSize()
        ) {
          Text("Parse & Add to Cart")
        }
      },
      dismissButton = {
        TextButton(onClick = { showQuickTextHelper = false }, modifier = Modifier.minimumInteractiveComponentSize()) {
          Text("Close")
        }
      }
    )
  }
}

internal fun calculateDraftUnitPaise(
  draft: OrderDraftItem,
  modifierPricesByName: Map<String, Long>
): Long {
  val modifierSum = draft.selectedModifiers.sumOf { modifierPricesByName[draft.menuItem.id.substringAfter(":") + ":" + it] ?: modifierPricesByName[it] ?: 0L }
  return draft.menuItem.pricePaise + modifierSum
}

internal fun calculateCartTotalPaise(
  cart: List<OrderDraftItem>,
  modifierPricesByName: Map<String, Long>
): Long {
  return cart.sumOf { draft -> calculateDraftUnitPaise(draft, modifierPricesByName) * draft.quantity }
}
