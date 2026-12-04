package com.example.visionspacelite

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.os.Bundle
import android.util.Size
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import java.util.concurrent.Executors
import kotlin.math.max

class MainActivity : AppCompatActivity() {
    private lateinit var previewView: PreviewView
    private lateinit var overlay: SpatialOverlay
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private var handLandmarker: HandLandmarker? = null
    private var lastFrameMs = 0L

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCamera() else showMessage("Camera permission is required for hand tracking")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
        previewView = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        overlay = SpatialOverlay(this)
        val root = FrameLayout(this).apply {
            setBackgroundColor(0xFF080D16.toInt())
            addView(previewView, FrameLayout.LayoutParams(-1, -1))
            addView(overlay, FrameLayout.LayoutParams(-1, -1))
        }
        val header = TextView(this).apply {
            text = "VISIONSPACE LITE   •   TWO-HAND MODE"
            setTextColor(0xFFEAF7FF.toInt()); textSize = 12f
            setPadding(18, 14, 18, 14); setBackgroundColor(0x99080D16.toInt())
        }
        root.addView(header, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        val hint = TextView(this).apply {
            text = "Pinch thumb + index to grab a panel  ·  Prototype"
            setTextColor(0xFFEAF7FF.toInt()); textSize = 11f
            setPadding(14, 10, 14, 10); setBackgroundColor(0x99080D16.toInt())
        }
        root.addView(hint, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        setContentView(root)
        overlay.loadPosition(getPreferences(MODE_PRIVATE))
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    private fun initHandTracker() {
        if (handLandmarker != null) return
        val base = BaseOptions.builder().setModelAssetPath("hand_landmarker_lite.task").build()
        val options = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(base)
            .setRunningMode(RunningMode.IMAGE)
            .setNumHands(2)
            .setMinHandDetectionConfidence(0.5f)
            .setMinHandPresenceConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .build()
        handLandmarker = HandLandmarker.createFromOptions(this, options)
    }

    private fun startCamera() {
        try { initHandTracker() } catch (e: Exception) { showMessage("Hand model could not start: ${e.message}"); return }
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setTargetResolution(Size(640, 480))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(cameraExecutor) { image -> analyze(image) }
            try {
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (e: Exception) { showMessage("Camera start failed: ${e.message}") }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyze(proxy: ImageProxy) {
        try {
            val now = System.currentTimeMillis()
            if (now - lastFrameMs < 100) return // cap processing near 10 FPS for lower heat
            lastFrameMs = now
            val source = yuvToBitmap(proxy)
            val rotated = if (proxy.imageInfo.rotationDegrees != 0) {
                val matrix = Matrix().apply { postRotate(proxy.imageInfo.rotationDegrees.toFloat()) }
                Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true).also { if (it !== source) source.recycle() }
            } else source
            val mpImage = BitmapImageBuilder(rotated).build()
            val result = handLandmarker?.detect(mpImage)
            val points = result?.landmarks()?.map { hand -> hand.map { android.graphics.PointF(it.x(), it.y()) } } ?: emptyList()
            runOnUiThread { overlay.updateHands(points) }
            rotated.recycle()
        } catch (_: Exception) {
            // Keep the camera preview alive if an occasional frame cannot be processed.
        } finally { proxy.close() }
    }

    private fun yuvToBitmap(image: ImageProxy): Bitmap {
        val w = image.width; val h = image.height
        val yPlane = image.planes[0]; val uPlane = image.planes[1]; val vPlane = image.planes[2]
        val yBuf = yPlane.buffer; val uBuf = uPlane.buffer; val vBuf = vPlane.buffer
        val yRow = yPlane.rowStride; val uvRow = uPlane.rowStride
        val yPix = yPlane.pixelStride; val uvPix = uPlane.pixelStride
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val yy = yBuf.get(y * yRow + x * yPix).toInt() and 0xff
                val uvIndex = (y / 2) * uvRow + (x / 2) * uvPix
                val u = (uBuf.get(uvIndex).toInt() and 0xff) - 128
                val v = (vBuf.get(uvIndex).toInt() and 0xff) - 128
                val c = max(0, yy - 16)
                val r = (1.164f * c + 1.596f * v).toInt().coerceIn(0, 255)
                val g = (1.164f * c - 0.392f * u - 0.813f * v).toInt().coerceIn(0, 255)
                val b = (1.164f * c + 2.017f * u).toInt().coerceIn(0, 255)
                pixels[y * w + x] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun showMessage(message: String) {
        runOnUiThread { android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show() }
    }

    override fun onPause() { super.onPause(); overlay.savePosition(getPreferences(MODE_PRIVATE)) }
    override fun onDestroy() { super.onDestroy(); cameraExecutor.shutdown(); handLandmarker?.close(); handLandmarker = null }
}
