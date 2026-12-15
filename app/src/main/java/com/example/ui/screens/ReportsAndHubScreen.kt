package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AppLanguage
import com.example.data.model.PaiseBillMath
import com.example.i18n.UiStrings
import com.example.ui.theme.LocalServeDeskColors
import com.example.ui.viewmodel.WaiterUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReportsAndHubScreen(
  uiState: WaiterUiState,
  strings: UiStrings,
  onBack: () -> Unit,
  onSwitchRestaurant: (String) -> Unit,
  onManualSync: () -> Unit,
  onSetDarkTheme: (Boolean) -> Unit,
  onSetKitchenLanguage: (AppLanguage) -> Unit,
  onUpdateTimers: (yellowMin: Int, redMin: Int, escalationSec: Int) -> Unit,
  onOpenInviteDialog: (() -> Unit)? = null,
  onSignOut: (() -> Unit)? = null
) {
  BackHandler { onBack() }

  val c = LocalServeDeskColors.current
  var yellowMin by remember(uiState.settings.yellowWarningMinutes) { mutableIntStateOf(uiState.settings.yellowWarningMinutes) }
  var redMin by remember(uiState.settings.redUrgentMinutes) { mutableIntStateOf(uiState.settings.redUrgentMinutes) }
  var escSec by remember(uiState.settings.escalationSeconds) { mutableIntStateOf(uiState.settings.escalationSeconds) }

  val avgTurnMin = if (uiState.settlements.isEmpty()) 0 else uiState.settlements.map { it.turnTimeMinutes }.average().toInt()
  val waiterMetricsPaise = remember(uiState.settlements) {
    uiState.settlements.groupBy { it.waiterName.ifBlank { "Floor" } }.mapValues { (_, list) ->
      val avg = if (list.isEmpty()) 0L else list.sumOf { it.totalPaidPaise } / list.size
      list.size to avg
    }
  }
  val totalWastagePaise = uiState.cancellations.sumOf { it.wastageCostPaise }

  val lastSyncedLabel = remember(uiState.syncStatus.lastSyncedAtMillis) {
    val ts = uiState.syncStatus.lastSyncedAtMillis
    if (ts == null) "Not synced yet"
    else SimpleDateFormat("hh:mm:ss a", Locale.getDefault()).format(Date(ts))
  }

  Scaffold(
    containerColor = c.floorBackground,
    topBar = {
      TopAppBar(
        title = { Text(strings.reportsAndHub, fontWeight = FontWeight.ExtraBold) },
        navigationIcon = {
          IconButton(onClick = onBack, modifier = Modifier.minimumInteractiveComponentSize()) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
          }
        }
      )
    }
  ) { padding ->
    LazyColumn(
      modifier = Modifier.fillMaxSize().padding(padding),
      contentPadding = PaddingValues(12.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      // 1. Live Restro Waiter Session & Server-Authorized Venues
      item {
        val activeRest = uiState.activeRestaurant
        SectionCard(title = "Restro Staff Account & Authorized Venues") {
          Text(
            text = "${uiState.activeStaff.name} · ${uiState.activeStaff.role.labelEn}${uiState.sessionEmail?.let { " ($it)" } ?: ""}",
            fontWeight = FontWeight.ExtraBold
          )
          Text(
            text = "Active Restaurant: ${activeRest.name} · ${if (activeRest.supportsCheckoutApprovalQr) "Checkout Approval QR Enabled" else "Menu QR Only"}",
            style = MaterialTheme.typography.bodySmall,
            color = c.inkSecondary
          )
          Text(
            text = "Permissions: " + listOfNotNull(
              "Menu Stock".takeIf { uiState.canManageStock },
              "Post-Cook Cancel".takeIf { uiState.canCancelCooked },
              "Owner QR Rotate".takeIf { uiState.canRotateQrToken }
            ).ifEmpty { listOf("Standard Waiter Table & Order Flow") }.joinToString(" · "),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
          )

          if (uiState.restaurants.isNotEmpty()) {
            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              uiState.restaurants.forEach { rest ->
                FilterChip(
                  selected = rest.id == activeRest.id,
                  onClick = { onSwitchRestaurant(rest.id) },
                  label = { Text(rest.name, fontSize = 11.sp) }
                )
              }
            }
          }
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            OutlinedButton(onClick = onManualSync, modifier = Modifier.minimumInteractiveComponentSize()) {
              Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.size(6.dp))
              Text("Refresh Tables")
            }
            if (onOpenInviteDialog != null) {
              OutlinedButton(onClick = onOpenInviteDialog, modifier = Modifier.minimumInteractiveComponentSize()) {
                Text("Paste Staff Invite")
              }
            }
            if (onSignOut != null) {
              OutlinedButton(onClick = onSignOut, modifier = Modifier.minimumInteractiveComponentSize()) {
                Text("Sign Out", color = c.urgentRed)
              }
            }
          }
        }
      }

      // 2. Shift Reports (Integer Paise)
      item {
        SectionCard(title = "Shift Reports (${uiState.activeRestaurant.name})") {
          if (!uiState.supportsLiveAction("REPORTS")) {
            Text(
              text = "Live shift analytics endpoint is not connected on this backend yet — displaying local device shift records only.",
              style = MaterialTheme.typography.labelMedium,
              color = c.inkSecondary
            )
          }
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MetricBox(label = "Settled Bills", value = "${uiState.settlements.size}")
            MetricBox(label = "Avg Turn Time", value = if (avgTurnMin <= 0) "—" else "${avgTurnMin}m")
            MetricBox(label = "Cancellations", value = "${uiState.cancellations.size}")
            MetricBox(label = "Wastage", value = PaiseBillMath.formatInrFromPaise(totalWastagePaise))
          }
          HorizontalDivider()
          Text("Average Bill per Waiter:", style = MaterialTheme.typography.labelLarge)
          if (waiterMetricsPaise.isEmpty()) {
            Text("No settled bills recorded yet for this shift.", style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
          } else {
            waiterMetricsPaise.forEach { (name, pair) ->
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("$name (${pair.first} bills)")
                Text(PaiseBillMath.formatInrFromPaise(pair.second), fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
              }
            }
          }
          if (uiState.cancellations.isNotEmpty()) {
            HorizontalDivider()
            Text("Recent Cancellations & Comps:", style = MaterialTheme.typography.labelLarge)
            uiState.cancellations.take(5).forEach { log ->
              Text(
                text = "T${log.tableNumber}: ${log.quantity}x ${log.dishName} • ${log.reason} • ${log.kitchenStatus.labelEn} (${log.approverName})",
                style = MaterialTheme.typography.labelMedium,
                color = c.inkSecondary
              )
            }
          }
        }
      }

      // 3. Network Connectivity & Sync Status
      item {
        SectionCard(title = "Restro Cloud Sync & Connectivity") {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(
              imageVector = if (uiState.syncStatus.isOfflineMode) Icons.Rounded.CloudOff else Icons.Rounded.CloudDone,
              contentDescription = null,
              tint = if (uiState.syncStatus.isOfflineMode) c.warningYellow else c.statusReadyToServe
            )
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = if (uiState.syncStatus.isOfflineMode) "Offline (Showing cached tables)" else uiState.syncStatus.lastSyncMessage,
                fontWeight = FontWeight.Bold
              )
              Text(
                text = "Last synced: $lastSyncedLabel · Queued ops: ${uiState.syncStatus.pendingSyncCount}",
                style = MaterialTheme.typography.labelMedium,
                color = c.inkSecondary
              )
            }
          }

          OutlinedButton(
            onClick = onManualSync,
            modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
          ) {
            Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(6.dp))
            Text("Sync Restaurant Data Now")
          }
        }
      }

      // 4. Venue Display, Kitchen Language & Pacing Thresholds
      item {
        SectionCard(title = "Venue Preferences & Pacing Timers") {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Dark Theme (for dimly lit venues)")
            Switch(checked = uiState.settings.darkTheme, onCheckedChange = onSetDarkTheme)
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Text("Kitchen Ticket Language", modifier = Modifier.weight(1f).padding(end = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              AppLanguage.entries.forEach { lang ->
                FilterChip(
                  selected = uiState.settings.kitchenLanguage == lang,
                  onClick = { onSetKitchenLanguage(lang) },
                  label = { Text(lang.label) }
                )
              }
            }
          }
          Text("Slow Service Thresholds: Yellow ${yellowMin}m / Red ${redMin}m / Escalate ${escSec}s", style = MaterialTheme.typography.labelLarge)
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            OutlinedButton(onClick = {
              yellowMin = 10; redMin = 18; escSec = 20
              onUpdateTimers(10, 18, 20)
            }) { Text("Fast (10/18m)") }
            OutlinedButton(onClick = {
              yellowMin = 15; redMin = 25; escSec = 30
              onUpdateTimers(15, 25, 30)
            }) { Text("Standard (15/25m)") }
          }
        }
      }
    }
  }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
  val c = LocalServeDeskColors.current
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = c.cardSurface,
    modifier = Modifier.fillMaxWidth().border(1.dp, c.cardBorder, RoundedCornerShape(16.dp))
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, color = c.inkPrimary)
      content()
    }
  }
}

@Composable
private fun MetricBox(label: String, value: String) {
  val c = LocalServeDeskColors.current
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(value, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
    Text(label, style = MaterialTheme.typography.labelMedium, color = c.inkSecondary)
  }
}
