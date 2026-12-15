package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.OrderLineEntity
import com.example.data.local.RestaurantEntity
import com.example.data.local.RestaurantTableEntity
import com.example.data.model.AppLanguage
import com.example.data.model.BillSplitPart
import com.example.data.model.PaiseBillMath
import com.example.data.model.PaymentMethod
import com.example.data.model.SplitMode
import com.example.data.remote.RemoteBillQuoteDto
import com.example.i18n.UiStrings
import com.example.ui.theme.LocalServeDeskColors

@Composable
fun BillSplitDialog(
  restaurant: RestaurantEntity,
  table: RestaurantTableEntity,
  lines: List<OrderLineEntity>,
  billQuote: RemoteBillQuoteDto?,
  isLoadingQuote: Boolean,
  isSubmitting: Boolean,
  strings: UiStrings,
  language: AppLanguage,
  onRequestQuote: (SplitMode, Int, Long) -> Unit,
  onClearQuote: () -> Unit,
  onDismiss: () -> Unit,
  onSettle: (SplitMode, List<BillSplitPart>, Long, PaymentMethod) -> Unit,
  canSettle: Boolean = false,
  canRequestQuote: Boolean = true
) {
  val c = LocalServeDeskColors.current
  val tableLabel = table.tableNumberLabel.ifBlank { table.tableNumber.toString() }
  var voluntaryTipPaise by remember { mutableLongStateOf(0L) }
  var customTipText by remember { mutableStateOf("") }
  val summary = remember(
    lines,
    restaurant.gstEnabled,
    restaurant.serviceChargeEnabled,
    restaurant.serviceChargeBps,
    voluntaryTipPaise
  ) {
    PaiseBillMath.computeBill(
      lines = lines,
      gstEnabled = restaurant.gstEnabled,
      serviceChargeEnabled = restaurant.serviceChargeEnabled,
      serviceChargeBps = restaurant.serviceChargeBps,
      voluntaryTipPaise = voluntaryTipPaise
    )
  }

  var splitMode by remember { mutableStateOf(SplitMode.EQUAL) }
  var equalWays by remember { mutableIntStateOf(2) }
  var selectedPaymentMethod by remember { mutableStateOf(PaymentMethod.UPI) }
  val itemAssignments = remember { mutableStateMapOf<String, Int>() }
  var customPart1Text by remember(summary.totalBeforeTipPaise) {
    mutableStateOf(((summary.totalBeforeTipPaise / 2L) / 100L).toString())
  }

  val splitParts: List<BillSplitPart> = remember(
    splitMode,
    equalWays,
    customPart1Text,
    lines,
    summary.totalBeforeTipPaise,
    restaurant.gstEnabled,
    restaurant.serviceChargeEnabled,
    restaurant.serviceChargeBps,
    itemAssignments.toMap()
  ) {
    when (splitMode) {
      SplitMode.EQUAL -> {
        PaiseBillMath.allocateEvenSplit(summary.totalBeforeTipPaise, equalWays)
      }
      SplitMode.BY_SEAT -> {
        PaiseBillMath.allocateBySeatSplit(
          lines = lines,
          gstEnabled = restaurant.gstEnabled,
          serviceChargeEnabled = restaurant.serviceChargeEnabled,
          serviceChargeBps = restaurant.serviceChargeBps
        )
      }
      SplitMode.BY_ITEM -> {
        val payer1Lines = lines.filter { (itemAssignments[it.id] ?: 1) == 1 }
        val payer1Bill = PaiseBillMath.computeBill(
          lines = payer1Lines,
          gstEnabled = restaurant.gstEnabled,
          serviceChargeEnabled = restaurant.serviceChargeEnabled,
          serviceChargeBps = restaurant.serviceChargeBps
        )
        val p1Amount = payer1Bill.totalBeforeTipPaise.coerceIn(0L, summary.totalBeforeTipPaise)
        val p2Amount = (summary.totalBeforeTipPaise - p1Amount).coerceAtLeast(0L)
        listOf(
          BillSplitPart("Payer A", p1Amount),
          BillSplitPart("Payer B", p2Amount)
        )
      }
      SplitMode.CUSTOM_AMOUNT -> {
        val parsedPaise = (PaiseBillMath.parseInrToPaise(customPart1Text) ?: 0L)
          .coerceIn(0L, summary.totalBeforeTipPaise)
        val p2Amount = (summary.totalBeforeTipPaise - parsedPaise).coerceAtLeast(0L)
        listOf(
          BillSplitPart("Part 1", parsedPaise),
          BillSplitPart("Part 2", p2Amount)
        )
      }
    }
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        text = "Table $tableLabel • ${if (canSettle) strings.billAndSplit else "Bill Summary"}",
        fontWeight = FontWeight.ExtraBold
      )
    },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(max = 500.dp)
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Text(
          text = strings.indiaBillingNote,
          style = MaterialTheme.typography.labelMedium,
          color = c.statusBillPending,
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(c.statusBillPendingTint)
            .padding(8.dp)
        )

        if (!canSettle) {
          Text(
            text = "Waiter settlement disabled — Owner/Cashier completes payment at terminal.",
            style = MaterialTheme.typography.labelMedium,
            color = c.inkPrimary,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(8.dp))
              .background(c.warningYellowBg)
              .padding(8.dp)
              .testTag("waiter_settlement_disabled_banner")
          )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          SplitMode.entries.take(2).forEach { mode ->
            FilterChip(
              selected = splitMode == mode,
              onClick = {
                splitMode = mode
                onClearQuote()
              },
              label = {
                Text(
                  text = if (language == AppLanguage.HINDI) mode.labelHi else mode.labelEn,
                  fontSize = 11.sp,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              },
              modifier = Modifier.weight(1f)
            )
          }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          SplitMode.entries.drop(2).forEach { mode ->
            FilterChip(
              selected = splitMode == mode,
              onClick = {
                splitMode = mode
                onClearQuote()
              },
              label = {
                Text(
                  text = if (language == AppLanguage.HINDI) mode.labelHi else mode.labelEn,
                  fontSize = 11.sp,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              },
              modifier = Modifier.weight(1f)
            )
          }
        }

        if (splitMode == SplitMode.EQUAL) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            Text("Split ways:", style = MaterialTheme.typography.labelLarge)
            listOf(1, 2, 3, 4, 5, 6).forEach { n ->
              FilterChip(
                selected = equalWays == n,
                onClick = {
                  equalWays = n
                  onClearQuote()
                },
                label = { Text("$n") }
              )
            }
          }
        } else if (splitMode == SplitMode.BY_ITEM) {
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            lines.forEach { line ->
              val payer = itemAssignments[line.id] ?: 1
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Text(
                  text = "${line.quantityDelta}x ${line.dishNameEn}",
                  style = MaterialTheme.typography.bodyMedium,
                  modifier = Modifier.weight(1f)
                )
                TextButton(
                  onClick = {
                    itemAssignments[line.id] = if (payer == 1) 2 else 1
                    onClearQuote()
                  },
                  modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                  Text("Payer ${if (payer == 1) "A" else "B"}", fontWeight = FontWeight.Bold)
                }
              }
            }
          }
        } else if (splitMode == SplitMode.CUSTOM_AMOUNT) {
          OutlinedTextField(
            value = customPart1Text,
            onValueChange = {
              customPart1Text = it
              onClearQuote()
            },
            label = { Text("Part 1 Amount (₹)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("custom_part1_input")
          )
        }

        HorizontalDivider()

        splitParts.forEach { part ->
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(10.dp))
              .border(1.dp, c.cardBorder, RoundedCornerShape(10.dp))
              .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Text(part.label, fontWeight = FontWeight.Bold, color = c.inkPrimary)
            Text(
              text = PaiseBillMath.formatInrFromPaise(part.amountPaise, includeZeroDecimalsWhenExact = false),
              fontWeight = FontWeight.ExtraBold,
              color = MaterialTheme.colorScheme.primary
            )
          }
        }

        if (canSettle) {
          Text("Payment Method:", style = MaterialTheme.typography.labelLarge)
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            PaymentMethod.entries.forEach { pm ->
              FilterChip(
                selected = selectedPaymentMethod == pm,
                onClick = { selectedPaymentMethod = pm },
                label = { Text(if (language == AppLanguage.HINDI) pm.labelHi else pm.labelEn) }
              )
            }
          }
        }

        HorizontalDivider()

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text("Subtotal", color = c.inkSecondary)
          Text(PaiseBillMath.formatInrFromPaise(summary.subtotalPaise, includeZeroDecimalsWhenExact = false))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text(
            text = if (restaurant.gstEnabled) strings.gstLabel else "${strings.gstLabel} (OFF)",
            color = c.inkSecondary
          )
          Text(PaiseBillMath.formatInrFromPaise(summary.gstPaise, includeZeroDecimalsWhenExact = false))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          val svcLabel = if (restaurant.serviceChargeEnabled && restaurant.serviceChargeBps > 0) {
            "Service Charge (${restaurant.serviceChargeBps / 100.0}% · Untaxed)"
          } else {
            "Service Charge (OFF · Restaurant Policy)"
          }
          Text(svcLabel, style = MaterialTheme.typography.labelMedium, color = c.inkSecondary, modifier = Modifier.weight(1f))
          Text(PaiseBillMath.formatInrFromPaise(summary.serviceChargePaise, includeZeroDecimalsWhenExact = false))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text("Full Bill Total", fontWeight = FontWeight.ExtraBold)
          Text(
            text = PaiseBillMath.formatInrFromPaise(summary.totalBeforeTipPaise, includeZeroDecimalsWhenExact = false),
            fontWeight = FontWeight.ExtraBold
          )
        }

        Text(strings.voluntaryTipLabel, style = MaterialTheme.typography.labelLarge)
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          listOf(0L, 2000L, 5000L, 10000L).forEach { tipPaise ->
            FilterChip(
              selected = customTipText.isBlank() && voluntaryTipPaise == tipPaise,
              onClick = {
                customTipText = ""
                voluntaryTipPaise = tipPaise
                onClearQuote()
              },
              label = { Text(PaiseBillMath.formatInrFromPaise(tipPaise)) }
            )
          }
        }
        OutlinedTextField(
          value = customTipText,
          onValueChange = { raw ->
            customTipText = raw
            voluntaryTipPaise = if (raw.isBlank()) 0L else (PaiseBillMath.parseInrToPaise(raw) ?: voluntaryTipPaise)
            onClearQuote()
          },
          label = { Text("Custom Voluntary Tip (₹)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("custom_tip_input")
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text("Final Payable", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
          Text(
            text = PaiseBillMath.formatInrFromPaise(summary.totalWithTipPaise, includeZeroDecimalsWhenExact = false),
            fontWeight = FontWeight.ExtraBold,
            fontSize = 18.sp,
            color = c.statusReadyToServe
          )
        }

        if (canRequestQuote) {
          OutlinedButton(
            onClick = { onRequestQuote(splitMode, splitParts.size, voluntaryTipPaise) },
            enabled = !isLoadingQuote && !isSubmitting && lines.isNotEmpty(),
            modifier = Modifier
              .fillMaxWidth()
              .minimumInteractiveComponentSize()
              .testTag("preview_server_quote_button")
          ) {
            if (isLoadingQuote) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
              Spacer(Modifier.size(8.dp))
              Text("Fetching Server Quote...")
            } else {
              Text("Preview Server Quote", fontWeight = FontWeight.Bold)
            }
          }
        }

        billQuote?.let { quote ->
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(10.dp))
              .background(c.statusReadyToServeTint)
              .border(1.dp, c.statusReadyToServe.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
              .padding(10.dp)
              .testTag("server_bill_quote_card"),
            verticalArrangement = Arrangement.spacedBy(4.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Text(
                text = "Server-Verified Quote (${quote.splitMode})",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.ExtraBold,
                color = c.statusReadyToServe
              )
              TextButton(onClick = onClearQuote) { Text("Clear") }
            }
            Text(
              text = formatQuoteBreakdownText(quote),
              style = MaterialTheme.typography.labelSmall,
              color = c.inkSecondary,
              modifier = Modifier.testTag("server_quote_breakdown")
            )
            Text(
              text = "Server Total: ${PaiseBillMath.formatInrFromPaise(quote.totalWithTipPaise)}",
              fontWeight = FontWeight.ExtraBold,
              color = c.inkPrimary
            )
          }
        }
      }
    },
    confirmButton = {
      if (canSettle) {
        Button(
          onClick = { onSettle(splitMode, splitParts, voluntaryTipPaise, selectedPaymentMethod) },
          enabled = !isSubmitting && splitParts.isNotEmpty(),
          modifier = Modifier
            .minimumInteractiveComponentSize()
            .testTag("confirm_settle_bill_button")
        ) {
          if (isSubmitting) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.size(6.dp))
          }
          Text(strings.settleAndClear, fontWeight = FontWeight.Bold)
        }
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.minimumInteractiveComponentSize()) {
        Text("Close")
      }
    }
  )
}

internal fun formatQuoteBreakdownText(quote: RemoteBillQuoteDto): String = buildString {
  append("Sub ${PaiseBillMath.formatInrFromPaise(quote.subtotalPaise)}")
  append(" + GST ${PaiseBillMath.formatInrFromPaise(quote.gstPaise)}")
  if (quote.serviceChargePaise > 0L) {
    append(" + Svc ${PaiseBillMath.formatInrFromPaise(quote.serviceChargePaise)}")
  }
  if (quote.voluntaryTipPaise > 0L) {
    append(" + Tip ${PaiseBillMath.formatInrFromPaise(quote.voluntaryTipPaise)}")
  }
}
