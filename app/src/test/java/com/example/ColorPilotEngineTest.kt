package com.example

import com.example.engine.ColorSwitchEngine
import com.example.engine.ColorVisionAnalyzer
import com.example.model.SwitchColor
import com.example.model.VisionCalibration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ColorPilotEngineTest {

    @Test
    fun aiPilotClearsManyObstaclesWithoutLosing() {
        for (seed in intArrayOf(42, 99, 777)) {
            val engine = ColorSwitchEngine(Random(seed))
            val calibration = VisionCalibration()
            val trace = ArrayDeque<String>(40)

            for (frame in 0 until 10800) {
                engine.step(1f / 60f, calibration)
                val s = engine.state
                val obs = s.obstacles.minByOrNull { kotlin.math.abs(it.y - s.ballY) }
                val line = "seed=$seed f=$frame y=${"%.1f".format(s.ballY)} vy=${"%.1f".format(s.ballVy)} col=${s.ballColor} score=${s.score} dec=${s.telemetry.decision} obs=${obs?.type}@${obs?.y?.toInt()} rot=${obs?.rotationDeg?.toInt()}"
                if (trace.size >= 35) trace.removeFirst()
                trace.addLast(line)
                if (s.isGameOver) {
                    throw AssertionError("Seed $seed died at frame $frame: ${s.telemetry.lastEventEn}\n" + trace.joinToString("\n"))
                }
            }

            val state = engine.state
            assertFalse(state.isGameOver)
            assertTrue(
                "Seed $seed: AI should clear at least 30 obstacles, got ${state.score} | final: y=${state.ballY} vy=${state.ballVy} col=${state.ballColor} dec=${state.telemetry.decision} event=${state.telemetry.lastEventEn}",
                state.score >= 30
            )
        }
    }

    @Test
    fun colorVisionAnalyzerDetectsMatchingBallAndGate() {
        val width = 100
        val height = 200
        val pixels = IntArray(width * height) { 0xFF090C14.toInt() }
        val cal = VisionCalibration(
            ballZoneXRatio = 0.50f,
            ballZoneYRatio = 0.70f,
            gateProbeYRatio = 0.50f,
            autoTrackBall = false
        )

        val ballColor = SwitchColor.MAGENTA.colorInt
        for (y in 135..145) {
            for (x in 45..55) {
                pixels[y * width + x] = ballColor
            }
        }
        for (y in 95..105) {
            for (x in 40..60) {
                pixels[y * width + x] = ballColor
            }
        }

        val result = ColorVisionAnalyzer.analyzeFrame(pixels, width, height, cal)
        assertEquals(SwitchColor.MAGENTA, result.detectedBallColor)
        assertEquals(SwitchColor.MAGENTA, result.detectedGateColor)
        assertTrue("Should dash when gate matches ball color", result.shouldDashGate)
    }

    @Test
    fun colorVisionAnalyzerIsolatesBallFromMismatchedObstacle() {
        val width = 120
        val height = 240
        val pixels = IntArray(width * height) { 0xFF090C14.toInt() }
        val cal = VisionCalibration(
            ballZoneXRatio = 0.50f,
            ballZoneYRatio = 0.67f,
            gateProbeYRatio = 0.54f,
            autoTrackBall = true
        )

        // Draw compact MAGENTA ball at y=162..168, x=57..63 (center=60, 0.687h)
        for (y in 162..168) {
            for (x in 57..63) {
                pixels[y * width + x] = SwitchColor.MAGENTA.colorInt
            }
        }
        // Draw wide horizontal CYAN obstacle arc right above at y=132..138, x=25..95
        for (y in 132..138) {
            for (x in 25..95) {
                pixels[y * width + x] = SwitchColor.CYAN.colorInt
            }
        }

        val result = ColorVisionAnalyzer.analyzeFrame(pixels, width, height, cal)
        assertEquals(SwitchColor.MAGENTA, result.detectedBallColor)
        assertEquals(SwitchColor.CYAN, result.detectedGateColor)
        assertFalse("Should not dash when obstacle arc mismatches ball", result.shouldDashGate)
    }

    @Test
    fun colorVisionAnalyzerRejectsHollowLogoAndGameOverBanner() {
        val width = 120
        val height = 240
        val pixels = IntArray(width * height) { 0xFF282828.toInt() }
        val cal = VisionCalibration(autoTrackBall = true)

        // 1. Hollow 'O' ring at y=132..144 (dark center at x=60, colored left/right flanks)
        for (y in 134..142) {
            pixels[y * width + 54] = SwitchColor.CYAN.colorInt
            pixels[y * width + 55] = SwitchColor.CYAN.colorInt
            pixels[y * width + 65] = SwitchColor.CYAN.colorInt
            pixels[y * width + 66] = SwitchColor.CYAN.colorInt
        }
        // Solid VIOLET ball at y=182..190, x=57..63 (0.775h)
        for (y in 182..190) {
            for (x in 57..63) {
                pixels[y * width + x] = SwitchColor.VIOLET.colorInt
            }
        }
        // Real CYAN obstacle arc above at y=90..98, x=30..90
        for (y in 90..98) {
            for (x in 30..90) {
                pixels[y * width + x] = SwitchColor.CYAN.colorInt
            }
        }

        val playResult = ColorVisionAnalyzer.analyzeFrame(pixels, width, height, cal)
        assertEquals(SwitchColor.VIOLET, playResult.detectedBallColor)
        assertEquals(SwitchColor.CYAN, playResult.detectedGateColor)
        assertFalse("Must not dash into mismatched CYAN gate", playResult.shouldDashGate)

        // 2. Game Over screen: wide orange BEST SCORE bar across screen, no compact ball
        val gameOverPixels = IntArray(width * height) { 0xFF282828.toInt() }
        for (y in 105..120) {
            for (x in 0 until width) {
                gameOverPixels[y * width + x] = SwitchColor.YELLOW.colorInt
            }
        }
        for (y in 175..195) {
            for (x in 25..95) {
                gameOverPixels[y * width + x] = SwitchColor.MAGENTA.colorInt
            }
        }
        val gameOverResult = ColorVisionAnalyzer.analyzeFrame(gameOverPixels, width, height, cal)
        assertFalse("Must not hover-tap on Game Over screen", gameOverResult.shouldHoverTap)
        assertFalse("Must not dash-tap on Game Over screen", gameOverResult.shouldDashGate)
    }
}
