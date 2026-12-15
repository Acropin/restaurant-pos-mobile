package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.ImageRequest
import coil.size.Scale
import com.example.ui.theme.LocalServeDeskColors

@Composable
fun DishThumbnail(
  thumbnailKey: String,
  modifier: Modifier = Modifier,
  size: Dp = 44.dp,
  imageUrl: String? = null,
  contentDescription: String? = null
) {
  val palette = LocalServeDeskColors.current
  val context = LocalContext.current
  val pxSize = with(LocalDensity.current) { size.roundToPx().coerceAtLeast(32) }
  var remoteLoaded by remember(imageUrl) { mutableStateOf(false) }

  val (bgColor, accent1, accent2) = when (thumbnailKey) {
    "paneer_tikka" -> Triple(Color(0xFFFFEDD5), Color(0xFFEA580C), Color(0xFF16A34A))
    "fries" -> Triple(Color(0xFFFEF3C7), Color(0xFFF59E0B), Color(0xFFDC2626))
    "tandoori_chicken" -> Triple(Color(0xFFFEE2E2), Color(0xFFB91C1C), Color(0xFFF97316))
    "crispy_corn" -> Triple(Color(0xFFFEF9C3), Color(0xFFEAB308), Color(0xFF15803D))
    "dal_makhani" -> Triple(Color(0xFFF3E8FF), Color(0xFF78350F), Color(0xFFFDE68A))
    "curry_bowl" -> Triple(Color(0xFFFFEDD5), Color(0xFFC2410C), Color(0xFFFBBF24))
    "biryani" -> Triple(Color(0xFFFEF3C7), Color(0xFFD97706), Color(0xFF15803D))
    "noodles" -> Triple(Color(0xFFDCFCE7), Color(0xFFF59E0B), Color(0xFF16A34A))
    "naan" -> Triple(Color(0xFFFEF3C7), Color(0xFFB45309), Color(0xFF15803D))
    "beverage" -> Triple(Color(0xFFE0F2FE), Color(0xFF0284C7), Color(0xFF22C55E))
    "dessert" -> Triple(Color(0xFFFCE7F3), Color(0xFF9A3412), Color(0xFFF472B6))
    else -> Triple(Color(0xFFE2E8F0), Color(0xFF475569), Color(0xFF94A3B8))
  }

  Box(
    modifier = modifier
      .size(size)
      .clip(RoundedCornerShape(10.dp))
      .background(bgColor)
      .border(1.dp, palette.cardBorder, RoundedCornerShape(10.dp))
  ) {
    if (!remoteLoaded) {
      Canvas(modifier = Modifier.fillMaxSize()) {
        val w = this.size.width
        val h = this.size.height
        when (thumbnailKey) {
          "paneer_tikka", "tandoori_chicken" -> {
            drawLine(Color(0xFF64748B), Offset(w * 0.16f, h * 0.82f), Offset(w * 0.84f, h * 0.18f), strokeWidth = w * 0.06f, cap = StrokeCap.Round)
            drawRoundRect(accent1, topLeft = Offset(w * 0.25f, h * 0.56f), size = Size(w * 0.2f, h * 0.2f), cornerRadius = CornerRadius(4f, 4f))
            drawRoundRect(accent2, topLeft = Offset(w * 0.44f, h * 0.40f), size = Size(w * 0.16f, h * 0.16f), cornerRadius = CornerRadius(4f, 4f))
            drawRoundRect(accent1, topLeft = Offset(w * 0.56f, h * 0.24f), size = Size(w * 0.2f, h * 0.2f), cornerRadius = CornerRadius(4f, 4f))
          }
          "fries" -> {
            drawRoundRect(accent1, topLeft = Offset(w * 0.28f, h * 0.18f), size = Size(w * 0.1f, h * 0.45f), cornerRadius = CornerRadius(3f, 3f))
            drawRoundRect(accent1, topLeft = Offset(w * 0.44f, h * 0.12f), size = Size(w * 0.1f, h * 0.5f), cornerRadius = CornerRadius(3f, 3f))
            drawRoundRect(accent1, topLeft = Offset(w * 0.60f, h * 0.20f), size = Size(w * 0.1f, h * 0.43f), cornerRadius = CornerRadius(3f, 3f))
            drawRoundRect(accent2, topLeft = Offset(w * 0.24f, h * 0.48f), size = Size(w * 0.52f, h * 0.36f), cornerRadius = CornerRadius(8f, 8f))
          }
          "beverage" -> {
            drawLine(accent2, Offset(w * 0.62f, h * 0.15f), Offset(w * 0.52f, h * 0.50f), strokeWidth = w * 0.06f, cap = StrokeCap.Round)
            drawRoundRect(accent1, topLeft = Offset(w * 0.30f, h * 0.30f), size = Size(w * 0.40f, h * 0.54f), cornerRadius = CornerRadius(8f, 8f))
            drawCircle(accent2, radius = w * 0.10f, center = Offset(w * 0.36f, h * 0.30f))
          }
          "dessert" -> {
            drawArc(Color(0xFF94A3B8), 0f, 180f, useCenter = true, topLeft = Offset(w * 0.18f, h * 0.38f), size = Size(w * 0.64f, h * 0.44f))
            drawCircle(accent1, radius = w * 0.13f, center = Offset(w * 0.40f, h * 0.46f))
            drawCircle(accent1, radius = w * 0.13f, center = Offset(w * 0.60f, h * 0.48f))
            drawCircle(accent2, radius = w * 0.05f, center = Offset(w * 0.50f, h * 0.36f))
          }
          else -> {
            drawArc(Color(0xFF334155), 0f, 180f, useCenter = true, topLeft = Offset(w * 0.14f, h * 0.34f), size = Size(w * 0.72f, h * 0.48f))
            drawOval(accent1, topLeft = Offset(w * 0.18f, h * 0.42f), size = Size(w * 0.64f, h * 0.22f))
            drawCircle(accent2, radius = w * 0.07f, center = Offset(w * 0.48f, h * 0.49f))
            drawCircle(Color.White.copy(alpha = 0.7f), radius = w * 0.05f, center = Offset(w * 0.60f, h * 0.52f))
          }
        }
      }
    }

    val cleanUrl = imageUrl?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) }
    if (cleanUrl != null) {
      val request = remember(cleanUrl, pxSize) {
        ImageRequest.Builder(context)
          .data(cleanUrl)
          .size(pxSize)
          .scale(Scale.FILL)
          .crossfade(true)
          .build()
      }
      AsyncImage(
        model = request,
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        onState = { state -> remoteLoaded = state is AsyncImagePainter.State.Success },
        modifier = Modifier.fillMaxSize()
      )
    }
  }
}
