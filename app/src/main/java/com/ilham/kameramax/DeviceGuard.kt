package com.ilham.kameramax

import android.os.Build

/** Membatasi app hanya untuk Tecno Camon 40 (kode model CM5). */
object DeviceGuard {

    private const val ALLOWED_CODE = "CM5"

    fun isAllowed(): Boolean {
        val maker = Build.MANUFACTURER.trim().uppercase()
        val brand = Build.BRAND.trim().uppercase()
        val okMaker = maker.contains("TECNO") || brand.contains("TECNO") || maker.contains("TRANSSION")
        val code = Build.MODEL.trim().uppercase().removePrefix("TECNO").trim()
        return okMaker && code == ALLOWED_CODE
    }
}
