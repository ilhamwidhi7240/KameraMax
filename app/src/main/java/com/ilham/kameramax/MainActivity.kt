package com.ilham.kameramax

import android.Manifest
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.hardware.camera2.CameraMetadata
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Size
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.OrientationEventListener
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.ilham.kameramax.databinding.ActivityMainBinding
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var cameraExecutor: ExecutorService
    private lateinit var orientationListener: OrientationEventListener
    private val main = Handler(Looper.getMainLooper())

    private var cameraProvider: ProcessCameraProvider? = null
    private var extensionsManager: ExtensionsManager? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var pro: ProCamera? = null

    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var videoMode = false
    private var flashMode = 0 // 0 mati, 1 auto, 2 nyala (di video: senter)
    private var timerSec = 0
    private var gridOn = false
    private var maxRes = true
    private var extIndex = 0
    private var availableExt: List<Int> = listOf(ExtensionMode.NONE)
    private var videoQualities: List<Quality> = emptyList()
    private var qIndex = 0
    private var evLower = 0

    private var countdownRunning = false
    private var countdownRunnable: Runnable? = null

    private var lastUri: Uri? = null
    private var lastIsVideo = false

    // zoom halus
    private var zoomAnim: ValueAnimator? = null
    private var zoomSmooth = true
    private var zoomDurSec = 5

    // panel: 0 tidak ada, 1 zoom, 2 pro, 3 filter
    private var activePanel = 0

    // pro
    private val wbModes = intArrayOf(
        CameraMetadata.CONTROL_AWB_MODE_AUTO,
        CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT,
        CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT,
        CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT,
        CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT
    )
    private val wbNames = arrayOf("AUTO", "CERAH", "MENDUNG", "PIJAR", "NEON")
    private var wbIndex = 0

    // filter
    private var currentLook = 0
    private var customLut: Lut3D? = null
    private var customName = ""

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { res ->
        if (res[Manifest.permission.CAMERA] == true) {
            startCamera()
        } else {
            toast("Izin kamera diperlukan")
            finish()
        }
    }

    private val cubeLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) loadCube(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!DeviceGuard.isAllowed()) {
            startActivity(Intent(this, BlockedActivity::class.java))
            finish()
            return
        }

        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        cameraExecutor = Executors.newSingleThreadExecutor()
        b.viewFinder.implementationMode = PreviewView.ImplementationMode.COMPATIBLE

        orientationListener = object : OrientationEventListener(this) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                val rot = when {
                    orientation >= 315 || orientation < 45 -> Surface.ROTATION_0
                    orientation in 225 until 315 -> Surface.ROTATION_90
                    orientation in 135 until 225 -> Surface.ROTATION_180
                    else -> Surface.ROTATION_270
                }
                imageCapture?.targetRotation = rot
                videoCapture?.targetRotation = rot
            }
        }

        applyPreviewRatio()
        setupGestures()
        setupButtons()
        setupZoomPanel()
        setupProPanel()
        buildFilterChips()
        updateModeUi()

        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            startCamera()
        } else {
            permLauncher.launch(
                arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            )
        }
    }

    override fun onStart() {
        super.onStart()
        if (::orientationListener.isInitialized) orientationListener.enable()
    }

    override fun onStop() {
        super.onStop()
        if (::orientationListener.isInitialized) orientationListener.disable()
        zoomAnim?.cancel()
        recording?.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::cameraExecutor.isInitialized) cameraExecutor.shutdown()
    }

    // ---------------------------------------------------------------- setup

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            cameraProvider = future.get()
            val provider = cameraProvider ?: return@addListener
            try {
                val extFuture = ExtensionsManager.getInstanceAsync(this, provider)
                extFuture.addListener({
                    try {
                        extensionsManager = extFuture.get()
                    } catch (e: Exception) {
                        extensionsManager = null
                    }
                    bindCamera()
                }, ContextCompat.getMainExecutor(this))
            } catch (e: Exception) {
                bindCamera()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun applyPreviewRatio() {
        val w = resources.displayMetrics.widthPixels
        val h = if (videoMode) w * 16 / 9 else w * 4 / 3
        val lp = b.previewContainer.layoutParams
        lp.height = h
        b.previewContainer.layoutParams = lp
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun seekListener(onChange: (Int) -> Unit): SeekBar.OnSeekBarChangeListener =
        object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) onChange(p)
            }

            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupGestures() {
        val scale = ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val cam = camera ?: return true
                    val z = cam.cameraInfo.zoomState.value ?: return true
                    zoomAnim?.cancel()
                    val newZoom = (z.zoomRatio * detector.scaleFactor)
                        .coerceIn(z.minZoomRatio, z.maxZoomRatio)
                    cam.cameraControl.setZoomRatio(newZoom)
                    return true
                }
            })
        val tap = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapUp(e: MotionEvent): Boolean {
                    focusAt(e.x, e.y)
                    return true
                }
            })
        b.viewFinder.setOnTouchListener { _, e ->
            scale.onTouchEvent(e)
            if (!scale.isInProgress) tap.onTouchEvent(e)
            true
        }
    }

    private fun setupButtons() {
        b.btnFlash.setOnClickListener {
            flashMode = if (videoMode) (if (flashMode == 2) 0 else 2) else (flashMode + 1) % 3
            applyFlash()
        }
        b.btnTimer.setOnClickListener {
            timerSec = when (timerSec) {
                0 -> 3
                3 -> 10
                else -> 0
            }
            updateTopLabels()
        }
        b.btnGrid.setOnClickListener {
            gridOn = !gridOn
            b.gridView.visibility = if (gridOn) View.VISIBLE else View.GONE
            updateTopLabels()
        }
        b.btnExt.setOnClickListener {
            if (availableExt.size > 1) {
                extIndex = (extIndex + 1) % availableExt.size
                bindCamera()
            }
        }
        b.btnOpt.setOnClickListener {
            if (videoMode) {
                if (videoQualities.size > 1) {
                    qIndex = (qIndex + 1) % videoQualities.size
                    bindCamera()
                }
            } else {
                maxRes = !maxRes
                bindCamera()
            }
        }
        b.modePhoto.setOnClickListener { setMode(false) }
        b.modeVideo.setOnClickListener { setMode(true) }
        b.btnSwitch.setOnClickListener {
            if (recording != null) return@setOnClickListener
            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
                CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
            extIndex = 0
            flashMode = 0
            bindCamera()
        }
        b.thumb.setOnClickListener { openLast() }
        b.shutter.setOnClickListener { onShutter() }

        b.btnToolZoom.setOnClickListener { showPanel(1) }
        b.btnToolPro.setOnClickListener { showPanel(2) }
        b.btnToolFilter.setOnClickListener { showPanel(3) }

        b.exposureSeek.setOnSeekBarChangeListener(seekListener { p ->
            camera?.cameraControl?.setExposureCompensationIndex(p + evLower)
        })
    }

    private fun showPanel(which: Int) {
        activePanel = if (activePanel == which) 0 else which
        b.zoomPanel.visibility = if (activePanel == 1) View.VISIBLE else View.GONE
        b.proPanel.visibility = if (activePanel == 2) View.VISIBLE else View.GONE
        b.filterScroll.visibility = if (activePanel == 3) View.VISIBLE else View.GONE
        b.btnToolZoom.setBackgroundResource(if (activePanel == 1) R.drawable.glass_active else 0)
        b.btnToolPro.setBackgroundResource(if (activePanel == 2) R.drawable.glass_active else 0)
        b.btnToolFilter.setBackgroundResource(if (activePanel == 3) R.drawable.glass_active else 0)
        if (activePanel == 3 && videoMode) {
            toast("Filter dan LUT baru berlaku untuk foto (video menyusul)")
        }
    }

    // ---------------------------------------------------------------- camera

    private fun bindCamera() {
        val provider = cameraProvider ?: return
        val base = CameraSelector.Builder().requireLensFacing(lensFacing).build()
        if (!provider.hasCamera(base)) {
            toast("Kamera tidak ditemukan")
            return
        }

        zoomAnim?.cancel()
        camera?.cameraInfo?.zoomState?.removeObservers(this)
        provider.unbindAll()

        val mgr = extensionsManager
        availableExt = listOf(
            ExtensionMode.NONE,
            ExtensionMode.HDR,
            ExtensionMode.NIGHT,
            ExtensionMode.FACE_RETOUCH,
            ExtensionMode.BOKEH
        ).filter { it == ExtensionMode.NONE || (mgr != null && mgr.isExtensionAvailable(base, it)) }
        if (extIndex >= availableExt.size) extIndex = 0
        val extMode = availableExt[extIndex]

        val ratio = if (videoMode)
            AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
        else
            AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
        val previewRes = ResolutionSelector.Builder().setAspectRatioStrategy(ratio).build()
        val preview = Preview.Builder()
            .setResolutionSelector(previewRes)
            .build()
            .also { it.setSurfaceProvider(b.viewFinder.surfaceProvider) }

        try {
            if (!videoMode) {
                val selector = if (extMode != ExtensionMode.NONE && mgr != null)
                    mgr.getExtensionEnabledCameraSelector(base, extMode) else base

                val icBuilder = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                if (extMode == ExtensionMode.NONE) {
                    val strategy = if (maxRes)
                        ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY
                    else
                        ResolutionStrategy(
                            Size(4000, 3000),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                        )
                    icBuilder.setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                            .setResolutionStrategy(strategy)
                            .build()
                    )
                }
                val ic = icBuilder.build()
                imageCapture = ic
                videoCapture = null
                camera = provider.bindToLifecycle(this, selector, preview, ic)
            } else {
                val infos = base.filter(provider.availableCameraInfos)
                val supported = if (infos.isNotEmpty())
                    QualitySelector.getSupportedQualities(infos[0]) else emptyList()
                videoQualities = listOf(Quality.UHD, Quality.FHD, Quality.HD)
                    .filter { supported.contains(it) }
                if (qIndex >= videoQualities.size) qIndex = 0

                val qSel = if (videoQualities.isEmpty())
                    QualitySelector.from(Quality.HIGHEST)
                else
                    QualitySelector.from(
                        videoQualities[qIndex],
                        FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                    )
                val recorder = Recorder.Builder().setQualitySelector(qSel).build()
                val vc = VideoCapture.withOutput(recorder)
                videoCapture = vc
                imageCapture = null
                camera = provider.bindToLifecycle(this, base, preview, vc)
            }
        } catch (e: Exception) {
            if (extIndex != 0) {
                extIndex = 0
                bindCamera()
            } else {
                camera = null
                toast("Gagal membuka kamera: ${e.message}")
            }
            return
        }
        onCameraBound()
    }

    private fun onCameraBound() {
        val cam = camera ?: return
        cam.cameraInfo.zoomState.observe(this) { z ->
            b.zoomLabel.text = String.format(Locale.US, "%.1fx", z.zoomRatio)
        }
        val ev = cam.cameraInfo.exposureState
        if (ev.isExposureCompensationSupported) {
            val r = ev.exposureCompensationRange
            evLower = r.lower
            b.exposureSeek.max = r.upper - r.lower
            b.exposureSeek.progress = -r.lower
            b.exposureRow.visibility = View.VISIBLE
        } else {
            b.exposureRow.visibility = View.GONE
        }
        b.btnFlash.visibility = if (cam.cameraInfo.hasFlashUnit()) View.VISIBLE else View.INVISIBLE

        pro = try {
            ProCamera(cam)
        } catch (e: Exception) {
            null
        }
        wbIndex = 0

        applyFlash()
        updateModeUi()
        refreshProUi()
        updateZoomTargetLabel()
    }

    private fun focusAt(x: Float, y: Float) {
        val cam = camera ?: return
        if (pro?.manualFocus == true) return
        val point = b.viewFinder.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(point)
            .setAutoCancelDuration(4, TimeUnit.SECONDS)
            .build()
        cam.cameraControl.startFocusAndMetering(action)

        val half = resources.displayMetrics.density * 32f
        b.focusRing.translationX = x - half
        b.focusRing.translationY = y - half
        b.focusRing.animate().cancel()
        b.focusRing.alpha = 1f
        b.focusRing.visibility = View.VISIBLE
        b.focusRing.animate().alpha(0f).setStartDelay(900).setDuration(300).start()
    }

    private fun applyFlash() {
        val labels = arrayOf("⚡", "⚡A", "⚡")
        b.btnFlash.text = labels[flashMode]
        b.btnFlash.alpha = if (flashMode == 0) 0.55f else 1f
        b.btnFlash.setTextColor(
            if (flashMode == 0) Color.WHITE else ContextCompat.getColor(this, R.color.accent)
        )
        if (videoMode) {
            camera?.cameraControl?.enableTorch(flashMode == 2)
        } else {
            imageCapture?.flashMode = when (flashMode) {
                1 -> ImageCapture.FLASH_MODE_AUTO
                2 -> ImageCapture.FLASH_MODE_ON
                else -> ImageCapture.FLASH_MODE_OFF
            }
        }
    }

    // ---------------------------------------------------------------- zoom halus

    private fun setupZoomPanel() {
        b.zoomTargetSeek.setOnSeekBarChangeListener(seekListener { updateZoomTargetLabel() })
        b.zoomDurSeek.setOnSeekBarChangeListener(seekListener { p ->
            zoomDurSec = p + 1
            b.zoomDurValue.text = "${zoomDurSec}s"
        })
        b.btnCurve.setOnClickListener {
            zoomSmooth = !zoomSmooth
            b.btnCurve.text = if (zoomSmooth) "KURVA: HALUS" else "KURVA: LINEAR"
        }
        b.btnZoomGo.setOnClickListener {
            if (zoomAnim?.isRunning == true) {
                zoomAnim?.cancel()
            } else {
                runZoom(zoomTargetValue())
            }
        }
        b.btnZoomBack.setOnClickListener {
            val mn = camera?.cameraInfo?.zoomState?.value?.minZoomRatio ?: 1f
            runZoom(mn)
        }
        b.zoomDurSeek.progress = zoomDurSec - 1
        b.zoomDurValue.text = "${zoomDurSec}s"
    }

    private fun zoomTargetValue(): Float {
        val z = camera?.cameraInfo?.zoomState?.value
        val mn = z?.minZoomRatio ?: 1f
        val mx = z?.maxZoomRatio ?: 8f
        return mn + (mx - mn) * b.zoomTargetSeek.progress / 100f
    }

    private fun updateZoomTargetLabel() {
        b.zoomTargetValue.text = String.format(Locale.US, "%.1fx", zoomTargetValue())
    }

    /** Zoom otomatis dari zoom sekarang ke [to], kecepatan visual konstan (interpolasi log). */
    private fun runZoom(to: Float) {
        val cam = camera ?: return
        val st = cam.cameraInfo.zoomState.value ?: return
        zoomAnim?.cancel()
        val from = st.zoomRatio
        val target = to.coerceIn(st.minZoomRatio, st.maxZoomRatio)
        if (abs(target - from) < 0.01f) return

        val anim = ValueAnimator.ofFloat(0f, 1f)
        anim.duration = zoomDurSec * 1000L
        anim.interpolator = if (zoomSmooth) AccelerateDecelerateInterpolator() else LinearInterpolator()
        anim.addUpdateListener { a ->
            val f = a.animatedValue as Float
            val z = from * (target / from).toDouble().pow(f.toDouble()).toFloat()
            camera?.cameraControl?.setZoomRatio(z)
        }
        anim.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                b.btnZoomGo.text = "▶ MULAI"
            }
        })
        zoomAnim = anim
        anim.start()
        b.btnZoomGo.text = "⏹ STOP"
    }

    // ---------------------------------------------------------------- mode Pro

    private fun isoFromProgress(p: Int): Int {
        val r = pro?.isoRange ?: return 400
        val lo = max(r.lower, 1).toDouble()
        val hi = max(lo, min(r.upper, 3200).toDouble())
        return exp(ln(lo) + (ln(hi) - ln(lo)) * p / 100.0).roundToInt().coerceIn(r.lower, r.upper)
    }

    private fun expFromProgress(p: Int): Long {
        val r = pro?.expRange ?: return 16_666_666L
        val lo = max(r.lower, 125_000L).toDouble()
        val hi = max(lo, min(r.upper, 250_000_000L).toDouble())
        return exp(ln(lo) + (ln(hi) - ln(lo)) * p / 100.0).toLong()
    }

    private fun expLabel(ns: Long): String {
        val s = ns / 1e9
        return if (s >= 0.5) String.format(Locale.US, "%.1fs", s) else "1/${(1.0 / s).roundToInt()}"
    }

    private fun updateProLabels() {
        b.isoLabel.text = "ISO ${isoFromProgress(b.isoSeek.progress)}"
        b.shutterLabel.text = expLabel(expFromProgress(b.shutterSeek.progress))
        val mf = pro?.minFocus ?: 0f
        val d = b.focusSeek.progress / 100f * mf
        b.focusLabel.text = if (b.focusSeek.progress == 0 || d <= 0f) "∞"
        else "${(100f / d).roundToInt()} cm"
    }

    private fun refreshProUi() {
        val p = pro
        b.btnProExp.text = if (p?.manualExp == true) "EXP: MANUAL" else "EXP: AUTO"
        b.btnProFocus.text = if (p?.manualFocus == true) "AF: MANUAL" else "AF: AUTO"
        b.btnProWb.text = "WB: ${wbNames[wbIndex]}"
        b.btnProProfile.text = if (p?.flat == true) "PROFIL: DATAR" else "PROFIL: STD"
        val expA = if (p?.manualExp == true) 1f else 0.4f
        b.isoSeek.alpha = expA
        b.shutterSeek.alpha = expA
        b.focusSeek.alpha = if (p?.manualFocus == true) 1f else 0.4f
        updateProLabels()
    }

    private fun setupProPanel() {
        b.isoSeek.setOnSeekBarChangeListener(seekListener {
            val p = pro
            if (p != null && p.manualExp) {
                p.iso = isoFromProgress(b.isoSeek.progress)
                p.apply()
            }
            updateProLabels()
        })
        b.shutterSeek.setOnSeekBarChangeListener(seekListener {
            val p = pro
            if (p != null && p.manualExp) {
                p.expNs = expFromProgress(b.shutterSeek.progress)
                p.apply()
            }
            updateProLabels()
        })
        b.focusSeek.setOnSeekBarChangeListener(seekListener {
            val p = pro
            if (p != null && p.manualFocus) {
                p.focusDiopter = b.focusSeek.progress / 100f * p.minFocus
                p.apply()
            }
            updateProLabels()
        })

        b.btnProExp.setOnClickListener {
            val p = pro
            if (p == null || !p.supportsManualExposure) {
                toast("Eksposur manual tidak didukung kamera ini")
                return@setOnClickListener
            }
            p.manualExp = !p.manualExp
            if (p.manualExp) {
                p.iso = isoFromProgress(b.isoSeek.progress)
                p.expNs = expFromProgress(b.shutterSeek.progress)
            }
            p.apply()
            refreshProUi()
        }
        b.btnProFocus.setOnClickListener {
            val p = pro
            if (p == null || !p.supportsManualFocus) {
                toast("Fokus manual tidak didukung kamera ini")
                return@setOnClickListener
            }
            p.manualFocus = !p.manualFocus
            if (p.manualFocus) p.focusDiopter = b.focusSeek.progress / 100f * p.minFocus
            p.apply()
            refreshProUi()
        }
        b.btnProWb.setOnClickListener {
            val p = pro
            if (p == null) {
                toast("Kamera belum siap")
                return@setOnClickListener
            }
            wbIndex = (wbIndex + 1) % wbModes.size
            p.awb = wbModes[wbIndex]
            p.apply()
            refreshProUi()
        }
        b.btnProProfile.setOnClickListener {
            val p = pro
            if (p == null || !p.supportsFlat) {
                toast("Profil datar tidak didukung kamera HP ini")
                return@setOnClickListener
            }
            p.flat = !p.flat
            p.apply()
            refreshProUi()
        }
        updateProLabels()
    }

    // ---------------------------------------------------------------- filter dan LUT

    private fun currentMatrix(): ColorMatrix? =
        if (currentLook in 1 until Looks.names.size) Looks.matrix(currentLook) else null

    private fun applyPreviewFilter() {
        val cm = if (videoMode) null else currentMatrix()
        if (cm == null) {
            b.viewFinder.setLayerType(View.LAYER_TYPE_NONE, null)
        } else {
            val paint = Paint()
            paint.colorFilter = ColorMatrixColorFilter(cm)
            b.viewFinder.setLayerType(View.LAYER_TYPE_HARDWARE, paint)
        }
    }

    private fun buildFilterChips() {
        val on = ContextCompat.getColor(this, R.color.accent)
        val customIdx = Looks.names.size
        val names = Looks.names + listOf(
            if (customLut != null) "LUT: $customName" else "📂 LUT .cube"
        )
        b.filterList.removeAllViews()
        names.forEachIndexed { i, n ->
            val tv = TextView(this)
            tv.text = n
            tv.textSize = 13f
            tv.setTextColor(if (i == currentLook) on else Color.WHITE)
            tv.setPadding(dp(14), dp(9), dp(14), dp(9))
            tv.setBackgroundResource(if (i == currentLook) R.drawable.glass_active else 0)
            tv.setOnClickListener { onFilterChip(i) }
            if (i == customIdx) {
                tv.setOnLongClickListener {
                    cubeLauncher.launch(arrayOf("*/*"))
                    true
                }
            }
            b.filterList.addView(tv)
        }
    }

    private fun onFilterChip(i: Int) {
        val customIdx = Looks.names.size
        if (i == customIdx && customLut == null) {
            cubeLauncher.launch(arrayOf("*/*"))
            return
        }
        currentLook = i
        applyPreviewFilter()
        buildFilterChips()
        if (i == customIdx) toast("LUT custom diterapkan ke hasil foto (tanpa pratinjau)")
    }

    private fun loadCube(uri: Uri) {
        cameraExecutor.execute {
            val lut = try {
                contentResolver.openInputStream(uri)?.use { Lut3D.parseCube(it) }
            } catch (e: Exception) {
                null
            }
            val name = try {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
            } catch (e: Exception) {
                null
            } ?: "custom"
            runOnUiThread {
                if (lut == null) {
                    toast("File LUT tidak valid (butuh .cube 3D)")
                } else {
                    customLut = lut
                    customName = name.removeSuffix(".cube").take(14)
                    currentLook = Looks.names.size
                    applyPreviewFilter()
                    buildFilterChips()
                    toast("LUT dimuat, diterapkan ke hasil foto")
                }
            }
        }
    }

    // ---------------------------------------------------------------- UI

    private fun setMode(video: Boolean) {
        if (recording != null || countdownRunning) return
        if (videoMode == video) return
        videoMode = video
        flashMode = 0
        extIndex = 0
        applyPreviewRatio()
        applyPreviewFilter()
        updateModeUi()
        bindCamera()
    }

    private fun qLabel(q: Quality): String = when (q) {
        Quality.UHD -> "4K"
        Quality.FHD -> "FHD"
        Quality.HD -> "HD"
        else -> "SD"
    }

    private fun updateTopLabels() {
        val accent = ContextCompat.getColor(this, R.color.accent)
        b.btnTimer.text = if (timerSec == 0) "⏱" else "⏱${timerSec}"
        b.btnTimer.alpha = if (timerSec == 0) 0.55f else 1f
        b.btnTimer.setTextColor(if (timerSec == 0) Color.WHITE else accent)
        b.btnGrid.alpha = if (gridOn) 1f else 0.55f
        b.btnGrid.setTextColor(if (gridOn) accent else Color.WHITE)
        val ext = availableExt.getOrNull(extIndex)
        b.btnExt.text = when (ext) {
            ExtensionMode.HDR -> "HDR"
            ExtensionMode.NIGHT -> "🌙"
            ExtensionMode.FACE_RETOUCH -> "🙂"
            ExtensionMode.BOKEH -> "🌀"
            else -> "✨"
        }
        val extOn = ext != null && ext != ExtensionMode.NONE
        b.btnExt.alpha = if (extOn) 1f else 0.55f
        b.btnExt.setTextColor(if (extOn) accent else Color.WHITE)
        b.btnOpt.text = if (videoMode) {
            videoQualities.getOrNull(qIndex)?.let { qLabel(it) } ?: "AUTO"
        } else {
            if (maxRes) "MAX" else "STD"
        }
    }

    private fun updateModeUi() {
        val on = ContextCompat.getColor(this, R.color.accent)
        b.modePhoto.setBackgroundResource(if (!videoMode) R.drawable.glass_active else 0)
        b.modeVideo.setBackgroundResource(if (videoMode) R.drawable.glass_active else 0)
        b.modePhoto.alpha = if (!videoMode) 1f else 0.6f
        b.modeVideo.alpha = if (videoMode) 1f else 0.6f
        b.btnExt.visibility =
            if (!videoMode && availableExt.size > 1) View.VISIBLE else View.INVISIBLE
        if (recording == null) {
            b.shutter.setBackgroundResource(
                if (videoMode) R.drawable.shutter_video else R.drawable.shutter_photo
            )
        }
        updateTopLabels()
    }

    private fun setRecordingUi(on: Boolean) {
        b.recTimer.visibility = if (on) View.VISIBLE else View.GONE
        if (on) b.recTimer.text = "● 00:00"
        b.shutter.setBackgroundResource(
            if (on) R.drawable.shutter_rec
            else if (videoMode) R.drawable.shutter_video else R.drawable.shutter_photo
        )
        b.btnSwitch.alpha = if (on) 0.3f else 1f
        if (on) {
            b.modePhoto.alpha = 0.3f
            b.modeVideo.alpha = 0.3f
        } else {
            updateModeUi()
        }
    }

    // ---------------------------------------------------------------- capture

    private fun onShutter() {
        if (countdownRunning) {
            countdownRunnable?.let { main.removeCallbacks(it) }
            countdownRunning = false
            b.countdown.visibility = View.GONE
            return
        }
        if (videoMode && recording != null) {
            recording?.stop()
            return
        }
        val action: () -> Unit = { if (videoMode) startRecording() else takePhoto() }
        if (timerSec > 0) startCountdown(timerSec, action) else action()
    }

    private fun startCountdown(sec: Int, done: () -> Unit) {
        countdownRunning = true
        b.countdown.visibility = View.VISIBLE
        var left = sec
        val tick = object : Runnable {
            override fun run() {
                if (left > 0) {
                    b.countdown.text = left.toString()
                    left--
                    main.postDelayed(this, 1000)
                } else {
                    b.countdown.visibility = View.GONE
                    countdownRunning = false
                    done()
                }
            }
        }
        countdownRunnable = tick
        main.post(tick)
    }

    private fun stamp(): String =
        "KMX_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())

    private fun takePhoto() {
        val ic = imageCapture ?: return
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, stamp())
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/KameraMax")
        }
        val opts = ImageCapture.OutputFileOptions.Builder(
            contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv
        ).build()

        b.viewFinder.animate().alpha(0.3f).setDuration(60).withEndAction {
            b.viewFinder.animate().alpha(1f).setDuration(120).start()
        }.start()

        ic.takePicture(
            opts,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                    val uri = r.savedUri ?: return
                    val res = ic.resolutionInfo?.resolution
                    val info = if (res != null) " (${res.width}×${res.height})" else ""
                    val cm = currentMatrix()
                    val lut = if (currentLook == Looks.names.size) customLut else null
                    if (cm != null || lut != null) {
                        toast("Foto tersimpan, menerapkan filter…")
                        cameraExecutor.execute {
                            val ok = PhotoFilter.apply(this@MainActivity, uri, cm, lut)
                            runOnUiThread {
                                toast(if (ok) "Filter diterapkan" else "Filter gagal, foto asli dipertahankan")
                                updateThumb(uri, false)
                            }
                        }
                    } else {
                        toast("Foto tersimpan$info")
                        updateThumb(uri, false)
                    }
                }

                override fun onError(e: ImageCaptureException) {
                    toast("Gagal menyimpan foto: ${e.message}")
                }
            })
    }

    @SuppressLint("MissingPermission")
    private fun startRecording() {
        val vc = videoCapture ?: return
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, stamp())
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/KameraMax")
        }
        val opts = MediaStoreOutputOptions.Builder(
            contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(cv).build()

        var pending = vc.output.prepareRecording(this, opts)
        val audioOk = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (audioOk) pending = pending.withAudioEnabled()

        recording = pending.start(ContextCompat.getMainExecutor(this)) { ev ->
            when (ev) {
                is VideoRecordEvent.Start -> setRecordingUi(true)
                is VideoRecordEvent.Status -> {
                    val s = ev.recordingStats.recordedDurationNanos / 1_000_000_000L
                    b.recTimer.text = String.format(Locale.US, "● %02d:%02d", s / 60, s % 60)
                }
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    setRecordingUi(false)
                    if (!ev.hasError()) {
                        toast("Video tersimpan")
                        updateThumb(ev.outputResults.outputUri, true)
                    } else {
                        toast("Rekaman gagal (kode ${ev.error})")
                    }
                }
                else -> {}
            }
        }
    }

    // ---------------------------------------------------------------- galeri

    private fun updateThumb(uri: Uri, video: Boolean) {
        lastUri = uri
        lastIsVideo = video
        cameraExecutor.execute {
            val bmp = try {
                contentResolver.loadThumbnail(uri, Size(256, 256), null)
            } catch (e: Exception) {
                null
            }
            runOnUiThread { if (bmp != null) b.thumb.setImageBitmap(bmp) }
        }
    }

    private fun openLast() {
        val uri = lastUri
        try {
            if (uri != null) {
                startActivity(
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, if (lastIsVideo) "video/*" else "image/*")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                )
            } else {
                startActivity(Intent(Intent.ACTION_VIEW, MediaStore.Images.Media.EXTERNAL_CONTENT_URI))
            }
        } catch (e: Exception) {
            toast("Tidak ada aplikasi galeri")
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
