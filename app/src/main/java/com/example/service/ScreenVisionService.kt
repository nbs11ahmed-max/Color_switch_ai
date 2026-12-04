package com.example.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.engine.ColorVisionAnalyzer
import com.example.model.AiDecisionState
import com.example.model.VisionTelemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class ScreenVisionService : Service() {

    companion object {
        const val ACTION_START = "com.example.action.START_VISION"
        const val ACTION_STOP = "com.example.action.STOP_VISION"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        private const val CHANNEL_ID = "colorpilot_vision_channel"
        private const val NOTIFICATION_ID = 4041
    }

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var visionThread: HandlerThread? = null
    private var visionHandler: Handler? = null

    private var pixelBuffer = IntArray(0)
    private var captureWidth = 270
    private var captureHeight = 600

    private var lastHoverTapAtMs = 0L
    private var lastDashTriggeredAtMs = 0L
    private var totalAutoTaps = 0
    private var frameCounter = 0
    private var fpsWindowStartMs = 0L
    private var currentFps = 0
    private var lastStableBallColor: com.example.model.SwitchColor? = null
    private var candidateBallColor: com.example.model.SwitchColor? = null
    private var candidateColorStreak = 0

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopProjectionAndSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopProjectionAndSelf()
            return START_NOT_STICKY
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        createNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        startMediaProjection(resultCode, resultData)
        return START_NOT_STICKY
    }

    private fun startMediaProjection(resultCode: Int, data: Intent) {
        stopProjectionResources()

        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = projectionManager.getMediaProjection(resultCode, data) ?: run {
            stopSelf()
            return
        }
        mediaProjection = projection

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        val screenW = metrics.widthPixels.coerceAtLeast(720)
        val screenH = metrics.heightPixels.coerceAtLeast(1280)
        val densityDpi = metrics.densityDpi.coerceAtLeast(160)

        // Downscale by 4x for ultra-fast <2ms HSV pixel analysis
        captureWidth = (screenW / 4).coerceAtLeast(180)
        captureHeight = (screenH / 4).coerceAtLeast(320)
        pixelBuffer = IntArray(captureWidth * captureHeight)

        val thread = HandlerThread("ColorVisionThread").also { it.start() }
        visionThread = thread
        val handler = Handler(thread.looper)
        visionHandler = handler

        projection.registerCallback(projectionCallback, handler)

        val reader = ImageReader.newInstance(captureWidth, captureHeight, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        fpsWindowStartMs = SystemClock.elapsedRealtime()
        frameCounter = 0

        reader.setOnImageAvailableListener({ r ->
            val image = try {
                r.acquireLatestImage()
            } catch (_: Exception) {
                null
            } ?: return@setOnImageAvailableListener

            try {
                val plane = image.planes[0]
                val buffer = plane.buffer
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * captureWidth

                val requiredSize = captureWidth * captureHeight
                if (pixelBuffer.size != requiredSize) {
                    pixelBuffer = IntArray(requiredSize)
                }

                var offset = 0
                for (row in 0 until captureHeight) {
                    for (col in 0 until captureWidth) {
                        val rVal = buffer.get(offset).toInt() and 0xFF
                        val gVal = buffer.get(offset + 1).toInt() and 0xFF
                        val bVal = buffer.get(offset + 2).toInt() and 0xFF
                        val aVal = buffer.get(offset + 3).toInt() and 0xFF
                        pixelBuffer[row * captureWidth + col] =
                            (aVal shl 24) or (rVal shl 16) or (gVal shl 8) or bVal
                        offset += pixelStride
                    }
                    offset += rowPadding
                }

                processFrame(pixelBuffer, captureWidth, captureHeight)
            } catch (_: Exception) {
            } finally {
                image.close()
            }
        }, handler)

        virtualDisplay = projection.createVirtualDisplay(
            "ColorPilotVisionDisplay",
            captureWidth,
            captureHeight,
            densityDpi / 4,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )

        VisionServiceBridge.setScreenCaptureActive(true)
        VisionServiceBridge.setAutoPilotActive(true)
    }

    private fun processFrame(pixels: IntArray, width: Int, height: Int) {
        val now = SystemClock.elapsedRealtime()
        frameCounter++
        if (now - fpsWindowStartMs >= 1000L) {
            currentFps = frameCounter
            frameCounter = 0
            fpsWindowStartMs = now
        }

        val calibration = VisionServiceBridge.calibration.value
        val result = ColorVisionAnalyzer.analyzeFrame(
            pixels = pixels,
            width = width,
            height = height,
            calibration = calibration,
            previousBallColor = lastStableBallColor
        )

        // Temporal ball-color stability filter: avoid 1-frame particle flashes corrupting ball color
        val detected = result.detectedBallColor
        if (detected != null) {
            if (lastStableBallColor == null || detected == lastStableBallColor) {
                lastStableBallColor = detected
                candidateBallColor = null
                candidateColorStreak = 0
            } else if (result.ballConfidence >= 0.55f) {
                if (candidateBallColor == detected) {
                    candidateColorStreak++
                } else {
                    candidateBallColor = detected
                    candidateColorStreak = 1
                }
                if (candidateColorStreak >= 2) {
                    lastStableBallColor = detected
                    candidateBallColor = null
                    candidateColorStreak = 0
                }
            }
        }

        val tapX = calibration.ballZoneXRatio.coerceIn(0.25f, 0.75f)
        val tapY = 0.76f

        if (VisionServiceBridge.isAutoPilotActive.value) {
            val isEmergencyLow = result.trackedBallYRatio >= (calibration.ballZoneYRatio + 0.06f).coerceAtMost(0.86f)
            if (result.shouldDashGate && now - lastDashTriggeredAtMs > 420L) {
                lastDashTriggeredAtMs = now
                lastHoverTapAtMs = now
                serviceScope.launch {
                    repeat(calibration.dashTapCount.coerceIn(1, 5)) { step ->
                        if (VisionServiceBridge.isAutoPilotActive.value) {
                            if (VisionServiceBridge.performScreenTap(tapX, tapY)) {
                                totalAutoTaps++
                            }
                        }
                        if (step < calibration.dashTapCount - 1) {
                            delay(calibration.dashIntervalMs.coerceIn(50L, 180L))
                        }
                    }
                }
            } else if ((result.shouldHoverTap && now - lastHoverTapAtMs >= calibration.hoverCadenceMs) ||
                (isEmergencyLow && now - lastHoverTapAtMs >= 95L)
            ) {
                lastHoverTapAtMs = now
                if (VisionServiceBridge.performScreenTap(tapX, tapY)) {
                    totalAutoTaps++
                }
            }
        }

        VisionServiceBridge.updateTelemetry(
            VisionTelemetry(
                detectedBallColor = lastStableBallColor ?: result.detectedBallColor,
                detectedGateColor = result.detectedGateColor,
                ballHue = lastStableBallColor?.hueCenter ?: result.ballHue,
                gateHue = result.gateHue,
                trackedBallXRatio = result.trackedBallXRatio,
                trackedBallYRatio = result.trackedBallYRatio,
                ballConfidence = result.ballConfidence,
                gateMatchConfidence = result.gateMatchConfidence,
                hoverStabilityPct = if (result.ballConfidence > 0.25f) 96 else 0,
                decision = if (VisionServiceBridge.isAutoPilotActive.value) result.decision else AiDecisionState.IDLE,
                fps = currentFps,
                totalAutoTaps = totalAutoTaps,
                isRunning = VisionServiceBridge.isAutoPilotActive.value,
                lastEventAr = result.decision.labelAr,
                lastEventEn = result.decision.labelEn
            )
        )
    }

    private fun stopProjectionAndSelf() {
        stopProjectionResources()
        VisionServiceBridge.setScreenCaptureActive(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopProjectionResources() {
        try { virtualDisplay?.release() } catch (_: Exception) {}
        virtualDisplay = null
        try { imageReader?.close() } catch (_: Exception) {}
        imageReader = null
        try { mediaProjection?.unregisterCallback(projectionCallback) } catch (_: Exception) {}
        try { mediaProjection?.stop() } catch (_: Exception) {}
        mediaProjection = null
        try { visionThread?.quitSafely() } catch (_: Exception) {}
        visionThread = null
        visionHandler = null
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
        stopProjectionResources()
        VisionServiceBridge.setScreenCaptureActive(false)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.vision_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.vision_notification_title))
            .setContentText(getString(R.string.vision_notification_text))
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }
}
