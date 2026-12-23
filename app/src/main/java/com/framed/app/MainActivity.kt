package com.framed.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.os.Bundle
import android.util.Size
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var overlayView: OverlayView
    private lateinit var effectsView: EffectsOverlayView
    private lateinit var scoreBadge: TextView
    private lateinit var statusText: TextView
    private lateinit var horizonText: TextView
    private lateinit var zoomText: TextView
    private lateinit var lookText: TextView
    private lateinit var markButton: TextView
    private lateinit var looksPanel: LinearLayout
    private lateinit var grainSeek: SeekBar
    private lateinit var halationSeek: SeekBar
    private lateinit var leakSeek: SeekBar
    private lateinit var grainLabel: TextView
    private lateinit var halationLabel: TextView
    private lateinit var leakLabel: TextView

    private var camera: Camera? = null
    private lateinit var cameraExecutor: ExecutorService
    private val lastAnalyzed = AtomicLong(0L)

    // smoothing
    private var smoothedScore = 0f
    private var smoothedZoom = 1f
    private var smoothedHorizon = 0.5f
    private var smoothedTilt = 0f
    private var hasMetrics = false
    private var lastEv: Int = Int.MIN_VALUE

    // state
    private var marked = false
    private var markedFrame: FrameRect? = null
    private var selectedLook: String = "Natural"
    private var autoLook: String = "Natural"
    private var lastSuggestedZoom = 1f
    private var lastMoveInstruction = "Apunta a algo. Encuentro el encuadre."

    private val requestPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera() else {
                Toast.makeText(this, getString(R.string.permission_camera), Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        previewView = findViewById(R.id.previewView)
        overlayView = findViewById(R.id.overlayView)
        effectsView = findViewById(R.id.effectsView)
        scoreBadge = findViewById(R.id.scoreBadge)
        statusText = findViewById(R.id.statusText)
        horizonText = findViewById(R.id.horizonText)
        zoomText = findViewById(R.id.zoomText)
        lookText = findViewById(R.id.lookText)
        markButton = findViewById(R.id.markButton)
        looksPanel = findViewById(R.id.looksPanel)
        grainSeek = findViewById(R.id.grainSeek)
        halationSeek = findViewById(R.id.halationSeek)
        leakSeek = findViewById(R.id.leakSeek)
        grainLabel = findViewById(R.id.grainLabel)
        halationLabel = findViewById(R.id.halationLabel)
        leakLabel = findViewById(R.id.leakLabel)

        previewView.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        cameraExecutor = Executors.newSingleThreadExecutor()

        setupTapToFocus()
        setupMarkButton()
        setupLooks()
        setupEffects()

        if (hasCameraPermission()) startCamera()
        else requestPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun setupTapToFocus() {
        previewView.setOnTouchListener { view, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                val cam = camera ?: return@setOnTouchListener true
                val factory = previewView.meteringPointFactory
                val point = factory.createPoint(event.x, event.y)
                val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                    .setAutoCancelDuration(3, TimeUnit.SECONDS)
                    .build()
                try { cam.cameraControl.startFocusAndMetering(action) } catch (_: Exception) {}
                view.performClick()
            }
            true
        }
    }

    private fun setupMarkButton() {
        markButton.setOnClickListener {
            marked = !marked
            overlayView.marked = marked
            if (marked) {
                // Lock the current suggested frame as "the shot"
                markedFrame = overlayView.frameRectNorm
                looksPanel.visibility = View.VISIBLE
                markButton.text = "✕"
                statusText.text = lastMoveInstruction
                // apply currently selected look as the chosen one
                applyLook(selectedLook)
                lookText.text = "Look: $selectedLook (elegido)"
            } else {
                markedFrame = null
                looksPanel.visibility = View.GONE
                markButton.text = "✦"
                statusText.text = "Apunta a algo. Encuentro el encuadre."
                // revert to auto look
                selectedLook = autoLook
                applyLook(autoLook)
                lookText.text = "Look: $autoLook (auto)"
            }
        }
    }

    private fun setupLooks() {
        val map = listOf(
            R.id.lookNatural to "Natural",
            R.id.lookFilm to "Film",
            R.id.lookVivid to "Vivid",
            R.id.lookDrama to "Drama",
            R.id.lookSoft to "Soft",
            R.id.lookNight to "Night"
        )
        fun refreshChips() {
            for ((id, name) in map) {
                val tv = findViewById<TextView>(id)
                tv.setBackgroundResource(if (name == selectedLook) R.drawable.look_chip_bg_selected else R.drawable.look_chip_bg)
            }
        }
        for ((id, name) in map) {
            findViewById<TextView>(id).setOnClickListener {
                selectedLook = name
                applyLook(name)
                lookText.text = "Look: $name (elegido)"
                refreshChips()
                // preset effects for certain looks
                when (name) {
                    "Film" -> { grainSeek.progress = 28; halationSeek.progress = 25; leakSeek.progress = 10 }
                    "Drama" -> { grainSeek.progress = 15; halationSeek.progress = 10; leakSeek.progress = 0 }
                    "Soft" -> { grainSeek.progress = 8; halationSeek.progress = 15; leakSeek.progress = 20 }
                    "Night" -> { grainSeek.progress = 35; halationSeek.progress = 20; leakSeek.progress = 5 }
                    "Vivid" -> { grainSeek.progress = 5; halationSeek.progress = 0; leakSeek.progress = 0 }
                    "Natural" -> { grainSeek.progress = 0; halationSeek.progress = 0; leakSeek.progress = 0 }
                }
            }
        }
        refreshChips()
    }

    private fun setupEffects() {
        fun sync() {
            effectsView.grain = grainSeek.progress
            effectsView.halation = halationSeek.progress
            effectsView.lightLeak = leakSeek.progress
            grainLabel.text = "Grano: ${grainSeek.progress}"
            halationLabel.text = "Halación: ${halationSeek.progress}"
            leakLabel.text = "Fuga de luz: ${leakSeek.progress}"
        }
        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { sync() }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        }
        grainSeek.setOnSeekBarChangeListener(listener)
        halationSeek.setOnSeekBarChangeListener(listener)
        leakSeek.setOnSeekBarChangeListener(listener)
        sync()
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setTargetResolution(Size(640, 480))
                .build()

            analysis.setAnalyzer(cameraExecutor) { image ->
                val now = System.currentTimeMillis()
                if (now - lastAnalyzed.get() < 350) { image.close(); return@setAnalyzer }
                lastAnalyzed.set(now)
                val metrics = try { SceneAnalyzer.analyze(image) } catch (_: Throwable) { null } finally { image.close() }
                if (metrics != null) runOnUiThread { renderMetrics(metrics) }
            }

            try {
                cameraProvider.unbindAll()
                camera = cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (e: Exception) {
                Toast.makeText(this, "No se pudo iniciar la cámara: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun renderMetrics(m: SceneMetrics) {
        val a = if (!hasMetrics) 1f else 0.25f
        smoothedScore = lerp(smoothedScore, m.score.toFloat(), a)
        smoothedZoom = lerp(smoothedZoom, m.suggestedZoom, a)
        smoothedHorizon = lerp(smoothedHorizon, m.horizonRatio, a)
        smoothedTilt = lerp(smoothedTilt, m.horizonTilt, a)
        hasMetrics = true

        val scoreInt = smoothedScore.toInt().coerceIn(0, 100)
        scoreBadge.text = "$scoreInt"
        scoreBadge.setBackgroundResource(
            when { scoreInt >= 75 -> R.drawable.badge_bg; scoreInt >= 50 -> R.drawable.badge_bg_warn; else -> R.drawable.badge_bg_bad }
        )

        // Always find the frame (shot inside). When not marked, follow live suggestion.
        if (!marked) {
            overlayView.frameRectNorm = m.frame
            lastMoveInstruction = m.moveInstruction
            statusText.text = "Apunta a algo. Encuentro el encuadre."
        } else {
            // keep marked frame but update instruction to help reach it
            val fr = markedFrame ?: m.frame
            overlayView.frameRectNorm = fr
            // instruction relative to marked frame center
            lastMoveInstruction = instructionToFrame(fr, smoothedTilt)
            statusText.text = lastMoveInstruction
        }

        overlayView.horizonRatio = smoothedHorizon
        overlayView.horizonTilt = smoothedTilt
        overlayView.moveInstruction = lastMoveInstruction
        overlayView.aligned = lastMoveInstruction.contains("Perfecto", true) || lastMoveInstruction.contains("Buen encuadre", true)

        // Auto zoom
        val cam = camera
        lastSuggestedZoom = smoothedZoom
        if (cam != null) {
            val zState = cam.cameraInfo.zoomState.value
            if (zState != null) {
                val target = (zState.minZoomRatio * smoothedZoom).coerceIn(zState.minZoomRatio, zState.maxZoomRatio)
                val current = zState.zoomRatio
                if (abs(current - target) > 0.05f) {
                    cam.cameraControl.setZoomRatio(current + (target - current) * 0.18f)
                }
            }
            val exposureState = cam.cameraInfo.exposureState
            if (exposureState.isExposureCompensationSupported && m.exposureCompensation != lastEv) {
                val range = exposureState.exposureCompensationRange
                val clamped = m.exposureCompensation.coerceIn(range.lower, range.upper)
                try { cam.cameraControl.setExposureCompensationIndex(clamped); lastEv = clamped } catch (_: Exception) {}
            }
        }

        // Look: auto until user marks and picks; after mark keep user's choice but show suggestion
        autoLook = m.suggestedLook
        if (!marked) {
            if (selectedLook != autoLook) {
                selectedLook = autoLook
                applyLook(selectedLook)
            }
            lookText.text = "Look: ${m.suggestedLook} (auto) · ${m.lookDescription}"
        } else {
            lookText.text = "Look: $selectedLook · sugerido: ${m.suggestedLook}"
        }

        zoomText.text = "Zoom: ${"%.1f".format(smoothedZoom)}x (auto)"
        horizonText.text = m.horizonMessage
    }

    private fun instructionToFrame(fr: FrameRect, tilt: Float): String {
        if (abs(tilt) > 0.03f) return if (tilt < 0) "Gira el teléfono: sube el lado IZQUIERDO" else "Gira el teléfono: sube el lado DERECHO"
        val cx = (fr.left + fr.right) / 2f
        val cy = (fr.top + fr.bottom) / 2f
        val dx = cx - 0.5f
        val dy = cy - 0.5f
        val parts = mutableListOf<String>()
        if (abs(dx) > 0.06f) parts.add(if (dx > 0) "mueve la cámara a la DERECHA" else "mueve la cámara a la IZQUIERDA")
        if (abs(dy) > 0.06f) parts.add(if (dy > 0) "baja un poco" else "sube un poco")
        return if (parts.isEmpty()) "Perfecto, mantén así" else parts.joinToString(" · ").replaceFirstChar { it.uppercase() }
    }

    private fun applyLook(look: String) {
        val textureView = findTextureView(previewView) ?: return
        val matrix = ColorMatrix()
        when (look) {
            "Vivid" -> { matrix.setSaturation(1.4f); matrix.postConcat(contrastMatrix(1.1f, -8f)) }
            "Drama" -> { matrix.setSaturation(0.9f); matrix.postConcat(contrastMatrix(1.3f, -22f)) }
            "Night" -> { matrix.setSaturation(0.85f); matrix.postConcat(ColorMatrix(floatArrayOf(
                1.05f,0f,0f,0f,18f, 0f,1.05f,0f,0f,18f, 0f,0f,1.15f,0f,24f, 0f,0f,0f,1f,0f))) }
            "Soft" -> { matrix.setSaturation(0.8f); matrix.postConcat(ColorMatrix(floatArrayOf(
                1.05f,0f,0f,0f,10f, 0f,1.02f,0f,0f,6f, 0f,0f,0.95f,0f,0f, 0f,0f,0f,1f,0f))) }
            "Film" -> { matrix.setSaturation(0.9f); matrix.postConcat(ColorMatrix(floatArrayOf(
                1.08f,0.02f,0f,0f,-6f, 0.01f,1.02f,0f,0f,-2f, 0f,0.02f,0.95f,0f,4f, 0f,0f,0f,1f,0f))) }
            else -> { matrix.setSaturation(1.05f) } // Natural
        }
        val filter = ColorMatrixColorFilter(matrix)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            textureView.setColorFilter(filter)
        } else {
            @Suppress("DEPRECATION")
            textureView.setColorFilter(filter)
        }
    }

    private fun contrastMatrix(c: Float, offset: Float): ColorMatrix = ColorMatrix(floatArrayOf(
        c,0f,0f,0f,offset, 0f,c,0f,0f,offset, 0f,0f,c,0f,offset, 0f,0f,0f,1f,0f
    ))

    private fun findTextureView(view: View): TextureView? {
        if (view is TextureView) return view
        if (view is android.view.ViewGroup) {
            for (i in 0 until view.childCount) {
                val found = findTextureView(view.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    private fun lerp(old: Float, new: Float, a: Float): Float = old + (new - old) * a

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
    }
}
