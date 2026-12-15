package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class ServeDeskExtendedColors(
  val floorBackground: Color,
  val cardSurface: Color,
  val cardFooter: Color,
  val cardBorder: Color,
  val inkPrimary: Color,
  val inkSecondary: Color,
  val statusEmpty: Color,
  val statusEmptyTint: Color,
  val statusOrderPlaced: Color,
  val statusOrderPlacedTint: Color,
  val statusBeingCooked: Color,
  val statusBeingCookedTint: Color,
  val statusReadyToServe: Color,
  val statusReadyToServeTint: Color,
  val statusBillPending: Color,
  val statusBillPendingTint: Color,
  val warningYellow: Color,
  val warningYellowBg: Color,
  val urgentRed: Color,
  val urgentRedBg: Color,
  val firstBadgeBg: Color,
  val vegGreen: Color,
  val nonVegBrown: Color,
  val jainTeal: Color,
  val isDark: Boolean
)

val LocalServeDeskColors = staticCompositionLocalOf {
  ServeDeskExtendedColors(
    floorBackground = FloorCanvasLight,
    cardSurface = CardSurfaceLight,
    cardFooter = CardFooterLight,
    cardBorder = CardBorderLight,
    inkPrimary = InkPrimaryLight,
    inkSecondary = InkSecondaryLight,
    statusEmpty = StatusEmpty,
    statusEmptyTint = StatusEmptyTintLight,
    statusOrderPlaced = StatusOrderPlaced,
    statusOrderPlacedTint = StatusOrderPlacedTintLight,
    statusBeingCooked = StatusBeingCooked,
    statusBeingCookedTint = StatusBeingCookedTintLight,
    statusReadyToServe = StatusReadyToServe,
    statusReadyToServeTint = StatusReadyToServeTintLight,
    statusBillPending = StatusBillPending,
    statusBillPendingTint = StatusBillPendingTintLight,
    warningYellow = WarningYellow,
    warningYellowBg = WarningYellowBgLight,
    urgentRed = UrgentRed,
    urgentRedBg = UrgentRedBgLight,
    firstBadgeBg = FirstPriorityDark,
    vegGreen = VegGreen,
    nonVegBrown = NonVegBrown,
    jainTeal = JainTeal,
    isDark = false
  )
}

private val LightColors = lightColorScheme(
  primary = CobaltPrimary,
  onPrimary = Color.White,
  primaryContainer = CobaltContainerLight,
  onPrimaryContainer = InkPrimaryLight,
  secondary = StatusBeingCooked,
  onSecondary = Color.White,
  tertiary = StatusReadyToServe,
  onTertiary = Color.White,
  background = FloorCanvasLight,
  onBackground = InkPrimaryLight,
  surface = CardSurfaceLight,
  onSurface = InkPrimaryLight,
  surfaceVariant = CardFooterLight,
  onSurfaceVariant = InkSecondaryLight,
  outline = CardBorderLight,
  error = UrgentRed,
  onError = Color.White
)

private val DarkColors = darkColorScheme(
  primary = Color(0xFF60A5FA),
  onPrimary = Color(0xFF0F172A),
  primaryContainer = CobaltContainerDark,
  onPrimaryContainer = Color(0xFFDBEAFE),
  secondary = Color(0xFFFB923C),
  onSecondary = Color(0xFF1F0A00),
  tertiary = Color(0xFF4ADE80),
  onTertiary = Color(0xFF052E16),
  background = FloorCanvasDark,
  onBackground = InkPrimaryDark,
  surface = CardSurfaceDark,
  onSurface = InkPrimaryDark,
  surfaceVariant = CardFooterDark,
  onSurfaceVariant = InkSecondaryDark,
  outline = CardBorderDark,
  error = Color(0xFFF87171),
  onError = Color(0xFF450A0A)
)

@Composable
fun ServeDeskTheme(
  darkTheme: Boolean = false,
  content: @Composable () -> Unit
) {
  val extended = if (darkTheme) {
    ServeDeskExtendedColors(
      floorBackground = FloorCanvasDark,
      cardSurface = CardSurfaceDark,
      cardFooter = CardFooterDark,
      cardBorder = CardBorderDark,
      inkPrimary = InkPrimaryDark,
      inkSecondary = InkSecondaryDark,
      statusEmpty = Color(0xFF94A3B8),
      statusEmptyTint = StatusEmptyTintDark,
      statusOrderPlaced = Color(0xFF3B82F6),
      statusOrderPlacedTint = StatusOrderPlacedTintDark,
      statusBeingCooked = Color(0xFFF97316),
      statusBeingCookedTint = StatusBeingCookedTintDark,
      statusReadyToServe = Color(0xFF22C55E),
      statusReadyToServeTint = StatusReadyToServeTintDark,
      statusBillPending = Color(0xFF8B5CF6),
      statusBillPendingTint = StatusBillPendingTintDark,
      warningYellow = Color(0xFFFBBF24),
      warningYellowBg = WarningYellowBgDark,
      urgentRed = Color(0xFFEF4444),
      urgentRedBg = UrgentRedBgDark,
      firstBadgeBg = Color(0xFF020617),
      vegGreen = Color(0xFF4ADE80),
      nonVegBrown = Color(0xFFF87171),
      jainTeal = Color(0xFF2DD4BF),
      isDark = true
    )
  } else {
    ServeDeskExtendedColors(
      floorBackground = FloorCanvasLight,
      cardSurface = CardSurfaceLight,
      cardFooter = CardFooterLight,
      cardBorder = CardBorderLight,
      inkPrimary = InkPrimaryLight,
      inkSecondary = InkSecondaryLight,
      statusEmpty = StatusEmpty,
      statusEmptyTint = StatusEmptyTintLight,
      statusOrderPlaced = StatusOrderPlaced,
      statusOrderPlacedTint = StatusOrderPlacedTintLight,
      statusBeingCooked = StatusBeingCooked,
      statusBeingCookedTint = StatusBeingCookedTintLight,
      statusReadyToServe = StatusReadyToServe,
      statusReadyToServeTint = StatusReadyToServeTintLight,
      statusBillPending = StatusBillPending,
      statusBillPendingTint = StatusBillPendingTintLight,
      warningYellow = WarningYellow,
      warningYellowBg = WarningYellowBgLight,
      urgentRed = UrgentRed,
      urgentRedBg = UrgentRedBgLight,
      firstBadgeBg = FirstPriorityDark,
      vegGreen = VegGreen,
      nonVegBrown = NonVegBrown,
      jainTeal = JainTeal,
      isDark = false
    )
  }

  CompositionLocalProvider(LocalServeDeskColors provides extended) {
    MaterialTheme(
      colorScheme = if (darkTheme) DarkColors else LightColors,
      typography = ServeDeskTypography,
      content = content
    )
  }
}
