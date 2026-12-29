package com.pocketcode.app.preview

/**
 * Pure Kotlin QR Code generator (ISO/IEC 18004, Byte mode, Error Correction Level L, Versions 1..6).
 * Supports URLs up to 134 UTF-8 bytes with zero external dependencies.
 */
data class QrMatrix(val size: Int, val modules: BooleanArray) {
    fun get(x: Int, y: Int): Boolean = modules[y * size + x]

    override fun equals(other: Any?): Boolean =
        other is QrMatrix && size == other.size && modules.contentEquals(other.modules)

    override fun hashCode(): Int = 31 * size + modules.contentHashCode()
}

object QrCodeGenerator {
    private data class VersionSpec(
        val version: Int,
        val size: Int,
        val totalDataCodewords: Int,
        val ecPerBlock: Int,
        val numBlocks: Int,
        val alignCenters: IntArray,
    )

    // ISO/IEC 18004 Table 9 for ECC Level L, Versions 1..6 (byte mode max = totalDataCodewords - 2).
    private val versions = listOf(
        VersionSpec(1, 21, 19, 7, 1, intArrayOf()),
        VersionSpec(2, 25, 34, 10, 1, intArrayOf(6, 18)),
        VersionSpec(3, 29, 55, 15, 1, intArrayOf(6, 22)),
        VersionSpec(4, 33, 80, 20, 1, intArrayOf(6, 26)),
        VersionSpec(5, 37, 108, 26, 1, intArrayOf(6, 30)),
        VersionSpec(6, 41, 136, 18, 2, intArrayOf(6, 34)),
    )

    fun generate(text: String): QrMatrix {
        val data = text.toByteArray(Charsets.UTF_8)
        val spec = versions.firstOrNull { data.size <= it.totalDataCodewords - 2 }
            ?: throw IllegalArgumentException("QR payload too long (${data.size} bytes, max 134)")

        val dataCodewords = encodeByteMode(data, spec.totalDataCodewords)
        val finalCodewords = buildCodewordsWithEc(dataCodewords, spec)
        val bits = toBitArray(finalCodewords)

        val size = spec.size
        val func = BooleanArray(size * size)
        val base = BooleanArray(size * size)
        drawFunctionPatterns(base, func, spec)
        placeDataBits(base, func, size, bits)

        var bestMask = 0
        var bestPenalty = Int.MAX_VALUE
        var bestGrid = base
        for (mask in 0..7) {
            val candidate = base.copyOf()
            applyMask(candidate, func, size, mask)
            drawFormatBits(candidate, size, mask)
            val penalty = penaltyScore(candidate, size)
            if (penalty < bestPenalty) {
                bestPenalty = penalty
                bestMask = mask
                bestGrid = candidate
            }
        }
        return QrMatrix(size, bestGrid)
    }

    private fun encodeByteMode(data: ByteArray, totalDataCodewords: Int): ByteArray {
        val bits = ArrayList<Int>(totalDataCodewords * 8)
        fun appendBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) bits.add((value ushr i) and 1)
        }
        // Byte mode indicator 0100 + 8-bit length (for versions 1..9)
        appendBits(0b0100, 4)
        appendBits(data.size, 8)
        for (b in data) appendBits(b.toInt() and 0xFF, 8)

        val totalBits = totalDataCodewords * 8
        val terminator = minOf(4, totalBits - bits.size)
        appendBits(0, terminator)
        while (bits.size % 8 != 0) bits.add(0)

        val out = ByteArray(totalDataCodewords)
        val byteCount = bits.size / 8
        for (i in 0 until byteCount) {
            var v = 0
            for (j in 0 until 8) v = (v shl 1) or bits[i * 8 + j]
            out[i] = v.toByte()
        }
        var padIdx = byteCount
        var toggle = true
        while (padIdx < totalDataCodewords) {
            out[padIdx++] = (if (toggle) 0xEC else 0x11).toByte()
            toggle = !toggle
        }
        return out
    }

    private fun buildCodewordsWithEc(data: ByteArray, spec: VersionSpec): ByteArray {
        val blockDataLen = spec.totalDataCodewords / spec.numBlocks
        val dataBlocks = Array(spec.numBlocks) { b ->
            data.copyOfRange(b * blockDataLen, (b + 1) * blockDataLen)
        }
        val gen = rsGeneratorPoly(spec.ecPerBlock)
        val ecBlocks = Array(spec.numBlocks) { b -> rsComputeRemainder(dataBlocks[b], gen) }

        val result = ByteArray(spec.totalDataCodewords + spec.ecPerBlock * spec.numBlocks)
        var pos = 0
        for (i in 0 until blockDataLen) {
            for (b in 0 until spec.numBlocks) result[pos++] = dataBlocks[b][i]
        }
        for (i in 0 until spec.ecPerBlock) {
            for (b in 0 until spec.numBlocks) result[pos++] = ecBlocks[b][i]
        }
        return result
    }

    internal fun rsGeneratorPoly(degree: Int): IntArray {
        var poly = intArrayOf(1)
        var root = 1
        for (i in 0 until degree) {
            val next = IntArray(poly.size + 1)
            for (j in poly.indices) {
                next[j] = next[j] xor poly[j]
                next[j + 1] = next[j + 1] xor gfMul(poly[j], root)
            }
            poly = next
            root = gfMul(root, 2)
        }
        return poly
    }

    internal fun rsComputeRemainder(data: ByteArray, gen: IntArray): ByteArray {
        val degree = gen.size - 1
        val rem = IntArray(degree)
        for (b in data) {
            val factor = (b.toInt() and 0xFF) xor rem[0]
            System.arraycopy(rem, 1, rem, 0, degree - 1)
            rem[degree - 1] = 0
            for (i in 0 until degree) {
                rem[i] = rem[i] xor gfMul(gen[i + 1], factor)
            }
        }
        return ByteArray(degree) { rem[it].toByte() }
    }

    private fun gfMul(a: Int, b: Int): Int {
        var x = a
        var y = b
        var res = 0
        repeat(8) {
            if ((y and 1) != 0) res = res xor x
            val hi = (x and 0x80) != 0
            x = (x shl 1) and 0xFF
            if (hi) x = x xor 0x1D
            y = y ushr 1
        }
        return res
    }

    private fun toBitArray(bytes: ByteArray): BooleanArray {
        val out = BooleanArray(bytes.size * 8)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            for (b in 0 until 8) {
                out[i * 8 + b] = ((v ushr (7 - b)) and 1) != 0
            }
        }
        return out
    }

    private fun drawFunctionPatterns(grid: BooleanArray, func: BooleanArray, spec: VersionSpec) {
        val size = spec.size
        fun setFunc(x: Int, y: Int, dark: Boolean) {
            if (x in 0 until size && y in 0 until size) {
                grid[y * size + x] = dark
                func[y * size + x] = true
            }
        }

        // Finder patterns + 1-module white separator
        fun drawFinder(cx: Int, cy: Int) {
            for (dy in -4..4) {
                for (dx in -4..4) {
                    val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                    val dark = dist != 2 && dist != 4
                    setFunc(cx + dx, cy + dy, dark)
                }
            }
        }
        drawFinder(3, 3)
        drawFinder(size - 4, 3)
        drawFinder(3, size - 4)

        // Timing patterns
        for (i in 8 until size - 8) {
            val dark = (i % 2 == 0)
            setFunc(i, 6, dark)
            setFunc(6, i, dark)
        }

        // Alignment patterns
        val centers = spec.alignCenters
        for (cy in centers) {
            for (cx in centers) {
                if ((cx == 6 && cy == 6) || (cx == 6 && cy == centers.last() && false)) continue
                val overlapsFinder = (cx <= 8 && cy <= 8) || (cx >= size - 9 && cy <= 8) || (cx <= 8 && cy >= size - 9)
                if (overlapsFinder) continue
                for (dy in -2..2) {
                    for (dx in -2..2) {
                        val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                        setFunc(cx + dx, cy + dy, dist != 1)
                    }
                }
            }
        }

        // Reserve format info areas + dark module
        for (i in 0..8) {
            if (i != 6) {
                setFunc(8, i, false)
                setFunc(i, 8, false)
            }
        }
        for (i in 0..7) setFunc(size - 1 - i, 8, false)
        for (i in 0..6) setFunc(8, size - 1 - i, false)
        setFunc(8, size - 8, true) // Dark module at (8, 4*V + 9)
    }

    private fun placeDataBits(grid: BooleanArray, func: BooleanArray, size: Int, bits: BooleanArray) {
        var idx = 0
        var upward = true
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right--
            for (step in 0 until size) {
                val y = if (upward) size - 1 - step else step
                for (colOffset in 0..1) {
                    val x = right - colOffset
                    if (!func[y * size + x]) {
                        grid[y * size + x] = idx < bits.size && bits[idx]
                        idx++
                    }
                }
            }
            upward = !upward
            right -= 2
        }
    }

    private fun applyMask(grid: BooleanArray, func: BooleanArray, size: Int, mask: Int) {
        for (y in 0 until size) {
            for (x in 0 until size) {
                if (func[y * size + x]) continue
                val invert = when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> (y / 2 + x / 3) % 2 == 0
                    5 -> (x * y) % 2 + (x * y) % 3 == 0
                    6 -> ((x * y) % 2 + (x * y) % 3) % 2 == 0
                    7 -> ((x + y) % 2 + (x * y) % 3) % 2 == 0
                    else -> false
                }
                if (invert) grid[y * size + x] = !grid[y * size + x]
            }
        }
    }

    internal fun formatBitsForEccL(mask: Int): Int {
        // ECC Level L = 01
        val data = (0b01 shl 3) or (mask and 0x7)
        var rem = data
        repeat(10) {
            rem = (rem shl 1) xor (if (((rem ushr 9) and 1) != 0) 0x537 else 0)
        }
        return ((data shl 10) or rem) xor 0x5412
    }

    private fun drawFormatBits(grid: BooleanArray, size: Int, mask: Int) {
        val bits = formatBitsForEccL(mask)
        fun bit(i: Int): Boolean = ((bits ushr i) and 1) != 0
        // Copy 1: around top-left finder
        for (i in 0..5) grid[i * size + 8] = bit(i)
        grid[7 * size + 8] = bit(6)
        grid[8 * size + 8] = bit(7)
        grid[8 * size + 7] = bit(8)
        for (i in 9..14) grid[8 * size + (14 - i)] = bit(i)
        // Copy 2: bottom-left & top-right
        for (i in 0..7) grid[8 * size + (size - 1 - i)] = bit(i)
        for (i in 8..14) grid[(size - 15 + i) * size + 8] = bit(i)
    }

    private fun penaltyScore(grid: BooleanArray, size: Int): Int {
        var score = 0
        // Rule 1: adjacent runs of 5+ same color in rows and columns
        for (y in 0 until size) {
            var runColor = grid[y * size]
            var runLen = 1
            for (x in 1 until size) {
                val c = grid[y * size + x]
                if (c == runColor) runLen++ else {
                    if (runLen >= 5) score += 3 + (runLen - 5)
                    runColor = c
                    runLen = 1
                }
            }
            if (runLen >= 5) score += 3 + (runLen - 5)
        }
        for (x in 0 until size) {
            var runColor = grid[x]
            var runLen = 1
            for (y in 1 until size) {
                val c = grid[y * size + x]
                if (c == runColor) runLen++ else {
                    if (runLen >= 5) score += 3 + (runLen - 5)
                    runColor = c
                    runLen = 1
                }
            }
            if (runLen >= 5) score += 3 + (runLen - 5)
        }
        // Rule 2: 2x2 blocks of same color
        for (y in 0 until size - 1) {
            for (x in 0 until size - 1) {
                val c = grid[y * size + x]
                if (c == grid[y * size + x + 1] && c == grid[(y + 1) * size + x] && c == grid[(y + 1) * size + x + 1]) {
                    score += 3
                }
            }
        }
        // Rule 4: dark ratio balance
        var dark = 0
        for (m in grid) if (m) dark++
        val pct = (dark * 100) / grid.size
        score += (kotlin.math.abs(pct - 50) / 5) * 10
        return score
    }
}
