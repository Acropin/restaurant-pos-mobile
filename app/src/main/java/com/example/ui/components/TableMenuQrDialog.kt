package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.RestaurantEntity
import com.example.data.local.RestaurantTableEntity
import com.example.data.local.StaffEntity
import com.example.data.model.StaffRole
import com.example.ui.theme.LocalServeDeskColors

@Composable
fun TableMenuQrDialog(
  restaurant: RestaurantEntity,
  table: RestaurantTableEntity,
  activeStaff: StaffEntity,
  canRotateQrToken: Boolean = activeStaff.role == StaffRole.OWNER,
  resolvedCustomerUrl: String?,
  isStaleOrOffline: Boolean = false,
  onCopySuccess: (String) -> Unit,
  onRetryFetchToken: () -> Unit,
  onOwnerRotateToken: () -> Unit,
  onDismiss: () -> Unit
) {
  val c = LocalServeDeskColors.current
  val clipboardManager = LocalClipboardManager.current
  val tableLabel = table.tableNumberLabel.ifBlank { table.tableNumber.toString() }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = restaurant.name,
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
          fontWeight = FontWeight.Bold
        )
        Text(
          text = "Table $tableLabel · Menu QR",
          fontWeight = FontWeight.ExtraBold
        )
      }
    },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
      ) {
        if (resolvedCustomerUrl != null) {
          if (isStaleOrOffline) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(c.warningYellowBg)
                .border(1.dp, c.warningYellow.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .testTag("table_qr_stale_banner"),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = c.warningYellow, modifier = Modifier.size(16.dp))
              Text(
                text = "Cached QR — tap Refresh to verify the latest table token if unsure.",
                style = MaterialTheme.typography.labelSmall,
                color = c.inkPrimary,
                modifier = Modifier.weight(1f)
              )
              TextButton(onClick = onRetryFetchToken) {
                Text("Refresh", fontWeight = FontWeight.Bold)
              }
            }
          }

          QrCodeMatrix(
            payload = resolvedCustomerUrl,
            badgeText = "T$tableLabel",
            accentColor = Color.Black,
            size = 228.dp,
            blackOnWhite = true,
            showCenterBadge = false,
            modifier = Modifier.testTag("table_menu_qr_image")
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

          Button(
            onClick = {
              clipboardManager.setText(AnnotatedString(resolvedCustomerUrl))
              onCopySuccess("Menu link copied for Table $tableLabel")
            },
            modifier = Modifier
              .fillMaxWidth()
              .minimumInteractiveComponentSize()
              .testTag("copy_menu_link_button")
          ) {
            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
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
                text = "Table $tableLabel has no confirmed /browse/${restaurant.slug}#t= token. Waiters never generate local fallback tokens.",
                style = MaterialTheme.typography.labelMedium,
                color = c.inkSecondary,
                textAlign = TextAlign.Center
              )
              Button(
                onClick = onRetryFetchToken,
                modifier = Modifier.testTag("retry_menu_token_button")
              ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(6.dp))
                Text("Refresh / Retry")
              }
            }
          }
        }

        if (canRotateQrToken) {
          OutlinedButton(
            onClick = onOwnerRotateToken,
            modifier = Modifier
              .fillMaxWidth()
              .minimumInteractiveComponentSize()
              .testTag("owner_rotate_menu_token_button")
          ) {
            Icon(Icons.Rounded.Autorenew, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(6.dp))
            Text("Owner: Issue / Rotate Menu Token", fontWeight = FontWeight.Bold)
          }
        } else {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(10.dp))
              .background(c.cardFooter)
              .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            Icon(Icons.Rounded.Shield, contentDescription = null, tint = c.inkSecondary, modifier = Modifier.size(15.dp))
            Text(
              text = "Token rotation is owner-only. Ask the restaurant Owner if Table $tableLabel needs a rotated link.",
              fontSize = 11.sp,
              color = c.inkSecondary
            )
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("Done", fontWeight = FontWeight.Bold) }
    }
  )
}
