package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.AppLanguage
import com.example.i18n.UiStrings
import com.example.ui.theme.LocalServeDeskColors
import com.example.ui.theme.QuantityBadgeStyle
import com.example.ui.viewmodel.DishBatchSummary

@Composable
fun DishGroupingPanel(
  batches: List<DishBatchSummary>,
  strings: UiStrings,
  language: AppLanguage,
  modifier: Modifier = Modifier
) {
  val c = LocalServeDeskColors.current
  Surface(
    modifier = modifier
      .fillMaxHeight()
      .border(1.dp, c.cardBorder, RoundedCornerShape(16.dp)),
    shape = RoundedCornerShape(16.dp),
    color = c.cardSurface,
    tonalElevation = 1.dp
  ) {
    Column(modifier = Modifier.padding(12.dp)) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(bottom = 10.dp)
      ) {
        Icon(Icons.Rounded.Layers, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Text(
          text = strings.groupingPanelTitle,
          style = MaterialTheme.typography.titleMedium,
          color = c.inkPrimary,
          fontWeight = FontWeight.ExtraBold
        )
      }

      if (batches.isEmpty()) {
        Box(
          modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
          contentAlignment = Alignment.Center
        ) {
          Text(
            text = if (language == AppLanguage.HINDI) "कोई सक्रिय बैच नहीं" else "No active kitchen batches",
            style = MaterialTheme.typography.bodyMedium,
            color = c.inkSecondary
          )
        }
      } else {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          items(batches, key = { it.menuItemId }) { batch ->
            val dishName = if (language == AppLanguage.HINDI) batch.dishNameHi else batch.dishNameEn
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(if (batch.hasUrgent) c.urgentRedBg else c.cardFooter)
                .border(
                  1.dp,
                  if (batch.hasUrgent) c.urgentRed.copy(alpha = 0.5f) else c.cardBorder,
                  RoundedCornerShape(12.dp)
                )
                .padding(10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
              DishThumbnail(thumbnailKey = batch.thumbnailKey, size = 38.dp)
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = dishName,
                  style = MaterialTheme.typography.labelLarge,
                  color = c.inkPrimary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
                val labels = batch.tableLabels.ifEmpty { batch.tableNumbers.map { it.toString() } }
                Text(
                  text = "${labels.size} ${strings.acrossTables}: T${labels.joinToString(", T")}",
                  style = MaterialTheme.typography.labelMedium,
                  color = c.inkSecondary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }
              Box(
                modifier = Modifier
                  .clip(RoundedCornerShape(10.dp))
                  .background(if (batch.hasUrgent) c.urgentRed else MaterialTheme.colorScheme.primary)
                  .padding(horizontal = 10.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
              ) {
                Text(
                  text = "${batch.totalQuantity}x",
                  style = QuantityBadgeStyle,
                  color = Color.White
                )
              }
            }
          }
        }
      }
    }
  }
}
