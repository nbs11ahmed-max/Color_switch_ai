package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.hypot

class ColorSwitchAccessibilityService : AccessibilityService() {

    private var windowManager: WindowManager? = null
    private var hudView: LinearLayout? = null
    private var reticleView: ReticleOverlayView? = null
    private var hudLayoutParams: WindowManager.LayoutParams? = null
    private var reticleLayoutParams: WindowManager.LayoutParams? = null

    private var ballDot: View? = null
    private var gateDot: View? = null
    private var ballDotDrawable: GradientDrawable? = null
    private var gateDotDrawable: GradientDrawable? = null
    private var statusText: TextView? = null
    private var playPauseBtn: TextView? = null
    private var aimBtn: TextView? = null
    private var stopBtn: TextView? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var screenWidth = 1080
    private var screenHeight = 2400
    private var lastAimTouchable = false
    private var lastHudRefreshMs = 0L
    private var hudRefreshScheduled = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        updateDisplayMetrics()
        VisionServiceBridge.attachAccessibilityService(this)
        createOverlayViews()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Vision comes directly from MediaProjection screen frames
    }

    override fun onInterrupt() {
        VisionServiceBridge.setAutoPilotActive(false)
        VisionServiceBridge.setAimingOverlay(false)
    }

    override fun onDestroy() {
        super.onDestroy()
        removeOverlayViews()
        VisionServiceBridge.attachAccessibilityService(null)
    }

    private fun updateDisplayMetrics() {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager?.defaultDisplay?.getRealMetrics(metrics)
        if (metrics.widthPixels > 0 && metrics.heightPixels > 0) {
            screenWidth = metrics.widthPixels
            screenHeight = metrics.heightPixels
        }
    }

    fun performNormalizedTap(xRatio: Float, yRatio: Float): Boolean {
        updateDisplayMetrics()
        val tapX = (xRatio.coerceIn(0.1f, 0.9f) * screenWidth)
        val tapY = (yRatio.coerceIn(0.15f, 0.88f) * screenHeight)

        val path = Path().apply {
            moveTo(tapX, tapY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 16L)
        val gesture = GestureDescription.Builder()
            .addStroke(stroke)
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun refreshOverlayHud() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (hudRefreshScheduled && now - lastHudRefreshMs < 80L) return
        if (now - lastHudRefreshMs < 80L) {
            hudRefreshScheduled = true
            mainHandler.postDelayed({
                hudRefreshScheduled = false
                applyHudUpdate()
            }, 80L)
            return
        }
        mainHandler.post { applyHudUpdate() }
    }

    private fun applyHudUpdate() {
        lastHudRefreshMs = android.os.SystemClock.elapsedRealtime()
        val telemetry = VisionServiceBridge.liveTelemetry.value
        val isAuto = VisionServiceBridge.isAutoPilotActive.value
        val isCapture = VisionServiceBridge.isScreenCaptureActive.value
        val showReticles = VisionServiceBridge.showOverlayReticles.value
        val isAiming = VisionServiceBridge.isAimingOverlay.value
        val isArabic = VisionServiceBridge.isArabic.value

        ballDotDrawable?.setColor(
            telemetry.detectedBallColor?.colorInt ?: Color.parseColor("#6B7898")
        )
        gateDotDrawable?.setColor(
            telemetry.detectedGateColor?.colorInt ?: Color.parseColor("#2B3858")
        )

        statusText?.text = when {
            isAiming -> if (isArabic) "اسحب الدوائر" else "DRAG TARGETS"
            !isCapture -> if (isArabic) "جاهز" else "READY"
            isAuto -> if (isArabic) "AI شغال · ${telemetry.fps}fps" else "AI ON · ${telemetry.fps}fps"
            else -> if (isArabic) "متوقف مؤقتاً" else "PAUSED"
        }
        statusText?.setTextColor(
            when {
                isAiming -> Color.parseColor("#F5DF18")
                !isCapture -> Color.parseColor("#32E1F4")
                isAuto -> Color.parseColor("#2CE69B")
                else -> Color.parseColor("#FFB74D")
            }
        )
        playPauseBtn?.text = if (isAuto) "⏸" else "▶"
        aimBtn?.setTextColor(
            if (isAiming) Color.parseColor("#2CE69B")
            else if (showReticles) Color.parseColor("#F5DF18")
            else Color.parseColor("#6B7898")
        )
        stopBtn?.visibility = if (isCapture) View.VISIBLE else View.GONE

        val shouldShowReticles = isAiming || (isCapture && showReticles)
        reticleView?.visibility = if (shouldShowReticles) View.VISIBLE else View.GONE
        updateReticleTouchability(isAiming)
        if (shouldShowReticles) {
            reticleView?.invalidate()
        }
    }

    private fun updateReticleTouchability(touchable: Boolean) {
        val wm = windowManager ?: return
        val rv = reticleView ?: return
        val rParams = reticleLayoutParams ?: return
        if (lastAimTouchable == touchable) return
        lastAimTouchable = touchable
        rParams.flags = if (touchable) {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        try {
            wm.updateViewLayout(rv, rParams)
        } catch (_: Exception) {
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createOverlayViews() {
        val wm = windowManager ?: return
        removeOverlayViews()

        // 1. Reticle Overlay (Pass-through during gameplay; draggable when Aim Mode is ON)
        val reticle = ReticleOverlayView(this)
        val rParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        reticle.visibility = View.GONE
        try {
            wm.addView(reticle, rParams)
            reticleView = reticle
            reticleLayoutParams = rParams
        } catch (_: Exception) {
        }

        // 2. Draggable Floating AI Control Bar
        val density = resources.displayMetrics.density
        val padH = (12 * density).toInt()
        val padV = (8 * density).toInt()
        val dotSize = (14 * density).toInt()

        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(padH, padV, padH, padV)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EB101524"))
                cornerRadius = 26f * density
                setStroke((1.5f * density).toInt(), Color.parseColor("#FF32E1F4"))
            }
        }

        val bDrawable = createDotDrawable(Color.parseColor("#32E1F4"))
        val gDrawable = createDotDrawable(Color.parseColor("#2B3858"))
        ballDotDrawable = bDrawable
        gateDotDrawable = gDrawable

        val bDot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dotSize, dotSize).apply {
                marginEnd = (6 * density).toInt()
            }
            background = bDrawable
        }
        val gDot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dotSize, dotSize).apply {
                marginEnd = (8 * density).toInt()
            }
            background = gDrawable
        }
        val status = TextView(this).apply {
            text = "جاهز"
            textSize = 11.5f
            setTextColor(Color.parseColor("#32E1F4"))
            setPadding(0, 0, (10 * density).toInt(), 0)
        }
        val playBtn = TextView(this).apply {
            text = "▶"
            textSize = 16f
            setTextColor(Color.parseColor("#32E1F4"))
            setPadding((10 * density).toInt(), (4 * density).toInt(), (10 * density).toInt(), (4 * density).toInt())
            setOnClickListener {
                if (VisionServiceBridge.isScreenCaptureActive.value) {
                    VisionServiceBridge.toggleAutoPilot()
                } else {
                    val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    launchIntent?.let { startActivity(it) }
                }
            }
        }
        val aBtn = TextView(this).apply {
            text = "🎯"
            textSize = 15f
            setTextColor(Color.parseColor("#F5DF18"))
            setPadding((8 * density).toInt(), (4 * density).toInt(), (8 * density).toInt(), (4 * density).toInt())
            setOnClickListener {
                VisionServiceBridge.toggleAimingOverlay()
            }
        }
        val sBtn = TextView(this).apply {
            text = "✕"
            textSize = 15f
            setTextColor(Color.parseColor("#FF4B6E"))
            setPadding((8 * density).toInt(), (4 * density).toInt(), (4 * density).toInt(), (4 * density).toInt())
            visibility = View.GONE
            setOnClickListener {
                val stopIntent = Intent(this@ColorSwitchAccessibilityService, ScreenVisionService::class.java).apply {
                    action = ScreenVisionService.ACTION_STOP
                }
                startService(stopIntent)
            }
        }

        pill.addView(bDot)
        pill.addView(gDot)
        pill.addView(status)
        pill.addView(playBtn)
        pill.addView(aBtn)
        pill.addView(sBtn)

        val hParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (16 * density).toInt()
            y = (108 * density).toInt()
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        pill.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = hParams.x
                    initialY = hParams.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 6 || abs(dy) > 6) {
                        hParams.x = initialX + dx
                        hParams.y = initialY + dy
                        try {
                            wm.updateViewLayout(pill, hParams)
                        } catch (_: Exception) {
                        }
                        true
                    } else {
                        false
                    }
                }
                else -> false
            }
        }

        try {
            // Add pill AFTER reticle so the floating bar stays clickable on top even in Aim Mode
            wm.addView(pill, hParams)
            hudView = pill
            hudLayoutParams = hParams
            ballDot = bDot
            gateDot = gDot
            statusText = status
            playPauseBtn = playBtn
            aimBtn = aBtn
            stopBtn = sBtn
            refreshOverlayHud()
        } catch (_: Exception) {
        }
    }

    private fun removeOverlayViews() {
        val wm = windowManager ?: return
        hudView?.let {
            try { wm.removeView(it) } catch (_: Exception) {}
        }
        reticleView?.let {
            try { wm.removeView(it) } catch (_: Exception) {}
        }
        hudView = null
        reticleView = null
        lastAimTouchable = false
    }

    private fun createDotDrawable(color: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(2, Color.WHITE)
        }
    }

    private class ReticleOverlayView(context: android.content.Context) : View(context) {
        private val density = context.resources.displayMetrics.density
        private var dragTarget = 0 // 0 = none, 1 = ball, 2 = gate

        private val dimPaint = Paint().apply {
            color = Color.parseColor("#44090C14")
            style = Paint.Style.FILL
        }
        private val ballPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#32E1F4")
            style = Paint.Style.STROKE
            strokeWidth = 3f * density
        }
        private val ballFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#3332E1F4")
            style = Paint.Style.FILL
        }
        private val gatePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F5DF18")
            style = Paint.Style.STROKE
            strokeWidth = 3f * density
        }
        private val gateFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#33F5DF18")
            style = Paint.Style.FILL
        }
        private val radarLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8832E1F4")
            style = Paint.Style.STROKE
            strokeWidth = 1.8f * density
            pathEffect = DashPathEffect(floatArrayOf(10f * density, 8f * density), 0f)
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 12f * density
            isFakeBoldText = true
        }
        private val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D9101524")
            style = Paint.Style.FILL
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cal = VisionServiceBridge.calibration.value
            val telemetry = VisionServiceBridge.liveTelemetry.value
            val isAiming = VisionServiceBridge.isAimingOverlay.value
            val isArabic = VisionServiceBridge.isArabic.value
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            if (isAiming) {
                canvas.drawRect(0f, 0f, w, h, dimPaint)
            }

            val bx = cal.ballZoneXRatio * w
            val by = if (isAiming || !cal.autoTrackBall) {
                cal.ballZoneYRatio * h
            } else {
                telemetry.trackedBallYRatio * h
            }
            val gx = cal.ballZoneXRatio * w
            val gy = cal.gateProbeYRatio * h

            // Radar connection line between ball and gate probe
            canvas.drawLine(bx, by, gx, gy, radarLinePaint)

            val ballR = if (isAiming) 26f * density else 16f * density
            val gateR = if (isAiming) 24f * density else 14f * density

            if (isAiming) {
                canvas.drawCircle(bx, by, ballR, ballFillPaint)
                canvas.drawCircle(gx, gy, gateR, gateFillPaint)
            }

            canvas.drawCircle(bx, by, ballR, ballPaint)
            canvas.drawCircle(gx, gy, gateR, gatePaint)
            canvas.drawLine(gx - gateR - 10f * density, gy, gx + gateR + 10f * density, gy, gatePaint)

            if (isAiming) {
                val ballTxt = if (isArabic) "الكرة" else "BALL"
                val gateTxt = if (isArabic) "البوابة" else "GATE"
                canvas.drawText(ballTxt, bx + ballR + 8f * density, by + 4f * density, labelPaint)
                canvas.drawText(gateTxt, gx + gateR + 8f * density, gy + 4f * density, labelPaint)

                val tip = if (isArabic) "اسحب الدوائر فوق الكرة والحاجز ثم اضغط 🎯 للحفظ" else "Drag rings over Ball & Gate, then tap 🎯 to lock"
                val topY = h * 0.86f
                canvas.drawRoundRect(
                    24f * density, topY, w - 24f * density, topY + 42f * density,
                    16f * density, 16f * density, bannerPaint
                )
                labelPaint.textAlign = Paint.Align.CENTER
                canvas.drawText(tip, w / 2f, topY + 26f * density, labelPaint)
                labelPaint.textAlign = Paint.Align.LEFT
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (!VisionServiceBridge.isAimingOverlay.value) return false
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return false

            val cal = VisionServiceBridge.calibration.value
            val bx = cal.ballZoneXRatio * w
            val by = cal.ballZoneYRatio * h
            val gy = cal.gateProbeYRatio * h
            val hitRadius = 52f * density

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val distBall = hypot(event.x - bx, event.y - by)
                    val distGate = hypot(event.x - bx, event.y - gy)
                    dragTarget = when {
                        distGate <= hitRadius && distGate <= distBall -> 2
                        distBall <= hitRadius -> 1
                        else -> {
                            // Tapping empty space locks aim mode
                            VisionServiceBridge.setAimingOverlay(false)
                            0
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragTarget == 1) {
                        val newX = (event.x / w).coerceIn(0.25f, 0.75f)
                        val newY = (event.y / h).coerceIn(0.45f, 0.84f)
                        VisionServiceBridge.updateCalibration(
                            cal.copy(ballZoneXRatio = newX, ballZoneYRatio = newY)
                        )
                        invalidate()
                        return true
                    } else if (dragTarget == 2) {
                        val newX = (event.x / w).coerceIn(0.25f, 0.75f)
                        val newY = (event.y / h).coerceIn(0.28f, 0.70f)
                        VisionServiceBridge.updateCalibration(
                            cal.copy(ballZoneXRatio = newX, gateProbeYRatio = newY)
                        )
                        invalidate()
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragTarget = 0
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }
}
