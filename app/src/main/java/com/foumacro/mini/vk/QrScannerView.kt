package com.foumacro.mini.vk

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.BarcodeFormat
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/**
 * Native Camera2 + ZXing QR Scanner matching ScannerScreen.js.
 * Runs continuous back-camera preview + throttled YUV QR decoding on a background thread.
 */
class QrScannerView(
    context: Context,
    private val fontRegular: Typeface,
    private val fontMedium: Typeface,
    private val fontBold: Typeface,
) : FrameLayout(context) {

    var onDone: ((PairConfig) -> Unit)? = null
    var onCancel: (() -> Unit)? = null
    var onRequestPermission: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * density).toInt()
    private fun dpf(v: Float): Float = v * density

    private val mainHandler = Handler(Looper.getMainLooper())
    private val textureView: TextureView
    private val permOverlay: LinearLayout
    private val cameraOverlay: LinearLayout
    private val topBar: LinearLayout
    private val bottomPanel: LinearLayout
    private val busyBox: LinearLayout
    private val errorBox: LinearLayout
    private val errorTv: TextView
    private val tryAgainBtn: FrameLayout

    private var permissionGranted = false
    private var active = false
    private var busy = false
    private var locked = false
    private var lastDecodeMs = 0L

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null
    private val qrReader = QRCodeReader()
    private val decodeHints = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
    )

    init {
        setBackgroundColor(Color.BLACK)

        // 1. Live camera preview surface
        textureView = TextureView(context).apply {
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                    if (active && permissionGranted) openBackCamera(st, w, h)
                }
                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                    applyPreviewTransform(w, h)
                }
                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                    closeCameraOnly()
                    return true
                }
                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }
        }
        addView(textureView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // 2. Camera overlay (top bar, viewfinder brackets, bottom panel)
        cameraOverlay = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(82, 10, 13, 24))
        }

        topBar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24f), dp(52f), dp(24f), dp(18f))
            setBackgroundColor(Color.argb(188, 12, 16, 32))
        }
        topBar.addView(makeText("Scan pairing QR code", 20f, fontBold, Color.WHITE))
        topBar.addView(
            makeText("Point your camera at the code in FouMacro", 13.5f, fontRegular, Color.argb(215, 224, 232, 248)),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4f) },
        )
        cameraOverlay.addView(topBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val viewfinderWrap = FrameLayout(context)
        val brackets = ViewfinderBracketsView(context)
        viewfinderWrap.addView(brackets, LayoutParams(dp(248f), dp(248f), Gravity.CENTER))

        busyBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24f), dp(18f), dp(24f), dp(18f))
            background = GradientDrawable().apply {
                cornerRadius = dpf(16f)
                setColor(Color.argb(232, 18, 22, 38))
            }
            visibility = GONE
        }
        busyBox.addView(ProgressBar(context).apply { isIndeterminate = true }, LinearLayout.LayoutParams(dp(34f), dp(34f)))
        busyBox.addView(
            makeText("Pairing with PC...", 14f, fontBold, Color.WHITE),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10f) },
        )
        viewfinderWrap.addView(busyBox, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        cameraOverlay.addView(viewfinderWrap, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        bottomPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22f), dp(16f), dp(22f), dp(34f))
            setBackgroundColor(Color.argb(218, 12, 16, 32))
        }
        errorBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            background = GradientDrawable().apply {
                cornerRadius = dpf(12f)
                setColor(Color.argb(46, 255, 110, 110))
                setStroke(dp(1f), Color.parseColor("#FF8F85"))
            }
            visibility = GONE
        }
        errorTv = makeText("", 13f, fontMedium, Color.parseColor("#FFD2CE"))
        errorBox.addView(errorTv)
        bottomPanel.addView(
            errorBox,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(12f)
            },
        )

        val btnRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        tryAgainBtn = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(Color.WHITE)
            }
            isClickable = true
            isFocusable = true
            visibility = GONE
            setOnClickListener {
                errorBox.visibility = GONE
                visibility = GONE
                locked = false
            }
        }
        SpringTouch.attach(tryAgainBtn, 0.96f)
        tryAgainBtn.addView(
            makeText("Try again", 15.5f, fontBold, Color.parseColor("#0A1020")),
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )

        val cancelBtn = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(Color.argb(40, 255, 255, 255))
                setStroke(dp(1f), Color.argb(66, 255, 255, 255))
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { onCancel?.invoke() }
        }
        SpringTouch.attach(cancelBtn, 0.96f)
        cancelBtn.addView(
            makeText("Cancel", 15.5f, fontMedium, Color.WHITE),
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )

        btnRow.addView(tryAgainBtn, LinearLayout.LayoutParams(0, dp(48f), 1f).apply { marginEnd = dp(10f) })
        btnRow.addView(cancelBtn, LinearLayout.LayoutParams(0, dp(48f), 1f))
        bottomPanel.addView(btnRow)
        cameraOverlay.addView(bottomPanel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        addView(cameraOverlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        // 3. Permission denied / prompt overlay
        permOverlay = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28f), dp(28f), dp(28f), dp(28f))
            setBackgroundColor(Color.parseColor("#0B1324"))
            visibility = GONE
        }
        permOverlay.addView(makeText("Camera access needed", 22f, fontBold, Color.WHITE))
        permOverlay.addView(
            makeText(
                "Allow camera permission so FouMacro mini can scan the QR code shown on your PC.",
                14.5f, fontRegular, Color.argb(214, 224, 232, 248),
            ).apply { setLineSpacing(dpf(4f), 1f) },
            LinearLayout.LayoutParams(dp(320f), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10f)
                bottomMargin = dp(24f)
            },
        )
        val allowBtn = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = dpf(14f)
                setColor(Color.WHITE)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { onRequestPermission?.invoke() }
        }
        SpringTouch.attach(allowBtn, 0.96f)
        allowBtn.addView(
            makeText("Allow camera", 15.5f, fontBold, Color.parseColor("#0A1020")),
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )
        permOverlay.addView(allowBtn, LinearLayout.LayoutParams(dp(220f), dp(48f)))

        val backTv = makeText("Back", 15f, fontMedium, Color.argb(210, 224, 232, 248)).apply {
            setPadding(dp(20f), dp(14f), dp(20f), dp(14f))
            isClickable = true
            isFocusable = true
            setOnClickListener { onCancel?.invoke() }
        }
        permOverlay.addView(backTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6f)
        })
        addView(permOverlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun setInsets(topPx: Int, bottomPx: Int) {
        topBar.setPadding(dp(24f), topPx + dp(12f), dp(24f), dp(18f))
        bottomPanel.setPadding(dp(22f), dp(16f), dp(22f), bottomPx + dp(20f))
    }

    fun setPermissionGranted(granted: Boolean) {
        permissionGranted = granted
        permOverlay.visibility = if (granted) GONE else VISIBLE
        cameraOverlay.visibility = if (granted) VISIBLE else GONE
        if (granted && active && textureView.isAvailable && textureView.surfaceTexture != null) {
            openBackCamera(textureView.surfaceTexture!!, textureView.width, textureView.height)
        }
    }

    fun startCamera() {
        active = true
        busy = false
        locked = false
        errorBox.visibility = GONE
        busyBox.visibility = GONE
        tryAgainBtn.visibility = GONE
        permOverlay.visibility = if (permissionGranted) GONE else VISIBLE
        cameraOverlay.visibility = if (permissionGranted) VISIBLE else GONE
        ensureBgThread()
        if (permissionGranted && textureView.isAvailable && textureView.surfaceTexture != null) {
            openBackCamera(textureView.surfaceTexture!!, textureView.width, textureView.height)
        }
    }

    fun stopCamera() {
        active = false
        closeCameraOnly()
        bgThread?.quitSafely()
        bgThread = null
        bgHandler = null
    }

    private fun ensureBgThread() {
        if (bgThread == null) {
            bgThread = HandlerThread("qr-camera").also { it.start() }
            bgHandler = Handler(bgThread!!.looper)
        }
    }

    @SuppressLint("MissingPermission")
    private fun openBackCamera(surfaceTexture: SurfaceTexture, vw: Int, vh: Int) {
        if (cameraDevice != null) return
        ensureBgThread()
        try {
            val mgr = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val camId = mgr.cameraIdList.firstOrNull { id ->
                mgr.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_BACK
            } ?: mgr.cameraIdList.firstOrNull() ?: return

            mgr.openCamera(camId, object : CameraDevice.StateCallback() {
                override fun onOpened(cam: CameraDevice) {
                    if (!active) {
                        cam.close()
                        return
                    }
                    cameraDevice = cam
                    createCaptureSession(cam, surfaceTexture, vw, vh)
                }
                override fun onDisconnected(cam: CameraDevice) {
                    cam.close()
                    cameraDevice = null
                }
                override fun onError(cam: CameraDevice, error: Int) {
                    cam.close()
                    cameraDevice = null
                    mainHandler.post { showError("Camera unavailable (error $error).") }
                }
            }, bgHandler)
        } catch (e: Exception) {
            showError(e.message ?: "Could not open camera.")
        }
    }

    private fun createCaptureSession(cam: CameraDevice, st: SurfaceTexture, vw: Int, vh: Int) {
        try {
            val capW = 640
            val capH = 480
            st.setDefaultBufferSize(1280, 720)
            val previewSurface = Surface(st)

            imageReader?.close()
            val reader = ImageReader.newInstance(capW, capH, ImageFormat.YUV_420_888, 2).apply {
                setOnImageAvailableListener({ r -> processFrame(r) }, bgHandler)
            }
            imageReader = reader

            val req = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(previewSurface)
                addTarget(reader.surface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            }

            @Suppress("DEPRECATION")
            cam.createCaptureSession(
                listOf(previewSurface, reader.surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (!active) {
                            session.close()
                            return
                        }
                        captureSession = session
                        try {
                            session.setRepeatingRequest(req.build(), null, bgHandler)
                            mainHandler.post { applyPreviewTransform(vw, vh) }
                        } catch (_: Exception) {
                        }
                    }
                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        mainHandler.post { showError("Failed to start camera preview.") }
                    }
                },
                bgHandler,
            )
        } catch (e: Exception) {
            showError(e.message ?: "Camera setup failed.")
        }
    }

    private fun applyPreviewTransform(vw: Int, vh: Int) {
        if (vw <= 0 || vh <= 0) return
        // Back camera sensor is typically landscape 1280x720 on portrait screen (720x1280 aspect)
        val bufAspect = 720f / 1280f
        val viewAspect = vw.toFloat() / vh.toFloat()
        val m = Matrix()
        if (viewAspect > bufAspect) {
            val scaleY = viewAspect / bufAspect
            m.setScale(1f, scaleY, vw * 0.5f, vh * 0.5f)
        } else {
            val scaleX = bufAspect / viewAspect
            m.setScale(scaleX, 1f, vw * 0.5f, vh * 0.5f)
        }
        textureView.setTransform(m)
    }

    private fun processFrame(reader: ImageReader) {
        val img = try {
            reader.acquireLatestImage()
        } catch (_: Exception) {
            null
        } ?: return

        try {
            if (busy || locked || !active) return
            val now = System.currentTimeMillis()
            if (now - lastDecodeMs < 180L) return
            lastDecodeMs = now

            val plane = img.planes[0]
            val buf = plane.buffer
            val w = img.width
            val h = img.height
            val rowStride = plane.rowStride
            val data = ByteArray(w * h)
            if (rowStride == w) {
                buf.get(data, 0, w * h)
            } else {
                val row = ByteArray(rowStride)
                for (y in 0 until h) {
                    val remaining = buf.remaining()
                    val toRead = minOf(rowStride, remaining)
                    buf.get(row, 0, toRead)
                    System.arraycopy(row, 0, data, y * w, minOf(w, toRead))
                }
            }

            val source = PlanarYUVLuminanceSource(data, w, h, 0, 0, w, h, false)
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            val result = try {
                qrReader.decode(bitmap, decodeHints)
            } catch (_: Exception) {
                null
            } finally {
                qrReader.reset()
            } ?: return

            val raw = result.text ?: return
            mainHandler.post { handleDecodedText(raw) }
        } finally {
            img.close()
        }
    }

    private fun handleDecodedText(raw: String) {
        if (busy || locked) return
        val parsed = FouMacroApi.parsePairUri(raw)
        if (parsed == null) {
            showError("Not a FouMacro QR code. Scan the one inside FouMacro on your PC.")
            return
        }
        locked = true
        busy = true
        errorBox.visibility = GONE
        tryAgainBtn.visibility = GONE
        busyBox.visibility = VISIBLE

        FouMacroApi.pairWithPc(
            url = parsed.url,
            localUrl = parsed.localUrl,
            code = parsed.code,
        ) { res ->
            busy = false
            busyBox.visibility = GONE
            res.onSuccess { pair -> onDone?.invoke(pair) }
                .onFailure { e ->
                    showError(e.message ?: "Pairing failed. Press \"New code\" on the PC and try again.")
                    tryAgainBtn.visibility = VISIBLE
                }
        }
    }

    private fun showError(msg: String) {
        errorTv.text = msg
        errorBox.visibility = VISIBLE
    }

    private fun closeCameraOnly() {
        try { captureSession?.close() } catch (_: Exception) {}
        captureSession = null
        try { cameraDevice?.close() } catch (_: Exception) {}
        cameraDevice = null
        try { imageReader?.close() } catch (_: Exception) {}
        imageReader = null
    }

    private fun makeText(label: String, sizeSp: Float, tf: Typeface, color: Int): TextView {
        return TextView(context).apply {
            text = label
            typeface = tf
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
    }

    private class ViewfinderBracketsView(context: Context) : View(context) {
        private val d = resources.displayMetrics.density
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f * d
            strokeCap = Paint.Cap.ROUND
            color = Color.WHITE
        }
        private val arcRect = RectF()

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val pad = 2f * d
            val arm = 30f * d
            val r = 14f * d

            // Top-left
            arcRect.set(pad, pad, pad + r * 2, pad + r * 2)
            canvas.drawArc(arcRect, 180f, 90f, false, p)
            canvas.drawLine(pad + r, pad, pad + arm, pad, p)
            canvas.drawLine(pad, pad + r, pad, pad + arm, p)

            // Top-right
            arcRect.set(w - pad - r * 2, pad, w - pad, pad + r * 2)
            canvas.drawArc(arcRect, 270f, 90f, false, p)
            canvas.drawLine(w - pad - arm, pad, w - pad - r, pad, p)
            canvas.drawLine(w - pad, pad + r, w - pad, pad + arm, p)

            // Bottom-left
            arcRect.set(pad, h - pad - r * 2, pad + r * 2, h - pad)
            canvas.drawArc(arcRect, 90f, 90f, false, p)
            canvas.drawLine(pad + r, h - pad, pad + arm, h - pad, p)
            canvas.drawLine(pad, h - pad - arm, pad, h - pad - r, p)

            // Bottom-right
            arcRect.set(w - pad - r * 2, h - pad - r * 2, w - pad, h - pad)
            canvas.drawArc(arcRect, 0f, 90f, false, p)
            canvas.drawLine(w - pad - arm, h - pad, w - pad - r, h - pad, p)
            canvas.drawLine(w - pad, h - pad - arm, w - pad, h - pad - r, p)
        }
    }
}
