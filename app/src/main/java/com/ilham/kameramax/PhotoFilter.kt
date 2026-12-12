package com.ilham.kameramax

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayOutputStream

/**
 * Menerapkan filter (matriks warna atau LUT .cube) ke foto yang sudah tersimpan,
 * lalu menimpa file aslinya. Kalau gagal, foto asli tetap utuh.
 * Foto di atas ~13 MP diperkecil dulu supaya tidak kehabisan memori.
 */
object PhotoFilter {

    fun apply(ctx: Context, uri: Uri, matrix: ColorMatrix?, lut: Lut3D?): Boolean {
        if (matrix == null && lut == null) return false
        return try {
            val cr = ctx.contentResolver

            var orientation = ExifInterface.ORIENTATION_NORMAL
            cr.openInputStream(uri)?.use {
                orientation = ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )
            }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while ((bounds.outWidth / sample).toLong() * (bounds.outHeight / sample) > 13_000_000L) {
                sample *= 2
            }

            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inMutable = true
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val src = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: return false

            val filtered: Bitmap
            if (lut != null) {
                lut.apply(src)
                filtered = src
            } else {
                val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
                val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                paint.colorFilter = ColorMatrixColorFilter(matrix!!)
                Canvas(out).drawBitmap(src, 0f, 0f, paint)
                src.recycle()
                filtered = out
            }

            val deg = when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            val finalBmp = if (deg != 0f) {
                val m = Matrix()
                m.postRotate(deg)
                val r = Bitmap.createBitmap(filtered, 0, 0, filtered.width, filtered.height, m, true)
                filtered.recycle()
                r
            } else filtered

            val bos = ByteArrayOutputStream()
            finalBmp.compress(Bitmap.CompressFormat.JPEG, 95, bos)
            finalBmp.recycle()
            cr.openOutputStream(uri, "wt")?.use { it.write(bos.toByteArray()) }
            true
        } catch (e: Throwable) {
            false
        }
    }
}
