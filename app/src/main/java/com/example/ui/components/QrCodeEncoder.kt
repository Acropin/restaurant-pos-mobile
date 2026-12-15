package com.example.ui.components

/**
 * Pure-Kotlin ISO/IEC 18004 QR Code encoder (Byte mode, Error Correction Level M, Versions 1..15).
 * Produces a strictly scannable black-on-white matrix with Reed-Solomon ECC, BCH format/version
 * information, alignment patterns, and optimal mask selection.
 */
data class QrMatrix(
  val size: Int,
  val version: Int,
  val modules: Array<BooleanArray>
) {
  operator fun get(row: Int, col: Int): Boolean = modules[row][col]
}

object QrCodeEncoder {

  private data class VersionSpecM(
    val version: Int,
    val totalCodewords: Int,
    val ecCodewordsPerBlock: Int,
    val group1Blocks: Int,
    val group1DataCodewords: Int,
    val group2Blocks: Int,
    val group2DataCodewords: Int,
    val alignmentCoords: IntArray
  ) {
    val totalDataCodewords: Int
      get() = (group1Blocks * group1DataCodewords) + (group2Blocks * group2DataCodewords)

    val charCountBits: Int
      get() = if (version <= 9) 8 else 16

    fun maxBytePayload(): Int {
      val headerBits = 4 + charCountBits
      return ((totalDataCodewords * 8) - headerBits) / 8
    }
  }

  private val VERSION_SPECS_M = listOf(
    VersionSpecM(1, 26, 10, 1, 16, 0, 0, intArrayOf()),
    VersionSpecM(2, 44, 16, 1, 28, 0, 0, intArrayOf(6, 18)),
    VersionSpecM(3, 70, 26, 1, 44, 0, 0, intArrayOf(6, 22)),
    VersionSpecM(4, 100, 18, 2, 32, 0, 0, intArrayOf(6, 26)),
    VersionSpecM(5, 134, 24, 2, 43, 0, 0, intArrayOf(6, 30)),
    VersionSpecM(6, 172, 16, 4, 27, 0, 0, intArrayOf(6, 34)),
    VersionSpecM(7, 196, 18, 4, 31, 0, 0, intArrayOf(6, 22, 38)),
    VersionSpecM(8, 242, 22, 2, 38, 2, 39, intArrayOf(6, 24, 42)),
    VersionSpecM(9, 292, 22, 3, 36, 2, 37, intArrayOf(6, 26, 46)),
    VersionSpecM(10, 346, 26, 4, 43, 1, 44, intArrayOf(6, 28, 50)),
    VersionSpecM(11, 404, 30, 1, 50, 4, 51, intArrayOf(6, 30, 54)),
    VersionSpecM(12, 466, 22, 6, 36, 2, 37, intArrayOf(6, 32, 58)),
    VersionSpecM(13, 532, 22, 8, 37, 1, 38, intArrayOf(6, 34, 62)),
    VersionSpecM(14, 581, 24, 4, 40, 5, 41, intArrayOf(6, 26, 46, 66)),
    VersionSpecM(15, 655, 24, 5, 41, 5, 42, intArrayOf(6, 26, 48, 70))
  )

  private val GF_EXP = IntArray(512)
  private val GF_LOG = IntArray(256)

  init {
    var x = 1
    for (i in 0 until 255) {
      GF_EXP[i] = x
      GF_LOG[x] = i
      x = x shl 1
      if ((x and 0x100) != 0) {
        x = x xor 0x11D
      }
    }
    for (i in 255 until 512) {
      GF_EXP[i] = GF_EXP[i - 255]
    }
  }

  private fun gfMul(a: Int, b: Int): Int {
    if (a == 0 || b == 0) return 0
    return GF_EXP[GF_LOG[a] + GF_LOG[b]]
  }

  private fun rsGeneratorPoly(degree: Int): IntArray {
    var poly = intArrayOf(1)
    for (i in 0 until degree) {
      val next = IntArray(poly.size + 1)
      val factor = GF_EXP[i]
      for (j in poly.indices) {
        next[j] = next[j] xor poly[j]
        next[j + 1] = next[j + 1] xor gfMul(poly[j], factor)
      }
      poly = next
    }
    return poly
  }

  private fun computeEcBytes(data: ByteArray, ecCount: Int): ByteArray {
    val gen = rsGeneratorPoly(ecCount)
    val work = IntArray(data.size + ecCount)
    for (i in data.indices) {
      work[i] = data[i].toInt() and 0xFF
    }
    for (i in data.indices) {
      val coef = work[i]
      if (coef != 0) {
        for (j in gen.indices) {
          work[i + j] = work[i + j] xor gfMul(gen[j], coef)
        }
      }
    }
    return ByteArray(ecCount) { idx -> work[data.size + idx].toByte() }
  }

  fun encode(payload: String): QrMatrix {
    val bytes = payload.toByteArray(Charsets.UTF_8)
    val spec = VERSION_SPECS_M.firstOrNull { bytes.size <= it.maxBytePayload() }
      ?: throw IllegalArgumentException("QR payload exceeds Version 15-M capacity (${bytes.size} bytes)")

    val dataCodewords = buildDataCodewords(bytes, spec)
    val finalBits = interleaveBlocks(dataCodewords, spec)
    val size = spec.version * 4 + 17

    val functionModules = Array(size) { BooleanArray(size) }
    val baseGrid = Array(size) { BooleanArray(size) }
    placeFunctionPatterns(spec, size, baseGrid, functionModules)
    placeDataBits(size, baseGrid, functionModules, finalBits)

    var bestMask = 0
    var bestPenalty = Int.MAX_VALUE
    var bestGrid = baseGrid

    for (mask in 0..7) {
      val candidate = applyMask(size, baseGrid, functionModules, mask)
      drawFormatBits(size, candidate, mask)
      if (spec.version >= 7) {
        drawVersionBits(spec.version, size, candidate)
      }
      val penalty = computeMaskPenalty(size, candidate)
      if (penalty < bestPenalty) {
        bestPenalty = penalty
        bestMask = mask
        bestGrid = candidate
      }
    }

    drawFormatBits(size, bestGrid, bestMask)
    if (spec.version >= 7) {
      drawVersionBits(spec.version, size, bestGrid)
    }

    return QrMatrix(size = size, version = spec.version, modules = bestGrid)
  }

  private fun buildDataCodewords(bytes: ByteArray, spec: VersionSpecM): ByteArray {
    val bitBuffer = ArrayList<Boolean>(spec.totalDataCodewords * 8)

    fun appendBits(value: Int, count: Int) {
      for (i in (count - 1) downTo 0) {
        bitBuffer.add(((value ushr i) and 1) == 1)
      }
    }

    // Mode indicator: Byte mode (0100)
    appendBits(0b0100, 4)
    // Character count indicator
    appendBits(bytes.size, spec.charCountBits)
    // Payload bytes
    for (b in bytes) {
      appendBits(b.toInt() and 0xFF, 8)
    }

    val totalDataBits = spec.totalDataCodewords * 8
    val terminatorLen = minOf(4, totalDataBits - bitBuffer.size)
    repeat(terminatorLen) { bitBuffer.add(false) }

    while (bitBuffer.size % 8 != 0) {
      bitBuffer.add(false)
    }

    val result = ByteArray(spec.totalDataCodewords)
    val dataBytesUsed = bitBuffer.size / 8
    for (i in 0 until dataBytesUsed) {
      var v = 0
      for (bit in 0 until 8) {
        if (bitBuffer[i * 8 + bit]) {
          v = v or (1 shl (7 - bit))
        }
      }
      result[i] = v.toByte()
    }

    var padByte0 = true
    for (i in dataBytesUsed until spec.totalDataCodewords) {
      result[i] = if (padByte0) 0xEC.toByte() else 0x11.toByte()
      padByte0 = !padByte0
    }
    return result
  }

  private fun interleaveBlocks(dataCodewords: ByteArray, spec: VersionSpecM): BooleanArray {
    val blocks = ArrayList<ByteArray>(spec.group1Blocks + spec.group2Blocks)
    val ecBlocks = ArrayList<ByteArray>(spec.group1Blocks + spec.group2Blocks)
    var offset = 0

    repeat(spec.group1Blocks) {
      val blk = dataCodewords.copyOfRange(offset, offset + spec.group1DataCodewords)
      offset += spec.group1DataCodewords
      blocks.add(blk)
      ecBlocks.add(computeEcBytes(blk, spec.ecCodewordsPerBlock))
    }
    repeat(spec.group2Blocks) {
      val blk = dataCodewords.copyOfRange(offset, offset + spec.group2DataCodewords)
      offset += spec.group2DataCodewords
      blocks.add(blk)
      ecBlocks.add(computeEcBytes(blk, spec.ecCodewordsPerBlock))
    }

    val interleaved = ArrayList<Byte>(spec.totalCodewords)
    val maxDataLen = maxOf(spec.group1DataCodewords, spec.group2DataCodewords)
    for (i in 0 until maxDataLen) {
      for (blk in blocks) {
        if (i < blk.size) interleaved.add(blk[i])
      }
    }
    for (i in 0 until spec.ecCodewordsPerBlock) {
      for (ec in ecBlocks) {
        interleaved.add(ec[i])
      }
    }

    val bits = BooleanArray(interleaved.size * 8)
    for (i in interleaved.indices) {
      val v = interleaved[i].toInt() and 0xFF
      for (b in 0 until 8) {
        bits[i * 8 + b] = ((v ushr (7 - b)) and 1) == 1
      }
    }
    return bits
  }

  private fun placeFunctionPatterns(
    spec: VersionSpecM,
    size: Int,
    grid: Array<BooleanArray>,
    isFunction: Array<BooleanArray>
  ) {
    fun setFunc(r: Int, c: Int, dark: Boolean) {
      if (r in 0 until size && c in 0 until size) {
        grid[r][c] = dark
        isFunction[r][c] = true
      }
    }

    fun stampFinder(top: Int, left: Int) {
      for (dy in -1..7) {
        for (dx in -1..7) {
          val r = top + dy
          val c = left + dx
          if (r !in 0 until size || c !in 0 until size) continue
          val dark = if (dy in 0..6 && dx in 0..6) {
            val border = dy == 0 || dy == 6 || dx == 0 || dx == 6
            val center = dy in 2..4 && dx in 2..4
            border || center
          } else {
            false
          }
          setFunc(r, c, dark)
        }
      }
    }

    stampFinder(0, 0)
    stampFinder(0, size - 7)
    stampFinder(size - 7, 0)

    // Timing patterns
    for (i in 8 until size - 8) {
      val dark = i % 2 == 0
      setFunc(6, i, dark)
      setFunc(i, 6, dark)
    }

    // Alignment patterns
    val coords = spec.alignmentCoords
    for (i in coords.indices) {
      for (j in coords.indices) {
        if ((i == 0 && j == 0) ||
          (i == 0 && j == coords.lastIndex) ||
          (i == coords.lastIndex && j == 0)
        ) {
          continue
        }
        val cr = coords[i]
        val cc = coords[j]
        for (dy in -2..2) {
          for (dx in -2..2) {
            val dark = kotlin.math.max(kotlin.math.abs(dy), kotlin.math.abs(dx)) != 1
            setFunc(cr + dy, cc + dx, dark)
          }
        }
      }
    }

    // Reserve format information areas (populated after masking)
    for (i in 0..8) {
      if (i != 6) {
        isFunction[8][i] = true
        isFunction[i][8] = true
      }
    }
    for (i in 0 until 8) {
      isFunction[8][size - 1 - i] = true
    }
    for (i in 0 until 7) {
      isFunction[size - 1 - i][8] = true
    }
    // Dark module always fixed at (size - 8, 8)
    setFunc(size - 8, 8, true)

    // Reserve version info blocks for V7+
    if (spec.version >= 7) {
      for (i in 0 until 6) {
        for (j in 0 until 3) {
          isFunction[i][size - 11 + j] = true
          isFunction[size - 11 + j][i] = true
        }
      }
    }
  }

  private fun placeDataBits(
    size: Int,
    grid: Array<BooleanArray>,
    isFunction: Array<BooleanArray>,
    bits: BooleanArray
  ) {
    var bitIdx = 0
    var col = size - 1
    var upward = true
    while (col > 0) {
      if (col == 6) col-- // Skip vertical timing track
      for (step in 0 until size) {
        val row = if (upward) size - 1 - step else step
        for (cOffset in 0..1) {
          val c = col - cOffset
          if (!isFunction[row][c] && bitIdx < bits.size) {
            grid[row][c] = bits[bitIdx++]
          }
        }
      }
      upward = !upward
      col -= 2
    }
  }

  private fun applyMask(
    size: Int,
    baseGrid: Array<BooleanArray>,
    isFunction: Array<BooleanArray>,
    mask: Int
  ): Array<BooleanArray> {
    val out = Array(size) { r -> baseGrid[r].clone() }
    for (r in 0 until size) {
      for (c in 0 until size) {
        if (isFunction[r][c]) continue
        val invert = when (mask) {
          0 -> (r + c) % 2 == 0
          1 -> r % 2 == 0
          2 -> c % 3 == 0
          3 -> (r + c) % 3 == 0
          4 -> ((r / 2) + (c / 3)) % 2 == 0
          5 -> ((r * c) % 2) + ((r * c) % 3) == 0
          6 -> (((r * c) % 2) + ((r * c) % 3)) % 2 == 0
          7 -> (((r + c) % 2) + ((r * c) % 3)) % 2 == 0
          else -> false
        }
        if (invert) out[r][c] = !out[r][c]
      }
    }
    return out
  }

  private fun drawFormatBits(size: Int, grid: Array<BooleanArray>, mask: Int) {
    // EC Level M = 00 -> data = (0b00 shl 3) or mask
    val data = mask and 0x07
    var rem = data
    repeat(10) {
      rem = (rem shl 1) xor (((rem ushr 9) and 1) * 0x537)
    }
    val bits = ((data shl 10) or rem) xor 0x5412

    fun bitAt(bitPos: Int): Boolean = ((bits ushr bitPos) and 1) != 0

    // Copy 1 (top-left): bit 14 at (8,0) -> bit 0 at (0,8)
    for (k in 0..5) {
      grid[8][k] = bitAt(14 - k)
    }
    grid[8][7] = bitAt(8)
    grid[8][8] = bitAt(7)
    grid[7][8] = bitAt(6)
    for (k in 0..5) {
      grid[5 - k][8] = bitAt(5 - k)
    }

    // Copy 2 (bottom-left & top-right): bit 14..8 at (size-1..size-7, 8), bit 7..0 at (8, size-8..size-1)
    for (k in 0..6) {
      grid[size - 1 - k][8] = bitAt(14 - k)
    }
    for (k in 0..7) {
      grid[8][size - 8 + k] = bitAt(7 - k)
    }
    grid[size - 8][8] = true
  }

  private fun drawVersionBits(version: Int, size: Int, grid: Array<BooleanArray>) {
    var rem = version
    repeat(12) {
      rem = (rem shl 1) xor (((rem ushr 11) and 1) * 0x1F25)
    }
    val bits = (version shl 12) or rem
    for (i in 0 until 18) {
      val bit = ((bits ushr i) and 1) != 0
      val a = size - 11 + (i % 3)
      val b = i / 3
      grid[a][b] = bit
      grid[b][a] = bit
    }
  }

  private fun computeMaskPenalty(size: Int, grid: Array<BooleanArray>): Int {
    var penalty = 0

    // Rule 1: Adjacent modules in row/column with same color
    for (r in 0 until size) {
      var runColor = false
      var runLen = 0
      for (c in 0 until size) {
        if (c == 0 || grid[r][c] != runColor) {
          if (runLen >= 5) penalty += 3 + (runLen - 5)
          runColor = grid[r][c]
          runLen = 1
        } else {
          runLen++
        }
      }
      if (runLen >= 5) penalty += 3 + (runLen - 5)
    }
    for (c in 0 until size) {
      var runColor = false
      var runLen = 0
      for (r in 0 until size) {
        if (r == 0 || grid[r][c] != runColor) {
          if (runLen >= 5) penalty += 3 + (runLen - 5)
          runColor = grid[r][c]
          runLen = 1
        } else {
          runLen++
        }
      }
      if (runLen >= 5) penalty += 3 + (runLen - 5)
    }

    // Rule 2: 2x2 blocks of same color
    for (r in 0 until size - 1) {
      for (c in 0 until size - 1) {
        val color = grid[r][c]
        if (grid[r][c + 1] == color && grid[r + 1][c] == color && grid[r + 1][c + 1] == color) {
          penalty += 3
        }
      }
    }

    // Rule 4: Dark/light proportion deviation
    var darkCount = 0
    for (r in 0 until size) {
      for (c in 0 until size) {
        if (grid[r][c]) darkCount++
      }
    }
    val total = size * size
    val ratioDiff = kotlin.math.abs((darkCount * 100) / total - 50) / 5
    penalty += ratioDiff * 10

    return penalty
  }
}
