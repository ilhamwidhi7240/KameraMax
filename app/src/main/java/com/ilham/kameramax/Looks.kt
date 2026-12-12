package com.ilham.kameramax

import android.graphics.ColorMatrix

/** Preset warna berbasis matriks (sama untuk pratinjau dan hasil foto). */
object Looks {

    val names = listOf(
        "Asli", "Sinematik", "Hangat", "Dingin", "Hitam-putih", "Pudar", "Normalisasi Log"
    )

    private fun contrast(c: Float): ColorMatrix {
        val t = 127.5f * (1f - c)
        return ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, t,
                0f, c, 0f, 0f, t,
                0f, 0f, c, 0f, t,
                0f, 0f, 0f, 1f, 0f
            )
        )
    }

    private fun gain(
        r: Float, g: Float, b: Float,
        offR: Float = 0f, offG: Float = 0f, offB: Float = 0f
    ): ColorMatrix = ColorMatrix(
        floatArrayOf(
            r, 0f, 0f, 0f, offR * 255f,
            0f, g, 0f, 0f, offG * 255f,
            0f, 0f, b, 0f, offB * 255f,
            0f, 0f, 0f, 1f, 0f
        )
    )

    private fun build(sat: Float, c: Float, g: ColorMatrix? = null): ColorMatrix {
        val m = ColorMatrix()
        m.setSaturation(sat)
        m.postConcat(contrast(c))
        if (g != null) m.postConcat(g)
        return m
    }

    /** Indeks 0 = asli (tanpa filter). */
    fun matrix(index: Int): ColorMatrix? = when (index) {
        1 -> build(0.92f, 1.12f, gain(1.06f, 1.0f, 0.94f, -0.01f, 0.01f, 0.035f))
        2 -> build(1.05f, 1.03f, gain(1.07f, 1.01f, 0.90f))
        3 -> build(0.98f, 1.02f, gain(0.92f, 1.0f, 1.08f))
        4 -> build(0f, 1.12f)
        5 -> build(0.9f, 0.85f, gain(1f, 1f, 1f, 0.02f, 0.02f, 0.02f))
        6 -> build(1.25f, 1.45f)
        else -> null
    }
}
