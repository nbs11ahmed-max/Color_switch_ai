package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.model.AppStats
import com.example.model.VisionCalibration
import com.example.model.VisionTelemetry
import com.example.service.ScreenVisionService
import com.example.service.VisionServiceBridge
import com.example.ui.theme.CyanSwitch
import com.example.ui.theme.DangerCrimson
import com.example.ui.theme.MagentaSwitch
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

@Composable
fun AutoPilotScreen(
    stats: AppStats,
    calibration: VisionCalibration,
    isAccessibilityConnected: Boolean,
    isScreenCaptureActive: Boolean,
    isAutoPilotActive: Boolean,
    showOverlayReticles: Boolean,
    liveTelemetry: VisionTelemetry,
    onToggleAutoPilot: () -> Unit,
    onToggleReticles: () -> Unit,
    onUpdateCalibration: (VisionCalibration) -> Unit,
    onToggleLanguage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isArabic = stats.isArabic

    var accessibilityEnabledInSystem by remember {
        mutableStateOf(VisionServiceBridge.isAccessibilityEnabledInSettings(context))
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                accessibilityEnabledInSystem = VisionServiceBridge.isAccessibilityEnabledInSettings(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val accessibilityReady = isAccessibilityConnected || accessibilityEnabledInSystem

    val projectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val startIntent = Intent(context, ScreenVisionService::class.java).apply {
                action = ScreenVisionService.ACTION_START
                putExtra(ScreenVisionService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenVisionService.EXTRA_RESULT_DATA, result.data)
            }
            ContextCompat.startForegroundService(context, startIntent)
        }
    }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(mgr.createScreenCaptureIntent())
    }

    fun requestScreenVisionStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(mgr.createScreenCaptureIntent())
    }

    fun stopScreenVision() {
        val stopIntent = Intent(context, ScreenVisionService::class.java).apply {
            action = ScreenVisionService.ACTION_STOP
        }
        context.startService(stopIntent)
    }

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
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top Header with App Name + Language Switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Layers, contentDescription = null, tint = CyanSwitch)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isArabic) "تشغيل AI فوق لعبتك" else "ColorPilot Overlay Bot",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                }
                Surface(
                    onClick = onToggleLanguage,
                    color = ObsidianSurface,
                    shape = RoundedCornerShape(12.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.testTag("autopilot_language_toggle")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Translate,
                            contentDescription = if (isArabic) "تغيير اللغة" else "Switch Language",
                            tint = CyanSwitch,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isArabic) "EN" else "عربي",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextPrimary
                        )
                    }
                }
            }

            // Hero Banner Card with Generated Vision Art
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(158.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(22.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_vision_hero_1796376579311),
                    contentDescription = if (isArabic) "خلفية رادار الرؤية الحاسوبية" else "Computer Vision Radar Backdrop",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0x55090C14), Color(0xEB090C14))
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(if (isScreenCaptureActive) SuccessEmerald else WarningAmber)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when {
                                isScreenCaptureActive && isAutoPilotActive ->
                                    if (isArabic) "الذكاء يلعب فوق الشاشة الآن" else "AUTO-TAPPING ACTIVE"
                                isScreenCaptureActive ->
                                    if (isArabic) "الرؤية جاهزة (متوقف مؤقتاً)" else "VISION READY (PAUSED)"
                                accessibilityReady ->
                                    if (isArabic) "الشريط العائم جاهز فوق التطبيقات" else "FLOATING HUD READY"
                                else ->
                                    if (isArabic) "يلعب لعبة Color Switch المثبتة بجوالك" else "PLAYS YOUR INSTALLED GAME"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isScreenCaptureActive) SuccessEmerald else CyanSwitch
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (isArabic) "الظهور والنقر التلقائي فوق التطبيقات" else "Live Display & Auto-Tap Over Game",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = if (isArabic)
                            "افتح لعبتك وسيظهر شريط AI فوقها ليثبت الكرة ويعبر الألوان المطابقة تلقائياً"
                        else
                            "Floats over your game, keeps the ball hovering, and taps when colors match",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }

            // Step 1: Display Over Apps + Auto-Tap Accessibility Permission
            StepActionCard(
                stepNumber = "01",
                title = if (isArabic) "إذن الظهور والنقر فوق التطبيقات" else "Display & Tap Over Apps",
                subtitle = if (isArabic)
                    "فعّل «ColorPilot» من إعدادات إمكانية الوصول ليظهر شريط التحكم العائم وتعمل النقرات التلقائية فوق لعبتك"
                else
                    "Enable ColorPilot in Accessibility Settings for both the floating HUD overlay and auto-taps over your game",
                isReady = accessibilityReady,
                readyLabel = if (isArabic) "مفعّل وجاهز" else "Ready",
                pendingLabel = if (isArabic) "مطلوب التفعيل" else "Needed",
                icon = Icons.Default.AccessibilityNew,
                buttonLabel = if (accessibilityReady) {
                    if (isArabic) "إدارة إذن الظهور والنقر" else "Manage Overlay & Tap Permission"
                } else {
                    if (isArabic) "تفعيل الظهور والنقر فوق التطبيقات" else "Enable Overlay & Auto-Tap"
                },
                onAction = {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                },
                testTag = "enable_accessibility_button"
            )

            // Step 2: Live Screen Color Vision
            Card(
                colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
                shape = RoundedCornerShape(18.dp),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (isScreenCaptureActive) SuccessEmerald.copy(alpha = 0.6f) else ObsidianBorder
                )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Surface(
                                color = ObsidianSurfaceHigh,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = "02",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = YellowSwitch,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Icon(Icons.AutoMirrored.Filled.ScreenShare, contentDescription = null, tint = YellowSwitch)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isArabic) "تشغيل رؤية ألوان الشاشة" else "Start Live Color Vision",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                        }
                        StatusChip(
                            active = isScreenCaptureActive,
                            text = if (isScreenCaptureActive) {
                                if (isArabic) "يعمل" else "Active"
                            } else {
                                if (isArabic) "متوقف" else "Idle"
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (isArabic)
                            "يقرأ لون الكرة والحاجز من شاشة لعبتك لحظياً ثم يضغط تلقائياً عند تطابق اللون"
                        else
                            "Reads ball and obstacle colors directly from your game screen and taps on match",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!isScreenCaptureActive) {
                            Button(
                                onClick = { requestScreenVisionStart() },
                                colors = ButtonDefaults.buttonColors(containerColor = CyanSwitch, contentColor = ObsidianBg),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("start_screen_vision_button")
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (isArabic) "تشغيل الرؤية الذكية" else "Start Live Vision")
                            }
                        } else {
                            Button(
                                onClick = onToggleAutoPilot,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isAutoPilotActive) WarningAmber else SuccessEmerald,
                                    contentColor = ObsidianBg
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("toggle_autopilot_button")
                            ) {
                                Icon(
                                    if (isAutoPilotActive) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = null
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    if (isAutoPilotActive) {
                                        if (isArabic) "إيقاف النقر مؤقتاً" else "Pause Auto-Tap"
                                    } else {
                                        if (isArabic) "بدء النقر التلقائي" else "Resume Auto-Tap"
                                    }
                                )
                            }
                            OutlinedButton(
                                onClick = { stopScreenVision() },
                                modifier = Modifier.testTag("stop_screen_vision_button")
                            ) {
                                Icon(Icons.Default.StopCircle, contentDescription = null, tint = DangerCrimson)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (isArabic) "إنهاء" else "Stop", color = DangerCrimson)
                            }
                        }
                    }
                }
            }

            // Step 3: Launch Installed Game & Reaction Speed + Reticle Aiming
            Card(
                colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
                shape = RoundedCornerShape(18.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(color = ObsidianSurfaceHigh, shape = RoundedCornerShape(10.dp)) {
                            Text(
                                text = "03",
                                style = MaterialTheme.typography.labelMedium,
                                color = MagentaSwitch,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Icon(Icons.Default.SportsEsports, contentDescription = null, tint = MagentaSwitch)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isArabic) "افتح لعبتك واضبط الهدف فوقها" else "Launch Your Game & Aim",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (isArabic)
                            "داخل اللعبة اضغط أيقونة 🎯 على الشريط العائم لسحب دائرة الكرة والبوابة مباشرة فوق لعبتك، ثم اضغط ▶"
                        else
                            "Inside your game, tap 🎯 on the floating bar to drag Ball & Gate targets directly over the game, then tap ▶",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = {
                            val candidates = listOf(
                                "com.fortafygames.colorswitch",
                                "com.colorswitch.switch2",
                                "com.eyebox.colorswitch",
                                "com.colorswitchphoenix.colorswitch",
                                "com.fortafy.colorswitch"
                            )
                            val launch = candidates.firstNotNullOfOrNull { pkg ->
                                context.packageManager.getLaunchIntentForPackage(pkg)
                            }
                            if (launch != null) {
                                context.startActivity(launch)
                            } else {
                                val home = Intent(Intent.ACTION_MAIN).apply {
                                    addCategory(Intent.CATEGORY_HOME)
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                }
                                context.startActivity(home)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ObsidianSurfaceHigh, contentColor = CyanSwitch),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_game_button")
                    ) {
                        Icon(Icons.Default.SportsEsports, contentDescription = null, tint = CyanSwitch)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isArabic) "افتح لعبة Color Switch الآن" else "Open Color Switch Game",
                            color = TextPrimary
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Bolt, contentDescription = null, tint = YellowSwitch, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isArabic) "سرعة استجابة النقرات فوق اللعبة" else "Overlay Tap Speed Profile",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val isClassic = calibration.hoverCadenceMs in 155L..180L && calibration.dashTapCount == 3
                        val isPro = calibration.hoverCadenceMs in 130L..154L && calibration.dashTapCount == 3
                        val isTurbo = calibration.hoverCadenceMs < 130L || calibration.dashTapCount >= 4

                        SpeedPresetChip(
                            label = if (isArabic) "متوازن" else "Balanced",
                            selected = isClassic,
                            onClick = {
                                onUpdateCalibration(
                                    calibration.copy(hoverCadenceMs = 165L, dashTapCount = 3, dashIntervalMs = 80L)
                                )
                            },
                            modifier = Modifier.weight(1f)
                        )
                        SpeedPresetChip(
                            label = if (isArabic) "سريع" else "Fast Pro",
                            selected = isPro,
                            onClick = {
                                onUpdateCalibration(
                                    calibration.copy(hoverCadenceMs = 142L, dashTapCount = 3, dashIntervalMs = 70L)
                                )
                            },
                            modifier = Modifier.weight(1f)
                        )
                        SpeedPresetChip(
                            label = if (isArabic) "تيربو" else "Turbo",
                            selected = isTurbo,
                            onClick = {
                                onUpdateCalibration(
                                    calibration.copy(hoverCadenceMs = 122L, dashTapCount = 4, dashIntervalMs = 62L)
                                )
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.CenterFocusStrong, contentDescription = null, tint = CyanSwitch)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isArabic) "إظهار دوائر الهدف فوق اللعبة" else "Show Crosshairs Over Game",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary
                            )
                        }
                        Switch(
                            checked = showOverlayReticles,
                            onCheckedChange = { onToggleReticles() },
                            modifier = Modifier.testTag("overlay_reticle_switch")
                        )
                    }
                }
            }

            // Live Screen Vision Telemetry Readout
            Card(
                colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
                shape = RoundedCornerShape(18.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.RadioButtonChecked, contentDescription = null, tint = CyanSwitch)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isArabic) "قراءة الرادار فوق الشاشة" else "Live Screen Telemetry",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                        }
                        Text(
                            text = "${liveTelemetry.fps} FPS · ${liveTelemetry.totalAutoTaps} ${if (isArabic) "نقرة" else "taps"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TelemetryColorTile(
                            label = if (isArabic) "لون الكرة" else "Detected Ball",
                            colorName = liveTelemetry.detectedBallColor?.label(isArabic) ?: (if (isArabic) "جاري الفحص" else "Scanning"),
                            swatch = liveTelemetry.detectedBallColor?.composeColor ?: TextMuted,
                            hueText = "${liveTelemetry.ballHue.toInt()}°",
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryColorTile(
                            label = if (isArabic) "لون البوابة" else "Gate Ahead",
                            colorName = liveTelemetry.detectedGateColor?.label(isArabic) ?: (if (isArabic) "جاري الفحص" else "Scanning"),
                            swatch = liveTelemetry.detectedGateColor?.composeColor ?: TextMuted,
                            hueText = "${liveTelemetry.gateHue.toInt()}°",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    LinearProgressIndicator(
                        progress = { liveTelemetry.gateMatchConfidence.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = if (liveTelemetry.gateMatchConfidence > 0.75f) SuccessEmerald else CyanSwitch,
                        trackColor = ObsidianSurfaceHigh
                    )

                    Text(
                        text = if (isArabic) "الحالة: ${liveTelemetry.lastEventAr}" else "Status: ${liveTelemetry.lastEventEn}",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun SpeedPresetChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text = label, style = MaterialTheme.typography.labelMedium) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = CyanSwitch.copy(alpha = 0.22f),
            selectedLabelColor = CyanSwitch,
            containerColor = ObsidianSurfaceHigh,
            labelColor = TextSecondary
        ),
        modifier = modifier
    )
}

@Composable
private fun StepActionCard(
    stepNumber: String,
    title: String,
    subtitle: String,
    isReady: Boolean,
    readyLabel: String,
    pendingLabel: String,
    icon: ImageVector,
    buttonLabel: String,
    onAction: () -> Unit,
    testTag: String
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
        shape = RoundedCornerShape(18.dp),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (isReady) SuccessEmerald.copy(alpha = 0.55f) else ObsidianBorder
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Surface(color = ObsidianSurfaceHigh, shape = RoundedCornerShape(10.dp)) {
                        Text(
                            text = stepNumber,
                            style = MaterialTheme.typography.labelMedium,
                            color = CyanSwitch,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Icon(icon, contentDescription = null, tint = CyanSwitch)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                }
                StatusChip(active = isReady, text = if (isReady) readyLabel else pendingLabel)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = onAction,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(testTag)
            ) {
                if (isReady) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = SuccessEmerald)
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(text = buttonLabel, color = TextPrimary)
            }
        }
    }
}

@Composable
private fun StatusChip(active: Boolean, text: String) {
    val col = if (active) SuccessEmerald else WarningAmber
    Surface(
        color = col.copy(alpha = 0.16f),
        shape = RoundedCornerShape(10.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, col.copy(alpha = 0.5f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = col,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun TelemetryColorTile(
    label: String,
    colorName: String,
    swatch: Color,
    hueText: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = ObsidianSurfaceHigh,
        shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, ObsidianBorder)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(swatch)
                    .border(1.5.dp, Color.White.copy(alpha = 0.7f), CircleShape)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(text = label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
                Text(text = "$colorName ($hueText)", style = MaterialTheme.typography.labelMedium, color = swatch)
            }
        }
    }
}
