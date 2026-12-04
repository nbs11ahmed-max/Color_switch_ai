package com.example.model

import androidx.compose.ui.graphics.Color
import com.example.ui.theme.CyanSwitch
import com.example.ui.theme.MagentaSwitch
import com.example.ui.theme.VioletSwitch
import com.example.ui.theme.YellowSwitch

enum class SwitchColor(
    val displayNameAr: String,
    val displayNameEn: String,
    val colorInt: Int,
    val composeColor: Color,
    val hueCenter: Float
) {
    CYAN("سماوي", "Cyan", 0xFF32E1F4.toInt(), CyanSwitch, 186f),
    YELLOW("أصفر", "Yellow", 0xFFF5DF18.toInt(), YellowSwitch, 54f),
    MAGENTA("وردي", "Magenta", 0xFFFF0181.toInt(), MagentaSwitch, 329f),
    VIOLET("بنفسجي", "Violet", 0xFF8C13FB.toInt(), VioletSwitch, 272f);

    fun label(isArabic: Boolean): String = if (isArabic) displayNameAr else displayNameEn
}

enum class ObstacleType {
    RING,
    DOUBLE_RING,
    CROSS_GATE,
    SQUARE_FRAME
}

enum class AiDecisionState(
    val labelAr: String,
    val labelEn: String
) {
    IDLE("جاهز للبدء", "Ready"),
    HOVERING("ثبات ومنع السقوط", "Hovering Safely"),
    LOCKING_COLOR("مراقبة تطابق اللون", "Scanning Gate"),
    GATE_MATCH_DASH("تطابق! انطلاق عبر البوابة", "Match! Dashing Gate"),
    SWITCHING_COLOR("تحديث لون الكرة", "Color Switched"),
    MANUAL_CONTROL("تحكم يدوي", "Manual Control"),
    GAME_OVER("انتهت الجولة", "Round Over");

    fun label(isArabic: Boolean): String = if (isArabic) labelAr else labelEn
}

data class VisionCalibration(
    val ballZoneXRatio: Float = 0.50f,
    val ballZoneYRatio: Float = 0.73f,
    val gateProbeYRatio: Float = 0.48f,
    val hueTolerance: Float = 30f,
    val hoverCadenceMs: Long = 280L,
    val dashTapCount: Int = 2,
    val dashIntervalMs: Long = 85L,
    val autoTrackBall: Boolean = true,
    val showVisionOverlay: Boolean = true
)

data class VisionTelemetry(
    val detectedBallColor: SwitchColor? = null,
    val detectedGateColor: SwitchColor? = null,
    val ballHue: Float = 0f,
    val gateHue: Float = 0f,
    val trackedBallXRatio: Float = 0.50f,
    val trackedBallYRatio: Float = 0.67f,
    val ballConfidence: Float = 0f,
    val gateMatchConfidence: Float = 0f,
    val hoverStabilityPct: Int = 100,
    val decision: AiDecisionState = AiDecisionState.IDLE,
    val fps: Int = 60,
    val totalAutoTaps: Int = 0,
    val isRunning: Boolean = false,
    val lastEventAr: String = "في انتظار بدء الرؤية",
    val lastEventEn: String = "Waiting for vision stream"
)

data class AppStats(
    val bestAiScore: Int = 0,
    val bestManualScore: Int = 0,
    val totalGatesCleared: Int = 0,
    val isArabic: Boolean = true
)
