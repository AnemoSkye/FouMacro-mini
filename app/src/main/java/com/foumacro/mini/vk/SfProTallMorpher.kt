package com.foumacro.mini.vk

import android.content.res.AssetManager
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max

/**
 * Pure TrueType quadratic-Bézier vector stem morpher for **SFProTall.ttf**.
 * Keeps 100% authentic SF Pro Tall geometry while smoothly elongating or shortening
 * only the straight vertical stem bands so top/bottom arches, crossbars, and circular
 * colon dots preserve crisp 1:1 stroke thickness with ZERO distortion!
 */
class SfProTallMorpher(assets: AssetManager) {

    private data class TtfPoint(val x: Float, val y: Float, val onCurve: Boolean)
    private data class StemBand(val lo: Float, val hi: Float, val weight: Float)
    private data class GlyphData(
        val contours: List<List<TtfPoint>>,
        val xMin: Float,
        val yMin: Float,
        val xMax: Float,
        val yMax: Float,
    )

    private val bytes: ByteArray?
    private val buf: ByteBuffer?
    private var valid = false
    private var indexToLocFormat = 0
    private var locaOff = 0
    private var glyfOff = 0
    private var cmapFmt4Off = 0
    private var segCount = 0
    private val glyphCache = HashMap<Char, GlyphData?>()

    init {
        val loaded = try {
            assets.open("fonts/SFProTall.ttf").use { it.readBytes() }
        } catch (_: Exception) {
            null
        }
        bytes = loaded
        buf = loaded?.let { ByteBuffer.wrap(it).order(ByteOrder.BIG_ENDIAN) }
        val b = buf
        if (b != null && loaded != null && loaded.size > 64) {
            valid = parseTables(b)
        }
    }

    private fun parseTables(b: ByteBuffer): Boolean {
        return try {
            val numTables = b.getShort(4).toInt() and 0xFFFF
            var headOff = -1
            var cmapOff = -1
            var foundLoca = -1
            var foundGlyf = -1

            for (i in 0 until numTables) {
                val entry = 12 + i * 16
                val tag = String(bytes!!, entry, 4, Charsets.ISO_8859_1)
                val off = b.getInt(entry + 8)
                when (tag) {
                    "head" -> headOff = off
                    "cmap" -> cmapOff = off
                    "loca" -> foundLoca = off
                    "glyf" -> foundGlyf = off
                }
            }
            if (headOff < 0 || cmapOff < 0 || foundLoca < 0 || foundGlyf < 0) return false
            indexToLocFormat = b.getShort(headOff + 50).toInt()
            locaOff = foundLoca
            glyfOff = foundGlyf

            val nSub = b.getShort(cmapOff + 2).toInt() and 0xFFFF
            var fmt4 = -1
            for (i in 0 until nSub) {
                val subRel = b.getInt(cmapOff + 4 + i * 8 + 4)
                val abs = cmapOff + subRel
                val fmt = b.getShort(abs).toInt() and 0xFFFF
                if (fmt == 4) {
                    fmt4 = abs
                    break
                }
            }
            if (fmt4 < 0) return false
            cmapFmt4Off = fmt4
            segCount = (b.getShort(fmt4 + 6).toInt() and 0xFFFF) / 2
            segCount > 0
        } catch (_: Exception) {
            false
        }
    }

    private fun lookupGlyphId(ch: Char): Int {
        val b = buf ?: return 0
        val c = ch.code
        val endBase = cmapFmt4Off + 14
        val startBase = endBase + segCount * 2 + 2
        val deltaBase = startBase + segCount * 2
        val rangeBase = deltaBase + segCount * 2

        for (i in 0 until segCount) {
            val endCode = b.getShort(endBase + i * 2).toInt() and 0xFFFF
            if (c > endCode) continue
            val startCode = b.getShort(startBase + i * 2).toInt() and 0xFFFF
            if (c < startCode) return 0
            val delta = b.getShort(deltaBase + i * 2).toInt()
            val rangeOffPos = rangeBase + i * 2
            val rangeOff = b.getShort(rangeOffPos).toInt() and 0xFFFF
            return if (rangeOff == 0) {
                (c + delta) and 0xFFFF
            } else {
                val gidPos = rangeOffPos + rangeOff + (c - startCode) * 2
                val raw = b.getShort(gidPos).toInt() and 0xFFFF
                if (raw == 0) 0 else (raw + delta) and 0xFFFF
            }
        }
        return 0
    }

    private fun getGlyph(ch: Char): GlyphData? {
        if (glyphCache.containsKey(ch)) return glyphCache[ch]
        if (!valid) return null
        val b = buf ?: return null
        val data = try {
            val gid = lookupGlyphId(ch)
            if (gid == 0) return null
            val o1: Int
            val o2: Int
            if (indexToLocFormat == 0) {
                o1 = (b.getShort(locaOff + gid * 2).toInt() and 0xFFFF) * 2
                o2 = (b.getShort(locaOff + (gid + 1) * 2).toInt() and 0xFFFF) * 2
            } else {
                o1 = b.getInt(locaOff + gid * 4)
                o2 = b.getInt(locaOff + (gid + 1) * 4)
            }
            if (o1 >= o2) return null

            val p = glyfOff + o1
            val numContours = b.getShort(p).toInt()
            if (numContours <= 0) return null // skip composite glyphs

            val xMin = b.getShort(p + 2).toFloat()
            val yMin = b.getShort(p + 4).toFloat()
            val xMax = b.getShort(p + 6).toFloat()
            val yMax = b.getShort(p + 8).toFloat()

            val endPts = IntArray(numContours)
            for (i in 0 until numContours) {
                endPts[i] = b.getShort(p + 10 + i * 2).toInt() and 0xFFFF
            }
            val nPts = endPts.last() + 1
            val insLen = b.getShort(p + 10 + numContours * 2).toInt() and 0xFFFF
            var idx = p + 12 + numContours * 2 + insLen

            val flags = IntArray(nPts)
            var fi = 0
            while (fi < nPts) {
                val f = bytes!![idx++].toInt() and 0xFF
                flags[fi++] = f
                if ((f and 0x08) != 0) {
                    val rep = bytes[idx++].toInt() and 0xFF
                    for (r in 0 until rep) {
                        if (fi < nPts) flags[fi++] = f
                    }
                }
            }

            val xs = FloatArray(nPts)
            var cx = 0
            for (i in 0 until nPts) {
                val f = flags[i]
                if ((f and 0x02) != 0) {
                    val dx = bytes!![idx++].toInt() and 0xFF
                    cx += if ((f and 0x10) != 0) dx else -dx
                } else if ((f and 0x10) == 0) {
                    cx += b.getShort(idx).toInt()
                    idx += 2
                }
                xs[i] = cx.toFloat()
            }

            val ys = FloatArray(nPts)
            var cy = 0
            for (i in 0 until nPts) {
                val f = flags[i]
                if ((f and 0x04) != 0) {
                    val dy = bytes!![idx++].toInt() and 0xFF
                    cy += if ((f and 0x20) != 0) dy else -dy
                } else if ((f and 0x20) == 0) {
                    cy += b.getShort(idx).toInt()
                    idx += 2
                }
                ys[i] = cy.toFloat()
            }

            val contours = ArrayList<List<TtfPoint>>(numContours)
            var start = 0
            for (cIdx in 0 until numContours) {
                val end = endPts[cIdx]
                val pts = ArrayList<TtfPoint>(end - start + 1)
                for (k in start..end) {
                    pts.add(TtfPoint(xs[k], ys[k], (flags[k] and 0x01) != 0))
                }
                contours.add(pts)
                start = end + 1
            }

            GlyphData(contours, xMin, yMin, xMax, yMax)
        } catch (_: Exception) {
            null
        }
        glyphCache[ch] = data
        return data
    }

    private fun stemBandsFor(ch: Char): List<StemBand> = when (ch) {
        '0', '1' -> listOf(StemBand(240f, 1210f, 1.0f))
        '2' -> listOf(StemBand(160f, 1210f, 1.0f))
        '3', '5', '6', '8', '9' -> listOf(
            StemBand(220f, 595f, 0.50f),
            StemBand(875f, 1230f, 0.50f),
        )
        '4' -> listOf(
            StemBand(40f, 360f, 0.35f),
            StemBand(530f, 1300f, 0.65f),
        )
        '7' -> listOf(StemBand(40f, 1260f, 1.0f))
        else -> listOf(
            StemBand(200f, 600f, 0.50f),
            StemBand(840f, 1240f, 0.50f),
        )
    }

    /**
     * Piecewise-linear vertical stem remap: stretches/compresses ONLY inside straight
     * stem bands while translating everything outside them rigidly at 1:1 thickness.
     */
    private fun remapY(y: Float, bands: List<StemBand>, deltaH: Float): Float {
        var accShift = 0f
        for (band in bands) {
            val origLen = band.hi - band.lo
            val newLen = max(origLen * 0.14f, origLen + deltaH * band.weight)
            val dBand = newLen - origLen
            if (y < band.lo) {
                return y + accShift
            } else if (y <= band.hi) {
                val t = (y - band.lo) / origLen
                return band.lo + accShift + t * newLen
            } else {
                accShift += dBand
            }
        }
        return y + accShift
    }

    private fun appendContour(
        pts: List<TtfPoint>,
        out: Path,
        xShift: Float,
        mapY: (Float) -> Float,
    ) {
        val n = pts.size
        if (n < 2) return

        // Handle contours that start on an off-curve point
        val first = pts[0]
        val last = pts[n - 1]
        val startX: Float
        val startY: Float
        val startIdx: Int
        if (first.onCurve) {
            startX = first.x + xShift
            startY = -mapY(first.y)
            startIdx = 1
        } else if (last.onCurve) {
            startX = last.x + xShift
            startY = -mapY(last.y)
            startIdx = 0
        } else {
            startX = (first.x + last.x) * 0.5f + xShift
            startY = -mapY((first.y + last.y) * 0.5f)
            startIdx = 0
        }
        out.moveTo(startX, startY)

        var i = startIdx
        while (i < n) {
            val cur = pts[i]
            if (cur.onCurve) {
                out.lineTo(cur.x + xShift, -mapY(cur.y))
                i++
            } else {
                val next = pts[(i + 1) % n]
                val ctrlX = cur.x + xShift
                val ctrlY = -mapY(cur.y)
                if (next.onCurve) {
                    out.quadTo(ctrlX, ctrlY, next.x + xShift, -mapY(next.y))
                    i += 2
                } else {
                    val midX = (cur.x + next.x) * 0.5f + xShift
                    val midY = -mapY((cur.y + next.y) * 0.5f)
                    out.quadTo(ctrlX, ctrlY, midX, midY)
                    i++
                }
            }
        }
        out.close()
    }

    /**
     * Builds the morphed SFProTall vector path matching `targetAspectRatio` (width / height)
     * with strictly rigid horizontal arches, crossbars, and circular colon dots.
     * Returns false if any glyph is unavailable so caller can fall back to Paint.getTextPath.
     */
    fun buildMorphedPath(
        txt: String,
        targetAspectRatio: Float,
        tightKerning: Boolean,
        outPath: Path,
        outBounds: RectF,
    ): Boolean {
        if (!valid || txt.isEmpty() || targetAspectRatio <= 0.01f) return false

        val glyphs = ArrayList<GlyphData?>(txt.length)
        var totalW = 0f
        val normalGap = H0 * if (tightKerning) 0.044f else 0.075f
        val colonGap = H0 * if (tightKerning) 0.036f else 0.065f
        val spaceAdv = H0 * 0.14f

        for (i in txt.indices) {
            val ch = txt[i]
            if (ch == ' ') {
                glyphs.add(null)
                totalW += spaceAdv
                continue
            }
            val g = getGlyph(ch) ?: return false
            glyphs.add(g)
            totalW += (g.xMax - g.xMin)
            if (i + 1 < txt.length && txt[i + 1] != ' ') {
                totalW += if (ch == ':' || txt[i + 1] == ':') colonGap else normalGap
            }
        }
        if (totalW <= 1f) return false

        val targetH = (totalW / targetAspectRatio).coerceIn(820f, 2250f)
        val deltaH = targetH - H0

        outPath.reset()
        outPath.fillType = Path.FillType.WINDING

        var cursorX = 0f
        for (i in txt.indices) {
            val ch = txt[i]
            if (ch == ' ') {
                cursorX += spaceAdv
                continue
            }
            val g = glyphs[i] ?: continue
            val xShift = cursorX - g.xMin

            when (ch) {
                ':' -> {
                    // Keep both colon dots strictly circular (1:1 aspect), centered cleanly at 28% / 72%
                    val sorted = g.contours.sortedBy { c -> c.map { it.y }.average() }
                    sorted.forEachIndexed { cIdx, cPts ->
                        val minY = cPts.minOf { it.y }
                        val maxY = cPts.maxOf { it.y }
                        val cMid = (minY + maxY) * 0.5f
                        val desiredCenter = if (cIdx == 0) targetH * 0.28f else targetH * 0.72f
                        val dy = desiredCenter - cMid
                        appendContour(cPts, outPath, xShift) { y -> y + dy }
                    }
                }
                '.' -> {
                    // Keep decimal dot circular on baseline
                    g.contours.forEach { cPts ->
                        appendContour(cPts, outPath, xShift) { y -> y }
                    }
                }
                '-' -> {
                    val midY = (g.yMin + g.yMax) * 0.5f
                    val dy = targetH * 0.50f - midY
                    g.contours.forEach { cPts ->
                        appendContour(cPts, outPath, xShift) { y -> y + dy }
                    }
                }
                else -> {
                    val bands = stemBandsFor(ch)
                    g.contours.forEach { cPts ->
                        appendContour(cPts, outPath, xShift) { y -> remapY(y, bands, deltaH) }
                    }
                }
            }

            val nextCh = if (i + 1 < txt.length) txt[i + 1] else '\u0000'
            val gap = if (ch == ':' || nextCh == ':') colonGap else normalGap
            cursorX += (g.xMax - g.xMin) + gap
        }

        @Suppress("DEPRECATION")
        outPath.computeBounds(outBounds, true)
        return outBounds.width() > 0.5f && outBounds.height() > 0.5f
    }

    companion object {
        private const val H0 = 1461f

        fun buildFallbackPath(
            paint: Paint,
            txt: String,
            tightKerning: Boolean,
            outPath: Path,
            outBounds: RectF,
        ) {
            outPath.reset()
            if (txt.isEmpty()) {
                outBounds.setEmpty()
                return
            }
            if (tightKerning && txt.length > 1) {
                val chPaths = ArrayList<Path>(txt.length)
                val chBounds = ArrayList<RectF>(txt.length)
                var refTop = Float.MAX_VALUE
                var refBot = -Float.MAX_VALUE
                var maxGlyphH = 0f

                for (i in txt.indices) {
                    val ch = txt[i]
                    val p = Path()
                    val b = RectF()
                    if (ch != ' ') {
                        paint.getTextPath(txt, i, i + 1, 0f, 0f, p)
                        @Suppress("DEPRECATION")
                        p.computeBounds(b, true)
                        if (b.height() > maxGlyphH) maxGlyphH = b.height()
                        if (ch != ':' && ch != '.' && b.height() > 0.5f) {
                            if (b.top < refTop) refTop = b.top
                            if (b.bottom > refBot) refBot = b.bottom
                        }
                    }
                    chPaths.add(p)
                    chBounds.add(b)
                }

                val hasRef = refBot > refTop
                val refH = if (hasRef) (refBot - refTop) else maxGlyphH
                val normalGap = refH * 0.044f
                val colonGap = refH * 0.036f
                val spaceAdv = refH * 0.14f

                var cursorX = 0f
                for (i in txt.indices) {
                    val ch = txt[i]
                    if (ch == ' ') {
                        cursorX += spaceAdv
                        continue
                    }
                    val b = chBounds[i]
                    if (b.width() <= 0.1f && b.height() <= 0.1f) continue
                    val p = chPaths[i]
                    val dx = cursorX - b.left
                    val dy = if (ch == ':' && hasRef) ((refTop + refBot) * 0.5f) - b.centerY() else 0f
                    p.offset(dx, dy)
                    outPath.addPath(p)

                    val nextCh = if (i + 1 < txt.length) txt[i + 1] else '\u0000'
                    val gap = if (ch == ':' || nextCh == ':') colonGap else normalGap
                    cursorX += b.width() + gap
                }
            } else {
                paint.getTextPath(txt, 0, txt.length, 0f, 0f, outPath)
            }
            @Suppress("DEPRECATION")
            outPath.computeBounds(outBounds, true)
        }
    }
}
