package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EventSeat
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AppLanguage
import com.example.data.model.DishItemStatus
import com.example.data.model.TableStatus
import com.example.ui.theme.LocalServeDeskColors
import kotlin.math.roundToInt

fun formatTimerMmSs(elapsedMillis: Long): String {
  val totalSec = (elapsedMillis / 1000L).coerceAtLeast(0L)
  val mins = totalSec / 60L
  val secs = totalSec % 60L
  return "%02d:%02d".format(mins, secs)
}

fun formatInr(amount: Double): String {
  return "₹${amount.roundToInt()}"
}

fun formatInrExact(amount: Double): String {
  return "₹%.2f".format(amount)
}

@Composable
fun tableStatusVisuals(status: TableStatus): Triple<Color, Color, ImageVector> {
  val c = LocalServeDeskColors.current
  return when (status) {
    TableStatus.EMPTY -> Triple(c.statusEmpty, c.statusEmptyTint, Icons.Rounded.EventSeat)
    TableStatus.ORDER_PLACED -> Triple(c.statusOrderPlaced, c.statusOrderPlacedTint, Icons.Rounded.Schedule)
    TableStatus.BEING_COOKED -> Triple(c.statusBeingCooked, c.statusBeingCookedTint, Icons.Rounded.LocalFireDepartment)
    TableStatus.READY_TO_SERVE -> Triple(c.statusReadyToServe, c.statusReadyToServeTint, Icons.Rounded.CheckCircle)
    TableStatus.BILL_PENDING -> Triple(c.statusBillPending, c.statusBillPendingTint, Icons.AutoMirrored.Rounded.ReceiptLong)
  }
}

@Composable
fun DishStatusChip(status: DishItemStatus, language: AppLanguage) {
  val c = LocalServeDeskColors.current
  val (fg, bg, icon) = when (status) {
    DishItemStatus.HELD -> Triple(c.statusEmpty, c.statusEmptyTint, Icons.Rounded.Schedule)
    DishItemStatus.RECEIVED -> Triple(c.statusOrderPlaced, c.statusOrderPlacedTint, Icons.Rounded.Restaurant)
    DishItemStatus.COOKING -> Triple(c.statusBeingCooked, c.statusBeingCookedTint, Icons.Rounded.LocalFireDepartment)
    DishItemStatus.READY -> Triple(c.statusReadyToServe, c.statusReadyToServeTint, Icons.Rounded.CheckCircle)
    DishItemStatus.SERVED -> Triple(c.statusBillPending, c.statusBillPendingTint, Icons.Rounded.CheckCircle)
    DishItemStatus.CANCELLED -> Triple(c.urgentRed, c.urgentRedBg, Icons.Rounded.WarningAmber)
  }
  val label = if (language == AppLanguage.HINDI) status.labelHi else status.labelEn
  Row(
    modifier = Modifier
      .clip(RoundedCornerShape(8.dp))
      .background(bg)
      .border(1.dp, fg.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
      .padding(horizontal = 8.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(4.dp)
  ) {
    Icon(imageVector = icon, contentDescription = label, tint = fg, modifier = Modifier.size(14.dp))
    Text(text = label, color = fg, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
  }
}

@Composable
fun DietaryMark(isVeg: Boolean, isJain: Boolean) {
  val c = LocalServeDeskColors.current
  val dotColor = if (isVeg) c.vegGreen else c.nonVegBrown
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    Box(
      modifier = Modifier
        .size(14.dp)
        .border(1.5.dp, dotColor, RoundedCornerShape(3.dp)),
      contentAlignment = Alignment.Center
    ) {
      Box(
        modifier = Modifier
          .size(6.dp)
          .clip(CircleShape)
          .background(dotColor)
      )
    }
    if (isJain) {
      Text(
        text = "JAIN",
        color = c.jainTeal,
        fontSize = 10.sp,
        fontWeight = FontWeight.ExtraBold,
        modifier = Modifier
          .clip(RoundedCornerShape(4.dp))
          .background(c.jainTeal.copy(alpha = 0.14f))
          .padding(horizontal = 4.dp, vertical = 1.dp)
      )
    }
  }
}
