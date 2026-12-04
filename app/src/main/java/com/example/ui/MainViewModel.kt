package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.SettingsRepository
import com.example.engine.ArenaGameState
import com.example.engine.ColorSwitchEngine
import com.example.model.AppStats
import com.example.model.VisionCalibration
import com.example.model.VisionTelemetry
import com.example.service.VisionServiceBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = SettingsRepository(application.applicationContext)
    private val engine = ColorSwitchEngine()

    private val _arenaState = MutableStateFlow(engine.state)
    val arenaState: StateFlow<ArenaGameState> = _arenaState.asStateFlow()

    val stats: StateFlow<AppStats> = repository.statsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AppStats()
    )

    val calibration: StateFlow<VisionCalibration> = repository.calibrationFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = VisionCalibration()
    )

    val isAccessibilityConnected: StateFlow<Boolean> = VisionServiceBridge.isAccessibilityConnected
    val isScreenCaptureActive: StateFlow<Boolean> = VisionServiceBridge.isScreenCaptureActive
    val isAutoPilotActive: StateFlow<Boolean> = VisionServiceBridge.isAutoPilotActive
    val showOverlayReticles: StateFlow<Boolean> = VisionServiceBridge.showOverlayReticles
    val liveScreenTelemetry: StateFlow<VisionTelemetry> = VisionServiceBridge.liveTelemetry

    private var lastRecordedScore = 0
    private var lastRecordedGameOver = false

    private var lastLoadedCal: VisionCalibration? = null

    init {
        viewModelScope.launch {
            repository.calibrationFlow.collect { cal ->
                lastLoadedCal = cal
                if (VisionServiceBridge.calibration.value != cal) {
                    VisionServiceBridge.updateCalibration(cal)
                }
            }
        }
        viewModelScope.launch {
            VisionServiceBridge.calibration.collect { bridgeCal ->
                if (lastLoadedCal != null && bridgeCal != lastLoadedCal) {
                    lastLoadedCal = bridgeCal
                    repository.saveCalibration(bridgeCal)
                }
            }
        }
        viewModelScope.launch {
            repository.statsFlow.collect { s ->
                VisionServiceBridge.setArabic(s.isArabic)
            }
        }
    }

    fun stepArena(dtSec: Float) {
        engine.step(dtSec, calibration.value)
        val current = engine.state
        _arenaState.value = current

        if (current.score > lastRecordedScore) {
            val delta = current.score - lastRecordedScore
            lastRecordedScore = current.score
            viewModelScope.launch {
                repository.recordScore(
                    score = current.score,
                    isAi = current.isAiEnabled,
                    gatesClearedDelta = delta
                )
            }
        }

        if (current.isGameOver && !lastRecordedGameOver) {
            lastRecordedGameOver = true
            viewModelScope.launch {
                repository.recordScore(
                    score = current.score,
                    isAi = current.isAiEnabled,
                    gatesClearedDelta = 0
                )
            }
        }
    }

    fun resetArena(isAiEnabled: Boolean = _arenaState.value.isAiEnabled) {
        lastRecordedScore = 0
        lastRecordedGameOver = false
        engine.reset(isAiEnabled = isAiEnabled, speedMultiplier = _arenaState.value.speedMultiplier)
        _arenaState.value = engine.state
    }

    fun toggleArenaAi(enabled: Boolean) {
        engine.setAiEnabled(enabled)
        _arenaState.value = engine.state
    }

    fun cycleArenaSpeed() {
        val next = (_arenaState.value.speedMultiplier % 3) + 1
        engine.setSpeedMultiplier(next)
        _arenaState.value = engine.state
    }

    fun toggleArenaPause() {
        engine.togglePaused()
        _arenaState.value = engine.state
    }

    fun manualTapArena() {
        engine.manualTap()
        _arenaState.value = engine.state
    }

    fun toggleLanguage() {
        viewModelScope.launch {
            repository.setArabic(!stats.value.isArabic)
        }
    }

    fun updateCalibration(updated: VisionCalibration) {
        VisionServiceBridge.updateCalibration(updated)
        viewModelScope.launch {
            repository.saveCalibration(updated)
        }
    }

    fun resetCalibration() {
        updateCalibration(VisionCalibration())
    }

    fun toggleServiceAutoPilot() {
        VisionServiceBridge.toggleAutoPilot()
    }

    fun toggleOverlayReticles() {
        VisionServiceBridge.setShowOverlayReticles(!showOverlayReticles.value)
    }
}
