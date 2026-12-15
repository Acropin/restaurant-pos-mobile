package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.RestaurantEntity
import com.example.data.local.StaffEntity
import com.example.data.model.AppLanguage
import com.example.data.sync.SyncStatus
import com.example.i18n.UiStrings
import com.example.ui.theme.LocalServeDeskColors

@Composable
fun TopStatusBar(
  strings: UiStrings,
  language: AppLanguage,
  darkTheme: Boolean,
  activeStaff: StaffEntity,
  activeRestaurant: RestaurantEntity,
  restaurants: List<RestaurantEntity>,
  syncStatus: SyncStatus,
  showBatchButton: Boolean,
  hasActiveMembership: Boolean = true,
  sessionEmail: String? = null,
  onToggleLanguage: () -> Unit,
  onToggleTheme: () -> Unit,
  onOpenReportsAndHub: () -> Unit,
  onOpenFloorPlanEditor: () -> Unit,
  onSwitchRestaurant: (String) -> Unit,
  onSignOut: () -> Unit,
  onToggleBatchPanel: () -> Unit,
  onEnterInviteLink: (() -> Unit)? = null,
  onRefreshTables: (() -> Unit)? = null
) {
  val c = LocalServeDeskColors.current
  var staffMenuExpanded by remember { mutableStateOf(false) }

  // Dismiss dropdown immediately on restaurant switch, account change, or membership loss.
  LaunchedEffect(activeRestaurant.id, sessionEmail, hasActiveMembership) {
    staffMenuExpanded = false
  }

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .background(c.cardSurface)
      .statusBarsPadding()
  ) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
      val isCompactPhone = maxWidth < 400.dp
      val iconBtnSize = if (isCompactPhone) 34.dp else 38.dp

      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Box(modifier = Modifier.weight(1f)) {
          Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.primary,
            shadowElevation = 2.dp,
            modifier = Modifier
              .testTag("staff_hub_button")
              .clip(RoundedCornerShape(50))
              .clickable { staffMenuExpanded = true }
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              Icon(
                Icons.Rounded.Group,
                contentDescription = "Staff",
                tint = Color.White,
                modifier = Modifier.size(16.dp)
              )
              Text(
                text = "${activeStaff.name.substringBefore(" ")} · ${activeStaff.role.labelEn}",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
              )
              Icon(
                Icons.Rounded.KeyboardArrowDown,
                contentDescription = "Switch restaurant or account menu",
                tint = Color.White,
                modifier = Modifier.size(16.dp)
              )
            }
          }

          DropdownMenu(
            expanded = staffMenuExpanded,
            onDismissRequest = { staffMenuExpanded = false }
          ) {
            if (hasActiveMembership && restaurants.isNotEmpty()) {
              Text(
                text = "RESTAURANT",
                style = MaterialTheme.typography.labelSmall,
                color = c.inkSecondary,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
              )
              restaurants.forEach { rest ->
                DropdownMenuItem(
                  leadingIcon = {
                    Icon(
                      if (rest.id == activeRestaurant.id) Icons.Rounded.Check else Icons.Rounded.Storefront,
                      contentDescription = null,
                      tint = if (rest.id == activeRestaurant.id) MaterialTheme.colorScheme.primary else c.inkSecondary
                    )
                  },
                  text = {
                    Column {
                      Text(
                        text = rest.name,
                        fontWeight = if (rest.id == activeRestaurant.id) FontWeight.ExtraBold else FontWeight.Medium
                      )
                      Text(
                        text = if (rest.supportsCheckoutApprovalQr) "Checkout Approval QR Ready" else "Menu QR Only",
                        fontSize = 11.sp,
                        color = c.inkSecondary
                      )
                    }
                  },
                  onClick = {
                    staffMenuExpanded = false
                    onSwitchRestaurant(rest.id)
                  }
                )
              }
              HorizontalDivider()
            }

            Text(
              text = sessionEmail ?: "${activeStaff.name} (${activeStaff.role.labelEn})",
              style = MaterialTheme.typography.labelSmall,
              color = c.inkSecondary,
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
            )
            HorizontalDivider()

            if (hasActiveMembership && onRefreshTables != null) {
              DropdownMenuItem(
                leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                text = { Text("Refresh Authorized Tables") },
                onClick = {
                  staffMenuExpanded = false
                  onRefreshTables()
                }
              )
            }
            if (onEnterInviteLink != null) {
              DropdownMenuItem(
                leadingIcon = { Icon(Icons.Rounded.Storefront, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                text = { Text("Accept Staff Invite Link") },
                onClick = {
                  staffMenuExpanded = false
                  onEnterInviteLink()
                }
              )
            }
            if (hasActiveMembership) {
              DropdownMenuItem(
                leadingIcon = { Icon(Icons.Rounded.Map, contentDescription = null) },
                text = { Text("Floor Plan Map") },
                onClick = {
                  staffMenuExpanded = false
                  onOpenFloorPlanEditor()
                }
              )
              DropdownMenuItem(
                leadingIcon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                text = { Text(strings.reportsAndHub) },
                onClick = {
                  staffMenuExpanded = false
                  onOpenReportsAndHub()
                }
              )
            }
            DropdownMenuItem(
              leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, tint = c.urgentRed) },
              text = { Text("Sign Out (Clear QR)", color = c.urgentRed, fontWeight = FontWeight.Bold) },
              onClick = {
                staffMenuExpanded = false
                onSignOut()
              }
            )
          }
        }

        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          if (hasActiveMembership && showBatchButton) {
            Surface(
              shape = CircleShape,
              color = c.cardSurface,
              modifier = Modifier
                .requiredSize(iconBtnSize)
                .testTag("toggle_batch_panel")
                .border(1.dp, c.cardBorder, CircleShape)
                .clip(CircleShape)
                .clickable { onToggleBatchPanel() }
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  Icons.Rounded.GridView,
                  contentDescription = strings.groupingPanelTitle,
                  tint = c.inkPrimary,
                  modifier = Modifier.size(18.dp)
                )
              }
            }
          }

          Surface(
            shape = RoundedCornerShape(50),
            color = c.cardSurface,
            modifier = Modifier
              .height(iconBtnSize)
              .testTag("language_switch_button")
              .border(1.dp, c.cardBorder, RoundedCornerShape(50))
              .clip(RoundedCornerShape(50))
              .clickable { onToggleLanguage() }
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              Icon(
                Icons.Rounded.Translate,
                contentDescription = "Language",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(15.dp)
              )
              Text(
                text = language.label,
                color = c.inkPrimary,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 12.sp,
                maxLines = 1
              )
            }
          }

          Surface(
            shape = CircleShape,
            color = c.cardSurface,
            modifier = Modifier
              .requiredSize(iconBtnSize)
              .testTag("theme_toggle_button")
              .border(1.dp, c.cardBorder, CircleShape)
              .clip(CircleShape)
              .clickable { onToggleTheme() }
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = if (darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                contentDescription = "Toggle theme",
                tint = c.inkPrimary,
                modifier = Modifier.size(18.dp)
              )
            }
          }

          if (hasActiveMembership) {
            Surface(
              shape = CircleShape,
              color = c.cardSurface,
              modifier = Modifier
                .requiredSize(iconBtnSize)
                .testTag("reports_button")
                .border(1.dp, c.cardBorder, CircleShape)
                .clip(CircleShape)
                .clickable { onOpenReportsAndHub() }
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  Icons.Rounded.BarChart,
                  contentDescription = strings.reportsAndHub,
                  tint = c.inkPrimary,
                  modifier = Modifier.size(19.dp)
                )
              }
            }
          }
        }
      }
    }

    if (hasActiveMembership) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(c.cardFooter)
          .clickable { staffMenuExpanded = true }
          .padding(horizontal = 14.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          modifier = Modifier.weight(1f).padding(end = 8.dp)
        ) {
          Icon(Icons.Rounded.Storefront, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
          Text(
            text = activeRestaurant.name,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.ExtraBold,
            color = c.inkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
        }
        Text(
          text = if (activeRestaurant.supportsCheckoutApprovalQr) "Checkout Approval QR Ready" else "Menu QR Only",
          fontSize = 11.sp,
          fontWeight = FontWeight.Bold,
          color = if (activeRestaurant.supportsCheckoutApprovalQr) c.statusReadyToServe else c.warningYellow
        )
      }
    }

    AnimatedVisibility(visible = hasActiveMembership && syncStatus.isOfflineMode) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(c.warningYellowBg)
          .clickable { onRefreshTables?.invoke() }
          .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = c.warningYellow, modifier = Modifier.size(18.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = strings.offlineBannerTitle,
            color = c.inkPrimary,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.ExtraBold
          )
          Text(
            text = strings.offlineBannerDetail,
            color = c.inkSecondary,
            style = MaterialTheme.typography.labelMedium
          )
        }
        if (syncStatus.pendingSyncCount > 0) {
          Spacer(Modifier.width(4.dp))
          Text(
            text = "${syncStatus.pendingSyncCount} queued",
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
              .clip(CircleShape)
              .background(c.warningYellow)
              .padding(horizontal = 8.dp, vertical = 3.dp)
          )
        }
      }
    }
  }
}
