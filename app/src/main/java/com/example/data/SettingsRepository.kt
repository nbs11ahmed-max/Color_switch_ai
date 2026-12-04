package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AppStats
import com.example.model.VisionCalibration
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "colorpilot_prefs")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val BEST_AI_SCORE = intPreferencesKey("best_ai_score")
        val BEST_MANUAL_SCORE = intPreferencesKey("best_manual_score")
        val TOTAL_GATES_CLEARED = intPreferencesKey("total_gates_cleared")
        val IS_ARABIC = booleanPreferencesKey("is_arabic")

        // v2 keys ensure real-game physics defaults replace legacy calibration values cleanly
        val BALL_ZONE_X = floatPreferencesKey("cal_v2_ball_zone_x")
        val BALL_ZONE_Y = floatPreferencesKey("cal_v2_ball_zone_y")
        val GATE_PROBE_Y = floatPreferencesKey("cal_v2_gate_probe_y")
        val HUE_TOLERANCE = floatPreferencesKey("cal_v2_hue_tolerance")
        val HOVER_CADENCE_MS = longPreferencesKey("cal_v2_hover_cadence_ms")
        val DASH_TAP_COUNT = intPreferencesKey("cal_v2_dash_tap_count")
        val DASH_INTERVAL_MS = longPreferencesKey("cal_v2_dash_interval_ms")
        val AUTO_TRACK_BALL = booleanPreferencesKey("cal_v2_auto_track_ball")
        val SHOW_VISION_OVERLAY = booleanPreferencesKey("cal_v2_show_vision_overlay")
    }

    private val defaults = VisionCalibration()

    val statsFlow: Flow<AppStats> = context.dataStore.data.map { prefs ->
        AppStats(
            bestAiScore = prefs[Keys.BEST_AI_SCORE] ?: 0,
            bestManualScore = prefs[Keys.BEST_MANUAL_SCORE] ?: 0,
            totalGatesCleared = prefs[Keys.TOTAL_GATES_CLEARED] ?: 0,
            isArabic = prefs[Keys.IS_ARABIC] ?: true
        )
    }

    val calibrationFlow: Flow<VisionCalibration> = context.dataStore.data.map { prefs ->
        VisionCalibration(
            ballZoneXRatio = prefs[Keys.BALL_ZONE_X] ?: defaults.ballZoneXRatio,
            ballZoneYRatio = prefs[Keys.BALL_ZONE_Y] ?: defaults.ballZoneYRatio,
            gateProbeYRatio = prefs[Keys.GATE_PROBE_Y] ?: defaults.gateProbeYRatio,
            hueTolerance = prefs[Keys.HUE_TOLERANCE] ?: defaults.hueTolerance,
            hoverCadenceMs = prefs[Keys.HOVER_CADENCE_MS] ?: defaults.hoverCadenceMs,
            dashTapCount = prefs[Keys.DASH_TAP_COUNT] ?: defaults.dashTapCount,
            dashIntervalMs = prefs[Keys.DASH_INTERVAL_MS] ?: defaults.dashIntervalMs,
            autoTrackBall = prefs[Keys.AUTO_TRACK_BALL] ?: defaults.autoTrackBall,
            showVisionOverlay = prefs[Keys.SHOW_VISION_OVERLAY] ?: defaults.showVisionOverlay
        )
    }

    suspend fun setArabic(isArabic: Boolean) {
        context.dataStore.edit { it[Keys.IS_ARABIC] = isArabic }
    }

    suspend fun recordScore(score: Int, isAi: Boolean, gatesClearedDelta: Int = 0) {
        context.dataStore.edit { prefs ->
            if (isAi) {
                val current = prefs[Keys.BEST_AI_SCORE] ?: 0
                if (score > current) prefs[Keys.BEST_AI_SCORE] = score
            } else {
                val current = prefs[Keys.BEST_MANUAL_SCORE] ?: 0
                if (score > current) prefs[Keys.BEST_MANUAL_SCORE] = score
            }
            if (gatesClearedDelta > 0) {
                prefs[Keys.TOTAL_GATES_CLEARED] = (prefs[Keys.TOTAL_GATES_CLEARED] ?: 0) + gatesClearedDelta
            }
        }
    }

    suspend fun saveCalibration(calibration: VisionCalibration) {
        context.dataStore.edit { prefs ->
            prefs[Keys.BALL_ZONE_X] = calibration.ballZoneXRatio
            prefs[Keys.BALL_ZONE_Y] = calibration.ballZoneYRatio
            prefs[Keys.GATE_PROBE_Y] = calibration.gateProbeYRatio
            prefs[Keys.HUE_TOLERANCE] = calibration.hueTolerance
            prefs[Keys.HOVER_CADENCE_MS] = calibration.hoverCadenceMs
            prefs[Keys.DASH_TAP_COUNT] = calibration.dashTapCount
            prefs[Keys.DASH_INTERVAL_MS] = calibration.dashIntervalMs
            prefs[Keys.AUTO_TRACK_BALL] = calibration.autoTrackBall
            prefs[Keys.SHOW_VISION_OVERLAY] = calibration.showVisionOverlay
        }
    }
}
