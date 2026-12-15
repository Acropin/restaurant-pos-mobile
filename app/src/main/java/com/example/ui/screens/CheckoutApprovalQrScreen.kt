package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.security.ApprovalTokenCodec
import com.example.ui.components.QrCodeMatrix
import com.example.ui.theme.LocalServeDeskColors
import com.example.ui.theme.MonoTimerStyle
import com.example.ui.viewmodel.ActiveCheckoutProof
import com.example.ui.viewmodel.WaiterUiState
import kotlin.math.ceil
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckoutApprovalQrScreen(
  tableId: String,
  uiState: WaiterUiState,
  activeProof: ActiveCheckoutProof?,
  proofError: String?,
  onRequestFreshProof: () -> Unit,
  onClearProof: () -> Unit,
  onBack: () -> Unit
) {
  BackHandler {
    onClearProof()
    onBack()
  }

  val c = LocalServeDeskColors.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val table = uiState.tables.firstOrNull { it.id == tableId }
  val tableLabel = table?.tableNumberLabel?.ifBlank { table.tableNumber.toString() } ?: "?"
  val restaurant = uiState.activeRestaurant
  var isForegroundActive by remember { mutableStateOf(true) }
  var preciseNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

  val latestProof by rememberUpdatedState(activeProof)
  val latestError by rememberUpdatedState(proofError)
  val latestSignedOut by rememberUpdatedState(uiState.isSignedOut)
  val latestSupportsQr by rememberUpdatedState(restaurant.supportsCheckoutApprovalQr)

  // Clear immediately on staff sign-out, staff switch, or restaurant switch
  LaunchedEffect(uiState.activeStaff.id, restaurant.id, uiState.isSignedOut, tableId) {
    val mismatch = activeProof != null && (
      activeProof.token.restaurantId != restaurant.id ||
        activeProof.token.waiterId != uiState.activeStaff.id ||
        activeProof.token.tableId != tableId
      )
    if (uiState.isSignedOut || mismatch) {
      onClearProof()
    }
    if (!uiState.isSignedOut && isForegroundActive && restaurant.supportsCheckoutApprovalQr && table != null) {
      if (activeProof == null || mismatch) {
        onRequestFreshProof()
      }
    }
  }

  // Stop generating and remove QR image immediately when app goes into background
  DisposableEffect(lifecycleOwner, tableId, restaurant.id) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_RESUME -> {
          isForegroundActive = true
          preciseNowMs = System.currentTimeMillis()
          if (!latestSignedOut && latestSupportsQr && table != null) {
            onRequestFreshProof()
          }
        }
        Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> {
          isForegroundActive = false
          onClearProof()
        }
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
      onClearProof()
    }
  }

  // 10-second expiry loop while visible in foreground: clears expired image then rotates fresh
  LaunchedEffect(isForegroundActive, tableId, restaurant.id, restaurant.supportsCheckoutApprovalQr, uiState.isSignedOut) {
    if (!isForegroundActive || uiState.isSignedOut || !restaurant.supportsCheckoutApprovalQr || table == null) {
      onClearProof()
      return@LaunchedEffect
    }
    while (isActive) {
      val now = System.currentTimeMillis()
      preciseNowMs = now
      val current = latestProof
      if (current != null && now >= current.token.expiresAtMillis) {
        onClearProof()
        onRequestFreshProof()
      } else if (current == null && latestError == null) {
        onRequestFreshProof()
      }
      delay(200L)
    }
  }

  val validProof = activeProof?.takeIf { preciseNowMs < it.token.expiresAtMillis && isForegroundActive && !uiState.isSignedOut }
  val proofTtlMs = validProof?.let { (it.token.expiresAtMillis - it.token.issuedAtMillis).coerceAtLeast(1L) }
    ?: ApprovalTokenCodec.DEFAULT_TTL_MILLIS
  val maxSeconds = ceil(proofTtlMs / 1000.0).toInt().coerceAtLeast(1)
  val remainingMs = validProof?.let { (it.token.expiresAtMillis - preciseNowMs).coerceAtLeast(0L) } ?: 0L
  val progress = (remainingMs.toFloat() / proofTtlMs.toFloat()).coerceIn(0f, 1f)
  val secondsLeft = ceil(remainingMs / 1000.0).toInt().coerceIn(0, maxSeconds)

  // Progressive 3-stage color feedback across 10s window
  val timerColor by animateColorAsState(
    targetValue = when {
      validProof == null || secondsLeft <= 2 -> c.urgentRed
      secondsLeft <= 5 -> c.warningYellow
      else -> c.statusReadyToServe
    },
    label = "checkoutTimerColor"
  )
  val timerBgColor by animateColorAsState(
    targetValue = when {
      validProof == null || secondsLeft <= 2 -> c.urgentRedBg
      secondsLeft <= 5 -> c.warningYellowBg
      else -> c.statusReadyToServeTint
    },
    label = "checkoutTimerBgColor"
  )
  val timerPhaseLabel = when {
    validProof == null -> "EXPIRED"
    secondsLeft <= 2 -> "EXPIRING"
    secondsLeft <= 5 -> "HURRY"
    else -> "ACTIVE"
  }

  Scaffold(
    containerColor = c.floorBackground,
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(
              text = "Checkout Approval QR",
              fontWeight = FontWeight.ExtraBold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
            Text(
              text = "${restaurant.name} · Table $tableLabel",
              style = MaterialTheme.typography.labelMedium,
              color = c.inkSecondary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
        },
        navigationIcon = {
          IconButton(
            onClick = {
              onClearProof()
              onBack()
            },
            modifier = Modifier.minimumInteractiveComponentSize()
          ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
          }
        }
      )
    }
  ) { padding ->
    BoxWithConstraints(
      modifier = Modifier
        .fillMaxSize()
        .padding(padding)
    ) {
      val qrSize = (maxWidth - 88.dp).coerceIn(220.dp, 300.dp)

      LazyColumn(
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
      ) {
        item {
          Surface(
            shape = RoundedCornerShape(18.dp),
            color = c.cardSurface,
            modifier = Modifier
              .fillMaxWidth()
              .border(1.dp, c.cardBorder, RoundedCornerShape(18.dp))
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Text(
                  text = restaurant.name,
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.ExtraBold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                Surface(
                  shape = RoundedCornerShape(50),
                  color = if (restaurant.supportsCheckoutApprovalQr) c.statusReadyToServeTint else c.urgentRedBg
                ) {
                  Text(
                    text = if (restaurant.supportsCheckoutApprovalQr) "Checkout Proof Ready" else "Backend Disabled",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (restaurant.supportsCheckoutApprovalQr) c.statusReadyToServe else c.urgentRed,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    maxLines = 1
                  )
                }
              }
              Text(
                text = buildString {
                  append("Table $tableLabel")
                  table?.section?.takeIf { it.isNotBlank() }?.let { append(" ($it)") }
                  append(" · Signed by ${uiState.activeStaff.name}")
                },
                style = MaterialTheme.typography.bodyMedium,
                color = c.inkSecondary
              )
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                Text(
                  text = "ES256 P-256 hardware/Keystore key · Table-bound · 10s single-use proof",
                  fontSize = 11.sp,
                  color = c.inkSecondary
                )
              }
            }
          }
        }

        item {
          Surface(
            shape = RoundedCornerShape(22.dp),
            color = c.cardSurface,
            shadowElevation = 2.dp,
            modifier = Modifier
              .fillMaxWidth()
              .border(1.5.dp, if (validProof != null) timerColor.copy(alpha = 0.45f) else c.cardBorder, RoundedCornerShape(22.dp))
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
              when {
                !restaurant.supportsCheckoutApprovalQr -> {
                  Icon(Icons.Rounded.Block, contentDescription = null, tint = c.urgentRed, modifier = Modifier.size(44.dp))
                  Text(
                    text = "Checkout Approval QR Unavailable",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = c.urgentRed,
                    textAlign = TextAlign.Center
                  )
                  Text(
                    text = "${restaurant.name} does not currently enable ES256 checkout approval proofs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkSecondary,
                    textAlign = TextAlign.Center
                  )
                }

                proofError != null -> {
                  Icon(Icons.Rounded.Security, contentDescription = null, tint = c.urgentRed, modifier = Modifier.size(42.dp))
                  Text(
                    text = "Approval Proof Blocked",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = c.urgentRed
                  )
                  Text(
                    text = proofError,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkSecondary,
                    textAlign = TextAlign.Center
                  )
                  OutlinedButton(onClick = onRequestFreshProof) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Retry Enrollment")
                  }
                }

                validProof != null -> {
                  QrCodeMatrix(
                    payload = validProof.encodedProof,
                    badgeText = "T$tableLabel",
                    accentColor = Color.Black,
                    size = qrSize,
                    blackOnWhite = true,
                    showCenterBadge = false,
                    modifier = Modifier.testTag("checkout_approval_qr_image")
                  )

                  Column(
                    modifier = Modifier.fillMaxWidth(0.92f),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                  ) {
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.SpaceBetween,
                      verticalAlignment = Alignment.CenterVertically
                    ) {
                      Surface(
                        shape = RoundedCornerShape(50),
                        color = timerBgColor
                      ) {
                        Text(
                          text = "$timerPhaseLabel · Expires in ${secondsLeft}s",
                          style = MonoTimerStyle.copy(fontSize = 15.sp),
                          color = timerColor,
                          fontWeight = FontWeight.ExtraBold,
                          modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                            .testTag("checkout_qr_countdown")
                        )
                      }
                      Text(
                        text = "Key ${validProof.token.deviceKeyId}",
                        fontSize = 11.sp,
                        color = c.inkSecondary,
                        maxLines = 1
                      )
                    }
                    LinearProgressIndicator(
                      progress = { progress },
                      modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(50)),
                      color = timerColor,
                      trackColor = timerColor.copy(alpha = 0.2f),
                      strokeCap = StrokeCap.Round
                    )
                    Text(
                      text = "Token ID: ${validProof.token.redemptionId.take(12)}… · Rotates automatically every 10s while visible",
                      fontSize = 11.sp,
                      color = c.inkSecondary,
                      textAlign = TextAlign.Center
                    )
                  }

                  OutlinedButton(
                    onClick = onRequestFreshProof,
                    modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
                  ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Rotate New Proof Now")
                  }
                }

                else -> {
                  Spacer(Modifier.height(12.dp))
                  Text(
                    text = "Paused / Expired QR cleared from screen",
                    style = MaterialTheme.typography.titleSmall,
                    color = c.urgentRed,
                    fontWeight = FontWeight.Bold
                  )
                  Button(onClick = onRequestFreshProof, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Text("Generate Fresh Proof")
                  }
                }
              }
            }
          }
        }

        if (validProof != null && table != null) {
          item {
            Surface(
              shape = RoundedCornerShape(16.dp),
              color = c.cardSurface,
              modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, c.cardBorder, RoundedCornerShape(16.dp))
            ) {
              Text(
                text = "Guest scan proves waiter approval for Table $tableLabel at ${restaurant.name} only — scanning never marks payment received.",
                style = MaterialTheme.typography.labelMedium,
                color = c.inkSecondary,
                modifier = Modifier.padding(14.dp)
              )
            }
          }
        }
      }
    }
  }
}
