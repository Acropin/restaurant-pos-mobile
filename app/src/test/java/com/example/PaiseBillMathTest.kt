package com.example

import com.example.data.local.OrderLineEntity
import com.example.data.model.CourseType
import com.example.data.model.DishItemStatus
import com.example.data.model.KitchenStation
import com.example.data.model.PaiseBillMath
import org.junit.Assert.assertEquals
import org.junit.Test

class PaiseBillMathTest {

  private fun sampleLine(
    id: String,
    qty: Int,
    unitPricePaise: Long,
    gstBps: Int = 500,
    seat: Int = 1,
    status: DishItemStatus = DishItemStatus.SERVED
  ) = OrderLineEntity(
    id = id,
    restaurantId = "rest_alpha",
    tableId = "t1",
    tableNumber = 1,
    menuItemId = "m_$id",
    dishNameEn = "Dish $id",
    dishNameHi = "Dish $id",
    thumbnailKey = "curry",
    station = KitchenStation.INDIAN_CURRY,
    course = CourseType.MAIN,
    seatNumber = seat,
    quantityDelta = qty,
    unitPricePaise = unitPricePaise,
    gstBps = gstBps,
    status = status,
    instructions = "",
    allergyFlags = "",
    waiterId = "w1",
    waiterName = "Aarav",
    tableSection = "Indoor"
  )

  @Test
  fun computeBill_fivePercentGstAndServiceChargeOffByDefault_andUntaxedWhenEnabled() {
    val lines = listOf(
      sampleLine("a", qty = 2, unitPricePaise = 28000L, gstBps = 500), // 56000 sub, 2800 gst
      sampleLine("b", qty = 1, unitPricePaise = 10500L, gstBps = 500), // 10500 sub, 525 gst
      sampleLine("c", qty = 3, unitPricePaise = 50000L, status = DishItemStatus.CANCELLED) // excluded
    )

    // Default India rule: service charge OFF
    val defaultBill = PaiseBillMath.computeBill(
      lines = lines,
      gstEnabled = true,
      serviceChargeEnabled = false,
      serviceChargeBps = 500,
      voluntaryTipPaise = 2000L
    )
    assertEquals(66500L, defaultBill.subtotalPaise)
    assertEquals(3325L, defaultBill.gstPaise)
    assertEquals(0L, defaultBill.serviceChargePaise)
    assertEquals(69825L, defaultBill.totalBeforeTipPaise)
    assertEquals(71825L, defaultBill.totalWithTipPaise)

    // When service charge is enabled (5% = 500 bps), GST remains 3325L (service charge is NEVER taxed with GST)
    val withSvc = PaiseBillMath.computeBill(
      lines = lines,
      gstEnabled = true,
      serviceChargeEnabled = true,
      serviceChargeBps = 500,
      voluntaryTipPaise = 0L
    )
    assertEquals(66500L, withSvc.subtotalPaise)
    assertEquals(3325L, withSvc.gstPaise)
    assertEquals(3325L, withSvc.serviceChargePaise)
    assertEquals(73150L, withSvc.totalBeforeTipPaise)
  }

  @Test
  fun allocateEvenSplit_andBySeatSplit_preserveExactTotalPaiseSum() {
    // 10001 paise split 3 ways -> 3334 + 3334 + 3333 == 10001
    val evenParts = PaiseBillMath.allocateEvenSplit(10001L, 3)
    assertEquals(3, evenParts.size)
    assertEquals(3334L, evenParts[0].amountPaise)
    assertEquals(3334L, evenParts[1].amountPaise)
    assertEquals(3333L, evenParts[2].amountPaise)
    assertEquals(10001L, evenParts.sumOf { it.amountPaise })

    val seatLines = listOf(
      sampleLine("s1", qty = 1, unitPricePaise = 10100L, gstBps = 500, seat = 1),
      sampleLine("s2", qty = 1, unitPricePaise = 20300L, gstBps = 500, seat = 2),
      sampleLine("s3", qty = 1, unitPricePaise = 10100L, gstBps = 500, seat = 3)
    )
    val bill = PaiseBillMath.computeBill(seatLines, gstEnabled = true, serviceChargeEnabled = false)
    val seatParts = PaiseBillMath.allocateBySeatSplit(seatLines, gstEnabled = true, serviceChargeEnabled = false)
    assertEquals(3, seatParts.size)
    assertEquals(bill.totalBeforeTipPaise, seatParts.sumOf { it.amountPaise })
  }

  @Test
  fun formatInrFromPaise_formatsWholeAndFractionalRupeesCleanly() {
    assertEquals("₹0", PaiseBillMath.formatInrFromPaise(0L))
    assertEquals("₹280", PaiseBillMath.formatInrFromPaise(28000L))
    assertEquals("₹280.00", PaiseBillMath.formatInrFromPaise(28000L, includeZeroDecimalsWhenExact = true))
    assertEquals("₹698.25", PaiseBillMath.formatInrFromPaise(69825L))
    assertEquals("-₹15.50", PaiseBillMath.formatInrFromPaise(-1550L))
  }

  @Test
  fun parseInrToPaise_convertsExactDecimalsWithoutFloatingPointDrift_andRejectsInvalid() {
    assertEquals(0L, PaiseBillMath.parseInrToPaise("0"))
    assertEquals(2500L, PaiseBillMath.parseInrToPaise("25"))
    assertEquals(2550L, PaiseBillMath.parseInrToPaise("25.5"))
    assertEquals(2550L, PaiseBillMath.parseInrToPaise("25.50"))
    assertEquals(19999L, PaiseBillMath.parseInrToPaise("₹ 199.99"))
    assertEquals(123456L, PaiseBillMath.parseInrToPaise("1,234.56"))
    assertEquals(5L, PaiseBillMath.parseInrToPaise(".05"))

    assertEquals(null, PaiseBillMath.parseInrToPaise(""))
    assertEquals(null, PaiseBillMath.parseInrToPaise("   "))
    assertEquals(null, PaiseBillMath.parseInrToPaise("-10"))
    assertEquals(null, PaiseBillMath.parseInrToPaise("12.345"))
    assertEquals(null, PaiseBillMath.parseInrToPaise("12.3.4"))
    assertEquals(null, PaiseBillMath.parseInrToPaise("abc"))
  }
}
