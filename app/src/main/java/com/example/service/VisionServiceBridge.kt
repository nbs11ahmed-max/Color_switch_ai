package com.example.service

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import com.example.model.AiDecisionState
import com.example.model.VisionCalibration
import com.example.model.VisionTelemetry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference

object VisionServiceBridge {

    private val _isAccessibilityConnected = MutableStateFlow(false)
    val isAccessibilityConnected: StateFlow<Boolean> = _isAccessibilityConnected.asStateFlow()

    private val _isScreenCaptureActive = MutableStateFlow(false)
    val isScreenCaptureActive: StateFlow<Boolean> = _isScreenCaptureActive.asStateFlow()

    private val _isAutoPilotActive = MutableStateFlow(false)
    val isAutoPilotActive: StateFlow<Boolean> = _isAutoPilotActive.asStateFlow()

    private val _showOverlayReticles = MutableStateFlow(true)
    val showOverlayReticles: StateFlow<Boolean> = _showOverlayReticles.asStateFlow()

    private val _isAimingOverlay = MutableStateFlow(false)
    val isAimingOverlay: StateFlow<Boolean> = _isAimingOverlay.asStateFlow()

    private val _isArabic = MutableStateFlow(true)
    val isArabic: StateFlow<Boolean> = _isArabic.asStateFlow()

    private val _calibration = MutableStateFlow(VisionCalibration())
    val calibration: StateFlow<VisionCalibration> = _calibration.asStateFlow()

    private val _liveTelemetry = MutableStateFlow(VisionTelemetry())
    val liveTelemetry: StateFlow<VisionTelemetry> = _liveTelemetry.asStateFlow()

    private var accessibilityServiceRef: WeakReference<ColorSwitchAccessibilityService>? = null

    fun attachAccessibilityService(service: ColorSwitchAccessibilityService?) {
        accessibilityServiceRef = if (service != null) WeakReference(service) else null
        _isAccessibilityConnected.value = service != null
    }

    fun setArabic(isArabic: Boolean) {
        _isArabic.value = isArabic
        accessibilityServiceRef?.get()?.refreshOverlayHud()
    }

    fun setScreenCaptureActive(active: Boolean) {
        _isScreenCaptureActive.value = active
        if (!active) {
            _isAutoPilotActive.value = false
            _isAimingOverlay.value = false
            _liveTelemetry.value = VisionTelemetry(isRunning = false, decision = AiDecisionState.IDLE)
        }
        accessibilityServiceRef?.get()?.refreshOverlayHud()
    }

    fun setAutoPilotActive(active: Boolean) {
        _isAutoPilotActive.value = active
        if (active) {
            _isAimingOverlay.value = false
        }
        accessibilityServiceRef?.get()?.refreshOverlayHud()
    }

    fun toggleAutoPilot() {
        setAutoPilotActive(!_isAutoPilotActive.value)
    }

    fun setShowOverlayReticles(show: Boolean) {
        _showOverlayReticles.value = show
        if (!show) _isAimingOverlay.value = false
        accessibilityServiceRef?.get()?.refreshOverlayHud()
    }

    fun setAimingOverlay(aiming: Boolean) {
        _isAimingOverlay.value = aiming
        if (aiming) {
            _showOverlayReticles.value = true
            _isAutoPilotActive.value = false
        }
        accessibilityServiceRef?.get()?.refreshOverlayHud()
    }

    fun toggleAimingOverlay() {
        setAimingOverlay(!_isAimingOverlay.value)
    }

    fun updateCalibration(calibration: VisionCalibration) {
        _calibration.value = calibration
        accessibilityServiceRef?.get()?.refreshOverlayHud()
    }

    fun updateTelemetry(telemetry: VisionTelemetry) {
        _liveTelemetry.value = telemetry
        accessibilityServiceRef?.get()?.refreshOverlayHud()
    }

    fun performScreenTap(xRatio: Float, yRatio: Float): Boolean {
        return accessibilityServiceRef?.get()?.performNormalizedTap(xRatio, yRatio) ?: false
    }

    fun isAccessibilityEnabledInSettings(context: Context): Boolean {
        if (_isAccessibilityConnected.value) return true
        val expectedComponent = ComponentName(context, ColorSwitchAccessibilityService::class.java)
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabledServices.split(':').any { entry ->
            ComponentName.unflattenFromString(entry) == expectedComponent
        }
    }
}
