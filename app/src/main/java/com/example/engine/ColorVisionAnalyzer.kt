package com.example.engine

import com.example.model.AiDecisionState
import com.example.model.SwitchColor
import com.example.model.VisionCalibration
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class FrameAnalysisResult(
    val detectedBallColor: SwitchColor?,
    val detectedGateColor: SwitchColor?,
    val ballHue: Float,
    val gateHue: Float,
    val trackedBallXRatio: Float,
    val trackedBallYRatio: Float,
    val nearestObstacleYRatio: Float?,
    val ballConfidence: Float,
    val gateMatchConfidence: Float,
    val shouldHoverTap: Boolean,
    val shouldDashGate: Boolean,
    val decision: AiDecisionState
)

/**
 * High-speed HSV Computer Vision analyzer tuned for real Color Switch frames.
 * Key safeguards:
 * 1. Ball Isolation: Requires a compact solid monochromatic circle at centerX with dark background
 *    on outer flanks — rejecting wide Game Over banners, menu buttons, hollow title letters, and confetti.
 * 2. Vertical Obstacle Radar: Scans upward above the ball to locate the leading edge of the
 *    nearest obstacle arc and checks wide horizontal arc presence to avoid single-pixel noise.
 * 3. Safe Clearance Envelope: Prevents hover taps while inside the jump-apex collision zone of
 *    a mismatched obstacle.
 */
object ColorVisionAnalyzer {

    private const val MIN_SATURATION = 0.42f
    private const val MIN_VALUE = 0.44f

    fun argbToHsv(argb: Int, outHsv: FloatArray) {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f

        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC

        val hue = when {
            delta < 0.0001f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        val sat = if (maxC <= 0.0001f) 0f else delta / maxC
        outHsv[0] = hue
        outHsv[1] = sat
        outHsv[2] = maxC
    }

    fun hueDelta(h1: Float, h2: Float): Float {
        val diff = abs(h1 - h2) % 360f
        return if (diff > 180f) 360f - diff else diff
    }

    fun classifyHue(hue: Float, tolerance: Float): SwitchColor? {
        var bestColor: SwitchColor? = null
        var bestDist = Float.MAX_VALUE
        for (color in SwitchColor.entries) {
            val d = hueDelta(hue, color.hueCenter)
            if (d < bestDist) {
                bestDist = d
                bestColor = color
            }
        }
        return if (bestDist <= tolerance + 15f) bestColor else null
    }

    fun analyzeFrame(
        pixels: IntArray,
        width: Int,
        height: Int,
        calibration: VisionCalibration,
        previousBallColor: SwitchColor? = null,
        previousBallYRatio: Float? = null
    ): FrameAnalysisResult {
        if (width <= 8 || height <= 8 || pixels.size < width * height) {
            return FrameAnalysisResult(
                detectedBallColor = previousBallColor,
                detectedGateColor = null,
                ballHue = previousBallColor?.hueCenter ?: 0f,
                gateHue = 0f,
                trackedBallXRatio = calibration.ballZoneXRatio,
                trackedBallYRatio = previousBallYRatio ?: calibration.ballZoneYRatio,
                nearestObstacleYRatio = null,
                ballConfidence = 0f,
                gateMatchConfidence = 0f,
                shouldHoverTap = false,
                shouldDashGate = false,
                decision = AiDecisionState.IDLE
            )
        }

        val hsv = FloatArray(3)
        val centerX = (calibration.ballZoneXRatio * width).toInt().coerceIn(6, width - 7)

        // 1. Track Ball position & color via compact solid-circle blob detection
        // Stop above 0.86h to stay completely clear of bottom banner ads & menu buttons
        val defaultBallY = (height * calibration.ballZoneYRatio).toInt().coerceIn(6, height - 7)
        val searchTopY = if (calibration.autoTrackBall) {
            max(6, (height * 0.44f).toInt())
        } else {
            max(6, defaultBallY - 8)
        }
        val searchBottomY = if (calibration.autoTrackBall) {
            min(height - 7, (height * 0.85f).toInt())
        } else {
            min(height - 7, defaultBallY + 8)
        }

        var bestBlobScore = -1f
        var bestRowY = defaultBallY
        var bestBallHue = previousBallColor?.hueCenter ?: 0f
        var bestBallSamples = 0
        var bestCohesion = 0f

        // Core ball radius ~3.2% of screen width; dark-flank band ~7.5%..14% of screen width
        val coreHalfW = max(2, (width * 0.032f).toInt())
        val flankInnerW = max(coreHalfW + 3, (width * 0.075f).toInt())
        val flankOuterW = max(flankInnerW + 3, (width * 0.14f).toInt())
        val rowStep = 2

        var y = searchTopY
        while (y <= searchBottomY) {
            var coreSat = 0
            var coreTotal = 0
            var coreCos = 0f
            var coreSin = 0f
            var flankSat = 0
            var centerPixelSaturated = false

            // Check center pixel explicitly to reject hollow rings / hollow "O" logo letters
            argbToHsv(pixels[y * width + centerX], hsv)
            if (hsv[1] >= MIN_SATURATION && hsv[2] >= MIN_VALUE) {
                centerPixelSaturated = true
            }

            if (centerPixelSaturated) {
                val xStart = (centerX - flankOuterW).coerceAtLeast(0)
                val xEnd = (centerX + flankOuterW).coerceAtMost(width - 1)
                var x = xStart
                while (x <= xEnd) {
                    val dx = abs(x - centerX)
                    if (dx <= coreHalfW) {
                        coreTotal++
                        argbToHsv(pixels[y * width + x], hsv)
                        if (hsv[1] >= MIN_SATURATION && hsv[2] >= MIN_VALUE) {
                            coreSat++
                            val rad = Math.toRadians(hsv[0].toDouble())
                            coreCos += cos(rad).toFloat()
                            coreSin += sin(rad).toFloat()
                        }
                    } else if (dx >= flankInnerW) {
                        argbToHsv(pixels[y * width + x], hsv)
                        if (hsv[1] >= MIN_SATURATION && hsv[2] >= MIN_VALUE) {
                            flankSat++
                        }
                    }
                    x += 1
                }

                // A real solid ball fills its core (>= 65% of core pixels) and has dark outer flanks
                val coreFillRatio = if (coreTotal > 0) coreSat.toFloat() / coreTotal.toFloat() else 0f
                if (coreSat >= 2 && coreFillRatio >= 0.60f && flankSat <= 2) {
                    val mag = hypot(coreCos.toDouble(), coreSin.toDouble()).toFloat() / coreSat.toFloat()
                    val rowHue = ((Math.toDegrees(atan2(coreSin.toDouble(), coreCos.toDouble())).toFloat()) + 360f) % 360f
                    if (mag >= 0.72f) {
                        val yRatio = y.toFloat() / height.toFloat()
                        val colorContinuity = if (previousBallColor != null &&
                            hueDelta(rowHue, previousBallColor.hueCenter) <= calibration.hueTolerance
                        ) 2.5f else 0f
                        val posContinuity = if (previousBallYRatio != null &&
                            abs(yRatio - previousBallYRatio) <= 0.10f
                        ) 2.0f else 0f
                        val score = coreSat * mag + colorContinuity + posContinuity - flankSat * 1.5f
                        if (score > bestBlobScore) {
                            bestBlobScore = score
                            bestRowY = y
                            bestBallHue = rowHue
                            bestBallSamples = coreSat
                            bestCohesion = mag
                        }
                    }
                }
            }
            y += rowStep
        }

        // Verify vertical ball thickness (ball is at least ~3 pixels tall at downscaled res; rejects 1px confetti)
        var verticalRowsMatched = 0
        var refinedCos = 0f
        var refinedSin = 0f
        var refinedSamples = 0
        if (bestBallSamples > 0) {
            for (ry in (bestRowY - 3).coerceAtLeast(0)..(bestRowY + 3).coerceAtMost(height - 1)) {
                var rowHasMatch = false
                for (rx in (centerX - coreHalfW).coerceAtLeast(0)..(centerX + coreHalfW).coerceAtMost(width - 1)) {
                    argbToHsv(pixels[ry * width + rx], hsv)
                    if (hsv[1] >= MIN_SATURATION && hsv[2] >= MIN_VALUE &&
                        hueDelta(hsv[0], bestBallHue) <= calibration.hueTolerance + 10f
                    ) {
                        val rad = Math.toRadians(hsv[0].toDouble())
                        refinedCos += cos(rad).toFloat()
                        refinedSin += sin(rad).toFloat()
                        refinedSamples++
                        rowHasMatch = true
                    }
                }
                if (rowHasMatch) verticalRowsMatched++
            }
        }

        val ballFound = bestBallSamples >= 2 && verticalRowsMatched >= 2 && refinedSamples >= 3
        val finalBallHue = if (ballFound) {
            ((Math.toDegrees(atan2(refinedSin.toDouble(), refinedCos.toDouble())).toFloat()) + 360f) % 360f
        } else {
            previousBallColor?.hueCenter ?: 0f
        }
        val trackedBallYRatio = if (ballFound) {
            (bestRowY.toFloat() / height.toFloat()).coerceIn(0.40f, 0.86f)
        } else {
            previousBallYRatio ?: calibration.ballZoneYRatio
        }
        val ballConfidence = if (ballFound) ((refinedSamples / 16f) * bestCohesion).coerceIn(0.35f, 1f) else 0f
        val detectedBallColor = if (ballFound) classifyHue(finalBallHue, calibration.hueTolerance) else null

        // 2. Vertical Radar Scan above the ball for incoming obstacle arcs
        val activeBallY = (trackedBallYRatio * height).toInt()
        val gateHalfW = max(5, (width * 0.055f).toInt())
        val radarTopY = max(6, (height * 0.16f).toInt())
        val radarBottomY = max(radarTopY + 4, activeBallY - max(8, (height * 0.042f).toInt()))

        var nearestObstacleY: Int? = null
        var consecutiveColoredRows = 0
        var ryScan = radarBottomY
        while (ryScan >= radarTopY) {
            var rowColored = 0
            var gx = (centerX - gateHalfW).coerceAtLeast(0)
            val gxEnd = (centerX + gateHalfW).coerceAtMost(width - 1)
            while (gx <= gxEnd) {
                argbToHsv(pixels[ryScan * width + gx], hsv)
                if (hsv[1] >= MIN_SATURATION && hsv[2] >= MIN_VALUE) {
                    rowColored++
                }
                gx += 1
            }
            // Real Color Switch obstacles span wide horizontally and have solid stroke thickness
            if (rowColored >= max(4, gateHalfW / 2)) {
                consecutiveColoredRows++
                if (consecutiveColoredRows >= 2) {
                    nearestObstacleY = ryScan + 2
                    break
                }
            } else {
                consecutiveColoredRows = 0
            }
            ryScan -= 2
        }

        // Sample the obstacle's leading edge near nearestObstacleY (or fallback to calibrated probe line)
        val targetGateY = nearestObstacleY ?: (calibration.gateProbeYRatio * height).toInt().coerceIn(8, height - 9)
        var gateCos = 0f
        var gateSin = 0f
        var gateSamples = 0
        var directMatchSamples = 0
        val gateHalfH = max(4, (height * 0.015f).toInt())
        val activeBallColor = detectedBallColor ?: previousBallColor
        val activeBallHue = activeBallColor?.hueCenter ?: finalBallHue
        val hasValidBall = ballFound && activeBallColor != null

        for (gy in (targetGateY - gateHalfH).coerceAtLeast(0)..(targetGateY + gateHalfH).coerceAtMost(height - 1) step 1) {
            var gx = (centerX - gateHalfW).coerceAtLeast(0)
            val gxEnd = (centerX + gateHalfW).coerceAtMost(width - 1)
            while (gx <= gxEnd) {
                argbToHsv(pixels[gy * width + gx], hsv)
                if (hsv[1] >= MIN_SATURATION && hsv[2] >= MIN_VALUE) {
                    gateSamples++
                    val rad = Math.toRadians(hsv[0].toDouble())
                    gateCos += cos(rad).toFloat()
                    gateSin += sin(rad).toFloat()
                    if (hasValidBall && hueDelta(hsv[0], activeBallHue) <= calibration.hueTolerance) {
                        directMatchSamples++
                    }
                }
                gx += 2
            }
        }

        val gateHue = if (gateSamples > 0) {
            ((Math.toDegrees(atan2(gateSin.toDouble(), gateCos.toDouble())).toFloat()) + 360f) % 360f
        } else {
            0f
        }
        val detectedGateColor = if (gateSamples >= 4) classifyHue(gateHue, calibration.hueTolerance) else null

        val matchByHue = hasValidBall && gateSamples >= 4 &&
            hueDelta(activeBallHue, gateHue) <= calibration.hueTolerance
        val matchByClass = hasValidBall && activeBallColor == detectedGateColor
        val matchRatio = if (gateSamples > 0) directMatchSamples.toFloat() / gateSamples.toFloat() else 0f
        val gateMatchConfidence = max(
            if (matchByHue || matchByClass) 1f - (hueDelta(activeBallHue, gateHue) / 90f).coerceIn(0f, 0.45f) else 0f,
            matchRatio
        ).coerceIn(0f, 1f)

        val nearestObsRatio = nearestObstacleY?.let { it.toFloat() / height.toFloat() }
        val clearanceAboveBall = nearestObsRatio?.let { trackedBallYRatio - it } ?: 1f

        // Dash ONLY if ball is confirmed AND obstacle edge is within striking distance and matches color
        val inStrikeDistance = clearanceAboveBall in 0.035f..0.24f
        val shouldDashGate = hasValidBall && (matchByHue || matchByClass) && matchRatio >= 0.48f && inStrikeDistance

        // Hover ONLY if ball is confirmed, below hover target, and safely clear of mismatched obstacles
        val hoverFloorRatio = min(0.83f, calibration.ballZoneYRatio)
        val emergencyLowRatio = min(0.85f, calibration.ballZoneYRatio + 0.075f)
        val safeToHoverUp = clearanceAboveBall > 0.105f || trackedBallYRatio >= emergencyLowRatio
        val shouldHoverTap = hasValidBall && !shouldDashGate && trackedBallYRatio >= hoverFloorRatio && safeToHoverUp

        val decision = when {
            !hasValidBall -> AiDecisionState.IDLE
            shouldDashGate -> AiDecisionState.GATE_MATCH_DASH
            shouldHoverTap -> AiDecisionState.HOVERING
            else -> AiDecisionState.LOCKING_COLOR
        }

        return FrameAnalysisResult(
            detectedBallColor = detectedBallColor,
            detectedGateColor = detectedGateColor,
            ballHue = activeBallHue,
            gateHue = gateHue,
            trackedBallXRatio = calibration.ballZoneXRatio,
            trackedBallYRatio = trackedBallYRatio,
            nearestObstacleYRatio = nearestObsRatio,
            ballConfidence = ballConfidence,
            gateMatchConfidence = gateMatchConfidence,
            shouldHoverTap = shouldHoverTap,
            shouldDashGate = shouldDashGate,
            decision = decision
        )
    }
}
