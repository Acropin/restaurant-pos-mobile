package com.example.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.local.ServiceAlertEntity
import com.example.data.model.AlertType
import com.example.data.model.AppLanguage
import com.example.i18n.UiStrings
import com.example.ui.components.formatTimerMmSs
import com.example.ui.theme.LocalServeDeskColors
import com.example.ui.theme.MonoTimerStyle
import com.example.ui.viewmodel.WaiterUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AlertsScreen(
  uiState: WaiterUiState,
  strings: UiStrings,
  onAcceptAlert: (String) -> Unit,
  onResolveAlert: (String) -> Unit,
  onShowFullScreenAlert: (ServiceAlertEntity) -> Unit
) {
  val c = LocalServeDeskColors.current
  val lang = uiState.settings.language
  val context = LocalContext.current

  Column(
    modifier = Modifier
      .fillMaxSize()
      .background(c.floorBackground)
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          modifier = Modifier.weight(1f)
        ) {
          Icon(
            Icons.Rounded.Bolt,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
          )
          Text(
            text = if (lang == AppLanguage.HINDI) "रेडी फूड और ग्राहक अनुरोध" else "Ready Pickups & Guest Requests",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.ExtraBold,
            color = c.inkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
        }

        Row(
          modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable {
              try {
                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
              } catch (_: Exception) {}
            }
            .padding(horizontal = 6.dp, vertical = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
          Icon(
            Icons.Rounded.BatteryChargingFull,
            contentDescription = strings.batteryExemptPrompt,
            tint = c.statusReadyToServe,
            modifier = Modifier.size(16.dp)
          )
          Text(
            text = "Battery OK",
            color = c.statusReadyToServe,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp
          )
        }
      }
    }

    LazyColumn(
      contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
      modifier = Modifier.fillMaxSize()
    ) {
      if (uiState.alerts.isEmpty()) {
        item {
          Surface(
            shape = RoundedCornerShape(16.dp),
            color = c.cardSurface,
            modifier = Modifier
              .fillMaxWidth()
              .border(1.dp, c.cardBorder, RoundedCornerShape(16.dp))
              .testTag("empty_alerts_banner")
          ) {
            Column(
              modifier = Modifier.padding(18.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              Text(
                text = if (lang == AppLanguage.HINDI) "अभी कोई सक्रिय अलर्ट नहीं है" else "No active alerts right now",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = c.inkPrimary
              )
              Text(
                text = "Kitchen ready-to-serve pickups and table guest requests will appear here automatically as orders progress.",
                style = MaterialTheme.typography.labelMedium,
                color = c.inkSecondary
              )
            }
          }
        }
      }

      items(uiState.alerts, key = { it.id }) { alert ->
        val isResolved = alert.resolvedAtMillis != null
        val isAccepted = alert.acceptedAtMillis != null
        val isFoodReady = alert.type == AlertType.FOOD_READY
        val elapsedMillis = uiState.nowMillis - alert.createdAtMillis

        val accentColor = when {
          isResolved -> c.cardBorder
          alert.escalationLevel > 0 || isFoodReady -> c.urgentRed
          else -> c.warningYellow
        }
        val timerPillBg = when {
          isResolved -> c.cardFooter
          alert.escalationLevel > 0 || isFoodReady -> c.urgentRedBg
          else -> c.warningYellowBg
        }

        Surface(
          shape = RoundedCornerShape(18.dp),
          color = c.cardSurface,
          shadowElevation = 2.dp,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, c.cardBorder, RoundedCornerShape(18.dp))
        ) {
          Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(
              modifier = Modifier
                .width(5.dp)
                .fillMaxHeight()
                .background(accentColor)
            )

            Column(
              modifier = Modifier
                .weight(1f)
                .padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  modifier = Modifier.weight(1f)
                ) {
                  Icon(
                    imageVector = if (isResolved) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = if (isResolved) c.statusReadyToServe else accentColor,
                    modifier = Modifier.size(22.dp)
                  )
                  Text(
                    text = if (lang == AppLanguage.HINDI) alert.titleHi else alert.titleEn,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = c.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                  )
                }

                Row(
                  modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(timerPillBg)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                  Icon(
                    Icons.Rounded.Schedule,
                    contentDescription = null,
                    tint = if (isResolved) c.inkSecondary else accentColor,
                    modifier = Modifier.size(14.dp)
                  )
                  Text(
                    text = formatTimerMmSs(elapsedMillis),
                    style = MonoTimerStyle,
                    color = if (isResolved) c.inkSecondary else accentColor
                  )
                }
              }

              Text(
                text = alert.details,
                style = MaterialTheme.typography.bodyLarge,
                color = c.inkPrimary
              )

              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
                  modifier = Modifier.weight(1f)
                ) {
                  Icon(Icons.Rounded.Person, contentDescription = null, tint = c.inkSecondary, modifier = Modifier.size(14.dp))
                  Text(
                    text = "Assigned: ${alert.targetWaiterName}",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                  )
                }

                if (alert.escalatedTo != null && !isResolved) {
                  VerticalDivider(
                    modifier = Modifier
                      .height(14.dp)
                      .padding(horizontal = 6.dp),
                    color = c.cardBorder
                  )
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.weight(1f)
                  ) {
                    Icon(Icons.Rounded.ArrowUpward, contentDescription = null, tint = c.urgentRed, modifier = Modifier.size(13.dp))
                    Text(
                      text = "${strings.escalatedTo} ${alert.escalatedTo}",
                      style = MaterialTheme.typography.labelMedium,
                      color = c.urgentRed,
                      fontWeight = FontWeight.Bold,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis
                    )
                  }
                } else if (alert.responseTimeSec != null) {
                  VerticalDivider(
                    modifier = Modifier
                      .height(14.dp)
                      .padding(horizontal = 6.dp),
                    color = c.cardBorder
                  )
                  Text(
                    text = "Resp: ${alert.responseTimeSec}s",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.statusReadyToServe,
                    fontWeight = FontWeight.Bold
                  )
                }
              }

              if (!isResolved && uiState.supportsLiveAction("ALERTS")) {
                FlowRow(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                  if (!isAccepted) {
                    Button(
                      onClick = { onAcceptAlert(alert.id) },
                      shape = RoundedCornerShape(50),
                      colors = ButtonDefaults.buttonColors(containerColor = c.statusReadyToServe),
                      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                      modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("accept_alert_${alert.id}")
                    ) {
                      Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(17.dp))
                      Spacer(Modifier.size(4.dp))
                      Text(strings.acceptAlert, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                  }

                  Button(
                    onClick = { onResolveAlert(alert.id) },
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier = Modifier
                      .minimumInteractiveComponentSize()
                      .testTag("resolve_alert_${alert.id}")
                  ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(strings.markServed, fontWeight = FontWeight.Bold, maxLines = 1)
                  }

                  if (isFoodReady) {
                    OutlinedButton(
                      onClick = { onShowFullScreenAlert(alert) },
                      shape = RoundedCornerShape(50),
                      contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                      modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                      Icon(Icons.Rounded.Fullscreen, contentDescription = null, modifier = Modifier.size(17.dp))
                      Spacer(Modifier.size(4.dp))
                      Text("View Details", fontWeight = FontWeight.Bold, maxLines = 1)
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
}

@Composable
fun FullScreenReadyAlertOverlay(
  alert: ServiceAlertEntity,
  strings: UiStrings,
  language: AppLanguage,
  onAccept: () -> Unit,
  onDismiss: () -> Unit
) {
  val c = LocalServeDeskColors.current
  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false)
  ) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(c.statusReadyToServe)
        .statusBarsPadding()
        .navigationBarsPadding()
        .padding(24.dp),
      contentAlignment = Alignment.Center
    ) {
      Surface(
        shape = RoundedCornerShape(24.dp),
        color = c.cardSurface,
        modifier = Modifier.fillMaxWidth()
      ) {
        Column(
          modifier = Modifier.padding(24.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
          Icon(
            Icons.Rounded.NotificationsActive,
            contentDescription = null,
            tint = c.statusReadyToServe,
            modifier = Modifier.size(64.dp)
          )
          Text(
            text = if (language == AppLanguage.HINDI) alert.titleHi else alert.titleEn,
            fontSize = 26.sp,
            fontWeight = FontWeight.ExtraBold,
            color = c.inkPrimary
          )
          Text(
            text = alert.details,
            style = MaterialTheme.typography.titleMedium,
            color = c.inkSecondary
          )
          Button(
            onClick = onAccept,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(containerColor = c.statusReadyToServe),
            modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize().testTag("fullscreen_accept_alert")
          ) {
            Text("${strings.acceptAlert} & Pick Up Now", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
          }
          TextButton(onClick = onDismiss) {
            Text("Dismiss")
          }
        }
      }
    }
  }
}
