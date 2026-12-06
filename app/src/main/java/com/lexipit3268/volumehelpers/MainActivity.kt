package com.lexipit3268.volumehelpers

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private val overlayLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (Settings.canDrawOverlays(this)) {
                startFloatingService()
            }
        }

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (Settings.canDrawOverlays(this)) {
            startFloatingService()
        }

        setContent {
            val darkTheme = isSystemInDarkTheme()
            val colorScheme = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                    if (darkTheme) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
                }
                darkTheme -> darkColorScheme()
                else -> lightColorScheme()
            }

            MaterialTheme(colorScheme = colorScheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    VolumeHelperSettingsScreen(
                        onRequestOverlay = {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:$packageName")
                            )
                            overlayLauncher.launch(intent)
                        },
                        onToggleService = { enable ->
                            if (enable) {
                                if (Settings.canDrawOverlays(this)) {
                                    startFloatingService()
                                } else {
                                    val intent = Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:$packageName")
                                    )
                                    overlayLauncher.launch(intent)
                                }
                            } else {
                                stopFloatingService()
                            }
                        }
                    )
                }
            }
        }
    }

    private fun startFloatingService() {
        VolumePrefs.get(this).edit().putBoolean(VolumePrefs.KEY_ENABLED, true).apply()
        if (!FloatingVolumeService.isRunning) {
            val intent = Intent(this, FloatingVolumeService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        }
    }

    private fun stopFloatingService() {
        VolumePrefs.get(this).edit().putBoolean(VolumePrefs.KEY_ENABLED, false).apply()
        stopService(Intent(this, FloatingVolumeService::class.java))
    }
}

private val BG_PRESETS = listOf("#18181B", "#0284C7", "#2563EB", "#0F766E", "#DC2626", "#FFFFFF")
private val ICON_PRESETS = listOf("#FFFFFF", "#18181B", "#38BDF8", "#FACC15", "#F43F5E")

private enum class ColorTarget { BACKGROUND, ICON }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VolumeHelperSettingsScreen(
    onRequestOverlay: () -> Unit,
    onToggleService: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { VolumePrefs.get(context) }

    var hasOverlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var isBatteryUnrestricted by remember { mutableStateOf(checkBatteryUnrestricted(context)) }
    var isServiceEnabled by remember { mutableStateOf(FloatingVolumeService.isRunning || hasOverlay) }

    var bgColorHex by remember { mutableStateOf(prefs.getString(VolumePrefs.KEY_BG_COLOR, "#18181B") ?: "#18181B") }
    var iconColorHex by remember { mutableStateOf(prefs.getString(VolumePrefs.KEY_ICON_COLOR, "#FFFFFF") ?: "#FFFFFF") }
    var opacity by remember { mutableFloatStateOf(prefs.getFloat(VolumePrefs.KEY_OPACITY, 0.9f)) }
    var sizeDp by remember { mutableIntStateOf(prefs.getInt(VolumePrefs.KEY_SIZE_DP, 48)) }

    var autoDim by remember { mutableStateOf(prefs.getBoolean(VolumePrefs.KEY_AUTO_DIM, true)) }
    var snapEdge by remember { mutableStateOf(prefs.getBoolean(VolumePrefs.KEY_SNAP_EDGE, true)) }
    var autoBoot by remember { mutableStateOf(prefs.getBoolean(VolumePrefs.KEY_AUTO_BOOT, true)) }

    var activeColorPicker by remember { mutableStateOf<ColorTarget?>(null) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlay = Settings.canDrawOverlays(context)
                isBatteryUnrestricted = checkBatteryUnrestricted(context)
                isServiceEnabled = FloatingVolumeService.isRunning
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    activeColorPicker?.let { target ->
        val isBg = target == ColorTarget.BACKGROUND
        ColorPickerDialog(
            title = if (isBg) "Chọn màu nền nút nổi" else "Chọn màu biểu tượng",
            initialHex = if (isBg) bgColorHex else iconColorHex,
            previewBgHex = bgColorHex,
            previewIconHex = iconColorHex,
            isEditingBackground = isBg,
            onDismiss = { activeColorPicker = null },
            onConfirm = { chosenHex ->
                if (isBg) {
                    bgColorHex = chosenHex
                    prefs.edit().putString(VolumePrefs.KEY_BG_COLOR, chosenHex).apply()
                } else {
                    iconColorHex = chosenHex
                    prefs.edit().putString(VolumePrefs.KEY_ICON_COLOR, chosenHex).apply()
                }
                activeColorPicker = null
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Volume Helper", fontWeight = FontWeight.Medium) },
                actions = {
                    FilledTonalButton(
                        onClick = {
                            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                            am?.adjustStreamVolume(
                                AudioManager.STREAM_MUSIC,
                                AudioManager.ADJUST_SAME,
                                AudioManager.FLAG_SHOW_UI
                            )
                        },
                        modifier = Modifier.padding(end = 12.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_lucide_volume_2),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Bảng âm lượng")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "master_switch") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .clickable {
                            val next = !isServiceEnabled
                            isServiceEnabled = next
                            onToggleService(next)
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Sử dụng nút âm lượng nổi",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Switch(
                            checked = isServiceEnabled,
                            onCheckedChange = {
                                isServiceEnabled = it
                                onToggleService(it)
                            }
                        )
                    }
                }
            }

            item(key = "sec_system") {
                SettingsSectionTitle("Quyền hệ thống")
            }

            item(key = "perm_overlay") {
                SettingsRowItem(
                    title = "Hiển thị trên ứng dụng khác",
                    subtitle = if (hasOverlay) "Đã cấp quyền" else "Bắt buộc để hiện nút nổi trên màn hình",
                    trailing = {
                        if (!hasOverlay) {
                            TextButton(onClick = onRequestOverlay) { Text("Cấp quyền") }
                        } else {
                            Text("Bật", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                        }
                    },
                    onClick = onRequestOverlay
                )
            }

            item(key = "perm_battery") {
                SettingsRowItem(
                    title = "Tắt hạn chế pin",
                    subtitle = if (isBatteryUnrestricted) "Không hạn chế (Ổn định)" else "Chạm để cho phép chạy nền không bị tắt",
                    trailing = {
                        if (!isBatteryUnrestricted) {
                            TextButton(onClick = { requestIgnoreBatteryOptimization(context) }) { Text("Tắt hạn chế") }
                        } else {
                            Text("Tối ưu", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                        }
                    },
                    onClick = { requestIgnoreBatteryOptimization(context) }
                )
            }

            item(key = "perm_autostart") {
                SettingsRowItem(
                    title = "Tự khởi chạy (Autostart)",
                    subtitle = "Mở cài đặt Xiaomi để giữ nút nổi luôn hoạt động",
                    onClick = { openMiuiAutostart(context) }
                )
            }

            item(key = "perm_boot") {
                SettingsSwitchItem(
                    title = "Tự bật lại khi khởi động máy",
                    subtitle = "Kích hoạt lại nút nổi ngay sau khi bật nguồn điện thoại",
                    checked = autoBoot,
                    onCheckedChange = {
                        autoBoot = it
                        prefs.edit().putBoolean(VolumePrefs.KEY_AUTO_BOOT, it).apply()
                    }
                )
            }

            item(key = "div_1") {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            }

            item(key = "sec_ui") {
                SettingsSectionTitle("Giao diện nút nổi")
            }

            item(key = "ui_bg_color") {
                ColorSelectorRow(
                    title = "Màu nền",
                    currentHex = bgColorHex,
                    presets = BG_PRESETS,
                    onSelectPreset = { hex ->
                        bgColorHex = hex
                        prefs.edit().putString(VolumePrefs.KEY_BG_COLOR, hex).apply()
                    },
                    onOpenCustomPicker = { activeColorPicker = ColorTarget.BACKGROUND }
                )
            }

            item(key = "ui_icon_color") {
                ColorSelectorRow(
                    title = "Màu biểu tượng",
                    currentHex = iconColorHex,
                    presets = ICON_PRESETS,
                    onSelectPreset = { hex ->
                        iconColorHex = hex
                        prefs.edit().putString(VolumePrefs.KEY_ICON_COLOR, hex).apply()
                    },
                    onOpenCustomPicker = { activeColorPicker = ColorTarget.ICON }
                )
            }

            item(key = "ui_size") {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Kích thước nút", style = MaterialTheme.typography.bodyLarge)
                        Text("${sizeDp} dp", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Slider(
                        value = sizeDp.toFloat(),
                        onValueChange = { sizeDp = it.roundToInt() },
                        onValueChangeFinished = {
                            prefs.edit().putInt(VolumePrefs.KEY_SIZE_DP, sizeDp).apply()
                        },
                        valueRange = 36f..72f
                    )
                }
            }

            item(key = "ui_opacity") {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Độ hiển thị (Opacity)", style = MaterialTheme.typography.bodyLarge)
                        Text("${(opacity * 100).roundToInt()}%", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Slider(
                        value = opacity,
                        onValueChange = { opacity = it },
                        onValueChangeFinished = {
                            prefs.edit().putFloat(VolumePrefs.KEY_OPACITY, opacity).apply()
                        },
                        valueRange = 0.2f..1.0f
                    )
                }
            }

            item(key = "div_2") {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            }

            item(key = "sec_behavior") {
                SettingsSectionTitle("Hành vi thông minh")
            }

            item(key = "bh_snap") {
                SettingsSwitchItem(
                    title = "Tự hít vào cạnh màn hình",
                    subtitle = "Tự động bám sát mép trái hoặc phải sau khi kéo thả",
                    checked = snapEdge,
                    onCheckedChange = {
                        snapEdge = it
                        prefs.edit().putBoolean(VolumePrefs.KEY_SNAP_EDGE, it).apply()
                    }
                )
            }

            item(key = "bh_dim") {
                SettingsSwitchItem(
                    title = "Tự làm mờ khi không dùng",
                    subtitle = "Giảm độ sáng xuống 35% sau 3 giây để tránh che nội dung",
                    checked = autoDim,
                    onCheckedChange = {
                        autoDim = it
                        prefs.edit().putBoolean(VolumePrefs.KEY_AUTO_DIM, it).apply()
                    }
                )
            }

            item(key = "div_3") {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            }

            item(key = "sec_about") {
                SettingsSectionTitle("Về ứng dụng")
            }

            item(key = "about_author") {
                SettingsRowItem(
                    title = "Tác giả",
                    subtitle = "Nguyễn Phước Lộc (Lexipit3268)",
                    trailing = {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_lucide_info),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    onClick = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/lexipit3268")))
                        } catch (_: Exception) {
                        }
                    }
                )
            }

            item(key = "about_version") {
                SettingsRowItem(
                    title = "Phiên bản",
                    subtitle = "1.0.0 • Android Native (Kotlin)",
                    onClick = {}
                )
            }
        }
    }
}

@Composable
private fun ColorSelectorRow(
    title: String,
    currentHex: String,
    presets: List<String>,
    onSelectPreset: (String) -> Unit,
    onOpenCustomPicker: () -> Unit
) {
    val isCustomSelected = presets.none { it.equals(currentHex, ignoreCase = true) }
    val currentColor = remember(currentHex) { parseComposeColor(currentHex, Color.Black) }

    Column(modifier = Modifier.padding(vertical = 6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = currentHex.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            presets.forEach { hex ->
                ColorCircleOption(
                    hex = hex,
                    selected = currentHex.equals(hex, ignoreCase = true),
                    onClick = { onSelectPreset(hex) }
                )
            }

            // Nút vòng màu cầu vồng mở Bảng chọn màu HSV đầy đủ
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(
                        brush = Brush.sweepGradient(
                            listOf(
                                Color.Red,
                                Color.Yellow,
                                Color.Green,
                                Color.Cyan,
                                Color.Blue,
                                Color.Magenta,
                                Color.Red
                            )
                        )
                    )
                    .border(
                        width = if (isCustomSelected) 3.dp else 1.dp,
                        color = if (isCustomSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        shape = CircleShape
                    )
                    .clickable(onClick = onOpenCustomPicker),
                contentAlignment = Alignment.Center
            ) {
                if (isCustomSelected) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(currentColor)
                            .border(1.dp, Color.White, CircleShape)
                    )
                }
            }
        }
    }
}

@Composable
private fun ColorPickerDialog(
    title: String,
    initialHex: String,
    previewBgHex: String,
    previewIconHex: String,
    isEditingBackground: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val initialHsv = remember(initialHex) {
        val hsv = FloatArray(3)
        val intColor = try {
            android.graphics.Color.parseColor(initialHex)
        } catch (_: Exception) {
            android.graphics.Color.BLACK
        }
        android.graphics.Color.colorToHSV(intColor, hsv)
        hsv
    }

    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var sat by remember { mutableFloatStateOf(initialHsv[1]) }
    var value by remember { mutableFloatStateOf(initialHsv[2]) }

    val selectedColor = remember(hue, sat, value) { Color.hsv(hue, sat, value) }
    val selectedHex = remember(selectedColor) {
        String.format("#%06X", 0xFFFFFF and selectedColor.toArgb())
    }

    val previewBg = if (isEditingBackground) selectedColor else parseComposeColor(previewBgHex, Color.Black)
    val previewIcon = if (!isEditingBackground) selectedColor else parseComposeColor(previewIconHex, Color.White)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                // Xem trước trực tiếp nút nổi ngay trong hộp thoại
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(previewBg)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_lucide_volume_2),
                        contentDescription = null,
                        tint = previewIcon,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // Bảng 2D chọn Độ bão hòa (Saturation) & Độ sáng (Value)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                sat = (offset.x / size.width).coerceIn(0f, 1f)
                                value = 1f - (offset.y / size.height).coerceIn(0f, 1f)
                            }
                        }
                        .pointerInput(Unit) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                sat = (change.position.x / size.width).coerceIn(0f, 1f)
                                value = 1f - (change.position.y / size.height).coerceIn(0f, 1f)
                            }
                        }
                ) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.White, Color.hsv(hue, 1f, 1f))
                        )
                    )
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black)
                        )
                    )
                    val cx = sat * size.width
                    val cy = (1f - value) * size.height
                    drawCircle(
                        color = Color.White,
                        radius = 10.dp.toPx(),
                        center = Offset(cx, cy),
                        style = Stroke(width = 2.5.dp.toPx())
                    )
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.4f),
                        radius = 11.5.dp.toPx(),
                        center = Offset(cx, cy),
                        style = Stroke(width = 1.dp.toPx())
                    )
                }

                // Thanh trượt dải sắc độ (Hue 0° -> 360°)
                val hueColors = remember {
                    listOf(
                        Color.Red,
                        Color.Yellow,
                        Color.Green,
                        Color.Cyan,
                        Color.Blue,
                        Color.Magenta,
                        Color.Red
                    )
                }
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                        .clip(CircleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                hue = ((offset.x / size.width).coerceIn(0f, 1f)) * 360f
                            }
                        }
                        .pointerInput(Unit) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                hue = ((change.position.x / size.width).coerceIn(0f, 1f)) * 360f
                            }
                        }
                ) {
                    drawRect(brush = Brush.horizontalGradient(hueColors))
                    val hx = (hue / 360f) * size.width
                    drawCircle(
                        color = Color.White,
                        radius = 11.dp.toPx(),
                        center = Offset(hx, size.height / 2f),
                        style = Stroke(width = 3.dp.toPx())
                    )
                }

                // Hiển thị mã màu đã chọn
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Mã màu đã chọn",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = selectedHex,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            FilledTonalButton(onClick = { onConfirm(selectedHex) }) {
                Text("Áp dụng")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Hủy")
            }
        }
    )
}

@Composable
private fun SettingsSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
    )
}

@Composable
private fun SettingsRowItem(
    title: String,
    subtitle: String,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing?.invoke()
    }
}

@Composable
private fun SettingsSwitchItem(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ColorCircleOption(hex: String, selected: Boolean, onClick: () -> Unit) {
    val parsedColor = remember(hex) { parseComposeColor(hex, Color.Black) }
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(parsedColor)
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = CircleShape
            )
            .clickable(onClick = onClick)
    )
}

private fun parseComposeColor(hex: String, fallback: Color): Color = try {
    Color(android.graphics.Color.parseColor(hex))
} catch (_: Exception) {
    fallback
}

private fun checkBatteryUnrestricted(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    }
    return true
}

@SuppressLint("BatteryLife")
private fun requestIgnoreBatteryOptimization(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }
}

private fun openMiuiAutostart(context: Context) {
    val intents = listOf(
        Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")),
        Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.powercenter.PowerSettings")),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
    )
    for (intent in intents) {
        try {
            context.startActivity(intent)
            return
        } catch (_: Exception) {
        }
    }
    Toast.makeText(context, "Không mở được cài đặt tự khởi chạy", Toast.LENGTH_SHORT).show()
}