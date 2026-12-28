package com.pimentel.band9uploader

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight, 100% FOSS native Camera2 + ZXing QR Code scanner (zero CameraX / Google Play Services).
 * Reads directly from ImageReader's YUV_420_888 luminance (Y) plane with zero per-frame Bitmap allocations.
 */
class QrScannerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SCANNED_TEXT = "extra_scanned_text"
        const val EXTRA_PROMPT = "extra_prompt"
    }

    private lateinit var textureView: TextureView
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null

    private val qrReader = QRCodeReader()
    private val decodeHints = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.ALSO_INVERTED to true,
    )
    private val finished = AtomicBoolean(false)
    private var lastDecodeMs = 0L

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            if (textureView.isAvailable) openCamera()
        } else {
            Toast.makeText(this, getString(R.string.qr_camera_denied), Toast.LENGTH_SHORT).show()
            setResult(RESULT_CANCELED)
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        textureView = TextureView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        root.addView(textureView)
        root.addView(ScannerOverlayView(this))

        val prompt = intent.getStringExtra(EXTRA_PROMPT)
            ?: getString(R.string.qr_default_prompt)
        val tvPrompt = TextView(this).apply {
            text = prompt
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(px(24), px(56), px(24), px(16))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP,
            )
        }
        root.addView(tvPrompt)

        val btnCancel = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = getString(R.string.common_cancel)
            setTextColor(Color.WHITE)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ).apply { bottomMargin = px(48) }
            setOnClickListener {
                setResult(RESULT_CANCELED)
                finish()
            }
        }
        root.addView(btnCancel)
        setContentView(root)

        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                ensurePermissionAndOpen()
            }
            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean = true
            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
        }
    }

    override fun onResume() {
        super.onResume()
        startCameraThread()
        if (textureView.isAvailable) ensurePermissionAndOpen()
    }

    override fun onPause() {
        closeCamera()
        stopCameraThread()
        super.onPause()
    }

    private fun startCameraThread() {
        if (cameraThread != null) return
        cameraThread = HandlerThread("Band9QrCam").also {
            it.start()
            cameraHandler = Handler(it.looper)
        }
    }

    private fun stopCameraThread() {
        cameraThread?.quitSafely()
        try {
            cameraThread?.join(500)
        } catch (_: Exception) {
        }
        cameraThread = null
        cameraHandler = null
    }

    private fun ensurePermissionAndOpen() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            openCamera()
        } else {
            permLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    @SuppressLint("MissingPermission")
    private fun openCamera() {
        if (cameraDevice != null || finished.get()) return
        val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        try {
            val camId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: cm.cameraIdList.firstOrNull() ?: run {
                Toast.makeText(this, getString(R.string.qr_no_camera), Toast.LENGTH_SHORT).show()
                finish()
                return
            }

            val chars = cm.getCameraCharacteristics(camId)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val previewSize = map?.getOutputSizes(SurfaceTexture::class.java)
                ?.filter { it.width in 640..1920 && it.height in 480..1280 }
                ?.minByOrNull { kotlin.math.abs(it.width - 1280) + kotlin.math.abs(it.height - 720) }
                ?: Size(1280, 720)
            val yuvSize = map?.getOutputSizes(ImageFormat.YUV_420_888)
                ?.filter { it.width in 480..1280 && it.height in 360..960 }
                ?.minByOrNull { kotlin.math.abs(it.width - 960) + kotlin.math.abs(it.height - 720) }
                ?: Size(640, 480)

            textureView.surfaceTexture?.setDefaultBufferSize(previewSize.width, previewSize.height)
            imageReader = ImageReader.newInstance(yuvSize.width, yuvSize.height, ImageFormat.YUV_420_888, 2).apply {
                setOnImageAvailableListener({ reader ->
                    val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                    try {
                        if (finished.get()) return@setOnImageAvailableListener
                        val now = System.currentTimeMillis()
                        if (now - lastDecodeMs < 120L) return@setOnImageAvailableListener
                        lastDecodeMs = now
                        decodeYPlane(img.width, img.height, img.planes[0])
                    } finally {
                        img.close()
                    }
                }, cameraHandler)
            }

            cm.openCamera(camId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    startPreview(camera)
                }
                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    cameraDevice = null
                }
                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    cameraDevice = null
                }
            }, cameraHandler)
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.qr_camera_error, e.message ?: ""), Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun startPreview(camera: CameraDevice) {
        val st = textureView.surfaceTexture ?: return
        val previewSurface = Surface(st)
        val yuvSurface = imageReader?.surface ?: return
        try {
            val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(previewSurface)
                addTarget(yuvSurface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            }
            @Suppress("DEPRECATION")
            camera.createCaptureSession(
                listOf(previewSurface, yuvSurface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (cameraDevice == null || finished.get()) return
                        captureSession = session
                        try {
                            session.setRepeatingRequest(req.build(), null, cameraHandler)
                        } catch (_: Exception) {
                        }
                    }
                    override fun onConfigureFailed(session: CameraCaptureSession) = Unit
                },
                cameraHandler,
            )
        } catch (_: Exception) {
        }
    }

    private fun decodeYPlane(width: Int, height: Int, yPlane: android.media.Image.Plane) {
        val buf = yPlane.buffer
        val rowStride = yPlane.rowStride
        val yData = ByteArray(width * height)
        if (rowStride == width) {
            buf.get(yData, 0, yData.size)
        } else {
            val row = ByteArray(rowStride)
            for (r in 0 until height) {
                val remaining = buf.remaining()
                if (remaining < width) break
                val toRead = minOf(rowStride, remaining)
                buf.get(row, 0, toRead)
                System.arraycopy(row, 0, yData, r * width, width)
            }
        }
        val source = PlanarYUVLuminanceSource(yData, width, height, 0, 0, width, height, false)
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        try {
            val res = qrReader.decode(bitmap, decodeHints)
            val text = res.text?.trim().orEmpty()
            if (text.isNotEmpty() && finished.compareAndSet(false, true)) {
                runOnUiThread {
                    setResult(RESULT_OK, Intent().putExtra(EXTRA_SCANNED_TEXT, text))
                    finish()
                }
            }
        } catch (_: Exception) {
            // No QR in this frame
        } finally {
            qrReader.reset()
        }
    }

    private fun closeCamera() {
        try { captureSession?.close() } catch (_: Exception) {}
        captureSession = null
        try { cameraDevice?.close() } catch (_: Exception) {}
        cameraDevice = null
        try { imageReader?.close() } catch (_: Exception) {}
        imageReader = null
    }

    private class ScannerOverlayView(context: Context) : View(context) {
        private val scrimPaint = Paint().apply { color = 0x88000000.toInt() }
        private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFA8D59D.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val box = minOf(w, h) * 0.66f
            val left = (w - box) / 2f
            val top = (h - box) / 2f
            val right = left + box
            val bottom = top + box
            canvas.drawRect(0f, 0f, w, top, scrimPaint)
            canvas.drawRect(0f, bottom, w, h, scrimPaint)
            canvas.drawRect(0f, top, left, bottom, scrimPaint)
            canvas.drawRect(right, top, w, bottom, scrimPaint)
            canvas.drawRoundRect(RectF(left, top, right, bottom), 24f, 24f, framePaint)
        }
    }
}
