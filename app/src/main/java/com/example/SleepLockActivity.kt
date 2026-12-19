package com.example

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.receivers.AppDeviceAdminReceiver
import com.example.utils.SleepLockState
import com.example.utils.SleepLockTimerManager
import kotlinx.coroutines.delay
import java.util.Calendar

class SleepLockActivity : ComponentActivity() {

    companion object {
        const val EXTRA_MODE = "extra_sleep_lock_mode"
        const val MODE_SETUP = "mode_setup"
        const val MODE_STATUS = "mode_status"
        const val MODE_DELAY_WARNING = "mode_delay_warning"
        const val TILE_LAUNCH_REQUEST_CODE = 95010
    }

    private var requestedMode by mutableStateOf(MODE_SETUP)
    private var isDeviceAdminActiveState by mutableStateOf(false)
    private var canDrawOverlaysState by mutableStateOf(true)
    private var sleepState by mutableStateOf(SleepLockState())

    private val closeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == SleepLockTimerManager.ACTION_CLOSE_SLEEP_LOCK_UI) {
                finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        refreshDeviceStates()
        requestedMode = resolveInitialMode(intent)

        val filter = IntentFilter(SleepLockTimerManager.ACTION_CLOSE_SLEEP_LOCK_UI)
        ContextCompat.registerReceiver(this, closeReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF60A5FA),
                    onPrimary = Color(0xFF0B1F3A),
                    primaryContainer = Color(0xFF1E3A5F),
                    onPrimaryContainer = Color(0xFFDBEAFE),
                    secondary = Color(0xFFFBBF24),
                    surface = Color(0xFF1A1F28),
                    surfaceVariant = Color(0xFF242B36),
                    onSurface = Color(0xFFF1F5F9),
                    onSurfaceVariant = Color(0xFF94A3B8),
                    outline = Color(0xFF3B4554),
                    background = Color(0x99000000)
                )
            ) {
                SleepLockOverlayScreen(
                    mode = requestedMode,
                    sleepState = sleepState,
                    isAdminActive = isDeviceAdminActiveState,
                    canDrawOverlays = canDrawOverlaysState,
                    onModeChange = { newMode -> requestedMode = newMode },
                    onRefreshState = { refreshDeviceStates() },
                    onRequestDeviceAdmin = {
                        try {
                            val comp = ComponentName(this, AppDeviceAdminReceiver::class.java)
                            val adminIntent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, comp)
                                putExtra(
                                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                                    getString(R.string.device_admin_description)
                                )
                            }
                            startActivity(adminIntent)
                        } catch (e: Exception) {
                            Toast.makeText(this, "Không thể mở cài đặt Quản trị viên thiết bị", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onRequestOverlay = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            try {
                                val overlayIntent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    android.net.Uri.parse("package:$packageName")
                                )
                                startActivity(overlayIntent)
                            } catch (e: Exception) {
                                Toast.makeText(this, "Không thể mở cài đặt hiển thị trên app khác", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    onDismiss = { finish() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        refreshDeviceStates()
        requestedMode = resolveInitialMode(intent)
    }

    override fun onResume() {
        super.onResume()
        refreshDeviceStates()
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            unregisterReceiver(closeReceiver)
        } catch (_: Exception) {
        }
    }

    private fun resolveInitialMode(intent: Intent?): String {
        val explicit = intent?.getStringExtra(EXTRA_MODE)
        val current = SleepLockTimerManager.getState(this)
        return when {
            explicit == MODE_DELAY_WARNING -> if (current.isActive) MODE_DELAY_WARNING else MODE_SETUP
            explicit == MODE_STATUS -> if (current.isActive) MODE_STATUS else MODE_SETUP
            explicit == MODE_SETUP -> MODE_SETUP
            current.isActive -> MODE_STATUS
            else -> MODE_SETUP
        }
    }

    private fun refreshDeviceStates() {
        sleepState = SleepLockTimerManager.getState(this)
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
        val comp = ComponentName(this, AppDeviceAdminReceiver::class.java)
        isDeviceAdminActiveState = dpm?.isAdminActive(comp) == true
        canDrawOverlaysState = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(this)
        } else {
            true
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SleepLockOverlayScreen(
    mode: String,
    sleepState: SleepLockState,
    isAdminActive: Boolean,
    canDrawOverlays: Boolean,
    onModeChange: (String) -> Unit,
    onRefreshState: () -> Unit,
    onRequestDeviceAdmin: () -> Unit,
    onRequestOverlay: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    val ensureNotifPermission = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(mode, sleepState.isActive, sleepState.targetLockTimeMs) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x99000000))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .safeDrawingPadding()
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1A1F28)),
            border = BorderStroke(
                width = 1.5.dp,
                color = if (mode == SleepLockActivity.MODE_DELAY_WARNING) {
                    Color(0xFFFBBF24).copy(alpha = 0.75f)
                } else {
                    Color(0xFF60A5FA).copy(alpha = 0.45f)
                }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { /* Chặn click xuyên ra nền đóng hộp thoại */ }
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp)
            ) {
                when (mode) {
                    SleepLockActivity.MODE_DELAY_WARNING -> {
                        SleepDelayWarningContent(
                            sleepState = sleepState,
                            nowMs = nowMs,
                            onDelayMinutes = { extra ->
                                val updated = SleepLockTimerManager.delayByMinutes(context, extra)
                                onRefreshState()
                                Toast.makeText(
                                    context,
                                    "🌙 Đã trì hoãn thêm $extra phút (khóa lúc ${SleepLockTimerManager.formatTimeHHmm(updated.targetLockTimeMs)})",
                                    Toast.LENGTH_LONG
                                ).show()
                                onDismiss()
                            },
                            onLockNow = {
                                SleepLockTimerManager.executeLockAndCloseApps(context)
                                onDismiss()
                            },
                            onCancelToday = {
                                SleepLockTimerManager.cancelTimer(context)
                                Toast.makeText(context, "Đã tắt hẹn giờ đi ngủ hôm nay", Toast.LENGTH_SHORT).show()
                                onDismiss()
                            },
                            onDismiss = onDismiss
                        )
                    }

                    SleepLockActivity.MODE_STATUS -> {
                        SleepActiveStatusContent(
                            sleepState = sleepState,
                            nowMs = nowMs,
                            isAdminActive = isAdminActive,
                            onRequestDeviceAdmin = onRequestDeviceAdmin,
                            onExtendMinutes = { extra ->
                                val updated = SleepLockTimerManager.delayByMinutes(context, extra)
                                onRefreshState()
                                Toast.makeText(
                                    context,
                                    "🌙 Đã gia hạn thêm $extra phút (khóa lúc ${SleepLockTimerManager.formatTimeHHmm(updated.targetLockTimeMs)})",
                                    Toast.LENGTH_LONG
                                ).show()
                                onDismiss()
                            },
                            onChangeTime = {
                                onModeChange(SleepLockActivity.MODE_SETUP)
                            },
                            onLockNow = {
                                SleepLockTimerManager.executeLockAndCloseApps(context)
                                onDismiss()
                            },
                            onCancelToday = {
                                SleepLockTimerManager.cancelTimer(context)
                                Toast.makeText(context, "Đã tắt hẹn giờ đi ngủ hôm nay", Toast.LENGTH_SHORT).show()
                                onDismiss()
                            },
                            onDismiss = onDismiss
                        )
                    }

                    else -> {
                        SleepSetupContent(
                            initialState = sleepState,
                            nowMs = nowMs,
                            isAdminActive = isAdminActive,
                            canDrawOverlays = canDrawOverlays,
                            onRequestDeviceAdmin = onRequestDeviceAdmin,
                            onRequestOverlay = onRequestOverlay,
                            onScheduleMinutes = { minutes, leadMins ->
                                ensureNotifPermission()
                                val updated = SleepLockTimerManager.scheduleForMinutes(context, minutes, leadMins)
                                Toast.makeText(
                                    context,
                                    "🌙 Sẽ đóng app & khóa máy lúc ${SleepLockTimerManager.formatTimeHHmm(updated.targetLockTimeMs)} (sau $minutes phút)",
                                    Toast.LENGTH_LONG
                                ).show()
                                onDismiss()
                            },
                            onScheduleClockTime = { hour, minute, leadMins ->
                                ensureNotifPermission()
                                val updated = SleepLockTimerManager.scheduleForClockTime(context, hour, minute, leadMins)
                                Toast.makeText(
                                    context,
                                    "🌙 Sẽ đóng app & khóa máy lúc ${SleepLockTimerManager.formatTimeHHmm(updated.targetLockTimeMs)} (chỉ hôm nay)",
                                    Toast.LENGTH_LONG
                                ).show()
                                onDismiss()
                            },
                            onDismiss = onDismiss
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SleepSetupContent(
    initialState: SleepLockState,
    nowMs: Long,
    isAdminActive: Boolean,
    canDrawOverlays: Boolean,
    onRequestDeviceAdmin: () -> Unit,
    onRequestOverlay: () -> Unit,
    onScheduleMinutes: (Int, Int) -> Unit,
    onScheduleClockTime: (Int, Int, Int) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var inputMode by remember { mutableStateOf(initialState.lastInputMode) } // 0 = phút đếm ngược, 1 = giờ cụ thể
    var minutesInput by remember { mutableStateOf(initialState.lastDurationMinutes.toString()) }
    var leadMinutes by remember { mutableStateOf(initialState.leadWarningMinutes.coerceIn(1, 5)) }

    val defaultClockCal = remember {
        Calendar.getInstance().apply {
            add(Calendar.MINUTE, initialState.lastDurationMinutes.coerceAtLeast(15))
        }
    }
    val timeInputState = rememberTimePickerState(
        initialHour = defaultClockCal.get(Calendar.HOUR_OF_DAY),
        initialMinute = defaultClockCal.get(Calendar.MINUTE),
        is24Hour = true
    )

    // Header
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1E3A5F)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Bedtime,
                    contentDescription = "Đi ngủ",
                    tint = Color(0xFF93C5FD),
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(
                    text = "Khóa máy & Đi ngủ",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFF1F5F9)
                )
                Text(
                    text = "Chỉ hôm nay • Độc lập với ca làm",
                    fontSize = 11.sp,
                    color = Color(0xFF94A3B8)
                )
            }
        }

        IconButton(
            onClick = onDismiss,
            modifier = Modifier
                .size(40.dp)
                .testTag("sleep_setup_close_button")
        ) {
            Icon(Icons.Default.Close, contentDescription = "Đóng", tint = Color(0xFF94A3B8))
        }
    }

    Spacer(modifier = Modifier.height(12.dp))

    if (!isAdminActive || !canDrawOverlays) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF3F2312),
            border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.6f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!isAdminActive) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Cần quyền Quản trị để tự khóa tắt màn hình",
                            fontSize = 11.sp,
                            color = Color(0xFFFDE68A),
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        TextButton(
                            onClick = onRequestDeviceAdmin,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("Cấp quyền", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFBBF24))
                        }
                    }
                }
                if (!canDrawOverlays) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Cấp quyền hiện trên app khác để bật bảng nhỏ trì hoãn",
                            fontSize = 11.sp,
                            color = Color(0xFFFDE68A),
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        TextButton(
                            onClick = onRequestOverlay,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("Bật ngay", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFBBF24))
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
    }

    // Segmented Mode Toggle: Đếm ngược phút vs Chọn giờ cụ thể
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF242B36))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val modes = listOf("Đếm ngược (Phút)", "Chọn giờ cụ thể")
        modes.forEachIndexed { idx, label ->
            val selected = inputMode == idx
            Surface(
                onClick = { inputMode = idx },
                shape = RoundedCornerShape(10.dp),
                color = if (selected) Color(0xFF1E3A5F) else Color.Transparent,
                border = if (selected) BorderStroke(1.dp, Color(0xFF60A5FA).copy(alpha = 0.6f)) else null,
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .testTag("sleep_mode_tab_$idx")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) Color(0xFFDBEAFE) else Color(0xFF94A3B8)
                    )
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(12.dp))

    val parsedMinutes = minutesInput.trim().toIntOrNull()?.coerceIn(1, 720)
    val previewTargetMs = if (inputMode == 0) {
        parsedMinutes?.let { SleepLockTimerManager.computeTargetTimeFromMinutes(it, nowMs) }
    } else {
        SleepLockTimerManager.computeTargetTimeFromClock(timeInputState.hour, timeInputState.minute, nowMs)
    }

    // Preview box
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF131820),
        border = BorderStroke(1.dp, Color(0xFF334155)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = previewTargetMs?.let { SleepLockTimerManager.formatTimeHHmm(it) } ?: "--:--",
                fontSize = 30.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color(0xFF93C5FD)
            )
            val subText = if (previewTargetMs != null) {
                val minsAway = (((previewTargetMs - nowMs).coerceAtLeast(0L) + 30_000L) / 60_000L).toInt().coerceAtLeast(1)
                "Dự kiến đóng app & khóa sau ~$minsAway phút • 1 lần duy nhất"
            } else {
                "Nhập số phút hợp lệ (1 – 720 phút)"
            }
            Text(
                text = subText,
                fontSize = 11.sp,
                color = Color(0xFF94A3B8)
            )
        }
    }

    Spacer(modifier = Modifier.height(12.dp))

    AnimatedVisibility(visible = inputMode == 0) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                listOf(15, 30, 45, 60, 90).forEach { preset ->
                    val isSelected = parsedMinutes == preset
                    FilterChip(
                        selected = isSelected,
                        onClick = { minutesInput = preset.toString() },
                        label = {
                            Text(
                                text = "${preset} phút",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        modifier = Modifier.testTag("sleep_preset_min_$preset")
                    )
                }
            }

            OutlinedTextField(
                value = minutesInput,
                onValueChange = { raw ->
                    val filtered = raw.filter { it.isDigit() }.take(3)
                    minutesInput = filtered
                },
                label = { Text("Hoặc nhập số phút đếm ngược (1–720)") },
                suffix = { Text("phút") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sleep_custom_minutes_input")
            )
        }
    }

    AnimatedVisibility(visible = inputMode == 1) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TimeInput(state = timeInputState)

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                listOf(22 to 30, 23 to 0, 23 to 30, 0 to 0).forEach { (h, m) ->
                    val label = String.format(java.util.Locale.getDefault(), "%02d:%02d", h, m)
                    SuggestionChip(
                        onClick = {
                            timeInputState.hour = h
                            timeInputState.minute = m
                        },
                        label = { Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium) }
                    )
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(12.dp))

    // Chọn thời điểm báo trước để trì hoãn (1 - 5 phút)
    Text(
        text = "Cảnh báo & cho phép nhập phút trì hoãn trước khi khóa:",
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = Color(0xFFCBD5E1)
    )
    Spacer(modifier = Modifier.height(6.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        listOf(1, 2, 3, 5).forEach { lead ->
            val selected = leadMinutes == lead
            FilterChip(
                selected = selected,
                onClick = { leadMinutes = lead },
                label = { Text("${lead}p", fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("sleep_lead_chip_$lead")
            )
        }
    }

    Spacer(modifier = Modifier.height(16.dp))

    Button(
        onClick = {
            if (inputMode == 0) {
                val mins = minutesInput.trim().toIntOrNull()
                if (mins == null || mins <= 0) {
                    Toast.makeText(context, "Vui lòng nhập số phút lớn hơn 0", Toast.LENGTH_SHORT).show()
                } else {
                    onScheduleMinutes(mins.coerceIn(1, 720), leadMinutes)
                }
            } else {
                onScheduleClockTime(timeInputState.hour, timeInputState.minute, leadMinutes)
            }
        },
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color(0xFF2563EB),
            contentColor = Color.White
        ),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("sleep_lock_confirm_button")
    ) {
        Icon(Icons.Default.Bedtime, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text("Bật hẹn giờ khóa máy hôm nay", fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SleepActiveStatusContent(
    sleepState: SleepLockState,
    nowMs: Long,
    isAdminActive: Boolean,
    onRequestDeviceAdmin: () -> Unit,
    onExtendMinutes: (Int) -> Unit,
    onChangeTime: () -> Unit,
    onLockNow: () -> Unit,
    onCancelToday: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var customExtendInput by remember { mutableStateOf("10") }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1D4ED8).copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Bedtime, contentDescription = null, tint = Color(0xFF93C5FD), modifier = Modifier.size(22.dp))
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text("Đang bật Chế độ Đi ngủ", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF1F5F9))
                Text(
                    text = "Báo trước ${sleepState.leadWarningMinutes} phút • Chỉ hôm nay",
                    fontSize = 11.sp,
                    color = Color(0xFF94A3B8)
                )
            }
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Đóng", tint = Color(0xFF94A3B8))
        }
    }

    Spacer(modifier = Modifier.height(12.dp))

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF111827),
        border = BorderStroke(1.dp, Color(0xFF3B82F6).copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Sẽ khóa lúc ${SleepLockTimerManager.formatTimeHHmm(sleepState.targetLockTimeMs)}",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFF93C5FD)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = SleepLockTimerManager.formatRemainingCountdown(sleepState.targetLockTimeMs, nowMs),
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White
            )
        }
    }

    if (!isAdminActive) {
        Spacer(modifier = Modifier.height(10.dp))
        Surface(
            onClick = onRequestDeviceAdmin,
            shape = RoundedCornerShape(10.dp),
            color = Color(0xFF3F2312),
            border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.6f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "⚠️ Chưa bật quyền Quản trị thiết bị • Chạm để cấp quyền khóa màn hình",
                fontSize = 11.sp,
                color = Color(0xFFFDE68A),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
            )
        }
    }

    Spacer(modifier = Modifier.height(14.dp))

    Text(
        text = "Muốn dùng thêm? Gia hạn nhanh hoặc nhập số phút:",
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = Color(0xFFCBD5E1)
    )
    Spacer(modifier = Modifier.height(8.dp))

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        listOf(5, 10, 15, 30).forEach { extra ->
            FilledTonalButton(
                onClick = { onExtendMinutes(extra) },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 40.dp)
            ) {
                Text("+${extra}p", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    Spacer(modifier = Modifier.height(8.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = customExtendInput,
            onValueChange = { raw -> customExtendInput = raw.filter { it.isDigit() }.take(3) },
            label = { Text("Số phút thêm") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f)
        )
        Button(
            onClick = {
                val mins = customExtendInput.trim().toIntOrNull()
                if (mins == null || mins <= 0) {
                    Toast.makeText(context, "Nhập số phút > 0", Toast.LENGTH_SHORT).show()
                } else {
                    onExtendMinutes(mins)
                }
            },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("sleep_status_custom_delay_button")
        ) {
            Text("Gia hạn", fontWeight = FontWeight.Bold)
        }
    }

    Spacer(modifier = Modifier.height(14.dp))
    HorizontalDivider(color = Color(0xFF334155))
    Spacer(modifier = Modifier.height(10.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = onChangeTime,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 44.dp)
        ) {
            Text("Đổi giờ", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        OutlinedButton(
            onClick = onLockNow,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 44.dp)
                .testTag("sleep_lock_now_button")
        ) {
            Text("Khóa ngay", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        Button(
            onClick = onCancelToday,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626), contentColor = Color.White),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            modifier = Modifier
                .weight(1.1f)
                .heightIn(min = 44.dp)
                .testTag("sleep_lock_cancel_button")
        ) {
            Text("Tắt hôm nay", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SleepDelayWarningContent(
    sleepState: SleepLockState,
    nowMs: Long,
    onDelayMinutes: (Int) -> Unit,
    onLockNow: () -> Unit,
    onCancelToday: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var delayInput by remember { mutableStateOf("10") }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF78350F)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.AccessTime, contentDescription = null, tint = Color(0xFFFDE68A), modifier = Modifier.size(22.dp))
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text("Sắp khóa màn hình & Đi ngủ", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFDE68A))
                Text(
                    text = "Lúc ${SleepLockTimerManager.formatTimeHHmm(sleepState.targetLockTimeMs)} • Đóng app về Home",
                    fontSize = 11.sp,
                    color = Color(0xFFCBD5E1)
                )
            }
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Ẩn bảng", tint = Color(0xFF94A3B8))
        }
    }

    Spacer(modifier = Modifier.height(12.dp))

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF2B2111),
        border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.65f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Tự động khóa sau",
                fontSize = 12.sp,
                color = Color(0xFFFDE68A)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = SleepLockTimerManager.formatRemainingCountdown(sleepState.targetLockTimeMs, nowMs),
                fontSize = 26.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White
            )
        }
    }

    Spacer(modifier = Modifier.height(14.dp))

    Text(
        text = "Muốn tiếp tục dùng điện thoại? Chọn nhanh hoặc nhập số phút trì hoãn:",
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = Color(0xFFE2E8F0)
    )
    Spacer(modifier = Modifier.height(8.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        listOf(5, 10, 15).forEach { extra ->
            FilledTonalButton(
                onClick = { onDelayMinutes(extra) },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = Color(0xFF1E3A5F),
                    contentColor = Color(0xFFDBEAFE)
                ),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .testTag("delay_quick_${extra}_button")
            ) {
                Text("+${extra} phút", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    Spacer(modifier = Modifier.height(10.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = delayInput,
            onValueChange = { raw -> delayInput = raw.filter { it.isDigit() }.take(3) },
            label = { Text("Nhập số phút trì hoãn") },
            suffix = { Text("phút") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .weight(1f)
                .testTag("delay_custom_minutes_input")
        )

        Button(
            onClick = {
                val mins = delayInput.trim().toIntOrNull()
                if (mins == null || mins <= 0) {
                    Toast.makeText(context, "Vui lòng nhập số phút > 0", Toast.LENGTH_SHORT).show()
                } else {
                    onDelayMinutes(mins)
                }
            },
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB), contentColor = Color.White),
            modifier = Modifier
                .heightIn(min = 52.dp)
                .testTag("delay_custom_apply_button")
        ) {
            Text("Trì hoãn", fontWeight = FontWeight.Bold)
        }
    }

    Spacer(modifier = Modifier.height(14.dp))
    HorizontalDivider(color = Color(0xFF334155))
    Spacer(modifier = Modifier.height(10.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = onCancelToday,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFCA5A5)),
            border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.5f)),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 46.dp)
                .testTag("delay_cancel_today_button")
        ) {
            Text("Tắt hôm nay", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }

        Button(
            onClick = onLockNow,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626), contentColor = Color.White),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 46.dp)
                .testTag("delay_lock_now_button")
        ) {
            Text("Khóa ngay", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}
