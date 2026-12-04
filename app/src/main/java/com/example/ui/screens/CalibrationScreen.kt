package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.AppStats
import com.example.model.SwitchColor
import com.example.model.VisionCalibration
import com.example.ui.theme.CyanSwitch
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.YellowSwitch
import kotlin.math.roundToInt

@Composable
fun CalibrationScreen(
    stats: AppStats,
    calibration: VisionCalibration,
    onUpdateCalibration: (VisionCalibration) -> Unit,
    onResetCalibration: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isArabic = stats.isArabic

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = CyanSwitch)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isArabic) "معايرة الرؤية والتوقيت" else "Vision & Timing Calibration",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                }
                OutlinedButton(
                    onClick = onResetCalibration,
                    modifier = Modifier.testTag("reset_calibration_button")
                ) {
                    Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (isArabic) "افتراضي" else "Reset")
                }
            }

            // Live Visual Phone Diagram Preview
            Card(
                colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
                shape = RoundedCornerShape(20.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 115.dp, height = 210.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(ObsidianBg)
                            .border(1.5.dp, ObsidianBorder, RoundedCornerShape(18.dp))
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val cx = size.width * calibration.ballZoneXRatio
                            val gateY = size.height * calibration.gateProbeYRatio
                            val ballY = size.height * calibration.ballZoneYRatio

                            // Mock Color Ring centered near gate probe
                            val ringCenter = Offset(size.width * 0.5f, gateY - 26f)
                            val ringR = 32f
                            for (i in 0..3) {
                                drawArc(
                                    color = SwitchColor.entries[i].composeColor.copy(alpha = 0.85f),
                                    startAngle = -i * 90f,
                                    sweepAngle = -90f,
                                    useCenter = false,
                                    topLeft = Offset(ringCenter.x - ringR, ringCenter.y - ringR),
                                    size = Size(ringR * 2f, ringR * 2f),
                                    style = Stroke(width = 9f, cap = StrokeCap.Butt)
                                )
                            }

                            // Auto-Track Vertical Search Band
                            if (calibration.autoTrackBall) {
                                drawLine(
                                    color = CyanSwitch.copy(alpha = 0.35f),
                                    start = Offset(cx, size.height * 0.56f),
                                    end = Offset(cx, size.height * 0.84f),
                                    strokeWidth = 2f,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                                )
                            }

                            // Gate Probe Marker
                            drawCircle(
                                color = YellowSwitch,
                                radius = 9f,
                                center = Offset(cx, gateY),
                                style = Stroke(width = 2.5f)
                            )
                            drawLine(
                                color = YellowSwitch,
                                start = Offset(cx - 18f, gateY),
                                end = Offset(cx + 18f, gateY),
                                strokeWidth = 2f
                            )

                            // Ball Zone Marker
                            drawCircle(color = CyanSwitch, radius = 7f, center = Offset(cx, ballY))
                            drawCircle(
                                color = Color.White,
                                radius = 12f,
                                center = Offset(cx, ballY),
                                style = Stroke(width = 2f)
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (isArabic) "مناطق الفحص البصري" else "Optical Probe Zones",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        LegendRow(
                            color = CyanSwitch,
                            text = if (isArabic) "نقطة رصد الكرة وتثبيت الارتفاع" else "Ball Tracker & Hover Line"
                        )
                        LegendRow(
                            color = YellowSwitch,
                            text = if (isArabic) "مجس لون البوابة القادمة" else "Incoming Gate Sensor"
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        // Presets
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AssistChip(
                                onClick = { onUpdateCalibration(VisionCalibration()) },
                                label = { Text(if (isArabic) "كلاسيكي" else "Classic", style = MaterialTheme.typography.labelSmall) },
                                colors = AssistChipDefaults.assistChipColors(containerColor = ObsidianSurfaceHigh)
                            )
                            AssistChip(
                                onClick = {
                                    onUpdateCalibration(
                                        calibration.copy(
                                            hoverCadenceMs = 135L,
                                            dashTapCount = 4,
                                            dashIntervalMs = 68L,
                                            hueTolerance = 32f
                                        )
                                    )
                                },
                                label = { Text(if (isArabic) "سريع" else "Turbo", style = MaterialTheme.typography.labelSmall) },
                                colors = AssistChipDefaults.assistChipColors(containerColor = ObsidianSurfaceHigh)
                            )
                        }
                    }
                }
            }

            // Sliders Card: Position & Probe
            Card(
                colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
                shape = RoundedCornerShape(18.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CalibrationSlider(
                        label = if (isArabic) "موقع الكرة العمودي (Y)" else "Ball Hover Height (Y)",
                        valueText = "${(calibration.ballZoneYRatio * 100).roundToInt()}%",
                        value = calibration.ballZoneYRatio,
                        range = 0.50f..0.82f,
                        onValueChange = { onUpdateCalibration(calibration.copy(ballZoneYRatio = it)) }
                    )
                    CalibrationSlider(
                        label = if (isArabic) "موقع مجس البوابة (Y)" else "Gate Sensor Height (Y)",
                        valueText = "${(calibration.gateProbeYRatio * 100).roundToInt()}%",
                        value = calibration.gateProbeYRatio,
                        range = 0.35f..0.68f,
                        onValueChange = { onUpdateCalibration(calibration.copy(gateProbeYRatio = it)) }
                    )
                    CalibrationSlider(
                        label = if (isArabic) "حساسية مطابقة اللون (Hue)" else "Color Hue Tolerance",
                        valueText = "±${calibration.hueTolerance.roundToInt()}°",
                        value = calibration.hueTolerance,
                        range = 14f..45f,
                        onValueChange = { onUpdateCalibration(calibration.copy(hueTolerance = it)) }
                    )
                }
            }

            // Sliders Card: Hover & Dash Timing
            Card(
                colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
                shape = RoundedCornerShape(18.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CalibrationSlider(
                        label = if (isArabic) "فاصل نقرات الثبات (ms)" else "Hover Tap Cadence (ms)",
                        valueText = "${calibration.hoverCadenceMs} ms",
                        value = calibration.hoverCadenceMs.toFloat(),
                        range = 100f..260f,
                        onValueChange = { onUpdateCalibration(calibration.copy(hoverCadenceMs = it.toLong())) }
                    )
                    CalibrationSlider(
                        label = if (isArabic) "عدد نقرات العبور عند التطابق" else "Gate Dash Tap Burst",
                        valueText = "${calibration.dashTapCount}",
                        value = calibration.dashTapCount.toFloat(),
                        range = 1f..5f,
                        onValueChange = { onUpdateCalibration(calibration.copy(dashTapCount = it.roundToInt())) }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isArabic) "تتبع الكرة التلقائي" else "Auto-Track Ball Position",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = if (isArabic) "يبحث عن الكرة عمودياً ويمنع سقوطها" else "Tracks ball Y dynamically to prevent drops",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = calibration.autoTrackBall,
                            onCheckedChange = { onUpdateCalibration(calibration.copy(autoTrackBall = it)) },
                            modifier = Modifier.testTag("auto_track_switch")
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun LegendRow(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = text, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
    }
}

@Composable
private fun CalibrationSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
            Text(text = valueText, style = MaterialTheme.typography.labelMedium, color = CyanSwitch)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = CyanSwitch,
                activeTrackColor = CyanSwitch,
                inactiveTrackColor = ObsidianSurfaceHigh
            )
        )
    }
}
