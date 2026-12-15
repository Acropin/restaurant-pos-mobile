package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * Renders a scannable ISO/IEC 18004 QR Code matrix with a full 4-module quiet zone.
 * Pre-renders modules into an immutable [ImageBitmap] via [remember] and blits with
 * [FilterQuality.None] to avoid allocating/drawing hundreds of per-frame rectangles.
 */
@Composable
fun QrCodeMatrix(
  payload: String,
  badgeText: String,
  accentColor: Color,
  size: Dp,
  modifier: Modifier = Modifier,
  blackOnWhite: Boolean = true,
  showCenterBadge: Boolean = false
) {
  val resolvedFinderColor = if (blackOnWhite) Color.Black else accentColor
  val resolvedModuleColor = if (blackOnWhite) Color.Black else Color(0xFF0F172A)

  val qrBitmap: ImageBitmap = remember(payload, blackOnWhite, showCenterBadge, resolvedFinderColor, resolvedModuleColor) {
    val qrMatrix = QrCodeEncoder.encode(payload)
    val quietModules = 4
    val gridCount = qrMatrix.size
    val totalCount = gridCount + (quietModules * 2)
    val centerClearStart = (gridCount / 2) - 2
    val centerClearEnd = (gridCount / 2) + 2

    val finderArgb = resolvedFinderColor.toArgb()
    val moduleArgb = resolvedModuleColor.toArgb()
    val whiteArgb = Color.White.toArgb()

    val pixels = IntArray(totalCount * totalCount) { whiteArgb }
    for (row in 0 until gridCount) {
      for (col in 0 until gridCount) {
        if (!qrMatrix[row, col]) continue
        if (showCenterBadge && row in centerClearStart..centerClearEnd && col in centerClearStart..centerClearEnd) {
          continue
        }
        val isFinder = (row < 7 && col < 7) ||
          (row < 7 && col >= gridCount - 7) ||
          (row >= gridCount - 7 && col < 7)
        val x = col + quietModules
        val y = row + quietModules
        pixels[y * totalCount + x] = if (isFinder) finderArgb else moduleArgb
      }
    }
    Bitmap.createBitmap(pixels, totalCount, totalCount, Bitmap.Config.ARGB_8888).asImageBitmap()
  }

  Box(
    modifier = modifier
      .size(size)
      .clip(RoundedCornerShape(18.dp))
      .background(Color.White)
      .border(
        width = 2.dp,
        color = if (blackOnWhite) Color.Black.copy(alpha = 0.14f) else accentColor.copy(alpha = 0.28f),
        shape = RoundedCornerShape(18.dp)
      )
      .padding(12.dp)
      .semantics {
        contentDescription = "Scannable QR code for $badgeText"
      },
    contentAlignment = Alignment.Center
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      val side = this.size.minDimension.roundToInt().coerceAtLeast(1)
      val left = ((this.size.width - side) / 2f).roundToInt()
      val top = ((this.size.height - side) / 2f).roundToInt()
      drawImage(
        image = qrBitmap,
        dstOffset = IntOffset(left, top),
        dstSize = IntSize(side, side),
        filterQuality = FilterQuality.None
      )
    }

    if (showCenterBadge) {
      Box(
        modifier = Modifier
          .size(size * 0.16f)
          .clip(RoundedCornerShape(8.dp))
          .background(Color.White)
          .border(2.dp, resolvedFinderColor, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center
      ) {
        Text(
          text = badgeText,
          color = resolvedFinderColor,
          fontWeight = FontWeight.ExtraBold,
          fontSize = 12.sp
        )
      }
    }
  }
}
