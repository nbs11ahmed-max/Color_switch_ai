package com.example.engine

import com.example.model.AiDecisionState
import com.example.model.SwitchColor
import com.example.model.VisionCalibration
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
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
 * Fast HSV Computer Vision analyzer designed for live Color Switch screen frames.
 * Key features for real-world gameplay:
 * 1. Compact monochromatic blob scoring to isolate the player ball from nearby rotating obstacles
 *    and multi-color switcher orbs.
 * 2. Vertical radar probing above the ball to detect both the nearest incoming obstacle edge
 *    (preventing premature hover jumps) and color-matched gate alignment.
 * 3. Circular hue distance + temporal stability hysteresis to ignore brief particle flashes.
 */
object ColorVisionAnalyzer {

    private const val MIN_SATURATION = 0.40f
    private const val MIN_VALUE = 0.42f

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
        return if (bestDist <= tolerance + 16f) bestColor else null
    }

    fun analyzeFrame(
        pixels: IntArray,
        width: Int,
        height: Int,
        calibration: VisionCalibration,
        previousBallColor: SwitchColor? = null
    ): FrameAnalysisResult {
        if (width <= 8 || height <= 8 || pixels.size < width * height) {
            return FrameAnalysisResult(
                detectedBallColor = previousBallColor,
                detectedGateColor = null,
                ballHue = previousBallColor?.hueCenter ?: 0f,
                gateHue = 0f,
                trackedBallXRatio = calibration.ballZoneXRatio,
                trackedBallYRatio = calibration.ballZoneYRatio,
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

        // 1. Track Ball position & color via compact monochromatic blob scoring
        val defaultBallY = (height * calibration.ballZoneYRatio).toInt().coerceIn(6, height - 7)
        val searchTopY = if (calibration.autoTrackBall) {
            max(6, (height * (calibration.ballZoneYRatio - 0.11f)).toInt())
        } else {
            max(6, defaultBallY - 8)
        }
        val searchBottomY = if (calibration.autoTrackBall) {
            min(height - 7, (height * min(0.86f, calibration.ballZoneYRatio + 0.12f)).toInt())
        } else {
            min(height - 7, defaultBallY + 8)
        }

        var bestBlobScore = -1f
        var bestRowY = defaultBallY
        var bestBallHue = previousBallColor?.hueCenter ?: 0f
        var bestBallSamples = 0
        var bestCohesion = 0f

        val innerHalfW = max(3, (width * 0.025f).toInt())
        val outerHalfW = max(innerHalfW + 4, (width * 0.075f).toInt())
        val rowStep = if (calibration.autoTrackBall) 2 else 1

        var y = searchTopY
        while (y <= searchBottomY) {
            var innerSat = 0
            var innerCos = 0f
            var innerSin = 0f
            var outerFlankSat = 0

            val xStart = (centerX - outerHalfW).coerceAtLeast(0)
            val xEnd = (centerX + outerHalfW).coerceAtMost(width - 1)
            var x = xStart
            while (x <= xEnd) {
                val pixel = pixels[y * width + x]
                argbToHsv(pixel, hsv)
                if (hsv[1] >= MIN_SATURATION && hsv[2] >= MIN_VALUE) {
                    if (abs(x - centerX) <= innerHalfW) {
                        innerSat++
                        val rad = Math.toRadians(hsv[0].toDouble())
                        innerCos += cos(rad).toFloat()
                        innerSin += sin(rad).toFloat()
                    } else {
                        outerFlankSat++
                    }
                }
                x += 2
            }

            if (innerSat >= 2) {
                // Resultant length (0..1): ~1.0 for single-color ball, low for multi-color switcher orb
                val mag = kotlin.math.hypot(innerCos.toDouble(), innerSin.toDouble()).toFloat() / innerSat.toFloat()
                val rowHue = ((Math.toDegrees(atan2(innerSin.toDouble(), innerCos.toDouble())).toFloat()) + 360f) % 360f
                // Reject wide horizontal obstacle bars (high outerFlankSat) and multi-color orbs (low mag)
                val compactnessBonus = innerSat.toFloat() - outerFlankSat.toFloat() * 0.55f
                val continuityBonus = if (previousBallColor != null && hueDelta(rowHue, previousBallColor.hueCenter) <= calibration.hueTolerance) 1.5f else 0f
                val score = compactnessBonus * mag + continuityBonus
                if (mag >= 0.65f && score > bestBlobScore) {
                    bestBlobScore = score
                    bestRowY = y
                    bestBallHue = rowHue
                    bestBallSamples = innerSat
                    bestCohesion = mag
                }
            }
            y += rowStep
        }

        // Refine ball color across a tiny vertical neighborhood around bestRowY
        var refinedCos = 0f
        var refinedSin = 0f
        var refinedSamples = 0
        if (bestBallSamples > 0) {
            for (ry in (bestRowY - 3).coerceAtLeast(0)..(bestRowY + 3).coerceAtMost(height - 1)) {
                var rx = (centerX - innerHalfW).coerceAtLeast(0)
                val rxEnd = (centerX + innerHalfW).coerceAtMost(width - 1)
                while (rx <= rxEnd) {
                    argbToHsv(pixels[ry * width + rx], hsv)
                    if (hsv[1] >= MIN_SATURATION && hsv[2] >= MIN_VALUE) {
                        if (hueDelta(hsv[0], bestBallHue) <= calibration.hueTolerance + 10f) {
                            val rad = Math.toRadians(hsv[0].toDouble())
                            refinedCos += cos(rad).toFloat()
                            refinedSin += sin(rad).toFloat()
                            refinedSamples++
                        }
                    }
                    rx += 2
                }
            }
        }

        val finalBallHue = if (refinedSamples >= 3) {
            ((Math.toDegrees(atan2(refinedSin.toDouble(), refinedCos.toDouble())).toFloat()) + 360f) % 360f
        } else {
            bestBallHue
        }
        val ballSamples = max(bestBallSamples, refinedSamples)
        val trackedBallYRatio = (bestRowY.toFloat() / height.toFloat()).coerceIn(0.42f, 0.88f)
        val ballConfidence = if (ballSamples >= 3) ((ballSamples / 14f) * bestCohesion).coerceIn(0.25f, 1f) else 0f
        val classifiedBall = if (ballSamples >= 3) classifyHue(finalBallHue, calibration.hueTolerance) else null
        val detectedBallColor = classifiedBall ?: if (ballSamples < 2) previousBallColor else null

        // 2. Vertical Radar Scan above ball to find nearest incoming obstacle & gate probe arc
        val gateHalfW = max(6, (width * 0.045f).toInt())
        val radarTopY = max(6, ((calibration.gateProbeYRatio - 0.06f) * height).toInt())
        val radarBottomY = max(radarTopY + 4, bestRowY - max(10, (height * 0.045f).toInt()))

        var nearestObstacleY: Int? = null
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
                gx += 2
            }
            if (rowColored >= 3) {
                nearestObstacleY = ryScan
                break
            }
            ryScan -= 2
        }

        // Probe either the nearest obstacle edge if within radar band, or the calibrated gateProbeY
        val targetGateY = nearestObstacleY ?: (calibration.gateProbeYRatio * height).toInt().coerceIn(8, height - 9)
        var gateCos = 0f
        var gateSin = 0f
        var gateSamples = 0
        var directMatchSamples = 0
        val gateHalfH = max(5, (height * 0.018f).toInt())
        val activeBallHue = detectedBallColor?.hueCenter ?: finalBallHue
        val hasValidBall = detectedBallColor != null || ballSamples >= 3

        for (gy in (targetGateY - gateHalfH).coerceAtLeast(0)..(targetGateY + gateHalfH).coerceAtMost(height - 1) step 2) {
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
        val matchByClass = detectedBallColor != null && detectedBallColor == detectedGateColor
        val matchRatio = if (gateSamples > 0) directMatchSamples.toFloat() / gateSamples.toFloat() else 0f
        val gateMatchConfidence = max(
            if (matchByHue || matchByClass) 1f - (hueDelta(activeBallHue, gateHue) / 90f).coerceIn(0f, 0.45f) else 0f,
            matchRatio
        ).coerceIn(0f, 1f)

        val shouldDashGate = (matchByHue || matchByClass) && matchRatio >= 0.45f

        val nearestObsRatio = nearestObstacleY?.let { it.toFloat() / height.toFloat() }
        val clearanceAboveBall = nearestObsRatio?.let { trackedBallYRatio - it } ?: 1f
        val hoverFloorRatio = min(0.84f, calibration.ballZoneYRatio + 0.012f)
        val emergencyLowRatio = min(0.86f, calibration.ballZoneYRatio + 0.065f)
        // Hover only when safe clearance exists below obstacle OR emergency anti-fall save
        val safeToHoverUp = clearanceAboveBall > 0.065f || trackedBallYRatio >= emergencyLowRatio
        val shouldHoverTap = !shouldDashGate && trackedBallYRatio >= hoverFloorRatio && safeToHoverUp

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
