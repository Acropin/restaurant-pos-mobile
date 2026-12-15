package com.example

import com.example.ui.components.QrCodeEncoder
import com.example.ui.components.QrMatrix
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeEncoderTest {

  private fun decodeViaZxing(matrix: QrMatrix, quietModules: Int = 4, modulePx: Int = 8): String {
    val totalModules = matrix.size + (quietModules * 2)
    val dimPx = totalModules * modulePx
    val white = 0xFFFFFFFF.toInt()
    val black = 0xFF000000.toInt()
    val pixels = IntArray(dimPx * dimPx) { white }

    for (r in 0 until matrix.size) {
      for (c in 0 until matrix.size) {
        if (!matrix[r, c]) continue
        val startY = (r + quietModules) * modulePx
        val startX = (c + quietModules) * modulePx
        for (dy in 0 until modulePx) {
          val rowOffset = (startY + dy) * dimPx
          for (dx in 0 until modulePx) {
            pixels[rowOffset + startX + dx] = black
          }
        }
      }
    }

    val source = RGBLuminanceSource(dimPx, dimPx, pixels)
    val bitmap = BinaryBitmap(HybridBinarizer(source))
    val hints = mapOf(DecodeHintType.TRY_HARDER to true)
    return QRCodeReader().decode(bitmap, hints).text
  }

  private fun assertHasFinderPattern(matrix: QrMatrix, topRow: Int, leftCol: Int) {
    for (r in 0 until 7) {
      for (c in 0 until 7) {
        val isBorder = r == 0 || r == 6 || c == 0 || c == 6
        val isInnerSquare = r in 2..4 && c in 2..4
        val expectedDark = isBorder || isInnerSquare
        assertEquals(
          "Finder mismatch at ($topRow+$r, $leftCol+$c)",
          expectedDark,
          matrix[topRow + r, leftCol + c]
        )
      }
    }
  }

  @Test
  fun encode_customerMenuUrl_producesValidIsoQrGeometry() {
    val payload = "https://order.servedesk.app/browse/servedesk-bistro#t=tok_t1_bistro_9a4f"
    val matrix = QrCodeEncoder.encode(payload)

    assertTrue("QR version must be >= 1", matrix.version >= 1)
    assertEquals(matrix.version * 4 + 17, matrix.size)

    // Verify all three 7x7 finder patterns
    assertHasFinderPattern(matrix, 0, 0)
    assertHasFinderPattern(matrix, 0, matrix.size - 7)
    assertHasFinderPattern(matrix, matrix.size - 7, 0)

    // Dark module at (size - 8, 8)
    assertTrue(matrix[matrix.size - 8, 8])

    // Alternating timing patterns on row 6 and column 6
    for (i in 8 until matrix.size - 8) {
      val expected = (i % 2 == 0)
      assertEquals("Row 6 timing mismatch at $i", expected, matrix[6, i])
      assertEquals("Col 6 timing mismatch at $i", expected, matrix[i, 6])
    }

    // Separators around top-left finder pattern are light modules
    for (i in 0 until 8) {
      assertFalse(matrix[7, i])
      assertFalse(matrix[i, 7])
    }
  }

  @Test
  fun encode_customerMenuUrls_decodeVerbatimWithIndependentZxingReaderIncludingFragmentToken() {
    val payloads = listOf(
      "https://order.servedesk.app/browse/servedesk-bistro#t=tok_t1_bistro_9a4f",
      "https://menu.acropin.in/browse/spice-courtyard#t=opaque_tok_9821_xyz_ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789",
      "https://customer.acropin.test/browse/alpha-bistro#t=tkn_01HZX8K9M2N4P6Q8R0S"
    )
    for (payload in payloads) {
      val matrix = QrCodeEncoder.encode(payload)
      val decoded = decodeViaZxing(matrix, quietModules = 4, modulePx = 6)
      assertEquals("Decoded QR string must preserve customer URL & #t=<opaque> fragment verbatim", payload, decoded)
    }
  }

  @Test
  fun encode_checkoutApprovalProofToken_fitsAndDiffersDeterministically() {
    val proofA = "SD1." +
      "eyJ2IjoxLCJhbGciOiJFUzI1NiIsInJpZCI6InJlc3RfYmlzdHJvIiwidGlkIjoidGJsXzEiLCJ0YmwiOjEsIndpZCI6InN0X2FhcmF2IiwiZGtpZCI6ImRrX2FiY2RlZjAxMjM0NSIsImlhdCI6MTc1MDAwMDAwMDAwMCwiZXhwIjoxNzUwMDAwMDIwMDAwLCJqdGkiOiI4OWFiY2RlZi0xMjM0LTQ1NjcifQ." +
      "MEUCIQD_8xK3vQ7k2P1wS9mN4bL6yZ0xJ8vT2uR5wE1cI9oP4gIgX7bN2mK9sD3fG6hJ1lP4qW8eR0tY5uI2oP7aS9dF3g"
    val proofB = "SD1." +
      "eyJ2IjoxLCJhbGciOiJFUzI1NiIsInJpZCI6InJlc3RfYmlzdHJvIiwidGlkIjoidGJsXzIiLCJ0YmwiOjIsIndpZCI6InN0X2FhcmF2IiwiZGtpZCI6ImRrX2FiY2RlZjAxMjM0NSIsImlhdCI6MTc1MDAwMDAwMDAwMCwiZXhwIjoxNzUwMDAwMDIwMDAwLCJqdGkiOiI5OWFiY2RlZi0xMjM0LTQ1NjcifQ." +
      "MEUCIQD_9xK3vQ7k2P1wS9mN4bL6yZ0xJ8vT2uR5wE1cI9oP4gIgX7bN2mK9sD3fG6hJ1lP4qW8eR0tY5uI2oP7aS9dF3h"

    val matA1 = QrCodeEncoder.encode(proofA)
    val matA2 = QrCodeEncoder.encode(proofA)
    val matB = QrCodeEncoder.encode(proofB)

    assertTrue("Checkout approval proof fits comfortably in QR <= V15", matA1.version in 4..15)
    assertEquals(proofA, decodeViaZxing(matA1, quietModules = 4, modulePx = 6))
    assertEquals(proofB, decodeViaZxing(matB, quietModules = 4, modulePx = 6))
    assertEquals(matA1.size, matA2.size)
    // Deterministic for same payload
    for (r in 0 until matA1.size) {
      for (c in 0 until matA1.size) {
        assertEquals(matA1[r, c], matA2[r, c])
      }
    }
    // Distinct payloads yield distinct matrices
    assertNotEquals(
      matA1.modules.map { it.toList() },
      matB.modules.map { it.toList() }
    )
  }

  @Test
  fun resolveVerifiedCustomerMenuUrl_validatesSlugAndRejectsMalformedPaths() {
    assertEquals(
      "https://customer.acropin.test/browse/alpha-bistro#t=tok_01",
      com.example.data.remote.HttpRestroStaffApi.resolveVerifiedCustomerMenuUrl(
        rawPathOrUrl = "/browse/alpha-bistro#t=tok_01",
        expectedSlug = "alpha-bistro",
        customerOrigin = "https://customer.acropin.test"
      )
    )
    // Wrong slug rejected
    assertEquals(
      null,
      com.example.data.remote.HttpRestroStaffApi.resolveVerifiedCustomerMenuUrl(
        rawPathOrUrl = "/browse/other-restaurant#t=tok_01",
        expectedSlug = "alpha-bistro",
        customerOrigin = "https://customer.acropin.test"
      )
    )
    // Missing #t= token or non-browse route rejected
    assertEquals(
      null,
      com.example.data.remote.HttpRestroStaffApi.resolveVerifiedCustomerMenuUrl(
        rawPathOrUrl = "/browse/alpha-bistro",
        expectedSlug = "alpha-bistro",
        customerOrigin = "https://customer.acropin.test"
      )
    )
    assertEquals(
      null,
      com.example.data.remote.HttpRestroStaffApi.resolveVerifiedCustomerMenuUrl(
        rawPathOrUrl = "javascript:alert(1)#t=x",
        expectedSlug = "alpha-bistro",
        customerOrigin = "https://customer.acropin.test"
      )
    )
  }

  @Test
  fun encode_leadingZeroAndAlphanumericTableQrUrls_decodeVerbatim() {
    val urls = listOf(
      "https://customer.acropin.test/browse/alpha-bistro#t=tbl01_token",
      "https://customer.acropin.test/browse/alpha-bistro#t=patio_A12_secret"
    )
    urls.forEach { url ->
      val decoded = decodeViaZxing(QrCodeEncoder.encode(url), quietModules = 4, modulePx = 6)
      assertEquals(url, decoded)
    }
  }
}
