package com.ilham.kameramax

import android.annotation.SuppressLint
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.TonemapCurve
import android.util.Range
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.core.Camera
import kotlin.math.ln

/**
 * Kontrol manual (ISO, rana, fokus, white balance, profil datar) lewat Camera2 interop.
 * Dukungan tergantung kamera HP; yang tidak didukung ditandai lewat properti supports*.
 */
@SuppressLint("UnsafeOptInUsageError")
class ProCamera(private val camera: Camera) {

    private val info = Camera2CameraInfo.from(camera.cameraInfo)

    val isoRange: Range<Int>? =
        info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
    val expRange: Range<Long>? =
        info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
    val minFocus: Float =
        info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
    private val toneModes: IntArray? =
        info.getCameraCharacteristic(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES)

    val supportsManualExposure: Boolean get() = isoRange != null && expRange != null
    val supportsManualFocus: Boolean get() = minFocus > 0f
    val supportsFlat: Boolean
        get() = toneModes?.contains(CameraMetadata.TONEMAP_MODE_CONTRAST_CURVE) == true

    var manualExp = false
    var iso = 400
    var expNs = 16_666_666L
    var manualFocus = false
    var focusDiopter = 0f
    var awb = CameraMetadata.CONTROL_AWB_MODE_AUTO
    var flat = false

    fun apply() {
        try {
            val ctl = Camera2CameraControl.from(camera.cameraControl)
            val b = CaptureRequestOptions.Builder()
            var any = false
            if (manualExp) {
                any = true
                b.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF
                )
                b.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso)
                b.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, expNs)
            }
            if (manualFocus) {
                any = true
                b.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF
                )
                b.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, focusDiopter)
            }
            if (awb != CameraMetadata.CONTROL_AWB_MODE_AUTO) {
                any = true
                b.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, awb)
            }
            if (flat) {
                any = true
                b.setCaptureRequestOption(
                    CaptureRequest.TONEMAP_MODE, CameraMetadata.TONEMAP_MODE_CONTRAST_CURVE
                )
                b.setCaptureRequestOption(CaptureRequest.TONEMAP_CURVE, flatCurve())
            }
            if (any) ctl.setCaptureRequestOptions(b.build()) else ctl.clearCaptureRequestOptions()
        } catch (e: Exception) {
            // kamera sedang tidak aktif; abaikan
        }
    }

    /** Kurva mirip log: angkat bayangan, tekan highlight, supaya hasil datar untuk grading. */
    private fun flatCurve(): TonemapCurve {
        val n = 33
        val k = 14.0
        val pts = FloatArray(n * 2)
        for (i in 0 until n) {
            val x = i / (n - 1f)
            val y = (ln(1.0 + k * x) / ln(1.0 + k)).toFloat()
            pts[2 * i] = x
            pts[2 * i + 1] = y
        }
        return TonemapCurve(pts, pts, pts)
    }
}
