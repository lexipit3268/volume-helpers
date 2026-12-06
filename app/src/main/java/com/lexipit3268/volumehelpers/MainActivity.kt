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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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

    val bgPresets = listOf("#18181B", "#0284C7", "#2563EB", "#0F766E", "#DC2626", "#FFFFFF")
    val iconPresets = listOf("#FFFFFF", "#18181B", "#38BDF8", "#FACC15")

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
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Công tắc chính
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

            // Nhóm 1: Quyền hệ thống & MIUI
            SettingsSectionTitle("Quyền hệ thống & Xiaomi MIUI")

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

            SettingsRowItem(
                title = "Tự khởi chạy (MIUI Autostart)",
                subtitle = "Mở cài đặt Xiaomi để giữ nút nổi luôn hoạt động",
                onClick = { openMiuiAutostart(context) }
            )

            SettingsSwitchItem(
                title = "Tự bật lại khi khởi động máy",
                subtitle = "Kích hoạt lại nút nổi ngay sau khi bật nguồn điện thoại",
                checked = autoBoot,
                onCheckedChange = {
                    autoBoot = it
                    prefs.edit().putBoolean(VolumePrefs.KEY_AUTO_BOOT, it).apply()
                }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            // Nhóm 2: Giao diện nút nổi
            SettingsSectionTitle("Giao diện nút nổi")

            Column(modifier = Modifier.padding(vertical = 6.dp)) {
                Text("Màu nền", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    bgPresets.forEach { hex ->
                        ColorCircleOption(
                            hex = hex,
                            selected = bgColorHex.equals(hex, ignoreCase = true),
                            onClick = {
                                bgColorHex = hex
                                prefs.edit().putString(VolumePrefs.KEY_BG_COLOR, hex).apply()
                            }
                        )
                    }
                    OutlinedTextField(
                        value = bgColorHex,
                        onValueChange = { input ->
                            bgColorHex = input
                            if (input.matches(Regex("^#[0-9A-Fa-f]{6}$"))) {
                                prefs.edit().putString(VolumePrefs.KEY_BG_COLOR, input).apply()
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.width(110.dp),
                        textStyle = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Column(modifier = Modifier.padding(vertical = 6.dp)) {
                Text("Màu biểu tượng", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    iconPresets.forEach { hex ->
                        ColorCircleOption(
                            hex = hex,
                            selected = iconColorHex.equals(hex, ignoreCase = true),
                            onClick = {
                                iconColorHex = hex
                                prefs.edit().putString(VolumePrefs.KEY_ICON_COLOR, hex).apply()
                            }
                        )
                    }
                }
            }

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
                    onValueChange = {
                        sizeDp = it.roundToInt()
                        prefs.edit().putInt(VolumePrefs.KEY_SIZE_DP, sizeDp).apply()
                    },
                    valueRange = 36f..72f
                )
            }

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
                    onValueChange = {
                        opacity = it
                        prefs.edit().putFloat(VolumePrefs.KEY_OPACITY, opacity).apply()
                    },
                    valueRange = 0.2f..1.0f
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            // Nhóm 3: Hành vi thông minh
            SettingsSectionTitle("Hành vi thông minh")

            SettingsSwitchItem(
                title = "Tự hít vào cạnh màn hình",
                subtitle = "Tự động bám sát mép trái hoặc phải sau khi kéo thả",
                checked = snapEdge,
                onCheckedChange = {
                    snapEdge = it
                    prefs.edit().putBoolean(VolumePrefs.KEY_SNAP_EDGE, it).apply()
                }
            )

            SettingsSwitchItem(
                title = "Tự làm mờ khi không dùng",
                subtitle = "Giảm độ sáng xuống 35% sau 3 giây để tránh che nội dung",
                checked = autoDim,
                onCheckedChange = {
                    autoDim = it
                    prefs.edit().putBoolean(VolumePrefs.KEY_AUTO_DIM, it).apply()
                }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            // Nhóm 4: Về ứng dụng (About)
            SettingsSectionTitle("Về ứng dụng")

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

            SettingsRowItem(
                title = "Phiên bản",
                subtitle = "1.0.0 • Android Native (Kotlin)",
                onClick = {}
            )

            Spacer(Modifier.height(24.dp))
        }
    }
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
    val parsedColor = remember(hex) {
        try {
            Color(android.graphics.Color.parseColor(hex))
        } catch (_: Exception) {
            Color.Black
        }
    }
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