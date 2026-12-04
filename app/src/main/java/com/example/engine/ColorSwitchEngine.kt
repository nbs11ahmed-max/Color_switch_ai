package com.example.engine

import androidx.compose.ui.geometry.Offset
import com.example.model.AiDecisionState
import com.example.model.ObstacleType
import com.example.model.SwitchColor
import com.example.model.VisionCalibration
import com.example.model.VisionTelemetry
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

data class Particle(
    val x: Float,
    val y: Float,
    val vx: Float,
    val vy: Float,
    val color: SwitchColor,
    val radius: Float,
    val alpha: Float
)

data class ObstacleEntity(
    val id: Int,
    val y: Float,
    val type: ObstacleType,
    val rotationDeg: Float,
    val innerRotationDeg: Float,
    val omegaDegPerSec: Float,
    val innerOmegaDegPerSec: Float,
    val outerRadius: Float,
    val thickness: Float,
    val innerRadius: Float,
    val crossOffsetX: Float,
    val hasStar: Boolean,
    val starCollected: Boolean = false,
    val hasSwitcher: Boolean = true,
    val switcherY: Float = y + 235f,
    val switcherCollected: Boolean = false
)

data class TrailPoint(
    val y: Float,
    val color: SwitchColor,
    val alpha: Float
)

data class ArenaGameState(
    val ballY: Float = 180f,
    val ballVy: Float = 0f,
    val ballColor: SwitchColor = SwitchColor.CYAN,
    val cameraY: Float = 0f,
    val score: Int = 0,
    val isAiEnabled: Boolean = true,
    val speedMultiplier: Int = 1,
    val isGameOver: Boolean = false,
    val isPaused: Boolean = false,
    val obstacles: List<ObstacleEntity> = emptyList(),
    val particles: List<Particle> = emptyList(),
    val trail: List<TrailPoint> = emptyList(),
    val telemetry: VisionTelemetry = VisionTelemetry(isRunning = true),
    val lastTapTimestampMs: Long = 0L
)

/**
 * 60fps Color Switch physics engine paired with the ColorPilot AI Vision & Control Bot.
 * World coordinates: x=0 is horizontal center, y increases UPWARD.
 * Logical viewport height = 1000f, width = 560f (aspect-adapted in Canvas).
 */
class ColorSwitchEngine(
    private val random: Random = Random.Default
) {
    companion object {
        const val VIEWPORT_HEIGHT = 1000f
        const val BALL_RADIUS = 16f
        const val GRAVITY = -1650f
        const val JUMP_VY = 560f
        const val JUMP_APEX = (JUMP_VY * JUMP_VY) / (2f * 1650f) // ~95.03f
        const val OBSTACLE_SPACING = 470f
    }

    var state: ArenaGameState = createInitialState()
        private set

    private var nextObstacleId = 1
    private var simFrames = 0L
    private var simTimeMs = 0L
    private var lastAiTapFrame = -1000L
    private var dashTapsRemaining = 0
    private var dashIntervalFrames = 4L
    private var dashIsExiting = false
    private var lastDashTapFrame = -1000L
    private var totalAutoTaps = 0

    fun createInitialState(isAiEnabled: Boolean = true, speedMultiplier: Int = 1): ArenaGameState {
        nextObstacleId = 1
        simFrames = 0L
        simTimeMs = 0L
        lastAiTapFrame = -1000L
        dashTapsRemaining = 0
        dashIntervalFrames = 4L
        dashIsExiting = false
        lastDashTapFrame = -1000L
        totalAutoTaps = 0

        val initialBallColor = SwitchColor.CYAN
        val initialObstacles = List(5) { idx ->
            generateObstacle(idx, 530f + idx * OBSTACLE_SPACING)
        }

        return ArenaGameState(
            ballY = 190f,
            ballVy = 0f,
            ballColor = initialBallColor,
            cameraY = 0f,
            score = 0,
            isAiEnabled = isAiEnabled,
            speedMultiplier = speedMultiplier,
            isGameOver = false,
            isPaused = false,
            obstacles = initialObstacles,
            telemetry = VisionTelemetry(
                detectedBallColor = initialBallColor,
                ballHue = initialBallColor.hueCenter,
                ballConfidence = 1f,
                isRunning = true,
                decision = if (isAiEnabled) AiDecisionState.HOVERING else AiDecisionState.MANUAL_CONTROL
            )
        )
    }

    fun reset(isAiEnabled: Boolean = state.isAiEnabled, speedMultiplier: Int = state.speedMultiplier) {
        state = createInitialState(isAiEnabled = isAiEnabled, speedMultiplier = speedMultiplier)
    }

    fun setAiEnabled(enabled: Boolean) {
        dashTapsRemaining = 0
        dashIntervalFrames = 4L
        dashIsExiting = false
        state = state.copy(
            isAiEnabled = enabled,
            telemetry = state.telemetry.copy(
                decision = if (state.isGameOver) AiDecisionState.GAME_OVER
                else if (enabled) AiDecisionState.HOVERING else AiDecisionState.MANUAL_CONTROL
            )
        )
    }

    fun setSpeedMultiplier(multiplier: Int) {
        state = state.copy(speedMultiplier = multiplier.coerceIn(1, 3))
    }

    fun togglePaused() {
        state = state.copy(isPaused = !state.isPaused)
    }

    fun manualTap() {
        if (state.isGameOver || state.isPaused || state.isAiEnabled) return
        performJump(isAuto = false)
    }

    private fun performJump(isAuto: Boolean) {
        val current = state
        val burst = List(4) { i ->
            val angle = Math.toRadians((220 + i * 32).toDouble())
            Particle(
                x = 0f,
                y = current.ballY - BALL_RADIUS * 0.5f,
                vx = (cos(angle) * 90f).toFloat(),
                vy = (sin(angle) * 90f).toFloat(),
                color = current.ballColor,
                radius = 4f,
                alpha = 0.85f
            )
        }
        if (isAuto) {
            totalAutoTaps++
        }
        state = current.copy(
            ballVy = JUMP_VY,
            particles = (current.particles + burst).takeLast(48),
            lastTapTimestampMs = simTimeMs
        )
    }

    fun step(dtSecRaw: Float, calibration: VisionCalibration) {
        if (state.isPaused || state.isGameOver) return

        val subSteps = state.speedMultiplier
        val dt = dtSecRaw.coerceIn(0.001f, 0.032f)
        repeat(subSteps) {
            stepSingle(dt, calibration)
            if (state.isGameOver) return
        }
    }

    private fun stepSingle(dt: Float, calibration: VisionCalibration) {
        simFrames++
        simTimeMs += (dt * 1000f).toLong()
        var current = state

        // 1. Update obstacles rotation
        val updatedObstacles = current.obstacles.map { obs ->
            obs.copy(
                rotationDeg = (obs.rotationDeg + obs.omegaDegPerSec * dt + 3600f) % 360f,
                innerRotationDeg = (obs.innerRotationDeg + obs.innerOmegaDegPerSec * dt + 3600f) % 360f
            )
        }.toMutableList()

        // 2. Run AI Auto-Pilot before integrating physics step
        val aiOutcome = if (current.isAiEnabled) {
            evaluateAiPilot(current.copy(obstacles = updatedObstacles), calibration)
        } else {
            null
        }

        if (aiOutcome != null && aiOutcome.shouldTap) {
            performJump(isAuto = true)
            current = state
        }

        // 3. Integrate ball physics
        val newVy = current.ballVy + GRAVITY * dt
        val newY = current.ballY + newVy * dt

        // Prevent falling below initial floor before first obstacle in AI mode or start
        val clampedY: Float
        val clampedVy: Float
        if (current.score == 0 && newY < 130f && current.cameraY <= 1f) {
            clampedY = 130f
            clampedVy = 0f
        } else {
            clampedY = newY
            clampedVy = newVy
        }

        // Smooth camera tracking upward
        val targetCameraY = max(current.cameraY, clampedY - 360f)

        // Update trail
        val newTrail = (current.trail.mapNotNull { tp ->
            val nextAlpha = tp.alpha - dt * 3.4f
            if (nextAlpha > 0.04f) tp.copy(alpha = nextAlpha) else null
        } + TrailPoint(clampedY, current.ballColor, 0.72f)).takeLast(14)

        // Update particles
        val newParticles = current.particles.mapNotNull { p ->
            val nextAlpha = p.alpha - dt * 2.1f
            if (nextAlpha > 0.05f) {
                p.copy(
                    x = p.x + p.vx * dt,
                    y = p.y + p.vy * dt,
                    vy = p.vy - 300f * dt,
                    alpha = nextAlpha
                )
            } else null
        }.toMutableList()

        // 4. Collectibles, Switchers, and Collision Checks
        var newScore = current.score
        var newBallColor = current.ballColor
        var hitObstacle = false
        var eventAr = aiOutcome?.eventAr ?: "تحكم يدوي نشط"
        var eventEn = aiOutcome?.eventEn ?: "Manual control active"
        var decision = aiOutcome?.decision ?: AiDecisionState.MANUAL_CONTROL

        for (i in updatedObstacles.indices) {
            val obs = updatedObstacles[i]

            // Star pickup
            if (obs.hasStar && !obs.starCollected && abs(clampedY - obs.y) < 28f) {
                updatedObstacles[i] = obs.copy(starCollected = true)
                newScore++
                newParticles += List(10) { idx ->
                    val a = Math.toRadians((idx * 36).toDouble())
                    Particle(
                        x = 0f,
                        y = obs.y,
                        vx = (cos(a) * 160f).toFloat(),
                        vy = (sin(a) * 160f).toFloat(),
                        color = SwitchColor.YELLOW,
                        radius = 5f,
                        alpha = 1f
                    )
                }
            }

            // Color Switcher pickup
            val latestObs = updatedObstacles[i]
            if (latestObs.hasSwitcher && !latestObs.switcherCollected && abs(clampedY - latestObs.switcherY) < 26f) {
                val otherColors = SwitchColor.entries.filter { it != newBallColor }
                newBallColor = otherColors[random.nextInt(otherColors.size)]
                updatedObstacles[i] = latestObs.copy(switcherCollected = true)
                decision = AiDecisionState.SWITCHING_COLOR
                eventAr = "تم تبديل اللون إلى ${newBallColor.displayNameAr}"
                eventEn = "Switched ball color to ${newBallColor.displayNameEn}"
                newParticles += List(12) { idx ->
                    val a = Math.toRadians((idx * 30).toDouble())
                    Particle(
                        x = 0f,
                        y = latestObs.switcherY,
                        vx = (cos(a) * 185f).toFloat(),
                        vy = (sin(a) * 185f).toFloat(),
                        color = newBallColor,
                        radius = 5.5f,
                        alpha = 1f
                    )
                }
            }

            // Obstacle Collision Check
            if (checkObstacleCollision(clampedY, newBallColor, updatedObstacles[i])) {
                hitObstacle = true
            }
        }

        // Fall off bottom of camera view
        val fellOffBottom = clampedY < targetCameraY - 25f

        // Generate ahead and prune behind
        val highestY = updatedObstacles.maxOfOrNull { it.y } ?: 530f
        if (highestY < targetCameraY + VIEWPORT_HEIGHT + 450f) {
            updatedObstacles += generateObstacle(newScore + updatedObstacles.size, highestY + OBSTACLE_SPACING)
        }
        val prunedObstacles = updatedObstacles.filter { it.y > targetCameraY - 380f }

        val isDead = hitObstacle || fellOffBottom
        if (isDead) {
            decision = AiDecisionState.GAME_OVER
            eventAr = if (fellOffBottom) "سقطت الكرة خارج الشاشة" else "اصطدام بلون مخالف"
            eventEn = if (fellOffBottom) "Ball fell below screen" else "Hit mismatched obstacle color"
            newParticles += List(24) { idx ->
                val a = Math.toRadians((idx * 15).toDouble())
                val speed = 110f + (idx % 4) * 55f
                Particle(
                    x = 0f,
                    y = clampedY,
                    vx = (cos(a) * speed).toFloat(),
                    vy = (sin(a) * speed).toFloat(),
                    color = SwitchColor.entries[idx % 4],
                    radius = 6f,
                    alpha = 1f
                )
            }
        }

        val gateColor = aiOutcome?.gateColor
        val matchConf = if (gateColor != null && gateColor == newBallColor) 0.99f else (aiOutcome?.matchConfidence ?: 0.15f)
        val trackedYRatio = (1f - ((clampedY - targetCameraY) / VIEWPORT_HEIGHT)).coerceIn(0.05f, 0.95f)

        state = current.copy(
            ballY = clampedY,
            ballVy = clampedVy,
            ballColor = newBallColor,
            cameraY = targetCameraY,
            score = newScore,
            isGameOver = isDead,
            obstacles = prunedObstacles,
            particles = newParticles.takeLast(72),
            trail = newTrail,
            telemetry = VisionTelemetry(
                detectedBallColor = newBallColor,
                detectedGateColor = gateColor,
                ballHue = newBallColor.hueCenter,
                gateHue = gateColor?.hueCenter ?: 0f,
                trackedBallXRatio = 0.50f,
                trackedBallYRatio = trackedYRatio,
                ballConfidence = 1f,
                gateMatchConfidence = matchConf,
                hoverStabilityPct = if (isDead) 0 else 99,
                decision = decision,
                fps = 60,
                totalAutoTaps = totalAutoTaps,
                isRunning = !isDead,
                lastEventAr = eventAr,
                lastEventEn = eventEn
            )
        )
    }

    private data class AiDecisionOutcome(
        val shouldTap: Boolean,
        val gateColor: SwitchColor?,
        val matchConfidence: Float,
        val decision: AiDecisionState,
        val eventAr: String,
        val eventEn: String
    )

    private fun evaluateAiPilot(
        current: ArenaGameState,
        calibration: VisionCalibration
    ): AiDecisionOutcome {
        val ballY = current.ballY
        val ballVy = current.ballVy
        val ballColor = current.ballColor

        // Find the immediate obstacle we are below, inside, or crossing
        val targetObs = current.obstacles
            .filter { it.y + getObstacleTopClearance(it) > ballY - 10f }
            .minByOrNull { it.y }
            ?: return AiDecisionOutcome(
                shouldTap = ballVy < 0f && ballY < current.cameraY + 220f,
                gateColor = null,
                matchConfidence = 0f,
                decision = AiDecisionState.HOVERING,
                eventAr = "تثبيت الارتفاع",
                eventEn = "Holding steady altitude"
            )

        val bottomDangerY = targetObs.y - getObstacleBottomDangerDist(targetObs)
        val topDangerY = targetObs.y + getObstacleTopDangerDist(targetObs)
        val isHollow = targetObs.type != ObstacleType.CROSS_GATE
        val nearbyObstacles = current.obstacles.filter { abs(it.y - ballY) < 420f }

        val gateAngle = if (!isHollow || ballY < targetObs.y) 270f else 90f
        val currentGateColor = getGateColorAt(targetObs, gateAngle, useInner = false)

        // Continue active dash burst if triggered (exact frame-locked cadence matching simulatePathSafe)
        if (dashTapsRemaining > 0) {
            if (simFrames - lastDashTapFrame < dashIntervalFrames) {
                return AiDecisionOutcome(
                    shouldTap = false,
                    gateColor = currentGateColor,
                    matchConfidence = 1f,
                    decision = AiDecisionState.GATE_MATCH_DASH,
                    eventAr = "تطابق ${ballColor.displayNameAr}! عبور البوابة",
                    eventEn = "${ballColor.displayNameEn} matched! Crossing gate"
                )
            }

            val intervalInt = dashIntervalFrames.toInt()
            val remainingFutureTaps = IntArray((dashTapsRemaining - 1).coerceAtLeast(0)) { (it + 1) * intervalInt }
            val exitTargetY = if (dashIsExiting) targetObs.y + getObstacleTopClearance(targetObs) else null
            val stayBelow = if (!dashIsExiting && isHollow && ballY < targetObs.y + 10f) {
                targetObs.y + getInnerHollowLimit(targetObs) - 4f
            } else null

            val nextSimOk = simulatePathSafe(
                startY = ballY,
                startVy = JUMP_VY,
                ballColor = ballColor,
                obstacles = nearbyObstacles,
                extraTapsAtSteps = remainingFutureTaps,
                mustExitAboveY = exitTargetY,
                mustStayBelowY = stayBelow,
                stopAtApex = !dashIsExiting && exitTargetY == null
            )
            if (!nextSimOk) {
                dashTapsRemaining = 0
                dashIsExiting = false
            } else {
                dashTapsRemaining--
                lastDashTapFrame = simFrames
                lastAiTapFrame = simFrames
                return AiDecisionOutcome(
                    shouldTap = true,
                    gateColor = currentGateColor,
                    matchConfidence = 1f,
                    decision = AiDecisionState.GATE_MATCH_DASH,
                    eventAr = "تطابق ${ballColor.displayNameAr}! عبور البوابة",
                    eventEn = "${ballColor.displayNameEn} matched! Crossing gate"
                )
            }
        }

        // Phase 1: Below the obstacle's bottom danger envelope
        if (ballY < bottomDangerY) {
            val pendingSwitcher = current.obstacles.firstOrNull {
                it.hasSwitcher && !it.switcherCollected && it.switcherY > ballY - 24f && it.switcherY < bottomDangerY
            }
            var safeHoverFloor = bottomDangerY - JUMP_APEX - if (targetObs.type == ObstacleType.CROSS_GATE) 8f else 14f
            if (pendingSwitcher != null) {
                safeHoverFloor = max(safeHoverFloor, min(pendingSwitcher.switcherY - 70f, bottomDangerY - JUMP_APEX - 8f))
            }

            if (pendingSwitcher == null) {
                var plannedExtraTaps = 0
                var plannedInterval = 4L
                var plannedExit = false
                val canEnterCleanly = if (targetObs.type == ObstacleType.CROSS_GATE) {
                    val exitY = targetObs.y + getObstacleTopClearance(targetObs)
                    val burst2 = IntArray(16) { (it + 1) * 2 }
                    val burst3 = IntArray(12) { (it + 1) * 3 }
                    val burst4 = IntArray(9) { (it + 1) * 4 }
                    when {
                        simulatePathSafe(
                            startY = ballY,
                            startVy = JUMP_VY,
                            ballColor = ballColor,
                            obstacles = nearbyObstacles,
                            extraTapsAtSteps = burst2,
                            mustExitAboveY = exitY
                        ) -> {
                            plannedExtraTaps = burst2.size
                            plannedInterval = 2L
                            plannedExit = true
                            true
                        }
                        simulatePathSafe(
                            startY = ballY,
                            startVy = JUMP_VY,
                            ballColor = ballColor,
                            obstacles = nearbyObstacles,
                            extraTapsAtSteps = burst3,
                            mustExitAboveY = exitY
                        ) -> {
                            plannedExtraTaps = burst3.size
                            plannedInterval = 3L
                            plannedExit = true
                            true
                        }
                        simulatePathSafe(
                            startY = ballY,
                            startVy = JUMP_VY,
                            ballColor = ballColor,
                            obstacles = nearbyObstacles,
                            extraTapsAtSteps = burst4,
                            mustExitAboveY = exitY
                        ) -> {
                            plannedExtraTaps = burst4.size
                            plannedInterval = 4L
                            plannedExit = true
                            true
                        }
                        else -> false
                    }
                } else {
                    val hollowTopLimit = targetObs.y + getInnerHollowLimit(targetObs) - 6f
                    val ok4 = simulatePathSafe(
                        startY = ballY,
                        startVy = JUMP_VY,
                        ballColor = ballColor,
                        obstacles = nearbyObstacles,
                        extraTapsAtSteps = intArrayOf(4, 8, 12, 16),
                        mustReachY = targetObs.y - 36f,
                        mustStayBelowY = hollowTopLimit
                    )
                    if (ok4) {
                        plannedExtraTaps = 4
                        true
                    } else {
                        val ok5 = simulatePathSafe(
                            startY = ballY,
                            startVy = JUMP_VY,
                            ballColor = ballColor,
                            obstacles = nearbyObstacles,
                            extraTapsAtSteps = intArrayOf(4, 8, 12, 16, 20),
                            mustReachY = targetObs.y - 36f,
                            mustStayBelowY = hollowTopLimit
                        )
                        if (ok5) plannedExtraTaps = 5
                        ok5
                    }
                }

                if (canEnterCleanly && ballY >= safeHoverFloor - 28f) {
                    dashTapsRemaining = plannedExtraTaps
                    dashIntervalFrames = plannedInterval
                    dashIsExiting = plannedExit
                    lastDashTapFrame = simFrames
                    lastAiTapFrame = simFrames
                    return AiDecisionOutcome(
                        shouldTap = true,
                        gateColor = currentGateColor,
                        matchConfidence = 1f,
                        decision = AiDecisionState.GATE_MATCH_DASH,
                        eventAr = "رصد اللون ${ballColor.displayNameAr} — انطلاق!",
                        eventEn = "Locked ${ballColor.displayNameEn} — dashing!"
                    )
                }
            }

            // Strict anti-fall hover stabilizer (never exceeds bottomDangerY - 8f)
            val canSafelyHoverTap = (ballY + JUMP_APEX) < (bottomDangerY - 8f)
            val needsLift = ballY <= safeHoverFloor || (ballY <= safeHoverFloor + 18f && ballVy < -80f)
            val hoverCooldownFrames = (min(calibration.hoverCadenceMs, 145L) / 16L).coerceAtLeast(6L)
            val shouldHover = needsLift && canSafelyHoverTap && (simFrames - lastAiTapFrame >= hoverCooldownFrames)
            if (shouldHover) lastAiTapFrame = simFrames

            return AiDecisionOutcome(
                shouldTap = shouldHover,
                gateColor = currentGateColor,
                matchConfidence = if (currentGateColor == ballColor) 0.92f else 0.25f,
                decision = if (shouldHover) AiDecisionState.HOVERING else AiDecisionState.LOCKING_COLOR,
                eventAr = "ثبات وانتظار اللون ${ballColor.displayNameAr}",
                eventEn = "Hovering — awaiting ${ballColor.displayNameEn}"
            )
        }

        // Phase 2: Inside or entering hollow obstacle [bottomDangerY .. topDangerY]
        if (isHollow && ballY < topDangerY) {
            val exitY = targetObs.y + getObstacleTopClearance(targetObs)
            var exitTaps = 0
            val canExitCleanly = when {
                simulatePathSafe(
                    startY = ballY,
                    startVy = JUMP_VY,
                    ballColor = ballColor,
                    obstacles = nearbyObstacles,
                    extraTapsAtSteps = intArrayOf(4, 8, 12, 16),
                    mustExitAboveY = exitY
                ) -> {
                    exitTaps = 4
                    true
                }
                simulatePathSafe(
                    startY = ballY,
                    startVy = JUMP_VY,
                    ballColor = ballColor,
                    obstacles = nearbyObstacles,
                    extraTapsAtSteps = intArrayOf(4, 8, 12, 16, 20),
                    mustExitAboveY = exitY
                ) -> {
                    exitTaps = 5
                    true
                }
                simulatePathSafe(
                    startY = ballY,
                    startVy = JUMP_VY,
                    ballColor = ballColor,
                    obstacles = nearbyObstacles,
                    extraTapsAtSteps = intArrayOf(4, 8, 12),
                    mustExitAboveY = exitY
                ) -> {
                    exitTaps = 3
                    true
                }
                else -> false
            }

            if (canExitCleanly && ballY >= targetObs.y - 68f) {
                dashTapsRemaining = exitTaps
                dashIntervalFrames = 4L
                dashIsExiting = true
                lastDashTapFrame = simFrames
                lastAiTapFrame = simFrames
                return AiDecisionOutcome(
                    shouldTap = true,
                    gateColor = currentGateColor,
                    matchConfidence = 1f,
                    decision = AiDecisionState.GATE_MATCH_DASH,
                    eventAr = "تطابق مخرج ${ballColor.displayNameAr} — خروج!",
                    eventEn = "Exit ${ballColor.displayNameEn} matched!"
                )
            }

            // If still climbing into center or hovering inside, tap ONLY if simulation confirms zero collision
            val safeInsideFloor = targetObs.y - getSafeInsideOffset(targetObs)
            val topLimit = targetObs.y + getInnerHollowLimit(targetObs) - 5f
            val needsLiftInside = ballY < safeInsideFloor || (ballY < safeInsideFloor + 16f && ballVy < -90f)
            val tapSafeInside = simulatePathSafe(
                startY = ballY,
                startVy = JUMP_VY,
                ballColor = ballColor,
                obstacles = nearbyObstacles,
                extraTapsAtSteps = emptyIntArray(),
                mustStayBelowY = topLimit,
                stopAtApex = true
            )
            val insideCooldown = if (ballY < safeInsideFloor - 2f) 4L else 6L
            val shouldHoverInside = needsLiftInside && tapSafeInside && (simFrames - lastAiTapFrame >= insideCooldown)
            if (shouldHoverInside) lastAiTapFrame = simFrames

            return AiDecisionOutcome(
                shouldTap = shouldHoverInside,
                gateColor = currentGateColor,
                matchConfidence = if (currentGateColor == ballColor) 0.94f else 0.30f,
                decision = AiDecisionState.LOCKING_COLOR,
                eventAr = "استقرار داخلي — فحص المخرج",
                eventEn = "Centered inside — scanning exit"
            )
        }

        // Phase 3: Exiting top of Cross Gate or clearing obstacle toward next switcher
        val topClearanceY = targetObs.y + getObstacleTopClearance(targetObs)
        if (!isHollow && ballY < topClearanceY) {
            val crossExitTaps = when {
                simulatePathSafe(
                    startY = ballY,
                    startVy = JUMP_VY,
                    ballColor = ballColor,
                    obstacles = nearbyObstacles,
                    extraTapsAtSteps = intArrayOf(4, 8, 12),
                    mustExitAboveY = topClearanceY
                ) -> 3
                simulatePathSafe(
                    startY = ballY,
                    startVy = JUMP_VY,
                    ballColor = ballColor,
                    obstacles = nearbyObstacles,
                    extraTapsAtSteps = intArrayOf(4, 8, 12, 16),
                    mustExitAboveY = topClearanceY
                ) -> 4
                else -> -1
            }
            if (crossExitTaps >= 0) {
                dashTapsRemaining = crossExitTaps
                dashIntervalFrames = 4L
                dashIsExiting = true
                lastDashTapFrame = simFrames
                lastAiTapFrame = simFrames
                return AiDecisionOutcome(
                    shouldTap = true,
                    gateColor = currentGateColor,
                    matchConfidence = 1f,
                    decision = AiDecisionState.GATE_MATCH_DASH,
                    eventAr = "عبور آمن نحو النجمة",
                    eventEn = "Clearing gate smoothly"
                )
            }
        }

        val tapStillSafe = simulatePathSafe(
            startY = ballY,
            startVy = JUMP_VY,
            ballColor = ballColor,
            obstacles = nearbyObstacles,
            extraTapsAtSteps = emptyIntArray(),
            stopAtApex = true
        )
        val emergencyLift = ballVy < -60f && (simFrames - lastAiTapFrame >= 5L) && tapStillSafe
        if (emergencyLift) lastAiTapFrame = simFrames
        return AiDecisionOutcome(
            shouldTap = emergencyLift,
            gateColor = currentGateColor,
            matchConfidence = 0.85f,
            decision = AiDecisionState.GATE_MATCH_DASH,
            eventAr = "عبور آمن نحو النجمة",
            eventEn = "Clearing gate smoothly"
        )
    }

    private fun emptyIntArray(): IntArray = IntArray(0)

    private fun simulatePathSafe(
        startY: Float,
        startVy: Float,
        ballColor: SwitchColor,
        obstacles: List<ObstacleEntity>,
        extraTapsAtSteps: IntArray,
        mustReachY: Float? = null,
        mustExitAboveY: Float? = null,
        mustStayBelowY: Float? = null,
        stopAtApex: Boolean = false
    ): Boolean {
        val dt = 1f / 60f
        var simY = startY
        var simVy = startVy
        val rots = FloatArray(obstacles.size) { obstacles[it].rotationDeg }
        val innerRots = FloatArray(obstacles.size) { obstacles[it].innerRotationDeg }
        var reachedTarget = mustReachY == null
        var exitedTarget = mustExitAboveY == null
        val maxSteps = if (mustExitAboveY != null) 96 else 52

        for (step in 0 until maxSteps) {
            if (step > 0) {
                for (i in obstacles.indices) {
                    val obs = obstacles[i]
                    rots[i] = (rots[i] + obs.omegaDegPerSec * dt + 3600f) % 360f
                    innerRots[i] = (innerRots[i] + obs.innerOmegaDegPerSec * dt + 3600f) % 360f
                }
            }
            if (extraTapsAtSteps.contains(step)) {
                simVy = JUMP_VY
            }
            simVy += GRAVITY * dt
            simY += simVy * dt

            for (i in obstacles.indices) {
                val obs = obstacles[i]
                val angOffsets = floatArrayOf(-2f, 0f, 2f)
                for (ang in angOffsets) {
                    val simObs = obs.copy(
                        rotationDeg = (rots[i] + ang + 3600f) % 360f,
                        innerRotationDeg = (innerRots[i] + ang + 3600f) % 360f
                    )
                    if (checkObstacleCollisionWithPad(simY, ballColor, simObs, pad = 1.5f)) {
                        return false
                    }
                }
            }

            if (mustStayBelowY != null && simY > mustStayBelowY) {
                return false
            }
            if (mustReachY != null && simY >= mustReachY) {
                reachedTarget = true
            }
            if (mustExitAboveY != null && simY >= mustExitAboveY) {
                exitedTarget = true
                return true
            }
            if (stopAtApex && simVy <= 0f) {
                return reachedTarget && exitedTarget
            }
            if (simVy < -380f && !exitedTarget && mustExitAboveY != null) {
                return false
            }
        }
        return reachedTarget && exitedTarget
    }

    private fun getGateColorAt(obs: ObstacleEntity, angleDeg: Float, useInner: Boolean): SwitchColor {
        val rot = if (useInner) obs.innerRotationDeg else obs.rotationDeg
        return segmentColor(rot, angleDeg)
    }

    private fun segmentColor(rotationDeg: Float, worldAngleDeg: Float): SwitchColor {
        val local = ((worldAngleDeg - rotationDeg) % 360f + 360f) % 360f
        val idx = (local / 90f).toInt().coerceIn(0, 3)
        return SwitchColor.entries[idx]
    }

    private fun getObstacleBottomDangerDist(obs: ObstacleEntity): Float = when (obs.type) {
        ObstacleType.RING -> obs.outerRadius + BALL_RADIUS + 4f
        ObstacleType.DOUBLE_RING -> obs.outerRadius + BALL_RADIUS + 4f
        ObstacleType.SQUARE_FRAME -> (obs.outerRadius - obs.thickness * 0.5f) * 1.414f + obs.thickness * 0.5f + BALL_RADIUS + 4f
        ObstacleType.CROSS_GATE -> 80f + BALL_RADIUS + 10f
    }

    private fun getObstacleTopDangerDist(obs: ObstacleEntity): Float = when (obs.type) {
        ObstacleType.RING -> obs.outerRadius - obs.thickness - BALL_RADIUS
        ObstacleType.DOUBLE_RING -> obs.innerRadius - obs.thickness - BALL_RADIUS
        ObstacleType.SQUARE_FRAME -> obs.outerRadius - obs.thickness - BALL_RADIUS - 16f
        ObstacleType.CROSS_GATE -> 80f + BALL_RADIUS + 10f
    }

    private fun getInnerHollowLimit(obs: ObstacleEntity): Float = when (obs.type) {
        ObstacleType.RING -> obs.outerRadius - obs.thickness - BALL_RADIUS - 4f
        ObstacleType.DOUBLE_RING -> obs.innerRadius - obs.thickness - BALL_RADIUS - 4f
        ObstacleType.SQUARE_FRAME -> obs.outerRadius - obs.thickness - BALL_RADIUS - 14f
        ObstacleType.CROSS_GATE -> 10f
    }

    private fun getSafeInsideOffset(obs: ObstacleEntity): Float = when (obs.type) {
        ObstacleType.DOUBLE_RING -> 44f
        ObstacleType.SQUARE_FRAME -> 56f
        else -> 64f
    }

    private fun getObstacleTopClearance(obs: ObstacleEntity): Float = when (obs.type) {
        ObstacleType.RING, ObstacleType.DOUBLE_RING -> obs.outerRadius + BALL_RADIUS + 8f
        ObstacleType.SQUARE_FRAME -> (obs.outerRadius - obs.thickness * 0.5f) * 1.414f + obs.thickness * 0.5f + BALL_RADIUS + 8f
        ObstacleType.CROSS_GATE -> 80f + BALL_RADIUS + 12f
    }

    fun checkObstacleCollision(ballY: Float, ballColor: SwitchColor, obs: ObstacleEntity): Boolean =
        checkObstacleCollisionWithPad(ballY, ballColor, obs, pad = 0f)

    private fun checkObstacleCollisionWithPad(
        ballY: Float,
        ballColor: SwitchColor,
        obs: ObstacleEntity,
        pad: Float
    ): Boolean {
        val dy = ballY - obs.y
        return when (obs.type) {
            ObstacleType.RING -> {
                checkRingCollision(dy, ballColor, obs.rotationDeg, obs.outerRadius, obs.thickness, pad)
            }
            ObstacleType.DOUBLE_RING -> {
                checkRingCollision(dy, ballColor, obs.rotationDeg, obs.outerRadius, obs.thickness, pad) ||
                    checkRingCollision(dy, ballColor, obs.innerRotationDeg, obs.innerRadius, obs.thickness, pad)
            }
            ObstacleType.SQUARE_FRAME -> {
                checkSquareCollision(ballY, obs, ballColor, pad)
            }
            ObstacleType.CROSS_GATE -> {
                checkCrossCollision(ballY, obs, ballColor, pad)
            }
        }
    }

    private fun checkRingCollision(
        dy: Float,
        ballColor: SwitchColor,
        rotationDeg: Float,
        outerRadius: Float,
        thickness: Float,
        pad: Float
    ): Boolean {
        val innerR = outerRadius - thickness
        val dist = abs(dy)
        if (dist + BALL_RADIUS + pad > innerR + 3f && dist - BALL_RADIUS - pad < outerRadius - 3f) {
            val worldAngle = if (dy >= 0f) 90f else 270f
            val hitColor = segmentColor(rotationDeg, worldAngle)
            return hitColor != ballColor
        }
        return false
    }

    private fun checkSquareCollision(ballY: Float, obs: ObstacleEntity, ballColor: SwitchColor, pad: Float): Boolean {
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
            Offset(
                x = p.x * cosA - p.y * sinA,
                y = obs.y + p.x * sinA + p.y * cosA
            )
        }
        val hitThreshold = BALL_RADIUS + obs.thickness * 0.5f - 3f + pad
        for (i in 0..3) {
            val p1 = corners[i]
            val p2 = corners[(i + 1) % 4]
            val dist = pointToSegmentDistance(0f, ballY, p1.x, p1.y, p2.x, p2.y)
            if (dist < hitThreshold && SwitchColor.entries[i] != ballColor) {
                return true
            }
        }
        return false
    }

    private fun checkCrossCollision(ballY: Float, obs: ObstacleEntity, ballColor: SwitchColor, pad: Float): Boolean {
        val cx = obs.crossOffsetX
        val cy = obs.y
        val armLen = obs.outerRadius
        val hitThreshold = BALL_RADIUS + obs.thickness * 0.5f - 3f + pad
        for (i in 0..3) {
            val rad = Math.toRadians((obs.rotationDeg + i * 90f).toDouble())
            val endX = cx + cos(rad).toFloat() * armLen
            val endY = cy + sin(rad).toFloat() * armLen
            val dist = pointToSegmentDistance(0f, ballY, cx, cy, endX, endY)
            if (dist < hitThreshold && SwitchColor.entries[i] != ballColor) {
                return true
            }
        }
        return false
    }

    private fun pointToSegmentDistance(
        px: Float,
        py: Float,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float
    ): Float {
        val dx = x2 - x1
        val dy = y2 - y1
        val lenSq = dx * dx + dy * dy
        if (lenSq <= 0.0001f) return hypot(px - x1, py - y1)
        val t = (((px - x1) * dx + (py - y1) * dy) / lenSq).coerceIn(0f, 1f)
        val projX = x1 + t * dx
        val projY = y1 + t * dy
        return hypot(px - projX, py - projY)
    }

    private fun generateObstacle(index: Int, y: Float): ObstacleEntity {
        val type = when {
            index == 0 -> ObstacleType.RING
            index % 5 == 4 -> ObstacleType.DOUBLE_RING
            index % 3 == 1 -> ObstacleType.SQUARE_FRAME
            index % 3 == 2 -> ObstacleType.CROSS_GATE
            else -> ObstacleType.RING
        }
        val baseSpeed = (82f + min(index * 4f, 65f)) * if (index % 2 == 0) 1f else -1f
        val startAngle = (index * 67f) % 360f
        return when (type) {
            ObstacleType.RING -> ObstacleEntity(
                id = nextObstacleId++,
                y = y,
                type = type,
                rotationDeg = startAngle,
                innerRotationDeg = 0f,
                omegaDegPerSec = baseSpeed,
                innerOmegaDegPerSec = 0f,
                outerRadius = 118f,
                thickness = 22f,
                innerRadius = 96f,
                crossOffsetX = 0f,
                hasStar = true
            )
            ObstacleType.DOUBLE_RING -> ObstacleEntity(
                id = nextObstacleId++,
                y = y,
                type = type,
                rotationDeg = startAngle,
                innerRotationDeg = (startAngle + 180f) % 360f,
                omegaDegPerSec = baseSpeed * 0.85f,
                innerOmegaDegPerSec = -baseSpeed * 1.05f,
                outerRadius = 136f,
                thickness = 18f,
                innerRadius = 95f,
                crossOffsetX = 0f,
                hasStar = true
            )
            ObstacleType.SQUARE_FRAME -> ObstacleEntity(
                id = nextObstacleId++,
                y = y,
                type = type,
                rotationDeg = startAngle,
                innerRotationDeg = 0f,
                omegaDegPerSec = baseSpeed * 0.9f,
                innerOmegaDegPerSec = 0f,
                outerRadius = 112f,
                thickness = 21f,
                innerRadius = 91f,
                crossOffsetX = 0f,
                hasStar = true
            )
            ObstacleType.CROSS_GATE -> ObstacleEntity(
                id = nextObstacleId++,
                y = y,
                type = type,
                rotationDeg = startAngle,
                innerRotationDeg = 0f,
                omegaDegPerSec = baseSpeed * 0.78f,
                innerOmegaDegPerSec = 0f,
                outerRadius = 116f,
                thickness = 20f,
                innerRadius = 0f,
                crossOffsetX = if (index % 2 == 0) 90f else -90f,
                hasStar = true
            )
        }
    }
}
