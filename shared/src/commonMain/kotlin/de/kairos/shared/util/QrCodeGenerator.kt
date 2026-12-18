package de.kairos.shared.util

/**
 * Abhängigkeitsfreier ISO/IEC 18004 QR-Code-Generator (Byte-Modus, Fehlerkorrektur Level M,
 * Versionen 1–6 bis 106 UTF-8-Bytes) für das lokale Kairos-TV-WLAN-Setup.
 */
object QrCodeGenerator {

    data class QrMatrix(val size: Int, val modules: BooleanArray) {
        fun get(x: Int, y: Int): Boolean = modules[y * size + x]
    }

    private data class VersionSpec(
        val version: Int,
        val dataCodewords: Int,
        val ecPerBlock: Int,
        val blocks: Int,
        val alignmentCenters: IntArray
    )

    // ISO/IEC 18004 Tabelle 9 (ECC Level M)
    private val SPECS = listOf(
        VersionSpec(1, 16, 10, 1, intArrayOf()),
        VersionSpec(2, 28, 16, 1, intArrayOf(6, 18)),
        VersionSpec(3, 44, 26, 1, intArrayOf(6, 22)),
        VersionSpec(4, 64, 18, 2, intArrayOf(6, 26)),
        VersionSpec(5, 86, 24, 2, intArrayOf(6, 30)),
        VersionSpec(6, 108, 16, 4, intArrayOf(6, 34))
    )

    fun encode(text: String): QrMatrix {
        val payload = text.encodeToByteArray()
        val spec = SPECS.firstOrNull { payload.size <= it.dataCodewords - 2 }
            ?: error("QR-Code-Inhalt zu lang (${payload.size} Bytes, max. 106 Bytes)")

        val dataCodewords = encodeDataBytes(payload, spec.dataCodewords)
        val allCodewords = interleaveBlocks(dataCodewords, spec)
        val size = 17 + 4 * spec.version

        val isFunction = BooleanArray(size * size)
        val baseModules = BooleanArray(size * size)
        drawFunctionPatterns(size, spec.alignmentCenters, baseModules, isFunction)
        placeCodewords(size, allCodewords, baseModules, isFunction)

        var bestMask = 0
        var bestPenalty = Int.MAX_VALUE
        var bestModules = baseModules
        for (mask in 0..7) {
            val candidate = baseModules.copyOf()
            applyMask(size, mask, candidate, isFunction)
            drawFormatBits(size, mask, candidate)
            val penalty = computePenalty(size, candidate)
            if (penalty < bestPenalty) {
                bestPenalty = penalty
                bestMask = mask
                bestModules = candidate
            }
        }
        return QrMatrix(size, bestModules)
    }

    private fun encodeDataBytes(payload: ByteArray, capacity: Int): ByteArray {
        val bits = ArrayList<Int>(capacity * 8)
        fun appendBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) {
                bits.add((value ushr i) and 1)
            }
        }
        // Modus 0100 (Byte), 8-Bit-Länge (Versionen 1–9)
        appendBits(0b0100, 4)
        appendBits(payload.size, 8)
        for (b in payload) {
            appendBits(b.toInt() and 0xFF, 8)
        }
        // Terminator (max. 4 Null-Bits)
        val terminatorLen = minOf(4, capacity * 8 - bits.size)
        appendBits(0, terminatorLen)
        // Auf volle Byte-Grenze auffüllen
        while (bits.size % 8 != 0) bits.add(0)
        // Pad-Bytes 0xEC / 0x11 abwechselnd bis zur Kapazität
        var padToggle = false
        while (bits.size < capacity * 8) {
            appendBits(if (padToggle) 0x11 else 0xEC, 8)
            padToggle = !padToggle
        }
        return ByteArray(capacity) { idx ->
            var v = 0
            for (b in 0..7) {
                v = (v shl 1) or bits[idx * 8 + b]
            }
            v.toByte()
        }
    }

    private fun interleaveBlocks(data: ByteArray, spec: VersionSpec): ByteArray {
        val dataPerBlock = spec.dataCodewords / spec.blocks
        val genPoly = reedSolomonGenerator(spec.ecPerBlock)
        val dataBlocks = Array(spec.blocks) { idx ->
            data.copyOfRange(idx * dataPerBlock, (idx + 1) * dataPerBlock)
        }
        val ecBlocks = Array(spec.blocks) { idx ->
            reedSolomonRemainder(dataBlocks[idx], genPoly)
        }
        val result = ByteArray(spec.dataCodewords + spec.blocks * spec.ecPerBlock)
        var pos = 0
        for (i in 0 until dataPerBlock) {
            for (b in 0 until spec.blocks) {
                result[pos++] = dataBlocks[b][i]
            }
        }
        for (i in 0 until spec.ecPerBlock) {
            for (b in 0 until spec.blocks) {
                result[pos++] = ecBlocks[b][i]
            }
        }
        return result
    }

    private fun gfMultiply(x: Int, y: Int): Int {
        var a = x
        var b = y
        var res = 0
        while (b > 0) {
            if ((b and 1) != 0) res = res xor a
            val hi = a and 0x80
            a = (a shl 1) and 0xFF
            if (hi != 0) a = a xor 0x1D
            b = b ushr 1
        }
        return res
    }

    private fun reedSolomonGenerator(degree: Int): IntArray {
        val result = IntArray(degree)
        result[degree - 1] = 1
        var root = 1
        for (i in 0 until degree) {
            for (j in 0 until degree) {
                result[j] = gfMultiply(result[j], root)
                if (j + 1 < degree) {
                    result[j] = result[j] xor result[j + 1]
                }
            }
            root = gfMultiply(root, 0x02)
        }
        return result
    }

    private fun reedSolomonRemainder(data: ByteArray, gen: IntArray): ByteArray {
        val degree = gen.size
        val rem = IntArray(degree)
        for (byte in data) {
            val factor = (byte.toInt() and 0xFF) xor rem[0]
            for (i in 0 until degree - 1) {
                rem[i] = rem[i + 1] xor gfMultiply(gen[i], factor)
            }
            rem[degree - 1] = gfMultiply(gen[degree - 1], factor)
        }
        return ByteArray(degree) { rem[it].toByte() }
    }

    private fun drawFunctionPatterns(
        size: Int,
        alignCenters: IntArray,
        modules: BooleanArray,
        isFunction: BooleanArray
    ) {
        fun setFunc(x: Int, y: Int, dark: Boolean) {
            if (x in 0 until size && y in 0 until size) {
                modules[y * size + x] = dark
                isFunction[y * size + x] = true
            }
        }

        // Timing-Muster (Zeile 6 und Spalte 6)
        for (i in 0 until size) {
            setFunc(6, i, i % 2 == 0)
            setFunc(i, 6, i % 2 == 0)
        }

        // 3 Suchmuster (Finder + 1-Modul-Separator)
        fun drawFinder(cx: Int, cy: Int) {
            for (dy in -4..4) {
                for (dx in -4..4) {
                    val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                    setFunc(cx + dx, cy + dy, dist != 2 && dist != 4)
                }
            }
        }
        drawFinder(3, 3)
        drawFinder(size - 4, 3)
        drawFinder(3, size - 4)

        // Ausrichtungsmuster (Version >= 2)
        for (cy in alignCenters) {
            for (cx in alignCenters) {
                val overlapsFinder = (cx == 6 && cy == 6) ||
                    (cx == 6 && cy == size - 7) ||
                    (cx == size - 7 && cy == 6)
                if (!overlapsFinder) {
                    for (dy in -2..2) {
                        for (dx in -2..2) {
                            val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                            setFunc(cx + dx, cy + dy, dist != 1)
                        }
                    }
                }
            }
        }

        // Format-Info-Bereiche + dunkles Modul reservieren
        for (i in 0..8) {
            if (i != 6) {
                setFunc(8, i, false)
                setFunc(i, 8, false)
            }
        }
        for (i in 0..7) {
            setFunc(size - 1 - i, 8, false)
            setFunc(8, size - 1 - i, false)
        }
        setFunc(8, size - 8, true) // Festes dunkles Modul
    }

    private fun placeCodewords(
        size: Int,
        codewords: ByteArray,
        modules: BooleanArray,
        isFunction: BooleanArray
    ) {
        var bitIdx = 0
        val totalBits = codewords.size * 8
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (vert in 0 until size) {
                val upward = ((right + 1) and 2) == 0
                val y = if (upward) size - 1 - vert else vert
                for (j in 0..1) {
                    val x = right - j
                    val idx = y * size + x
                    if (!isFunction[idx]) {
                        val dark = if (bitIdx < totalBits) {
                            ((codewords[bitIdx ushr 3].toInt() ushr (7 - (bitIdx and 7))) and 1) != 0
                        } else {
                            false
                        }
                        modules[idx] = dark
                        bitIdx++
                    }
                }
            }
            right -= 2
        }
    }

    private fun applyMask(size: Int, mask: Int, modules: BooleanArray, isFunction: BooleanArray) {
        for (y in 0 until size) {
            for (x in 0 until size) {
                val idx = y * size + x
                if (isFunction[idx]) continue
                val invert = when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> (x / 3 + y / 2) % 2 == 0
                    5 -> (x * y) % 2 + (x * y) % 3 == 0
                    6 -> ((x * y) % 2 + (x * y) % 3) % 2 == 0
                    7 -> ((x + y) % 2 + (x * y) % 3) % 2 == 0
                    else -> false
                }
                if (invert) modules[idx] = !modules[idx]
            }
        }
    }

    private fun drawFormatBits(size: Int, mask: Int, modules: BooleanArray) {
        // Level M = 00 -> 5-Bit-Daten = mask
        val data = mask and 0x7
        var rem = data shl 10
        for (i in 14 downTo 10) {
            if (((rem ushr i) and 1) != 0) {
                rem = rem xor (0x537 shl (i - 10))
            }
        }
        val bits = ((data shl 10) or rem) xor 0x5412

        fun bit(i: Int): Boolean = ((bits ushr i) and 1) != 0

        // Kopie 1 (oben links)
        for (i in 0..5) modules[i * size + 8] = bit(i)
        modules[7 * size + 8] = bit(6)
        modules[8 * size + 8] = bit(7)
        modules[8 * size + 7] = bit(8)
        for (i in 9..14) modules[8 * size + (14 - i)] = bit(i)

        // Kopie 2 (unten links & oben rechts)
        for (i in 0..7) modules[8 * size + (size - 1 - i)] = bit(i)
        for (i in 8..14) modules[(size - 15 + i) * size + 8] = bit(i)
        modules[(size - 8) * size + 8] = true
    }

    private fun computePenalty(size: Int, modules: BooleanArray): Int {
        var score = 0
        // Regel 1: 5+ gleiche Module in Folge
        for (y in 0 until size) {
            var runColor = modules[y * size]
            var runLen = 1
            for (x in 1 until size) {
                val c = modules[y * size + x]
                if (c == runColor) {
                    runLen++
                    if (runLen == 5) score += 3 else if (runLen > 5) score++
                } else {
                    runColor = c
                    runLen = 1
                }
            }
        }
        for (x in 0 until size) {
            var runColor = modules[x]
            var runLen = 1
            for (y in 1 until size) {
                val c = modules[y * size + x]
                if (c == runColor) {
                    runLen++
                    if (runLen == 5) score += 3 else if (runLen > 5) score++
                } else {
                    runColor = c
                    runLen = 1
                }
            }
        }
        // Regel 2: 2x2 Blöcke gleicher Farbe
        for (y in 0 until size - 1) {
            for (x in 0 until size - 1) {
                val c = modules[y * size + x]
                if (c == modules[y * size + x + 1] &&
                    c == modules[(y + 1) * size + x] &&
                    c == modules[(y + 1) * size + x + 1]
                ) {
                    score += 3
                }
            }
        }
        // Regel 4: Balance hell/dunkel
        var darkCount = 0
        for (m in modules) if (m) darkCount++
        val total = size * size
        val k = kotlin.math.abs(darkCount * 20 - total * 10) / total
        score += k * 10
        return score
    }
}
