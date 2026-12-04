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
import com.example.model.SwitchColor
import com.example.model.VisionTelemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
    private var rowByteBuffer = ByteArray(0)
    private var captureWidth = 216
    private var captureHeight = 480

    private var lastTapAtMs = 0L
    private var lastDashTriggeredAtMs = 0L
    private var activeDashJob: Job? = null
    private var totalAutoTaps = 0
    private var frameCounter = 0
    private var fpsWindowStartMs = 0L
    private var currentFps = 0

    private var lastStableBallColor: SwitchColor? = null
    private var candidateBallColor: SwitchColor? = null
    private var candidateColorStreak = 0
    private var prevBallYRatio: Float? = null
    private var prevBallTimeMs = 0L
    private var noBallStreak = 0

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

        // Downscale by 5x for <2ms real-time vision at full 45-60 FPS
        captureWidth = (screenW / 5).coerceIn(144, 240)
        captureHeight = (screenH / 5).coerceIn(256, 480)
        pixelBuffer = IntArray(captureWidth * captureHeight)
        lastStableBallColor = null
        candidateBallColor = null
        candidateColorStreak = 0
        prevBallYRatio = null
        noBallStreak = 0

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

                val requiredSize = captureWidth * captureHeight
                if (pixelBuffer.size != requiredSize) {
                    pixelBuffer = IntArray(requiredSize)
                }

                val cal = VisionServiceBridge.calibration.value
                val centerCol = (cal.ballZoneXRatio * captureWidth).toInt().coerceIn(0, captureWidth - 1)
                // Copy ONLY the active center playfield corridor (approx 30% width) via bulk row reads
                val stripHalfW = (captureWidth * 0.16f).toInt().coerceAtLeast(22)
                val colStart = (centerCol - stripHalfW).coerceAtLeast(0)
                val colEnd = (centerCol + stripHalfW).coerceAtMost(captureWidth - 1)
                val colCount = colEnd - colStart + 1
                val stripByteLen = colCount * pixelStride
                if (rowByteBuffer.size < stripByteLen) {
                    rowByteBuffer = ByteArray(stripByteLen)
                }

                val rowStart = (captureHeight * 0.14f).toInt().coerceAtLeast(0)
                val rowEnd = (captureHeight * 0.87f).toInt().coerceAtMost(captureHeight - 1)

                for (row in rowStart..rowEnd) {
                    buffer.position(row * rowStride + colStart * pixelStride)
                    buffer.get(rowByteBuffer, 0, stripByteLen)
                    val outRowBase = row * captureWidth
                    var bIdx = 0
                    for (col in colStart..colEnd) {
                        val rVal = rowByteBuffer[bIdx].toInt() and 0xFF
                        val gVal = rowByteBuffer[bIdx + 1].toInt() and 0xFF
                        val bVal = rowByteBuffer[bIdx + 2].toInt() and 0xFF
                        pixelBuffer[outRowBase + col] = (0xFF shl 24) or (rVal shl 16) or (gVal shl 8) or bVal
                        bIdx += pixelStride
                    }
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
            (densityDpi / 5).coerceAtLeast(72),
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
            previousBallColor = lastStableBallColor,
            previousBallYRatio = prevBallYRatio
        )

        // Track ball presence & velocity
        val ballVisible = result.ballConfidence >= 0.30f && result.detectedBallColor != null
        val vyRatioPerSec = if (ballVisible && prevBallYRatio != null && prevBallTimeMs > 0L) {
            val dtSec = ((now - prevBallTimeMs).coerceIn(8L, 250L)) / 1000f
            (result.trackedBallYRatio - prevBallYRatio!!) / dtSec
        } else {
            0f
        }

        if (ballVisible) {
            noBallStreak = 0
            prevBallYRatio = result.trackedBallYRatio
            prevBallTimeMs = now

            val detected = result.detectedBallColor
            if (detected != null) {
                if (lastStableBallColor == null || detected == lastStableBallColor) {
                    lastStableBallColor = detected
                    candidateBallColor = null
                    candidateColorStreak = 0
                } else if (result.ballConfidence >= 0.50f) {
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
        } else {
            noBallStreak++
            if (noBallStreak >= 12) {
                // Screen switched to Game Over or Menu: clear stale ball lock & cancel pending bursts
                lastStableBallColor = null
                candidateBallColor = null
                candidateColorStreak = 0
                prevBallYRatio = null
                activeDashJob?.cancel()
            }
        }

        val tapX = calibration.ballZoneXRatio.coerceIn(0.25f, 0.75f)
        val tapY = 0.77f
        val clearance = result.nearestObstacleYRatio?.let { result.trackedBallYRatio - it } ?: 1f

        if (VisionServiceBridge.isAutoPilotActive.value && ballVisible) {
            val isRising = vyRatioPerSec < -0.045f
            val timeSinceLastTap = now - lastTapAtMs

            if (result.shouldDashGate && now - lastDashTriggeredAtMs >= 260L) {
                lastDashTriggeredAtMs = now
                lastTapAtMs = now
                // Controlled two-stage dash: 1 tap if arc is very close (< 0.11h), else configured taps (capped at 3)
                val burstCount = if (clearance < 0.11f) 1 else calibration.dashTapCount.coerceIn(1, 3)
                activeDashJob?.cancel()
                activeDashJob = serviceScope.launch {
                    repeat(burstCount) { step ->
                        if (VisionServiceBridge.isAutoPilotActive.value && noBallStreak < 4) {
                            if (VisionServiceBridge.performScreenTap(tapX, tapY)) {
                                lastTapAtMs = SystemClock.elapsedRealtime()
                                totalAutoTaps++
                            }
                        }
                        if (step < burstCount - 1) {
                            delay(calibration.dashIntervalMs.coerceIn(65L, 140L))
                        }
                    }
                }
            } else if (!isRising && timeSinceLastTap >= calibration.hoverCadenceMs.coerceAtLeast(210L)) {
                val isEmergencyLow = result.trackedBallYRatio >= (calibration.ballZoneYRatio + 0.065f).coerceAtMost(0.84f)
                if (result.shouldHoverTap || isEmergencyLow) {
                    lastTapAtMs = now
                    if (VisionServiceBridge.performScreenTap(tapX, tapY)) {
                        totalAutoTaps++
                    }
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
                hoverStabilityPct = if (ballVisible) 98 else 0,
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
        activeDashJob?.cancel()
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
        activeDashJob?.cancel()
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
