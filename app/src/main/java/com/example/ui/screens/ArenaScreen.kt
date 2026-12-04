package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.ArenaGameState
import com.example.engine.ColorSwitchEngine
import com.example.engine.ObstacleEntity
import com.example.model.AiDecisionState
import com.example.model.AppStats
import com.example.model.ObstacleType
import com.example.model.SwitchColor
import com.example.model.VisionCalibration
import com.example.ui.theme.CyanSwitch
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh
import com.example.ui.theme.SuccessEmerald
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.YellowSwitch
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun ArenaScreen(
    arenaState: ArenaGameState,
    stats: AppStats,
    calibration: VisionCalibration,
    onStepFrame: (Float) -> Unit,
    onManualTap: () -> Unit,
    onToggleAi: (Boolean) -> Unit,
    onCycleSpeed: () -> Unit,
    onTogglePause: () -> Unit,
    onReset: (Boolean) -> Unit,
    onToggleOverlay: (Boolean) -> Unit,
    onToggleLanguage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isArabic = stats.isArabic
    var showHud by remember(calibration.showVisionOverlay) { mutableStateOf(calibration.showVisionOverlay) }

    LaunchedEffect(arenaState.isPaused, arenaState.isGameOver) {
        var lastNanos = 0L
        while (!arenaState.isPaused && !arenaState.isGameOver) {
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val dtSec = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.032f)
                    onStepFrame(dtSec)
                }
                lastNanos = frameNanos
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF06080E), ObsidianBg, Color(0xFF0C1120))
                )
            )
            .pointerInput(arenaState.isAiEnabled, arenaState.isGameOver) {
                detectTapGestures(
                    onPress = {
                        if (!arenaState.isAiEnabled && !arenaState.isGameOver) {
                            onManualTap()
                        }
                    }
                )
            }
    ) {
        // 1. Live Color Switch + AI Vision Radar Canvas
        Canvas(modifier = Modifier.fillMaxSize()) {
            val scale = size.height / ColorSwitchEngine.VIEWPORT_HEIGHT
            val centerX = size.width * 0.5f
            val cameraY = arenaState.cameraY

            fun worldToScreen(wx: Float, wy: Float): Offset {
                val sx = centerX + wx * scale
                val sy = size.height - (wy - cameraY) * scale
                return Offset(sx, sy)
            }

            // Subtle vertical HUD grid lines
            val gridColor = Color.White.copy(alpha = 0.035f)
            drawLine(gridColor, Offset(centerX, 0f), Offset(centerX, size.height), strokeWidth = 1.5f)
            drawLine(gridColor, Offset(centerX - 150f * scale, 0f), Offset(centerX - 150f * scale, size.height), strokeWidth = 1f)
            drawLine(gridColor, Offset(centerX + 150f * scale, 0f), Offset(centerX + 150f * scale, size.height), strokeWidth = 1f)

            // Draw Obstacles, Stars, and Switchers
            for (obs in arenaState.obstacles) {
                drawObstacle(obs, ::worldToScreen, scale)

                if (obs.hasStar && !obs.starCollected) {
                    val starPos = worldToScreen(0f, obs.y)
                    drawStarIcon(starPos, 15f * scale)
                }

                if (obs.hasSwitcher && !obs.switcherCollected) {
                    val swPos = worldToScreen(0f, obs.switcherY)
                    drawColorSwitcherOrb(swPos, 17f * scale, obs.rotationDeg * 1.4f)
                }
            }

            // Draw Ball Trail
            for (tp in arenaState.trail) {
                val pos = worldToScreen(0f, tp.y)
                drawCircle(
                    color = tp.color.composeColor.copy(alpha = tp.alpha * 0.35f),
                    radius = ColorSwitchEngine.BALL_RADIUS * scale * (0.45f + tp.alpha * 0.4f),
                    center = pos
                )
            }

            // Draw Particles
            for (p in arenaState.particles) {
                val pos = worldToScreen(p.x, p.y)
                drawCircle(
                    color = p.color.composeColor.copy(alpha = p.alpha),
                    radius = p.radius * scale,
                    center = pos
                )
            }

            // Draw Ball
            if (!arenaState.isGameOver) {
                val ballPos = worldToScreen(0f, arenaState.ballY)
                val bRadius = ColorSwitchEngine.BALL_RADIUS * scale
                drawCircle(
                    color = arenaState.ballColor.composeColor.copy(alpha = 0.28f),
                    radius = bRadius * 1.65f,
                    center = ballPos
                )
                drawCircle(
                    color = arenaState.ballColor.composeColor,
                    radius = bRadius,
                    center = ballPos
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.55f),
                    radius = bRadius * 0.38f,
                    center = ballPos - Offset(bRadius * 0.25f, bRadius * 0.25f)
                )

                // Draw Live AI Vision HUD Overlay directly on Canvas
                if (showHud && arenaState.isAiEnabled) {
                    drawVisionCrosshairs(
                        ballPos = ballPos,
                        ballRadius = bRadius,
                        arenaState = arenaState,
                        worldToScreen = ::worldToScreen,
                        scale = scale
                    )
                }
            }
        }

        // 2. Top Score & Controls Overlay
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Score & Best Pill
                Surface(
                    color = ObsidianSurface.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(16.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = arenaState.score.toString(),
                            style = MaterialTheme.typography.headlineMedium,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = if (isArabic) "النتيجة" else "SCORE",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                            Text(
                                text = if (isArabic) "الأعلى ${maxOf(stats.bestAiScore, arenaState.score)}"
                                else "BEST ${maxOf(stats.bestAiScore, arenaState.score)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = YellowSwitch
                            )
                        }
                    }
                }

                // Action Icons: HUD Eye, Speed, Pause, Reset, Language
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalIconButton(
                        onClick = {
                            showHud = !showHud
                            onToggleOverlay(showHud)
                        },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = ObsidianSurfaceHigh.copy(alpha = 0.9f),
                            contentColor = if (showHud) CyanSwitch else TextMuted
                        ),
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("toggle_hud_button")
                    ) {
                        Icon(
                            imageVector = if (showHud) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                            contentDescription = if (isArabic) "إظهار/إخفاء رؤية الذكاء" else "Toggle AI Vision HUD"
                        )
                    }

                    FilledTonalIconButton(
                        onClick = onCycleSpeed,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = ObsidianSurfaceHigh.copy(alpha = 0.9f),
                            contentColor = if (arenaState.speedMultiplier > 1) YellowSwitch else TextPrimary
                        ),
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("speed_button")
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Speed,
                                contentDescription = if (isArabic) "سرعة المحاكاة" else "Simulation speed",
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "${arenaState.speedMultiplier}x",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    FilledTonalIconButton(
                        onClick = onTogglePause,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = ObsidianSurfaceHigh.copy(alpha = 0.9f),
                            contentColor = TextPrimary
                        ),
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("pause_button")
                    ) {
                        Icon(
                            imageVector = if (arenaState.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = if (isArabic) "إيقاف مؤقت" else "Pause"
                        )
                    }

                    FilledTonalIconButton(
                        onClick = { onReset(arenaState.isAiEnabled) },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = ObsidianSurfaceHigh.copy(alpha = 0.9f),
                            contentColor = TextPrimary
                        ),
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("reset_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = if (isArabic) "إعادة" else "Reset"
                        )
                    }

                    Surface(
                        onClick = onToggleLanguage,
                        color = ObsidianSurfaceHigh.copy(alpha = 0.9f),
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier.testTag("lang_toggle_button")
                    ) {
                        Text(
                            text = if (isArabic) "EN" else "عربي",
                            style = MaterialTheme.typography.labelMedium,
                            color = CyanSwitch,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Mode Segmented Switcher (AI Auto-Pilot vs Manual Play)
            Surface(
                color = ObsidianSurface.copy(alpha = 0.88f),
                shape = RoundedCornerShape(24.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianBorder)
            ) {
                Row(modifier = Modifier.padding(4.dp)) {
                    ModeTabButton(
                        selected = arenaState.isAiEnabled,
                        icon = Icons.Default.AutoAwesome,
                        label = if (isArabic) "طيار الذكاء الاصطناعي" else "AI Auto-Pilot",
                        accent = CyanSwitch,
                        onClick = { onToggleAi(true) },
                        modifier = Modifier.testTag("mode_ai_button")
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    ModeTabButton(
                        selected = !arenaState.isAiEnabled,
                        icon = Icons.Default.TouchApp,
                        label = if (isArabic) "لعب يدوي" else "Manual Tap",
                        accent = YellowSwitch,
                        onClick = { onToggleAi(false) },
                        modifier = Modifier.testTag("mode_manual_button")
                    )
                }
            }
        }

        // 3. Game Over Card (only appears if user loses in Manual mode)
        if (arenaState.isGameOver) {
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .widthIn(max = 360.dp)
                    .padding(24.dp),
                color = ObsidianSurface.copy(alpha = 0.96f),
                shape = RoundedCornerShape(24.dp),
                border = androidx.compose.foundation.BorderStroke(1.5.dp, DangerCrimson.copy(alpha = 0.7f)),
                tonalElevation = 8.dp
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (isArabic) "اصطدام بلون مختلف!" else "Color Mismatch!",
                        style = MaterialTheme.typography.titleLarge,
                        color = DangerCrimson
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (isArabic) "نتيجتك: ${arenaState.score}" else "Your Score: ${arenaState.score}",
                        style = MaterialTheme.typography.headlineMedium,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Button(
                        onClick = { onReset(true) },
                        colors = ButtonDefaults.buttonColors(containerColor = CyanSwitch, contentColor = ObsidianBg),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("game_over_ai_retry")
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isArabic) "دع الذكاء الاصطناعي يلعب" else "Let AI Take Over")
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { onReset(false) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("game_over_manual_retry")
                    ) {
                        Text(if (isArabic) "حاول مجدداً يدوياً" else "Retry Manually", color = TextPrimary)
                    }
                }
            }
        }

        // 4. Bottom Live AI Vision Telemetry Bar
        if (showHud) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                color = ObsidianSurface.copy(alpha = 0.90f),
                shape = RoundedCornerShape(20.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianBorder)
            ) {
                val t = arenaState.telemetry
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Ball Color Pill
                        ColorBadge(
                            title = if (isArabic) "لون الكرة" else "BALL",
                            color = t.detectedBallColor,
                            isArabic = isArabic
                        )

                        // Decision Status Chip
                        val decisionColor = when (t.decision) {
                            AiDecisionState.GATE_MATCH_DASH -> SuccessEmerald
                            AiDecisionState.HOVERING -> CyanSwitch
                            AiDecisionState.SWITCHING_COLOR -> YellowSwitch
                            AiDecisionState.GAME_OVER -> DangerCrimson
                            else -> WarningAmber
                        }
                        Surface(
                            color = decisionColor.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, decisionColor.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = if (isArabic) t.lastEventAr else t.lastEventEn,
                                style = MaterialTheme.typography.labelMedium,
                                color = decisionColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }

                        // Gate Color Pill
                        ColorBadge(
                            title = if (isArabic) "البوابة" else "GATE",
                            color = t.detectedGateColor,
                            isArabic = isArabic
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = if (isArabic) "تطابق ${(t.gateMatchConfidence * 100).toInt()}%" else "MATCH ${(t.gateMatchConfidence * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                        LinearProgressIndicator(
                            progress = { t.gateMatchConfidence.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .weight(1f)
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = if (t.gateMatchConfidence > 0.8f) SuccessEmerald else CyanSwitch,
                            trackColor = ObsidianSurfaceHigh
                        )
                        Text(
                            text = "${t.totalAutoTaps} ${if (isArabic) "نقرة" else "taps"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeTabButton(
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = if (selected) accent.copy(alpha = 0.2f) else Color.Transparent,
        shape = RoundedCornerShape(20.dp),
        border = if (selected) androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.7f)) else null,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) accent else TextSecondary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) accent else TextSecondary
            )
        }
    }
}

@Composable
private fun ColorBadge(
    title: String,
    color: SwitchColor?,
    isArabic: Boolean
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .clip(CircleShape)
                .background(color?.composeColor ?: TextMuted)
                .border(1.5.dp, Color.White.copy(alpha = 0.8f), CircleShape)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                fontSize = 10.sp
            )
            Text(
                text = color?.label(isArabic) ?: "--",
                style = MaterialTheme.typography.labelMedium,
                color = color?.composeColor ?: TextSecondary
            )
        }
    }
}

private fun DrawScope.drawObstacle(
    obs: ObstacleEntity,
    worldToScreen: (Float, Float) -> Offset,
    scale: Float
) {
    when (obs.type) {
        ObstacleType.RING -> {
            val center = worldToScreen(0f, obs.y)
            drawSegmentedRing(center, obs.outerRadius * scale, obs.thickness * scale, obs.rotationDeg)
        }
        ObstacleType.DOUBLE_RING -> {
            val center = worldToScreen(0f, obs.y)
            drawSegmentedRing(center, obs.outerRadius * scale, obs.thickness * scale, obs.rotationDeg)
            drawSegmentedRing(center, obs.innerRadius * scale, obs.thickness * scale, obs.innerRotationDeg)
        }
        ObstacleType.SQUARE_FRAME -> {
            val half = obs.outerRadius - obs.thickness * 0.5f
            val rad = Math.toRadians(obs.rotationDeg.toDouble())
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()
            val corners = arrayOf(
                Offset(half, -half),
                Offset(half, half),
                Offset(-half, half),
                Offset(-half, -half)
            ).map { p ->
                worldToScreen(p.x * cosA - p.y * sinA, obs.y + p.x * sinA + p.y * cosA)
            }
            val strokePx = obs.thickness * scale
            for (i in 0..3) {
                val p1 = corners[i]
                val p2 = corners[(i + 1) % 4]
                val col = SwitchColor.entries[i].composeColor
                drawLine(col.copy(alpha = 0.24f), p1, p2, strokeWidth = strokePx * 1.45f, cap = StrokeCap.Round)
                drawLine(col, p1, p2, strokeWidth = strokePx, cap = StrokeCap.Round)
            }
        }
        ObstacleType.CROSS_GATE -> {
            val center = worldToScreen(obs.crossOffsetX, obs.y)
            val armLen = obs.outerRadius * scale
            val strokePx = obs.thickness * scale
            for (i in 0..3) {
                val rad = Math.toRadians((obs.rotationDeg + i * 90f).toDouble())
                val end = Offset(
                    x = center.x + cos(rad).toFloat() * armLen,
                    y = center.y - sin(rad).toFloat() * armLen
                )
                val col = SwitchColor.entries[i].composeColor
                drawLine(col.copy(alpha = 0.24f), center, end, strokeWidth = strokePx * 1.45f, cap = StrokeCap.Round)
                drawLine(col, center, end, strokeWidth = strokePx, cap = StrokeCap.Round)
            }
            drawCircle(ObsidianBg, radius = strokePx * 0.65f, center = center)
        }
    }
}

private fun DrawScope.drawSegmentedRing(
    center: Offset,
    outerRadiusPx: Float,
    thicknessPx: Float,
    rotationDeg: Float
) {
    val midRadius = outerRadiusPx - thicknessPx * 0.5f
    val topLeft = Offset(center.x - midRadius, center.y - midRadius)
    val arcSize = Size(midRadius * 2f, midRadius * 2f)

    for (i in 0..3) {
        val color = SwitchColor.entries[i].composeColor
        val startAngle = -rotationDeg - i * 90f
        drawArc(
            color = color.copy(alpha = 0.22f),
            startAngle = startAngle,
            sweepAngle = -90f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = thicknessPx * 1.45f, cap = StrokeCap.Butt)
        )
        drawArc(
            color = color,
            startAngle = startAngle,
            sweepAngle = -90f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = thicknessPx, cap = StrokeCap.Butt)
        )
    }
}

private fun DrawScope.drawStarIcon(center: Offset, radius: Float) {
    val path = Path()
    val inner = radius * 0.45f
    for (i in 0 until 10) {
        val r = if (i % 2 == 0) radius else inner
        val angle = Math.toRadians((i * 36 - 90).toDouble())
        val x = center.x + (cos(angle) * r).toFloat()
        val y = center.y + (sin(angle) * r).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawCircle(Color.White.copy(alpha = 0.2f), radius = radius * 1.4f, center = center)
    drawPath(path, color = Color.White)
}

private fun DrawScope.drawColorSwitcherOrb(center: Offset, radius: Float, rotationDeg: Float) {
    val topLeft = Offset(center.x - radius, center.y - radius)
    val size = Size(radius * 2f, radius * 2f)
    for (i in 0..3) {
        drawArc(
            color = SwitchColor.entries[i].composeColor,
            startAngle = -rotationDeg - i * 90f,
            sweepAngle = -90f,
            useCenter = true,
            topLeft = topLeft,
            size = size
        )
    }
    drawCircle(ObsidianBg, radius = radius * 0.25f, center = center)
}

private fun DrawScope.drawVisionCrosshairs(
    ballPos: Offset,
    ballRadius: Float,
    arenaState: ArenaGameState,
    worldToScreen: (Float, Float) -> Offset,
    scale: Float
) {
    val bracketR = ballRadius * 1.9f
    val bracketCol = arenaState.ballColor.composeColor
    drawCircle(
        color = bracketCol.copy(alpha = 0.7f),
        radius = bracketR,
        center = ballPos,
        style = Stroke(
            width = 2.5f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
        )
    )

    // Radar scan beam to upcoming obstacle entry gate
    val nextObs = arenaState.obstacles.filter { it.y + it.outerRadius > arenaState.ballY }.minByOrNull { it.y }
    if (nextObs != null) {
        val targetY = if (arenaState.ballY < nextObs.y - nextObs.outerRadius) {
            nextObs.y - nextObs.outerRadius + nextObs.thickness * 0.5f
        } else {
            nextObs.y + nextObs.outerRadius - nextObs.thickness * 0.5f
        }
        val probePos = worldToScreen(0f, targetY)
        val matched = arenaState.telemetry.detectedGateColor == arenaState.ballColor
        val beamCol = if (matched) SuccessEmerald else WarningAmber

        drawLine(
            color = beamCol.copy(alpha = 0.55f),
            start = ballPos,
            end = probePos,
            strokeWidth = 2.5f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
        )
        drawCircle(
            color = beamCol,
            radius = 12f * scale,
            center = probePos,
            style = Stroke(width = 3f)
        )
    }
}
