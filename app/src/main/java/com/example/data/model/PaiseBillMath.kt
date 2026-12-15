package com.example.data.model

import com.example.data.local.OrderLineEntity
import kotlin.math.roundToLong

data class PaiseBillSummary(
  val subtotalPaise: Long,
  val gstPaise: Long,
  val serviceChargePaise: Long,
  val voluntaryTipPaise: Long,
  val totalBeforeTipPaise: Long,
  val totalWithTipPaise: Long
)

data class BillSplitPart(
  val label: String,
  val amountPaise: Long
)

/**
 * Exact integer-paise billing and remainder-safe split arithmetic matching Restro backend `paiseMath.mjs`.
 * - Service charge defaults OFF (serviceChargeEnabled = false) and is NEVER taxed with GST.
 * - All even/seat/item splits distribute any remainder paise across leading shares so
 *   sum(parts) == totalBeforeTipPaise exactly.
 */
object PaiseBillMath {
  fun computeBill(
    lines: List<OrderLineEntity>,
    gstEnabled: Boolean = true,
    serviceChargeEnabled: Boolean = false,
    serviceChargeBps: Int = 0,
    voluntaryTipPaise: Long = 0L
  ): PaiseBillSummary {
    val safeTip = voluntaryTipPaise.coerceAtLeast(0L)
    var subtotal = 0L
    var gst = 0L

    lines.forEach { line ->
      if (line.status == DishItemStatus.CANCELLED) return@forEach
      val qty = line.quantityDelta.coerceAtLeast(0).toLong()
      val unitPaise = line.unitPricePaise.coerceAtLeast(0L)
      val bps = line.gstBps.coerceAtLeast(0).toLong()
      val lineSub = qty * unitPaise
      subtotal += lineSub
      if (gstEnabled) {
        gst += Math.round((lineSub * bps) / 10000.0)
      }
    }

    val serviceCharge = if (serviceChargeEnabled && serviceChargeBps > 0) {
      ((subtotal * serviceChargeBps.toLong()) / 10000.0).roundToLong()
    } else {
      0L
    }
    val beforeTip = subtotal + gst + serviceCharge
    return PaiseBillSummary(
      subtotalPaise = subtotal,
      gstPaise = gst,
      serviceChargePaise = serviceCharge,
      voluntaryTipPaise = safeTip,
      totalBeforeTipPaise = beforeTip,
      totalWithTipPaise = beforeTip + safeTip
    )
  }

  fun allocateEvenSplit(totalPaise: Long, count: Int): List<BillSplitPart> {
    val safeTotal = totalPaise.coerceAtLeast(0L)
    val partsCount = count.coerceIn(1, 12)
    val base = safeTotal / partsCount
    val remainder = safeTotal % partsCount
    return (0 until partsCount).map { idx ->
      BillSplitPart(
        label = "Guest ${idx + 1}",
        amountPaise = base + if (idx < remainder) 1L else 0L
      )
    }
  }

  fun allocateBySeatSplit(
    lines: List<OrderLineEntity>,
    gstEnabled: Boolean = true,
    serviceChargeEnabled: Boolean = false,
    serviceChargeBps: Int = 0
  ): List<BillSplitPart> {
    val bill = computeBill(lines, gstEnabled, serviceChargeEnabled, serviceChargeBps, 0L)
    val active = lines.filter { it.status != DishItemStatus.CANCELLED }
    if (active.isEmpty()) {
      return listOf(BillSplitPart("Seat 1", bill.totalBeforeTipPaise))
    }
    val bySeat = active.groupBy { it.seatNumber.coerceAtLeast(1) }
      .toSortedMap()
    val totalSub = active.sumOf { it.unitPricePaise.coerceAtLeast(0L) * it.quantityDelta.coerceAtLeast(0) }
    if (totalSub == 0L) {
      return bySeat.keys.map { BillSplitPart("Seat $it", 0L) }
    }

    val keys = bySeat.keys.toList()
    var allocated = 0L
    return keys.mapIndexed { idx, seat ->
      val seatSub = bySeat.getValue(seat).sumOf {
        it.unitPricePaise.coerceAtLeast(0L) * it.quantityDelta.coerceAtLeast(0)
      }
      val amount = if (idx == keys.lastIndex) {
        bill.totalBeforeTipPaise - allocated
      } else {
        Math.round((bill.totalBeforeTipPaise.toDouble() * seatSub) / totalSub.toDouble())
      }
      allocated += amount
      BillSplitPart("Seat $seat", amount)
    }
  }

  fun formatInrFromPaise(paise: Long, includeZeroDecimalsWhenExact: Boolean = false): String {
    val sign = if (paise < 0L) "-" else ""
    val abs = kotlin.math.abs(paise)
    val rupees = abs / 100L
    val rem = abs % 100L
    return if (rem == 0L && !includeZeroDecimalsWhenExact) {
      "${sign}₹$rupees"
    } else {
      "${sign}₹$rupees.${rem.toString().padStart(2, '0')}"
    }
  }

  /**
   * Parses decimal rupee strings (up to 2 decimal places) strictly using Long integer math.
   * Returns null for negative, empty, non-numeric, or >2-decimal-place strings.
   */
  fun parseInrToPaise(raw: String): Long? {
    val clean = raw.trim()
      .removePrefix("₹")
      .replace(",", "")
      .trim()
    if (clean.isEmpty() || clean.startsWith("-")) return null
    val dotIdx = clean.indexOf('.')
    val wholePart: String
    val fracPart: String
    if (dotIdx < 0) {
      wholePart = clean
      fracPart = ""
    } else {
      if (clean.indexOf('.', dotIdx + 1) >= 0) return null
      wholePart = clean.substring(0, dotIdx).ifEmpty { "0" }
      fracPart = clean.substring(dotIdx + 1)
    }
    if (wholePart.any { !it.isDigit() } || fracPart.any { !it.isDigit() } || fracPart.length > 2) {
      return null
    }
    val rupees = wholePart.toLongOrNull() ?: return null
    if (rupees > Long.MAX_VALUE / 100L - 1L) return null
    val paiseFrac = when (fracPart.length) {
      0 -> 0L
      1 -> (fracPart[0] - '0') * 10L
      else -> ((fracPart[0] - '0') * 10L) + (fracPart[1] - '0')
    }
    return rupees * 100L + paiseFrac
  }
}
