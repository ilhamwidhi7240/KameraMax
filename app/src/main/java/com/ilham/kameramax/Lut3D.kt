package com.ilham.kameramax

import android.graphics.Bitmap
import java.io.InputStream
import kotlin.math.min

/** LUT 3D dari file .cube. Data urut R tercepat, lalu G, lalu B (format .cube). */
class Lut3D(private val size: Int, private val data: FloatArray) {

    private fun idx(r: Int, g: Int, b: Int): Int = ((b * size + g) * size + r) * 3

    /** Terapkan ke bitmap (harus mutable), interpolasi trilinear. */
    fun apply(bmp: Bitmap) {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w)
        val s = (size - 1).toFloat()
        val outC = FloatArray(3)
        for (y in 0 until h) {
            bmp.getPixels(px, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val c = px[x]
                val rf = ((c shr 16) and 255) / 255f * s
                val gf = ((c shr 8) and 255) / 255f * s
                val bf = (c and 255) / 255f * s
                val r0 = min(rf.toInt(), size - 2)
                val g0 = min(gf.toInt(), size - 2)
                val b0 = min(bf.toInt(), size - 2)
                val dr = rf - r0
                val dg = gf - g0
                val db = bf - b0
                for (ch in 0..2) {
                    val c000 = data[idx(r0, g0, b0) + ch]
                    val c100 = data[idx(r0 + 1, g0, b0) + ch]
                    val c010 = data[idx(r0, g0 + 1, b0) + ch]
                    val c110 = data[idx(r0 + 1, g0 + 1, b0) + ch]
                    val c001 = data[idx(r0, g0, b0 + 1) + ch]
                    val c101 = data[idx(r0 + 1, g0, b0 + 1) + ch]
                    val c011 = data[idx(r0, g0 + 1, b0 + 1) + ch]
                    val c111 = data[idx(r0 + 1, g0 + 1, b0 + 1) + ch]
                    val c00 = c000 * (1 - dr) + c100 * dr
                    val c10 = c010 * (1 - dr) + c110 * dr
                    val c01 = c001 * (1 - dr) + c101 * dr
                    val c11 = c011 * (1 - dr) + c111 * dr
                    val c0 = c00 * (1 - dg) + c10 * dg
                    val c1 = c01 * (1 - dg) + c11 * dg
                    outC[ch] = c0 * (1 - db) + c1 * db
                }
                val ro = (outC[0] * 255f + 0.5f).toInt().coerceIn(0, 255)
                val go = (outC[1] * 255f + 0.5f).toInt().coerceIn(0, 255)
                val bo = (outC[2] * 255f + 0.5f).toInt().coerceIn(0, 255)
                px[x] = (c and 0xFF000000.toInt()) or (ro shl 16) or (go shl 8) or bo
            }
            bmp.setPixels(px, 0, w, 0, y, w, 1)
        }
    }

    companion object {
        /** Baca .cube 3D. Mengembalikan null kalau formatnya tidak valid. */
        fun parseCube(input: InputStream): Lut3D? {
            var size = 0
            val vals = ArrayList<Float>()
            input.bufferedReader().useLines { lines ->
                for (raw in lines) {
                    val line = raw.trim()
                    if (line.isEmpty() || line.startsWith("#")) continue
                    if (line.startsWith("LUT_3D_SIZE")) {
                        size = line.split(Regex("\\s+"))[1].toInt()
                        continue
                    }
                    val first = line[0]
                    if (!(first.isDigit() || first == '-' || first == '.')) continue
                    val p = line.split(Regex("\\s+"))
                    if (p.size >= 3) {
                        vals.add(p[0].toFloat())
                        vals.add(p[1].toFloat())
                        vals.add(p[2].toFloat())
                    }
                }
            }
            if (size < 2 || vals.size != size * size * size * 3) return null
            return Lut3D(size, vals.toFloatArray())
        }
    }
}
