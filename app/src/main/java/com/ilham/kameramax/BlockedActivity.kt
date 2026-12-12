package com.ilham.kameramax

import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** Layar yang muncul kalau app dibuka di HP selain Tecno Camon 40. */
class BlockedActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tv = TextView(this).apply {
            text = "KameraMax ini khusus Tecno Camon 40 (CM5).\n\n" +
                "Perangkat terdeteksi:\n${Build.MANUFACTURER} ${Build.MODEL}"
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            setBackgroundColor(Color.BLACK)
        }
        setContentView(tv)
    }
}
