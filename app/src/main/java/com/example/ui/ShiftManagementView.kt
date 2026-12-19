package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.saveable.rememberSaveable
import com.example.data.ShiftRotationConfig
import com.example.data.ShiftStation
import com.example.data.ShiftTask
import com.example.utils.ShiftRotationManager
import kotlinx.coroutines.delay
import kotlin.math.abs
import java.text.SimpleDateFormat
import java.util.*

// --- Palette màu giao diện Dark Mode theo yêu cầu ---
private val DarkBg = Color(0xFF17181B)
private val DarkCard = Color(0xFF232529)
private val DarkSubCard = Color(0xFF2B2E33)
private val DarkBorder = Color(0xFF3A3E45)
private val ShiftBlue = Color(0xFF075D8C)
private val ShiftLightBlue = Color(0xFF38BDF8)
private val StartShiftBtnBg = Color(0xFFE0F2FE) // Nền xanh rất nhạt / xanh trắng
private val StartShiftBtnText = Color(0xFF075D8C) // Chữ xanh đậm
private val TextPrimary = Color(0xFFF3F4F6) // Trắng/xám rất sáng
private val TextSecondary = Color(0xFFAEB4BD) // Xám #AEB4BD

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShiftManagementView(
    viewModel: NotesViewModel,
    innerPadding: PaddingValues
) {
    val context = LocalContext.current

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            Toast.makeText(context, "Đã cấp quyền thông báo thành công!", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "Cần quyền thông báo để chuông báo ca làm hoạt động!", Toast.LENGTH_LONG).show()
        }
    }

    val checkAndRequestNotificationPermission = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val stations by viewModel.allShiftStations.collectAsStateWithLifecycle()
    val selectedStation by viewModel.selectedStation.collectAsStateWithLifecycle()
    val tasks by viewModel.tasksForSelectedStation.collectAsStateWithLifecycle()
    val startedStationIds by viewModel.startedStationIds.collectAsStateWithLifecycle()
    val activeShiftTime by viewModel.activeShiftTime.collectAsStateWithLifecycle()
    val shiftRotationConfig by viewModel.shiftRotationConfig.collectAsStateWithLifecycle()
    val allShiftTasks by viewModel.allShiftTasks.collectAsStateWithLifecycle()

    // Dialog states
    var showAddStationDialog by remember { mutableStateOf(false) }
    var stationToEdit by remember { mutableStateOf<ShiftStation?>(null) }
    var showAddTaskDialog by remember { mutableStateOf(false) }
    var taskToEdit by remember { mutableStateOf<ShiftTask?>(null) }
    var showAiPlannerDialog by remember { mutableStateOf(false) }
    var showRotationDialog by remember { mutableStateOf(false) }
    var showRescheduleDialog by remember { mutableStateOf(false) }
    var showStartShiftAlignDialog by remember { mutableStateOf(false) }
    var showMergeStationsDialog by remember { mutableStateOf(false) }
    var mergeInitialSourceStationId by remember { mutableStateOf<String?>(null) }
    var viewingStationId by rememberSaveable { mutableStateOf<String?>(null) }
    var showHiddenShiftsSheet by rememberSaveable { mutableStateOf(false) }
    val targetShiftTaskLaunch by viewModel.targetShiftTaskLaunch.collectAsStateWithLifecycle()
    var pendingScrollShiftTaskId by remember { mutableStateOf<String?>(null) }
    val taskListState = rememberLazyListState()

    // Mở chính xác công việc & vị trí ca khi người dùng nhấp vào thông báo
    LaunchedEffect(targetShiftTaskLaunch, allShiftTasks, stations) {
        val launch = targetShiftTaskLaunch ?: return@LaunchedEffect
        val (stationId, taskId) = launch
        val targetTask = allShiftTasks.find { it.id == taskId }
        if (targetTask != null) {
            val resolvedStationId = targetTask.stationId.ifBlank { stationId ?: "" }
            if (resolvedStationId.isNotBlank()) {
                viewModel.selectStation(resolvedStationId, context)
                viewingStationId = resolvedStationId
                showHiddenShiftsSheet = false
            }
            pendingScrollShiftTaskId = targetTask.id
            taskToEdit = targetTask
            showAddTaskDialog = true
            viewModel.setTargetShiftTaskLaunch(null, null)
        } else if (allShiftTasks.isNotEmpty() && !stationId.isNullOrBlank() && stations.any { it.id == stationId }) {
            viewModel.selectStation(stationId, context)
            viewingStationId = stationId
            showHiddenShiftsSheet = false
            viewModel.setTargetShiftTaskLaunch(null, null)
        }
    }

    // Tự động chọn ca làm việc đang được bắt đầu (nếu có) khi người dùng mở màn hình
    LaunchedEffect(startedStationIds, stations, targetShiftTaskLaunch) {
        if (startedStationIds.isNotEmpty() && targetShiftTaskLaunch == null) {
            val currentId = selectedStation?.id
            if (currentId == null || !startedStationIds.contains(currentId)) {
                val activeStation = stations.firstOrNull { it.isActive && startedStationIds.contains(it.id) }
                    ?: stations.firstOrNull { startedStationIds.contains(it.id) }
                if (activeStation != null) {
                    viewModel.selectStation(activeStation.id)
                }
            }
        }
    }

    // Cập nhật phút hiện tại theo thời gian thực (mỗi 15 giây) để tính khoảng cách giờ chính xác
    var currentTimeMinutes by remember {
        val cal = Calendar.getInstance()
        mutableStateOf(cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE))
    }
    LaunchedEffect(Unit) {
        while (true) {
            val cal = Calendar.getInstance()
            currentTimeMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
            delay(15_000L)
        }
    }

    // Chế độ ưu tiên công việc gần giờ hiện tại lên đầu (mặc định Bật)
    var prioritizeNearCurrentTime by remember { mutableStateOf(true) }

    // Sắp xếp ca làm: đưa ca đang bắt đầu (chạy) lên đầu danh sách
    val sortedStations = remember(stations, startedStationIds) {
        stations.sortedByDescending { startedStationIds.contains(it.id) }
    }
    val visibleStations = remember(sortedStations) {
        sortedStations.filter { it.isActive }
    }
    val hiddenStations = remember(sortedStations) {
        sortedStations.filter { !it.isActive }
    }

    // Hàm tính chênh lệch phút vòng xoay 24h giữa giờ tác vụ và giờ hiện tại
    fun getMinutesDiff(timeScheduled: String, nowMinutes: Int): Int {
        val parsed = viewModel.parseHourMinute(timeScheduled) ?: return 0
        val taskMins = parsed.first * 60 + parsed.second
        var diff = taskMins - nowMinutes
        if (diff < -720) diff += 1440
        if (diff > 720) diff -= 1440
        return diff
    }

    val taskDiffMap = remember(tasks, currentTimeMinutes) {
        tasks.associate { it.id to getMinutesDiff(it.timeScheduled, currentTimeMinutes) }
    }

    // Tác vụ tiếp theo sắp diễn ra (không bị ẩn, diff >= -3 với diff nhỏ nhất; hoặc tác vụ gần nhất)
    val upcomingCandidates = tasks.filter { !it.isHidden && (taskDiffMap[it.id] ?: 0) >= -3 }
    val nextUpcomingTaskId = upcomingCandidates.minByOrNull { taskDiffMap[it.id] ?: Int.MAX_VALUE }?.id
        ?: tasks.filter { !it.isHidden }.minByOrNull { abs(taskDiffMap[it.id] ?: 0) }?.id

    // Phân tách việc sắp tới và việc đã qua giờ
    val upcomingTasks = remember(tasks, taskDiffMap) {
        tasks.filter { (taskDiffMap[it.id] ?: 0) >= -3 }
            .sortedBy { taskDiffMap[it.id] ?: 0 }
    }
    val pastTasks = remember(tasks, taskDiffMap) {
        tasks.filter { (taskDiffMap[it.id] ?: 0) < -3 }
            .sortedBy { taskDiffMap[it.id] ?: 0 }
    }

    val viewingStation = viewingStationId?.let { id -> stations.find { it.id == id } }

    fun handleHideStation(targetStation: ShiftStation) {
        val wasRunning = startedStationIds.contains(targetStation.id)
        viewModel.hideShiftStation(context, targetStation)
        if (viewingStationId == targetStation.id) {
            viewingStationId = null
        }
        Toast.makeText(
            context,
            if (wasRunning) "Đã kết thúc ca, tắt chuông và đưa '${targetStation.name}' vào kho ẩn"
            else "Đã ẩn '${targetStation.name}' vào Kho ca làm đã ẩn",
            Toast.LENGTH_SHORT
        ).show()
    }

    fun handleUnhideStation(targetStation: ShiftStation, startNow: Boolean) {
        if (!startNow) {
            viewModel.unhideShiftStation(context, targetStation, startShiftImmediately = false)
            showHiddenShiftsSheet = false
            viewingStationId = null
            Toast.makeText(
                context,
                "Đã hiện '${targetStation.name}' ra danh sách chính",
                Toast.LENGTH_SHORT
            ).show()
        } else {
            val stationTasks = allShiftTasks.filter { it.stationId == targetStation.id }.sortedBy { it.timeScheduled }
            val firstTask = stationTasks.firstOrNull()
            val isFirstTaskPassed = firstTask?.let {
                val parsed = viewModel.parseHourMinute(it.timeScheduled)
                if (parsed != null) {
                    val cal = Calendar.getInstance()
                    val curMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
                    val taskMinutes = parsed.first * 60 + parsed.second
                    (curMinutes - taskMinutes) > 3
                } else false
            } ?: false

            if (isFirstTaskPassed) {
                viewModel.unhideShiftStation(context, targetStation, startShiftImmediately = false)
                showHiddenShiftsSheet = false
                viewingStationId = targetStation.id
                showStartShiftAlignDialog = true
            } else {
                checkAndRequestNotificationPermission()
                viewModel.unhideShiftStation(context, targetStation, startShiftImmediately = true)
                showHiddenShiftsSheet = false
                Toast.makeText(
                    context,
                    "Đã hiện & BẮT ĐẦU CA '${targetStation.name}'!",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    fun handleStartOrEndShift(targetStation: ShiftStation) {
        val isStarted = startedStationIds.contains(targetStation.id)
        if (isStarted) {
            viewModel.endShiftForStation(targetStation.id, context)
            Toast.makeText(context, "Đã kết thúc ca làm cho ${targetStation.name}", Toast.LENGTH_SHORT).show()
        } else {
            val stationTasks = allShiftTasks.filter { it.stationId == targetStation.id }.sortedBy { it.timeScheduled }
            val firstTask = stationTasks.firstOrNull()
            val isFirstTaskPassed = firstTask?.let {
                val parsed = viewModel.parseHourMinute(it.timeScheduled)
                if (parsed != null) {
                    val cal = Calendar.getInstance()
                    val curMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
                    val taskMinutes = parsed.first * 60 + parsed.second
                    (curMinutes - taskMinutes) > 3
                } else false
            } ?: false

            if (isFirstTaskPassed) {
                viewModel.selectStation(targetStation.id, context)
                showStartShiftAlignDialog = true
            } else {
                checkAndRequestNotificationPermission()
                viewModel.startShiftForStation(targetStation.id, context = context, resetCompleted = true)
                Toast.makeText(context, "Đã bắt đầu ca cho ${targetStation.name}!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    if (viewingStation == null && showHiddenShiftsSheet) {
        // ==================================================
        // 1B. KHO CA LÀM ĐÃ ẨN: DANH SÁCH TÊN CA ĐÃ ẨN
        // ==================================================
        BackHandler {
            showHiddenShiftsSheet = false
        }

        HiddenShiftsListView(
            hiddenStations = hiddenStations,
            allShiftTasks = allShiftTasks,
            onBack = { showHiddenShiftsSheet = false },
            onSelectHiddenStation = { station ->
                viewModel.selectStation(station.id, context)
                viewingStationId = station.id
            },
            onUnhideOnly = { station -> handleUnhideStation(station, startNow = false) },
            onUnhideAndStart = { station -> handleUnhideStation(station, startNow = true) },
            onEditStation = { station ->
                stationToEdit = station
                showAddStationDialog = true
            },
            onAddNewHiddenStation = {
                stationToEdit = null
                showAddStationDialog = true
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(DarkBg)
        )
    } else if (viewingStation == null) {
        // ==================================================
        // 1. MÀN HÌNH CHÍNH: DANH SÁCH TÊN CA ĐANG HIỂN THỊ
        // ==================================================
        ShiftMasterListView(
            stations = visibleStations,
            hiddenStationsCount = hiddenStations.size,
            allShiftTasks = allShiftTasks,
            startedStationIds = startedStationIds,
            shiftRotationConfig = shiftRotationConfig,
            onSelectStation = { station ->
                viewModel.selectStation(station.id, context)
                viewingStationId = station.id
            },
            onStartOrEndShift = { station ->
                handleStartOrEndShift(station)
            },
            onHideStation = { station ->
                handleHideStation(station)
            },
            onEditStation = { station ->
                stationToEdit = station
                showAddStationDialog = true
            },
            onAddNewStation = {
                stationToEdit = null
                showAddStationDialog = true
            },
            onOpenHiddenShifts = {
                showHiddenShiftsSheet = true
            },
            onOpenRotationDialog = { showRotationDialog = true },
            onOpenAiPlannerDialog = { showAiPlannerDialog = true },
            onOpenMergeDialog = {
                mergeInitialSourceStationId = null
                showMergeStationsDialog = true
            },
            onTestNotification = {
                checkAndRequestNotificationPermission()
                viewModel.triggerTestNotification(
                    context = context,
                    title = "Thử chuông to & thông báo",
                    message = "🔔 Đang phát chuông to (chống ngủ quên). Vuốt xóa thông báo trên thanh trạng thái hoặc bấm Tắt chuông để dừng!",
                    hasLoudAlarm = true
                )
                Toast.makeText(context, "Đang thử chuông to! Vuốt bỏ thông báo trên thanh trạng thái để ngắt chuông.", Toast.LENGTH_SHORT).show()
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(DarkBg)
        )
    } else {
        // ==================================================
        // 2. TOÀN MÀN HÌNH HIỆN RỘNG CHO CHI TIẾT CÔNG VIỆC 1 NGÀY CỦA CA
        // ==================================================
        BackHandler {
            viewingStationId = null
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(DarkBg)
        ) {
            val isCurrentStationStarted = startedStationIds.contains(viewingStation.id)

            // Thanh TopBar của màn hình chi tiết ca với nút quay lại [←]
            Surface(
                color = DarkCard,
                border = BorderStroke(1.dp, if (isCurrentStationStarted) ShiftBlue.copy(alpha = 0.6f) else DarkBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { viewingStationId = null },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Quay lại danh sách ca",
                                tint = TextPrimary
                            )
                        }

                        Spacer(modifier = Modifier.width(6.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (isCurrentStationStarted) {
                                    Text("🔥 ", fontSize = 16.sp)
                                }
                                Text(
                                    text = "${viewingStation.icon} ${viewingStation.name}",
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "${tasks.size} công việc trong ngày",
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                        }

                        Surface(
                            onClick = {
                                stationToEdit = viewingStation
                                showAddStationDialog = true
                            },
                            shape = RoundedCornerShape(8.dp),
                            color = DarkSubCard,
                            border = BorderStroke(1.dp, DarkBorder),
                            contentColor = ShiftLightBlue,
                            modifier = Modifier.testTag("edit_station_button")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(12.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("Sửa ca", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        if (viewingStation.isActive) {
                            Button(
                                onClick = { handleStartOrEndShift(viewingStation) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isCurrentStationStarted) Color(0xFFDC2626) else StartShiftBtnBg,
                                    contentColor = if (isCurrentStationStarted) Color.White else StartShiftBtnText
                                ),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Text(
                                    text = if (isCurrentStationStarted) "KẾT THÚC" else "BẮT ĐẦU CA",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 12.sp
                                )
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xFF334155),
                                border = BorderStroke(1.dp, Color(0xFF64748B))
                            ) {
                                Text(
                                    text = "📦 Đang ẩn",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFE2E8F0),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    // Banner thao tác kéo ca ra khi đang xem chi tiết một ca nằm trong Kho ẩn
                    if (!viewingStation.isActive) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFF1E293B),
                            border = BorderStroke(1.dp, ShiftLightBlue.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Text(
                                    text = "📦 Ca làm này đang được cất trong Kho đã ẩn (chuông đang tắt)",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFCBD5E1)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { handleUnhideStation(viewingStation, startNow = false) },
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, ShiftLightBlue.copy(alpha = 0.6f)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ShiftLightBlue),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(40.dp)
                                            .testTag("detail_unhide_station_button")
                                    ) {
                                        Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text("Hiện ra", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }

                                    Button(
                                        onClick = { handleUnhideStation(viewingStation, startNow = true) },
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = StartShiftBtnBg,
                                            contentColor = StartShiftBtnText
                                        ),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .weight(1.25f)
                                            .height(40.dp)
                                            .testTag("detail_unhide_start_station_button")
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Hiện & Bắt đầu ca", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                }
                            }
                        }
                    }

                    if (tasks.isNotEmpty() || stations.size >= 2 || viewingStation.isActive) {
                        Spacer(modifier = Modifier.height(6.dp))
                        HorizontalDivider(color = DarkBorder.copy(alpha = 0.4f))
                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (viewingStation.isActive) {
                                    OutlinedButton(
                                        onClick = { handleHideStation(viewingStation) },
                                        shape = RoundedCornerShape(16.dp),
                                        border = BorderStroke(1.dp, DarkBorder),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier
                                            .height(28.dp)
                                            .testTag("detail_hide_station_button")
                                    ) {
                                        Icon(Icons.Default.VisibilityOff, contentDescription = null, modifier = Modifier.size(12.dp))
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text("Ẩn ca", fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                    }
                                }

                                if (tasks.isNotEmpty()) {
                                    OutlinedButton(
                                        onClick = {
                                            val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
                                            val curNow = timeFormat.format(Calendar.getInstance().time)
                                            viewModel.rescheduleStationTasks(context, viewingStation.id, curNow, resetCompleted = true)
                                            Toast.makeText(context, "Đã dời mốc bắt đầu từ BÂY GIỜ ($curNow)!", Toast.LENGTH_SHORT).show()
                                        },
                                        shape = RoundedCornerShape(16.dp),
                                        border = BorderStroke(1.dp, DarkBorder),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) {
                                        Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(12.dp), tint = Color(0xFFFBBF24))
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text("⚡ Giờ hiện tại", fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                    }

                                    OutlinedButton(
                                        onClick = { showRescheduleDialog = true },
                                        shape = RoundedCornerShape(16.dp),
                                        border = BorderStroke(1.dp, DarkBorder),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier
                                            .height(28.dp)
                                            .testTag("reschedule_shift_button")
                                    ) {
                                        Icon(Icons.Default.Update, contentDescription = null, modifier = Modifier.size(12.dp), tint = ShiftLightBlue)
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text("◷ Dời mốc giờ", fontSize = 11.sp)
                                    }
                                }

                                if (stations.size >= 2) {
                                    OutlinedButton(
                                        onClick = {
                                            mergeInitialSourceStationId = viewingStation.id
                                            showMergeStationsDialog = true
                                        },
                                        shape = RoundedCornerShape(16.dp),
                                        border = BorderStroke(1.dp, DarkBorder),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ShiftLightBlue),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier
                                            .height(28.dp)
                                            .testTag("detail_merge_shifts_button")
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.MergeType, contentDescription = null, modifier = Modifier.size(12.dp), tint = ShiftLightBlue)
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text("Gom ca", fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }

                            if (tasks.isNotEmpty()) {
                                TextButton(
                                    onClick = { showAiPlannerDialog = true },
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                    modifier = Modifier.height(28.dp)
                                ) {
                                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(12.dp), tint = ShiftLightBlue)
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text("✨ Lập lịch AI", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = ShiftLightBlue)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

        // ==================================================
        // 3. VÙNG NỘI DUNG DANH SÁCH CÔNG VIỆC + FAB
        // Không còn tab Bàn giao ca; thanh lịch trình nằm hoàn toàn phía trên danh sách
        // ==================================================
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            if (stations.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = ShiftBlue.copy(alpha = 0.15f),
                            modifier = Modifier.size(64.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Default.Schedule,
                                    contentDescription = null,
                                    modifier = Modifier.size(36.dp),
                                    tint = ShiftLightBlue
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            "Chưa có vị trí / ca làm nào",
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "Nhấn 'Thêm vị trí' để tự tạo thủ công hoặc nhờ AI lập lịch",
                            color = TextSecondary,
                            fontSize = 13.sp
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    stationToEdit = null
                                    showAddStationDialog = true
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ShiftBlue)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Thêm vị trí", fontWeight = FontWeight.Bold)
                            }
                            FilledTonalButton(
                                onClick = { showAiPlannerDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(containerColor = DarkSubCard, contentColor = ShiftLightBlue)
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Lập lịch AI", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            } else if (tasks.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(
                            Icons.Default.CheckCircleOutline,
                            contentDescription = null,
                            modifier = Modifier.size(52.dp),
                            tint = TextSecondary.copy(alpha = 0.5f)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            "Chưa có việc cần làm cho vị trí này",
                            color = TextSecondary,
                            fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    taskToEdit = null
                                    showAddTaskDialog = true
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ShiftBlue)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Thêm việc")
                            }
                            FilledTonalButton(
                                onClick = { showAiPlannerDialog = true },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(containerColor = DarkSubCard, contentColor = ShiftLightBlue)
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Lập lịch AI")
                            }
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    // ==================================================
                    // THANH THÔNG TIN LỊCH TRÌNH
                    // Nằm hoàn toàn độc lập phía trên LazyColumn, không overlay,
                    // có nền DarkBg vững chắc để khi scroll không bị xuyên thấu.
                    // ==================================================
                    Surface(
                        color = DarkBg,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (prioritizeNearCurrentTime) Color(0xFF78350F).copy(alpha = 0.5f) else DarkSubCard,
                                border = BorderStroke(1.dp, if (prioritizeNearCurrentTime) Color(0xFFF59E0B) else DarkBorder),
                                modifier = Modifier.clickable {
                                    prioritizeNearCurrentTime = !prioritizeNearCurrentTime
                                }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    Icon(
                                        imageVector = if (prioritizeNearCurrentTime) Icons.Default.Bolt else Icons.Default.Schedule,
                                        contentDescription = null,
                                        modifier = Modifier.size(13.dp),
                                        tint = if (prioritizeNearCurrentTime) Color(0xFFFDE68A) else TextSecondary
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (prioritizeNearCurrentTime) "⚡ Gần giờ nhất" else "⏱️ Thứ tự ca",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (prioritizeNearCurrentTime) Color(0xFFFDE68A) else TextSecondary
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val allLoudInStation = tasks.isNotEmpty() && tasks.all { it.hasLoudAlarm }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (allLoudInStation) Color(0xFF7F1D1D) else DarkSubCard,
                                    border = BorderStroke(1.dp, if (allLoudInStation) Color(0xFFEF4444) else DarkBorder),
                                    modifier = Modifier.clickable {
                                        selectedStation?.let { st ->
                                            viewModel.setStationAllTasksLoudAlarm(st.id, !allLoudInStation, context)
                                            Toast.makeText(
                                                context,
                                                if (!allLoudInStation) "Đã bật chuông báo to cho mọi công việc ${st.name} (Kho cá/Nấu nướng)"
                                                else "Đã chuyển toàn bộ sang thông báo êm",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Icon(
                                            if (allLoudInStation) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone,
                                            contentDescription = null,
                                            modifier = Modifier.size(13.dp),
                                            tint = if (allLoudInStation) Color(0xFFFCA5A5) else TextSecondary
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            text = if (allLoudInStation) "🔊 Chuông to" else "🔕 Chuông êm",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (allLoudInStation) Color(0xFFFCA5A5) else TextSecondary
                                        )
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = DarkSubCard,
                                    border = BorderStroke(1.dp, DarkBorder),
                                    modifier = Modifier
                                        .clickable { showRescheduleDialog = true }
                                        .testTag("bar_reschedule_button")
                                 ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Icon(Icons.Default.Update, contentDescription = null, modifier = Modifier.size(13.dp), tint = ShiftLightBlue)
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text("↻ Căn", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = DarkSubCard,
                                    border = BorderStroke(1.dp, DarkBorder),
                                    modifier = Modifier.clickable {
                                        taskToEdit = null
                                        showAddTaskDialog = true
                                    }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(13.dp), tint = TextPrimary)
                                        Spacer(modifier = Modifier.width(2.dp))
                                        Text("Thêm", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
                                    }
                                }
                            }
                        }
                    }

                    // ==================================================
                    // DANH SÁCH CÔNG VIỆC
                    // LazyColumn bắt đầu BÊN DƯỚI thanh lịch trình,
                    // có contentPadding(bottom = 96.dp) để task cuối không bị che bởi FAB và Bottom Navigation!
                    // ==================================================
                    LaunchedEffect(pendingScrollShiftTaskId, upcomingTasks, pastTasks, tasks, prioritizeNearCurrentTime) {
                        val scrollId = pendingScrollShiftTaskId ?: return@LaunchedEffect
                        val targetIndex = if (prioritizeNearCurrentTime) {
                            val upIdx = upcomingTasks.indexOfFirst { it.id == scrollId }
                            if (upIdx >= 0) {
                                upIdx
                            } else {
                                val pastIdx = pastTasks.indexOfFirst { it.id == scrollId }
                                if (pastIdx >= 0) upcomingTasks.size + 1 + pastIdx else -1
                            }
                        } else {
                            tasks.indexOfFirst { it.id == scrollId }
                        }
                        if (targetIndex >= 0) {
                            taskListState.scrollToItem(targetIndex)
                            pendingScrollShiftTaskId = null
                        }
                    }

                    LazyColumn(
                        state = taskListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (prioritizeNearCurrentTime) {
                            items(upcomingTasks, key = { it.id }) { task ->
                                val diff = taskDiffMap[task.id] ?: 0
                                ShiftTaskItemRow(
                                    task = task,
                                    isUpcomingNext = (task.id == nextUpcomingTaskId),
                                    isPast = false,
                                    diffMinutes = diff,
                                    onToggleHidden = {
                                        viewModel.toggleTaskHidden(context, task)
                                        Toast.makeText(
                                            context,
                                            if (!task.isHidden) "Đã ẩn: Công việc này sẽ không phát thông báo!"
                                            else "Đã hiện: Sẽ phát thông báo khi bắt đầu ca!",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    onDelete = { viewModel.deleteShiftTask(context, task) },
                                    onEdit = {
                                        taskToEdit = task
                                        showAddTaskDialog = true
                                    },
                                    onToggleLoudAlarm = { viewModel.toggleTaskLoudAlarm(task, context) }
                                )
                            }

                            if (pastTasks.isNotEmpty()) {
                                item(key = "past_tasks_divider") {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = DarkSubCard.copy(alpha = 0.5f),
                                        border = BorderStroke(1.dp, DarkBorder.copy(alpha = 0.4f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                Icons.Default.History,
                                                contentDescription = null,
                                                modifier = Modifier.size(13.dp),
                                                tint = TextSecondary
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "⌛ ĐÃ QUA GIỜ (${pastTasks.size} việc)",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = TextSecondary
                                            )
                                        }
                                    }
                                }

                                items(pastTasks, key = { it.id }) { task ->
                                    val diff = taskDiffMap[task.id] ?: 0
                                    ShiftTaskItemRow(
                                        task = task,
                                        isUpcomingNext = false,
                                        isPast = true,
                                        diffMinutes = diff,
                                        onToggleHidden = {
                                            viewModel.toggleTaskHidden(context, task)
                                            Toast.makeText(
                                                context,
                                                if (!task.isHidden) "Đã ẩn: Công việc này sẽ không phát thông báo!"
                                                else "Đã hiện: Sẽ phát thông báo khi bắt đầu ca!",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        },
                                        onDelete = { viewModel.deleteShiftTask(context, task) },
                                        onEdit = {
                                            taskToEdit = task
                                            showAddTaskDialog = true
                                        },
                                        onToggleLoudAlarm = { viewModel.toggleTaskLoudAlarm(task, context) }
                                    )
                                }
                            }
                        } else {
                            items(tasks, key = { it.id }) { task ->
                                val diff = taskDiffMap[task.id] ?: 0
                                val isPast = diff < -3
                                ShiftTaskItemRow(
                                    task = task,
                                    isUpcomingNext = (task.id == nextUpcomingTaskId),
                                    isPast = isPast,
                                    diffMinutes = diff,
                                    onToggleHidden = {
                                        viewModel.toggleTaskHidden(context, task)
                                        Toast.makeText(
                                            context,
                                            if (!task.isHidden) "Đã ẩn: Công việc này sẽ không phát thông báo!"
                                            else "Đã hiện: Sẽ phát thông báo khi bắt đầu ca!",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    onDelete = { viewModel.deleteShiftTask(context, task) },
                                    onEdit = {
                                        taskToEdit = task
                                        showAddTaskDialog = true
                                    },
                                    onToggleLoudAlarm = { viewModel.toggleTaskLoudAlarm(task, context) }
                                )
                            }
                        }
                    }
                }
            }

            // ==================================================
            // FAB THÊM VIỆC (✓＋)
            // ==================================================
            FloatingActionButton(
                onClick = {
                    taskToEdit = null
                    showAddTaskDialog = true
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 16.dp)
                    .testTag("add_shift_action_fab"),
                shape = RoundedCornerShape(16.dp),
                containerColor = ShiftBlue,
                contentColor = Color.White,
                elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AddTask,
                    contentDescription = "Thêm việc"
                )
            }
        }
    }
}

    // --- DIALOG: Add/Edit Station ---
    if (showAddStationDialog) {
        val defaultSaveToHidden = stationToEdit?.let { !it.isActive } ?: showHiddenShiftsSheet
        AddStationDialog(
            station = stationToEdit,
            defaultSaveToHidden = defaultSaveToHidden,
            onDismiss = { showAddStationDialog = false },
            onSave = { name, icon, desc, qr, saveToHidden ->
                val editing = stationToEdit
                val wasRunning = editing != null && startedStationIds.contains(editing.id)
                viewModel.saveShiftStation(
                    id = editing?.id,
                    name = name,
                    icon = icon,
                    description = desc,
                    qrCode = qr,
                    isActive = !saveToHidden,
                    context = context
                )
                if (saveToHidden && editing != null && viewingStationId == editing.id) {
                    viewingStationId = null
                }
                showAddStationDialog = false
                val msg = when {
                    editing == null && saveToHidden -> "Đã tạo '$name' và lưu vào Kho ca làm đã ẩn"
                    editing == null -> "Đã thêm vị trí $name"
                    saveToHidden && wasRunning -> "Đã kết thúc ca, tắt chuông và đưa '$name' vào kho ẩn"
                    saveToHidden -> "Đã cập nhật và cất '$name' vào kho ẩn"
                    else -> "Đã cập nhật vị trí $name"
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            },
            onDelete = stationToEdit?.let { stationToDelete ->
                {
                    viewModel.deleteShiftStation(stationToDelete)
                    if (viewingStationId == stationToDelete.id) {
                        viewingStationId = null
                    }
                    showAddStationDialog = false
                    Toast.makeText(context, "Đã xóa vị trí ${stationToDelete.name}", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    // --- DIALOG: Add/Edit Task ---
    if (showAddTaskDialog) {
        val currentStation = taskToEdit?.let { editing ->
            stations.find { it.id == editing.stationId }
        } ?: viewingStation ?: selectedStation ?: stations.firstOrNull()
        if (currentStation != null) {
            val editingTask = taskToEdit
            AddShiftTaskDialog(
                stationName = currentStation.name,
                task = editingTask,
                viewModel = viewModel,
                onDismiss = {
                    showAddTaskDialog = false
                    taskToEdit = null
                },
                onSave = { time, title, instruction, priority, reqConf, hasLoudAlarm, isHidden, actionType, targetPackageName, targetAppName, activeDaysOfWeek ->
                    val timesCount = viewModel.parseMultipleTimes(time).size.coerceAtLeast(1)
                    viewModel.saveShiftTask(
                        context = context,
                        stationId = currentStation.id,
                        taskId = editingTask?.id,
                        timeScheduled = time,
                        title = title,
                        instruction = instruction,
                        priority = priority,
                        requiresConfirmation = reqConf,
                        isCompleted = editingTask?.isCompleted ?: false,
                        completedAt = editingTask?.completedAt,
                        hasLoudAlarm = hasLoudAlarm,
                        isHidden = isHidden,
                        actionType = actionType,
                        targetPackageName = targetPackageName,
                        targetAppName = targetAppName,
                        activeDaysOfWeek = activeDaysOfWeek
                    )
                    showAddTaskDialog = false
                    taskToEdit = null
                    val toastMsg = if (timesCount > 1) {
                        "Đã tạo $timesCount mốc giờ cho công việc này!"
                    } else if (editingTask != null) {
                        "Đã cập nhật công việc!"
                    } else {
                        "Đã lưu công việc!"
                    }
                    Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
                }
            )
        } else {
            AlertDialog(
                onDismissRequest = { showAddTaskDialog = false },
                containerColor = DarkCard,
                title = { Text("Chưa có vị trí làm việc", color = TextPrimary, fontWeight = FontWeight.Bold) },
                text = { Text("Vui lòng thêm một vị trí hoặc máy làm việc trước khi tạo công việc.", color = TextSecondary) },
                confirmButton = {
                    Button(
                        onClick = {
                            showAddTaskDialog = false
                            showAddStationDialog = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ShiftBlue)
                    ) {
                        Text("Thêm vị trí mới")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showAddTaskDialog = false }) {
                        Text("Đóng", color = TextSecondary)
                    }
                }
            )
        }
    }

    // --- DIALOG: AI Schedule Planner ---
    if (showAiPlannerDialog) {
        AiSchedulePlannerDialog(
            viewModel = viewModel,
            currentStation = selectedStation,
            onDismiss = { showAiPlannerDialog = false },
            onScheduleAppliedAndStarted = {
                showAiPlannerDialog = false
            }
        )
    }

    // --- DIALOG: Shift Rotation Cycle Configuration ---
    if (showRotationDialog) {
        ShiftRotationDialog(
            viewModel = viewModel,
            onDismiss = { showRotationDialog = false }
        )
    }

    // --- DIALOG: Merge Shift Stations ("Gom ca") ---
    if (showMergeStationsDialog && stations.size >= 2) {
        MergeShiftStationsDialog(
            stations = sortedStations,
            allShiftTasks = allShiftTasks,
            initialSourceStationId = mergeInitialSourceStationId,
            onDismiss = { showMergeStationsDialog = false },
            onConfirmMerge = { sourceId, targetId ->
                showMergeStationsDialog = false
                viewModel.mergeShiftStations(
                    context = context,
                    sourceStationId = sourceId,
                    targetStationId = targetId
                ) { outcome ->
                    if (outcome != null) {
                        if (viewingStationId == outcome.deletedStation.id) {
                            viewingStationId = outcome.keptStation.id
                        }
                        Toast.makeText(
                            context,
                            "Đã gom ${outcome.movedTaskCount} việc vào ${outcome.keptStation.name} (${outcome.totalTaskCount} việc) và xóa ${outcome.deletedStation.name}!",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        )
    }

    // --- DIALOG: Start Shift Time Alignment Prompt ---
    if (showStartShiftAlignDialog) {
        selectedStation?.let { currentSt ->
            val firstTask = tasks.firstOrNull()
            val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
            val nowStr = timeFormat.format(Calendar.getInstance().time)
            AlertDialog(
                onDismissRequest = { showStartShiftAlignDialog = false },
                containerColor = DarkCard,
                icon = { Icon(Icons.Default.AccessTime, contentDescription = null, tint = ShiftLightBlue) },
                title = { Text("Căn chỉnh thời gian bắt đầu", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = TextPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Mốc công việc đầu tiên (${firstTask?.timeScheduled}) đã trôi qua so với giờ hiện tại ($nowStr).",
                            fontSize = 13.sp,
                            color = TextSecondary
                        )
                        Text(
                            "Bạn muốn giữ nguyên mốc giờ đã cài đặt hay tự động tịnh tiến các công việc bắt đầu từ BÂY GIỜ ($nowStr)?",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = ShiftLightBlue
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            checkAndRequestNotificationPermission()
                            viewModel.startShiftForStation(currentSt.id, context = context, resetCompleted = true)
                            showStartShiftAlignDialog = false
                            Toast.makeText(context, "Đã bắt đầu ca cho ${currentSt.name} với các mốc giờ đã định!", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ShiftBlue),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Giữ mốc cũ & Bắt đầu", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            viewModel.rescheduleStationTasks(context, currentSt.id, nowStr, resetCompleted = true)
                            checkAndRequestNotificationPermission()
                            viewModel.startShiftForStation(currentSt.id, context = context, resetCompleted = true)
                            showStartShiftAlignDialog = false
                            Toast.makeText(context, "Đã căn chỉnh bắt đầu từ $nowStr và BẮT ĐẦU CA!", Toast.LENGTH_LONG).show()
                        }
                    ) {
                        Icon(Icons.Default.Bolt, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Bắt đầu từ BÂY GIỜ ($nowStr)", color = TextSecondary, fontSize = 13.sp)
                    }
                }
            )
        }
    }

    if (showRescheduleDialog) {
        selectedStation?.let { currentSt ->
            RescheduleShiftDialog(
                station = currentSt,
                tasks = tasks,
                onDismiss = { showRescheduleDialog = false },
                onConfirmReschedule = { newStart, resetCompleted ->
                    viewModel.rescheduleStationTasks(
                        context = context,
                        stationId = currentSt.id,
                        newStartTimeStr = newStart,
                        resetCompleted = resetCompleted
                    )
                    showRescheduleDialog = false
                    Toast.makeText(
                        context,
                        "Đã căn chỉnh lại mốc giờ bắt đầu từ $newStart và cập nhật chuông báo!",
                        Toast.LENGTH_LONG
                    ).show()
                }
            )
        }
    }
}

// ==================================================
// DANH SÁCH CÁC CA LÀM VIỆC (MÀN HÌNH CHÍNH - MASTER VIEW)
// ==================================================
@Composable
fun ShiftMasterListView(
    stations: List<ShiftStation>,
    hiddenStationsCount: Int,
    allShiftTasks: List<ShiftTask>,
    startedStationIds: Set<String>,
    shiftRotationConfig: ShiftRotationConfig,
    onSelectStation: (ShiftStation) -> Unit,
    onStartOrEndShift: (ShiftStation) -> Unit,
    onHideStation: (ShiftStation) -> Unit,
    onEditStation: (ShiftStation) -> Unit,
    onAddNewStation: () -> Unit,
    onOpenHiddenShifts: () -> Unit,
    onOpenRotationDialog: () -> Unit,
    onOpenAiPlannerDialog: () -> Unit,
    onOpenMergeDialog: () -> Unit,
    onTestNotification: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        // --- 1. Top Header: Tiêu đề + Nút công cụ ---
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 4.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Quản lý ca làm",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    softWrap = false
                )

                Spacer(modifier = Modifier.width(8.dp))

                Row(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onTestNotification,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Default.NotificationsActive,
                            contentDescription = "Thử thông báo",
                            tint = ShiftLightBlue,
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    FilledTonalButton(
                        onClick = onOpenAiPlannerDialog,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = DarkSubCard,
                            contentColor = ShiftLightBlue
                        ),
                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                        modifier = Modifier
                            .height(32.dp)
                            .testTag("ai_schedule_planner_button")
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Lập lịch AI", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }

                    FilledTonalButton(
                        onClick = onOpenRotationDialog,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (shiftRotationConfig.isEnabled) Color(0xFF1E3A8A) else DarkSubCard,
                            contentColor = if (shiftRotationConfig.isEnabled) Color(0xFF93C5FD) else ShiftLightBlue
                        ),
                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                        modifier = Modifier
                            .height(32.dp)
                            .testTag("shift_rotation_config_button")
                    ) {
                        Icon(Icons.Default.Repeat, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            if (shiftRotationConfig.isEnabled) "Xoay ca: BẬT" else "Xoay ca",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (stations.size >= 2) {
                        FilledTonalButton(
                            onClick = onOpenMergeDialog,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = DarkSubCard,
                                contentColor = ShiftLightBlue
                            ),
                            contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                            modifier = Modifier
                                .height(32.dp)
                                .testTag("merge_shifts_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.MergeType, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Gom ca", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    OutlinedButton(
                        onClick = onAddNewStation,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, DarkBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Thêm", fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            // --- 2. Banner trạng thái xoay ca tự động (nếu BẬT) ---
            if (shiftRotationConfig.enabled) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF0F2744),
                    border = BorderStroke(1.dp, Color(0xFF1D4ED8)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                        .clickable { onOpenRotationDialog() }
                        .testTag("rotation_status_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Autorenew,
                            contentDescription = null,
                            tint = Color(0xFF60A5FA),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Chu kỳ xoay ca tự động đang BẬT",
                                color = Color(0xFF93C5FD),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            val rotationBannerSubtitle = remember(shiftRotationConfig, allShiftTasks) {
                                ShiftRotationManager.getNextRotationStatusSummary(shiftRotationConfig, allShiftTasks)
                            }
                            Text(
                                text = rotationBannerSubtitle,
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        Icon(
                            Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // --- 3. Danh sách các Ca làm việc dạng thẻ Card nổi bật ở thân trang ---
        if (stations.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = ShiftBlue.copy(alpha = 0.15f),
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.Schedule,
                                contentDescription = null,
                                modifier = Modifier.size(36.dp),
                                tint = ShiftLightBlue
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = if (hiddenStationsCount > 0) "Tất cả ca làm đang nằm trong kho ẩn" else "Chưa có ca làm việc nào",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (hiddenStationsCount > 0) "Mở Kho ca làm đã ẩn bên dưới để xem chi tiết hoặc kéo ra chạy" else "Tạo ca làm riêng của bạn hoặc sử dụng Lập lịch AI",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onAddNewStation,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ShiftBlue)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Thêm ca làm", fontWeight = FontWeight.Bold)
                        }
                        FilledTonalButton(
                            onClick = onOpenAiPlannerDialog,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = DarkSubCard, contentColor = ShiftLightBlue)
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Lập lịch AI", fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    HiddenShiftsEntryButton(
                        hiddenCount = hiddenStationsCount,
                        onClick = onOpenHiddenShifts,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        } else {
            var expandedStationIds by rememberSaveable { mutableStateOf(emptyList<String>()) }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(stations, key = { it.id }) { station ->
                    val isStationStarted = startedStationIds.contains(station.id)
                    val isExpanded = expandedStationIds.contains(station.id)
                    val chevronRotation by animateFloatAsState(
                        targetValue = if (isExpanded) 180f else 0f,
                        label = "main_shift_chevron_${station.id}"
                    )
                    val stationTasks = remember(allShiftTasks, station.id) {
                        allShiftTasks.filter { it.stationId == station.id }.sortedBy { it.timeScheduled }
                    }
                    val firstTask = stationTasks.firstOrNull()
                    val lastTask = stationTasks.lastOrNull()
                    val timeSpan = when {
                        firstTask != null && lastTask != null && firstTask != lastTask ->
                            "${firstTask.timeScheduled} → ${lastTask.timeScheduled}"
                        firstTask != null ->
                            "Bắt đầu: ${firstTask.timeScheduled}"
                        else -> "Chưa cài mốc giờ"
                    }
                    val loudCount = stationTasks.count { it.hasLoudAlarm }

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("station_card_${station.id}"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = DarkCard
                        ),
                        border = BorderStroke(
                            width = 1.dp,
                            color = when {
                                isStationStarted -> Color(0xFFEF4444).copy(alpha = 0.65f)
                                isExpanded -> ShiftLightBlue.copy(alpha = 0.45f)
                                else -> DarkBorder
                            }
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            // Header thu gọn mặc định (tối thiểu 48dp): Tên ca + mũi tên xoay
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable {
                                        expandedStationIds = if (isExpanded) {
                                            expandedStationIds - station.id
                                        } else {
                                            expandedStationIds + station.id
                                        }
                                    }
                                    .testTag("station_toggle_${station.id}"),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${if (isStationStarted) "🔥 " else ""}${station.icon} ${station.name}",
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 10.dp)
                                )

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (isStationStarted) {
                                        Box(
                                            modifier = Modifier
                                                .size(18.dp)
                                                .background(
                                                    color = Color(0xFFEF4444).copy(alpha = 0.24f),
                                                    shape = CircleShape
                                                )
                                                .semantics { contentDescription = "Ca đang chạy" }
                                                .testTag("station_running_dot_${station.id}"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(9.dp)
                                                    .background(
                                                        color = Color(0xFFEF4444),
                                                        shape = CircleShape
                                                    )
                                            )
                                        }
                                    }

                                    Icon(
                                        imageVector = Icons.Default.KeyboardArrowDown,
                                        contentDescription = if (isExpanded) "Thu gọn ca" else "Mở rộng ca",
                                        tint = ShiftLightBlue,
                                        modifier = Modifier
                                            .size(26.dp)
                                            .rotate(chevronRotation)
                                    )
                                }
                            }

                            AnimatedVisibility(visible = isExpanded) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    HorizontalDivider(
                                        color = DarkBorder,
                                        modifier = Modifier.padding(top = 6.dp, bottom = 10.dp)
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        Text(
                                            text = "$timeSpan • ${stationTasks.size} công việc •",
                                            fontSize = 12.sp,
                                            color = TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (isStationStarted) "Đang hoạt động" else "Chưa chạy",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (isStationStarted) Color(0xFF86EFAC) else TextSecondary,
                                            maxLines = 1
                                        )
                                    }

                                    if (loudCount > 0) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "🔊 $loudCount chuông báo to",
                                            fontSize = 12.sp,
                                            color = Color(0xFFFCA5A5)
                                        )
                                    }

                                    if (station.description.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = station.description,
                                            fontSize = 12.sp,
                                            color = TextSecondary.copy(alpha = 0.85f),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(12.dp))

                                    // Hàng nút 1: Chỉnh sửa | Ẩn ca
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = { onEditStation(station) },
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, ShiftLightBlue.copy(alpha = 0.5f)),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = ShiftLightBlue),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 42.dp)
                                                .minimumInteractiveComponentSize()
                                        ) {
                                            Icon(
                                                Icons.Default.Edit,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(5.dp))
                                            Text("Chỉnh sửa", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                        }

                                        OutlinedButton(
                                            onClick = { onHideStation(station) },
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, DarkBorder),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 42.dp)
                                                .minimumInteractiveComponentSize()
                                                .testTag("hide_station_${station.id}")
                                        ) {
                                            Icon(
                                                Icons.Default.VisibilityOff,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(5.dp))
                                            Text("Ẩn ca", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(8.dp))

                                    // Hàng nút 2: Bắt đầu/Kết thúc ca | Xem công việc →
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = { onStartOrEndShift(station) },
                                            shape = RoundedCornerShape(10.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = if (isStationStarted) Color(0xFFDC2626) else ShiftBlue,
                                                contentColor = Color.White
                                            ),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 42.dp)
                                                .minimumInteractiveComponentSize()
                                        ) {
                                            Text(
                                                text = if (isStationStarted) "Kết thúc ca" else "▶ Bắt đầu ca",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                maxLines = 1
                                            )
                                        }

                                        Button(
                                            onClick = { onSelectStation(station) },
                                            shape = RoundedCornerShape(10.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = StartShiftBtnBg,
                                                contentColor = StartShiftBtnText
                                            ),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .weight(1.1f)
                                                .heightIn(min = 42.dp)
                                                .minimumInteractiveComponentSize()
                                        ) {
                                            Text(
                                                text = "Xem công việc →",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    OutlinedButton(
                        onClick = onAddNewStation,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .heightIn(min = 48.dp)
                            .testTag("add_new_station_bottom_button"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, DarkBorder)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = ShiftLightBlue, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Thêm ca làm việc mới", color = TextPrimary, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                    }
                }

                item {
                    HiddenShiftsEntryButton(
                        hiddenCount = hiddenStationsCount,
                        onClick = onOpenHiddenShifts,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp, bottom = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun HiddenShiftsEntryButton(
    hiddenCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = DarkCard,
        border = BorderStroke(
            1.dp,
            if (hiddenCount > 0) ShiftLightBlue.copy(alpha = 0.45f) else DarkBorder
        ),
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag("open_hidden_shifts_button")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    Icons.Default.VisibilityOff,
                    contentDescription = "Ca làm đã ẩn",
                    tint = if (hiddenCount > 0) ShiftLightBlue else TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = if (hiddenCount > 0) "Ca làm đã ẩn ($hiddenCount)" else "Ca làm đã ẩn",
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                    Text(
                        text = if (hiddenCount > 0) "Xem chi tiết & kéo ca ra sử dụng khi cần" else "Chưa có ca nào được ẩn • Nhấn để quản lý",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (hiddenCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = ShiftBlue.copy(alpha = 0.35f),
                        border = BorderStroke(1.dp, ShiftLightBlue.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = "$hiddenCount",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = ShiftLightBlue,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Icon(
                    Icons.Default.ChevronRight,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

// ==================================================
// KHO CA LÀM ĐÃ ẨN (DANH SÁCH TÊN CA & KÉO RA SỬ DỤNG)
// ==================================================
@Composable
fun HiddenShiftsListView(
    hiddenStations: List<ShiftStation>,
    allShiftTasks: List<ShiftTask>,
    onBack: () -> Unit,
    onSelectHiddenStation: (ShiftStation) -> Unit,
    onUnhideOnly: (ShiftStation) -> Unit,
    onUnhideAndStart: (ShiftStation) -> Unit,
    onEditStation: (ShiftStation) -> Unit,
    onAddNewHiddenStation: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Surface(
            color = DarkCard,
            border = BorderStroke(1.dp, DarkBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("hidden_shifts_back_button")
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Quay lại danh sách ca",
                        tint = TextPrimary
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Ca làm đã ẩn (${hiddenStations.size})",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "Chạm vào tên ca để xem chi tiết việc hoặc kéo ra sử dụng",
                        fontSize = 11.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onAddNewHiddenStation,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, DarkBorder),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = ShiftLightBlue, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Thêm", fontSize = 11.sp, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (hiddenStations.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = DarkSubCard,
                        border = BorderStroke(1.dp, DarkBorder),
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.VisibilityOff,
                                contentDescription = null,
                                tint = TextSecondary,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Kho ca làm đã ẩn đang trống",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Bạn có thể nhấn 'Ẩn ca' trên một ca làm hoặc chọn 'Lưu vào kho ẩn' khi tạo ca mới / lập lịch AI.",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Button(
                        onClick = onAddNewHiddenStation,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ShiftBlue)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Tạo ca mới vào kho ẩn", fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            var expandedHiddenIds by rememberSaveable { mutableStateOf(emptyList<String>()) }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(hiddenStations, key = { it.id }) { station ->
                    val isExpanded = expandedHiddenIds.contains(station.id)
                    val chevronRotation by animateFloatAsState(
                        targetValue = if (isExpanded) 180f else 0f,
                        label = "hidden_shift_chevron_${station.id}"
                    )
                    val stationTasks = remember(allShiftTasks, station.id) {
                        allShiftTasks.filter { it.stationId == station.id }.sortedBy { it.timeScheduled }
                    }
                    val firstTask = stationTasks.firstOrNull()
                    val lastTask = stationTasks.lastOrNull()
                    val timeSpan = when {
                        firstTask != null && lastTask != null && firstTask != lastTask ->
                            "${firstTask.timeScheduled} → ${lastTask.timeScheduled}"
                        firstTask != null ->
                            "Bắt đầu: ${firstTask.timeScheduled}"
                        else -> "Chưa có mốc giờ"
                    }
                    val loudCount = stationTasks.count { it.hasLoudAlarm }

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("hidden_station_card_${station.id}"),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = DarkCard),
                        border = BorderStroke(
                            1.dp,
                            if (isExpanded) ShiftLightBlue.copy(alpha = 0.45f) else DarkBorder
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            // Header thu gọn mặc định (tối thiểu 48dp): Tên ca + mũi tên xoay
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable {
                                        expandedHiddenIds = if (isExpanded) {
                                            expandedHiddenIds - station.id
                                        } else {
                                            expandedHiddenIds + station.id
                                        }
                                    }
                                    .testTag("hidden_station_toggle_${station.id}"),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${station.icon} ${station.name}",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 10.dp)
                                )

                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = if (isExpanded) "Thu gọn ca đã ẩn" else "Mở rộng ca đã ẩn",
                                    tint = ShiftLightBlue,
                                    modifier = Modifier
                                        .size(26.dp)
                                        .rotate(chevronRotation)
                                )
                            }

                            AnimatedVisibility(visible = isExpanded) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    HorizontalDivider(
                                        color = DarkBorder,
                                        modifier = Modifier.padding(top = 6.dp, bottom = 10.dp)
                                    )

                                    Text(
                                        text = "$timeSpan • ${stationTasks.size} công việc • 📦 Đang ẩn",
                                        fontSize = 12.sp,
                                        color = TextSecondary
                                    )

                                    if (station.description.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = station.description,
                                            fontSize = 12.sp,
                                            color = TextSecondary.copy(alpha = 0.85f),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "🔊 $loudCount chuông báo to",
                                        fontSize = 12.sp,
                                        color = if (loudCount > 0) Color(0xFFFCA5A5) else TextSecondary
                                    )

                                    Spacer(modifier = Modifier.height(7.dp))
                                    Text(
                                        text = "Các thao tác của ca làm:",
                                        fontSize = 11.sp,
                                        color = ShiftLightBlue,
                                        fontWeight = FontWeight.Medium
                                    )

                                    Spacer(modifier = Modifier.height(10.dp))

                                    // Hàng nút 1: Sửa | Hiện ra
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = { onEditStation(station) },
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, ShiftLightBlue.copy(alpha = 0.5f)),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = ShiftLightBlue),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 42.dp)
                                                .minimumInteractiveComponentSize()
                                        ) {
                                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(5.dp))
                                            Text("Sửa", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                        }

                                        OutlinedButton(
                                            onClick = { onUnhideOnly(station) },
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, ShiftLightBlue.copy(alpha = 0.5f)),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = ShiftLightBlue),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 42.dp)
                                                .minimumInteractiveComponentSize()
                                                .testTag("unhide_station_${station.id}")
                                        ) {
                                            Text("Hiện ra", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(8.dp))

                                    // Hàng nút 2: Hiện & Bắt đầu ca | Xem công việc →
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = { onUnhideAndStart(station) },
                                            shape = RoundedCornerShape(10.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = StartShiftBtnBg,
                                                contentColor = StartShiftBtnText
                                            ),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .weight(1.25f)
                                                .heightIn(min = 42.dp)
                                                .minimumInteractiveComponentSize()
                                                .testTag("unhide_and_start_station_${station.id}")
                                        ) {
                                            Text(
                                                "▶ Hiện & Bắt đầu ca",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }

                                        OutlinedButton(
                                            onClick = { onSelectHiddenStation(station) },
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, ShiftLightBlue.copy(alpha = 0.5f)),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = ShiftLightBlue),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 42.dp)
                                                .minimumInteractiveComponentSize()
                                        ) {
                                            Text(
                                                "Xem công việc →",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ==================================================
// DANH SÁCH CÔNG VIỆC: MỖI CÔNG VIỆC LÀ MỘT CARD RIÊNG
// ==================================================
@Composable
fun ShiftTaskItemRow(
    task: ShiftTask,
    isUpcomingNext: Boolean = false,
    isPast: Boolean = false,
    diffMinutes: Int = 0,
    onToggleHidden: () -> Unit,
    onDelete: () -> Unit,
    onEdit: () -> Unit,
    onToggleLoudAlarm: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = when {
                isUpcomingNext -> Color(0xFF1E2638)
                isPast -> DarkCard.copy(alpha = 0.55f)
                task.isHidden -> DarkCard.copy(alpha = 0.6f)
                else -> DarkCard
            }
        ),
        border = BorderStroke(
            width = if (isUpcomingNext) 2.dp else 1.dp,
            color = when {
                isUpcomingNext -> Color(0xFFF59E0B)
                !task.isHidden && task.priority == "Cao" -> Color(0xFFEF4444).copy(alpha = 0.5f)
                isPast -> DarkBorder.copy(alpha = 0.4f)
                else -> DarkBorder
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            // Banner nổi bật cho công việc sắp diễn ra tiếp theo (Gần mốc giờ hiện tại nhất)
            if (isUpcomingNext) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFFF59E0B).copy(alpha = 0.18f),
                    border = BorderStroke(1.dp, Color(0xFFF59E0B)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Bolt,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = Color(0xFFF59E0B)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        val label = when {
                            diffMinutes in -3..1 -> "🔔 ĐANG DIỄN RA (Đến giờ thực hiện)"
                            diffMinutes > 1 && diffMinutes < 60 -> "⚡ SẮP TỚI • Còn khoảng $diffMinutes phút"
                            diffMinutes >= 60 -> {
                                val hrs = diffMinutes / 60
                                val mins = diffMinutes % 60
                                "⚡ SẮP TỚI • Còn khoảng ${hrs}h${if (mins > 0) "${mins}p" else ""}"
                            }
                            else -> "⚡ SẮP TỚI"
                        }
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFFDE68A)
                        )
                    }
                }
            }

            // Hàng 1: Giờ trong badge + Tên công việc + Icon sửa/xóa tách biệt góc phải
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Giờ nằm trong một badge màu xanh hoặc vàng hổ phách nổi bật
                Surface(
                    color = when {
                        task.isHidden -> DarkSubCard
                        isUpcomingNext -> Color(0xFFF59E0B)
                        isPast -> DarkSubCard
                        else -> ShiftBlue
                    },
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = task.timeScheduled,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = when {
                            task.isHidden -> TextSecondary
                            isUpcomingNext -> Color(0xFF17181B)
                            isPast -> TextSecondary
                            else -> Color.White
                        }
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                // Tên công việc lớn, dễ đọc, tự xuống dòng nếu dài
                Text(
                    text = task.title,
                    fontWeight = if (isUpcomingNext) FontWeight.ExtraBold else FontWeight.Bold,
                    fontSize = 15.sp,
                    color = when {
                        task.isHidden -> TextSecondary
                        isUpcomingNext -> Color(0xFFFDE68A)
                        isPast -> TextSecondary.copy(alpha = 0.8f)
                        else -> TextPrimary
                    },
                    modifier = Modifier.weight(1f)
                )

                // Nút sửa và xóa nhỏ ở góc trên để không ảnh hưởng nút Ẩn/Hiện
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        Icons.Default.Edit,
                        contentDescription = "Chỉnh sửa công việc",
                        tint = TextSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Xóa công việc",
                        tint = Color(0xFFEF4444).copy(alpha = 0.7f),
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Hàng 2: Priority nằm dưới tên, Trạng thái Ẩn/Hiện/Đã qua, Chuông nằm bên phải
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Priority chip
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = when (task.priority) {
                            "Cao" -> Color(0xFF7F1D1D).copy(alpha = 0.35f)
                            "Thấp" -> DarkSubCard
                            else -> Color(0xFF1E3A5F).copy(alpha = 0.4f)
                        },
                        border = BorderStroke(
                            1.dp,
                            when (task.priority) {
                                "Cao" -> Color(0xFFEF4444).copy(alpha = 0.5f)
                                "Thấp" -> DarkBorder
                                else -> Color(0xFF38BDF8).copy(alpha = 0.3f)
                            }
                        )
                    ) {
                        Text(
                            text = task.priority,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = when (task.priority) {
                                "Cao" -> Color(0xFFFCA5A5)
                                "Thấp" -> TextSecondary
                                else -> Color(0xFF93C5FD)
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }

                    if (task.activeDaysOfWeek.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = Color(0xFF1E3A8A).copy(alpha = 0.4f),
                            border = BorderStroke(1.dp, Color(0xFF60A5FA).copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = "📅 ${com.example.utils.ShiftAlarmHelper.formatActiveDaysLabel(task.activeDaysOfWeek)}",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF93C5FD),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }

                    if (task.isHidden) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = DarkSubCard,
                            border = BorderStroke(1.dp, DarkBorder)
                        ) {
                            Text(
                                text = "🔕 Đã ẩn",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextSecondary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }

                    if (isPast && !task.isHidden) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = DarkSubCard.copy(alpha = 0.6f),
                            border = BorderStroke(1.dp, DarkBorder.copy(alpha = 0.4f))
                        ) {
                            Text(
                                text = "⌛ Đã qua giờ",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextSecondary.copy(alpha = 0.75f),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                // Chuông badge nằm bên phải
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (task.hasLoudAlarm) Color(0xFF7F1D1D).copy(alpha = 0.35f) else DarkSubCard,
                    border = BorderStroke(1.dp, if (task.hasLoudAlarm) Color(0xFFEF4444).copy(alpha = 0.5f) else DarkBorder),
                    modifier = Modifier.clickable { onToggleLoudAlarm() }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Icon(
                            if (task.hasLoudAlarm) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                            tint = if (task.hasLoudAlarm) Color(0xFFFCA5A5) else TextSecondary
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = if (task.hasLoudAlarm) "Chuông to" else "Chuông êm",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (task.hasLoudAlarm) Color(0xFFFCA5A5) else TextSecondary
                        )
                    }
                }
            }

            // Hiển thị badge Tác vụ tự động hóa (Mở app, Khóa máy, Âm thanh, Bluetooth, Wi-Fi...)
            if (task.actionType.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Start
                ) {
                    val icon = when (task.actionType) {
                        "OPEN_APP" -> "📱"
                        "LOCK_SCREEN" -> "🌙"
                        "SILENT_MODE" -> "🔇"
                        "VIBRATE_MODE" -> "📳"
                        "NORMAL_SOUND" -> "🔔"
                        "BLUETOOTH_ON" -> "🔵"
                        "BLUETOOTH_OFF" -> "🔵"
                        "WIFI_PANEL" -> "📶"
                        "MOBILE_DATA_PANEL" -> "🌐"
                        else -> "⚡"
                    }
                    val label = when (task.actionType) {
                        "OPEN_APP" -> "Tự mở app: ${task.targetAppName.ifBlank { "Ứng dụng" }}"
                        "LOCK_SCREEN" -> "Khóa màn hình & Tắt app (Đi ngủ)"
                        "SILENT_MODE" -> "Tắt âm thanh (Chế độ Im lặng)"
                        "VIBRATE_MODE" -> "Chuyển sang chế độ Rung"
                        "NORMAL_SOUND" -> "Bật lại chuông bình thường"
                        "BLUETOOTH_ON" -> "Bật kết nối Bluetooth"
                        "BLUETOOTH_OFF" -> "Tắt kết nối Bluetooth"
                        "WIFI_PANEL" -> "Bật/Tắt kết nối Wi-Fi"
                        "MOBILE_DATA_PANEL" -> "Mạng di động 4G/5G"
                        else -> "Tác vụ tự động"
                    }
                    val bg = when (task.actionType) {
                        "OPEN_APP" -> Color(0xFF312E81).copy(alpha = 0.5f)
                        "LOCK_SCREEN" -> Color(0xFF451A03).copy(alpha = 0.5f)
                        "SILENT_MODE" -> Color(0xFF3F3F46).copy(alpha = 0.6f)
                        "VIBRATE_MODE" -> Color(0xFF78350F).copy(alpha = 0.45f)
                        "NORMAL_SOUND" -> Color(0xFF064E3B).copy(alpha = 0.45f)
                        "BLUETOOTH_ON" -> Color(0xFF1E3A8A).copy(alpha = 0.45f)
                        "BLUETOOTH_OFF" -> Color(0xFF1E293B).copy(alpha = 0.6f)
                        "WIFI_PANEL" -> Color(0xFF0F766E).copy(alpha = 0.45f)
                        "MOBILE_DATA_PANEL" -> Color(0xFF0369A1).copy(alpha = 0.45f)
                        else -> DarkSubCard
                    }
                    val border = when (task.actionType) {
                        "OPEN_APP" -> Color(0xFF6366F1).copy(alpha = 0.6f)
                        "LOCK_SCREEN" -> Color(0xFFF59E0B).copy(alpha = 0.6f)
                        "SILENT_MODE" -> Color(0xFFA1A1AA).copy(alpha = 0.5f)
                        "VIBRATE_MODE" -> Color(0xFFD97706).copy(alpha = 0.6f)
                        "NORMAL_SOUND" -> Color(0xFF10B981).copy(alpha = 0.6f)
                        "BLUETOOTH_ON" -> Color(0xFF3B82F6).copy(alpha = 0.6f)
                        "BLUETOOTH_OFF" -> Color(0xFF64748B).copy(alpha = 0.6f)
                        "WIFI_PANEL" -> Color(0xFF14B8A6).copy(alpha = 0.6f)
                        "MOBILE_DATA_PANEL" -> Color(0xFF0EA5E9).copy(alpha = 0.6f)
                        else -> DarkBorder
                    }
                    val textCol = when (task.actionType) {
                        "OPEN_APP" -> Color(0xFFA5B4FC)
                        "LOCK_SCREEN" -> Color(0xFFFDE68A)
                        "SILENT_MODE" -> Color(0xFFE4E4E7)
                        "VIBRATE_MODE" -> Color(0xFFFDE68A)
                        "NORMAL_SOUND" -> Color(0xFF6EE7B7)
                        "BLUETOOTH_ON" -> Color(0xFF93C5FD)
                        "BLUETOOTH_OFF" -> Color(0xFFCBD5E1)
                        "WIFI_PANEL" -> Color(0xFF99F6E4)
                        "MOBILE_DATA_PANEL" -> Color(0xFFBAE6FD)
                        else -> TextPrimary
                    }

                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = bg,
                        border = BorderStroke(1.dp, border)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(icon, fontSize = 11.sp)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = textCol,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Hàng 3: Instruction nằm bên dưới (nếu có), tự tăng chiều cao theo nội dung
            if (task.instruction.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = DarkSubCard,
                    border = BorderStroke(1.dp, DarkBorder.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "📖 ${task.instruction}",
                        fontSize = 12.sp,
                        color = TextPrimary.copy(alpha = 0.9f),
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Hàng 4: Nút Ẩn / Hiện ở phía dưới
            Button(
                onClick = onToggleHidden,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (task.isHidden) DarkSubCard else ShiftBlue,
                    contentColor = if (task.isHidden) TextSecondary else Color.White
                ),
                border = BorderStroke(
                    1.dp,
                    if (task.isHidden) DarkBorder else ShiftBlue.copy(alpha = 0.8f)
                ),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
            ) {
                Icon(
                    imageVector = if (task.isHidden) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = if (task.isHidden) TextSecondary else Color.White
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (task.isHidden) "👁‍🗨 Đang ẩn (Tắt thông báo) • Nhấn để Hiện" else "🔔 Đang hiện (Bật thông báo) • Nhấn để Ẩn",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

// ==================================================
// DIALOGS: ĐỒNG BỘ DARK THEME
// ==================================================

@Composable
fun AddStationDialog(
    station: ShiftStation? = null,
    defaultSaveToHidden: Boolean = station?.let { !it.isActive } ?: false,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, Boolean) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    var name by remember { mutableStateOf(station?.name ?: "") }
    var icon by remember { mutableStateOf(station?.icon ?: "🏭") }
    var desc by remember { mutableStateOf(station?.description ?: "") }
    var qr by remember { mutableStateOf(station?.qrCode ?: "") }
    var saveToHidden by remember(station, defaultSaveToHidden) { mutableStateOf(defaultSaveToHidden) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val iconOptions = listOf("🏭", "🔧", "📦", "🧹", "📋", "⚡", "⚙️", "🚚")

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = DarkCard,
            title = { Text("Xác nhận xóa vị trí", color = TextPrimary) },
            text = { Text("Bạn có chắc muốn xóa vị trí \"${station?.name}\"?", color = TextSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete?.invoke()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Xóa vị trí")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Hủy", color = TextSecondary) }
            }
        )
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = DarkCard),
            border = BorderStroke(1.dp, DarkBorder),
            modifier = Modifier.padding(16.dp)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = if (station == null) "Thêm vị trí / Máy mới" else "Chỉnh sửa vị trí / Máy",
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(14.dp))

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tên vị trí (Ví dụ: Máy C)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text("Chọn biểu tượng:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                    items(iconOptions) { item ->
                        FilterChip(
                            selected = icon == item,
                            onClick = { icon = item },
                            label = { Text(item, fontSize = 16.sp) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("Mô tả ngắn") },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(12.dp))

                Surface(
                    onClick = { saveToHidden = !saveToHidden },
                    shape = RoundedCornerShape(12.dp),
                    color = if (saveToHidden) Color(0xFF1E293B) else DarkSubCard,
                    border = BorderStroke(1.dp, if (saveToHidden) ShiftLightBlue.copy(alpha = 0.6f) else DarkBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("station_save_to_hidden_toggle")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Default.VisibilityOff,
                                contentDescription = null,
                                tint = if (saveToHidden) ShiftLightBlue else TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "Lưu vào kho ẩn",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Text(
                                    text = if (saveToHidden) "Chưa hiển thị ở màn hình chính • Tắt chuông" else "Hiển thị ngay ở danh sách Ca làm chính",
                                    fontSize = 11.sp,
                                    color = TextSecondary
                                )
                            }
                        }
                        Switch(
                            checked = saveToHidden,
                            onCheckedChange = { saveToHidden = it }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (station != null && onDelete != null) {
                        OutlinedButton(
                            onClick = { showDeleteConfirm = true },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFEF4444))
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Xóa", fontSize = 13.sp)
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }

                    Row {
                        TextButton(onClick = onDismiss) { Text("Hủy", color = TextSecondary) }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                if (name.isNotBlank()) {
                                    onSave(name.trim(), icon, desc.trim(), qr.trim(), saveToHidden)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ShiftBlue)
                        ) {
                            Text("Lưu vị trí")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddShiftTaskDialog(
    stationName: String,
    task: ShiftTask?,
    viewModel: NotesViewModel,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, Boolean, Boolean, Boolean, String, String, String, String) -> Unit
) {
    val context = LocalContext.current
    var time by remember(task?.id) { mutableStateOf(task?.timeScheduled ?: "08:00") }
    var title by remember(task?.id) { mutableStateOf(task?.title ?: "") }
    var instruction by remember(task?.id) { mutableStateOf(task?.instruction ?: "") }
    var priority by remember(task?.id) { mutableStateOf(task?.priority ?: "Bình thường") }
    var hasLoudAlarm by remember(task?.id) { mutableStateOf(task?.hasLoudAlarm ?: false) }
    var isHidden by remember(task?.id) { mutableStateOf(task?.isHidden ?: false) }
    var selectedDays by remember(task?.id) {
        mutableStateOf(com.example.utils.ShiftAlarmHelper.parseActiveDays(task?.activeDaysOfWeek ?: ""))
    }

    // Tác vụ tự động hóa
    var actionType by remember(task?.id) { mutableStateOf(task?.actionType ?: "") }
    var targetPackageName by remember(task?.id) { mutableStateOf(task?.targetPackageName ?: "") }
    var targetAppName by remember(task?.id) { mutableStateOf(task?.targetAppName ?: "") }
    var showAppPickerDialog by remember { mutableStateOf(false) }

    var isAdminActive by remember { mutableStateOf(viewModel.isDeviceAdminActive(context)) }
    var canOverlay by remember { mutableStateOf(viewModel.canDrawOverlays(context)) }
    var isDndGranted by remember { mutableStateOf(viewModel.isNotificationPolicyAccessGranted(context)) }

    fun openTimePickerDialog() {
        val parsedTimes = viewModel.parseMultipleTimes(time)
        val lastTime = parsedTimes.lastOrNull()
        val parsed = lastTime?.let { viewModel.parseHourMinute(it) } ?: viewModel.parseHourMinute(time)
        val curHour = parsed?.first ?: Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val curMinute = parsed?.second ?: Calendar.getInstance().get(Calendar.MINUTE)

        android.app.TimePickerDialog(
            context,
            { _, hourOfDay, minute ->
                val newPicked = String.format(Locale.getDefault(), "%02d:%02d", hourOfDay, minute)
                if (time.isNotBlank() && (time.contains(",") || time.contains(";") || parsedTimes.size > 1)) {
                    time = "$time, $newPicked"
                } else {
                    time = newPicked
                }
            },
            curHour,
            curMinute,
            true
        ).show()
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = DarkCard),
            border = BorderStroke(1.dp, DarkBorder),
            modifier = Modifier
                .padding(vertical = 16.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = if (task == null) "Thêm việc cho $stationName" else "Sửa việc $stationName",
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = TextPrimary
                )

                Spacer(modifier = Modifier.height(14.dp))

                OutlinedTextField(
                    value = time,
                    onValueChange = { time = it },
                    label = { Text("Thời gian (Ví dụ: 08:00, 22:15 hoặc 7h30, 9h20)") },
                    supportingText = {
                        Text(
                            "Hỗ trợ cả dấu ':' và chữ 'h' (7:30 hoặc 7h30). Nhập nhiều giờ cách nhau bằng dấu phẩy để tạo thông báo cho từng mốc.",
                            fontSize = 10.sp,
                            color = ShiftLightBlue
                        )
                    },
                    trailingIcon = {
                        IconButton(onClick = { openTimePickerDialog() }) {
                            Icon(Icons.Default.AccessTime, contentDescription = "Chọn giờ", tint = ShiftLightBlue)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SuggestionChip(
                        onClick = {
                            val cal = Calendar.getInstance().apply { add(Calendar.MINUTE, 2) }
                            val newT = String.format(Locale.getDefault(), "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
                            if (time.isNotBlank() && (time.contains(",") || time.contains(";"))) {
                                time = "$time, $newT"
                            } else {
                                time = newT
                            }
                        },
                        label = { Text("+2 phút", fontSize = 11.sp) }
                    )
                    SuggestionChip(
                        onClick = {
                            val cal = Calendar.getInstance().apply { add(Calendar.MINUTE, 5) }
                            val newT = String.format(Locale.getDefault(), "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
                            if (time.isNotBlank() && (time.contains(",") || time.contains(";"))) {
                                time = "$time, $newT"
                            } else {
                                time = newT
                            }
                        },
                        label = { Text("+5 phút", fontSize = 11.sp) }
                    )
                    SuggestionChip(
                        onClick = { openTimePickerDialog() },
                        label = { Text("🕒 Chọn giờ", fontSize = 11.sp) }
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // --- KHU VỰC: TỰ ĐỘNG HÓA KHI ĐẾN GIỜ ---
                Text(
                    "⚡ Tác vụ tự động khi đến giờ:",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = ShiftLightBlue
                )
                Spacer(modifier = Modifier.height(6.dp))

                // Nhóm 1: Cơ bản & Ứng dụng
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = actionType == "",
                        onClick = { actionType = "" },
                        label = { Text("Chỉ nhắc việc", fontSize = 11.sp, maxLines = 1) }
                    )
                    FilterChip(
                        selected = actionType == "OPEN_APP",
                        onClick = {
                            actionType = "OPEN_APP"
                            if (targetPackageName.isBlank()) {
                                showAppPickerDialog = true
                            }
                        },
                        label = { Text("📱 Hẹn mở app", fontSize = 11.sp, maxLines = 1) }
                    )
                    FilterChip(
                        selected = actionType == "LOCK_SCREEN",
                        onClick = {
                            actionType = "LOCK_SCREEN"
                            if (title.isBlank()) {
                                title = "Khóa màn hình & Tắt app (Đi ngủ)"
                            }
                        },
                        label = { Text("🌙 Khóa máy (Đi ngủ)", fontSize = 11.sp, maxLines = 1) }
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "🔊 Chế độ Âm thanh theo giờ (ví dụ: 22:00 tắt âm thanh, 07:00 bật lại):",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFFDE68A)
                )
                Spacer(modifier = Modifier.height(4.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = actionType == "SILENT_MODE",
                        onClick = {
                            actionType = "SILENT_MODE"
                            if (title.isBlank()) {
                                title = "Tắt âm thanh (Chế độ Im lặng lúc $time)"
                            }
                        },
                        label = { Text("🔇 Tắt âm thanh (Im lặng)", fontSize = 11.sp, maxLines = 1) }
                    )
                    FilterChip(
                        selected = actionType == "VIBRATE_MODE",
                        onClick = {
                            actionType = "VIBRATE_MODE"
                            if (title.isBlank()) {
                                title = "Chuyển sang chế độ Rung lúc $time"
                            }
                        },
                        label = { Text("📳 Bật rung", fontSize = 11.sp, maxLines = 1) }
                    )
                    FilterChip(
                        selected = actionType == "NORMAL_SOUND",
                        onClick = {
                            actionType = "NORMAL_SOUND"
                            if (title.isBlank()) {
                                title = "Bật lại âm thanh chuông lúc $time"
                            }
                        },
                        label = { Text("🔔 Bật chuông bình thường", fontSize = 11.sp, maxLines = 1) }
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "📡 Kết nối mạng & Bluetooth:",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF93C5FD)
                )
                Spacer(modifier = Modifier.height(4.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = actionType == "BLUETOOTH_ON",
                        onClick = {
                            actionType = "BLUETOOTH_ON"
                            if (title.isBlank()) {
                                title = "Bật Bluetooth lúc $time"
                            }
                        },
                        label = { Text("🔵 Bật Bluetooth", fontSize = 11.sp, maxLines = 1) }
                    )
                    FilterChip(
                        selected = actionType == "BLUETOOTH_OFF",
                        onClick = {
                            actionType = "BLUETOOTH_OFF"
                            if (title.isBlank()) {
                                title = "Tắt Bluetooth lúc $time"
                            }
                        },
                        label = { Text("🔵 Tắt Bluetooth", fontSize = 11.sp, maxLines = 1) }
                    )
                    FilterChip(
                        selected = actionType == "WIFI_PANEL",
                        onClick = {
                            actionType = "WIFI_PANEL"
                            if (title.isBlank()) {
                                title = "Bật/Tắt Wi-Fi lúc $time"
                            }
                        },
                        label = { Text("📶 Bật/Tắt Wi-Fi", fontSize = 11.sp, maxLines = 1) }
                    )
                    FilterChip(
                        selected = actionType == "MOBILE_DATA_PANEL",
                        onClick = {
                            actionType = "MOBILE_DATA_PANEL"
                            if (title.isBlank()) {
                                title = "Bật/Tắt Mạng 4G/5G lúc $time"
                            }
                        },
                        label = { Text("🌐 Mạng 4G/5G", fontSize = 11.sp, maxLines = 1) }
                    )
                }

                // Chi tiết cho Hẹn mở app
                if (actionType == "OPEN_APP") {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF312E81).copy(alpha = 0.35f),
                        border = BorderStroke(1.dp, Color(0xFF6366F1).copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (targetAppName.isNotBlank()) "📱 Ứng dụng: $targetAppName" else "⚠️ Chưa chọn ứng dụng cần mở",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = if (targetAppName.isNotBlank()) Color(0xFFA5B4FC) else Color(0xFFFCA5A5)
                                    )
                                    if (targetPackageName.isNotBlank()) {
                                        Text(
                                            text = targetPackageName,
                                            fontSize = 10.sp,
                                            color = TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Button(
                                    onClick = { showAppPickerDialog = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4F46E5)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Text(if (targetAppName.isBlank()) "Chọn app" else "Đổi app", fontSize = 11.sp)
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "💡 Khi ca làm đang BẮT ĐẦU và đến $time, điện thoại sẽ tự động mở ứng dụng này.",
                                fontSize = 10.sp,
                                color = TextSecondary
                            )

                            if (!canOverlay) {
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = {
                                        try {
                                            context.startActivity(viewModel.getOverlayPermissionIntent(context))
                                        } catch (e: Exception) {
                                            Toast.makeText(context, "Không thể mở cài đặt", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF38BDF8))
                                ) {
                                    Text("Cấp quyền 'Hiển thị trên app khác' (Mở tự động)", fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }

                // Chi tiết cho Khóa máy & Đi ngủ
                if (actionType == "LOCK_SCREEN") {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF451A03).copy(alpha = 0.35f),
                        border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "🌙 Tự động đóng app & Khóa màn hình lúc $time",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = Color(0xFFFDE68A)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Hệ thống sẽ tự động thu nhỏ các ứng dụng đang mở (TikTok, Game...) về Home Screen và tắt màn hình để bạn ngủ ngon.",
                                fontSize = 10.sp,
                                color = TextSecondary,
                                lineHeight = 14.sp
                            )

                            val isEmulatorEnv = Build.FINGERPRINT.startsWith("generic") ||
                                    Build.MODEL.contains("google_sdk") ||
                                    Build.MODEL.contains("Emulator") ||
                                    Build.HARDWARE.contains("goldfish") ||
                                    Build.HARDWARE.contains("ranchu")

                            if (isEmulatorEnv) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = Color(0xFF1E3A5F).copy(alpha = 0.35f),
                                    border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                    ) {
                                        Text("🖥️", fontSize = 13.sp)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            "Chế độ Giả lập AI Studio: Khi đến giờ sẽ tự động thu nhỏ app về Home Screen mà không tắt màn hình đen để bạn dễ dàng test. Trên điện thoại thật của bạn sẽ khóa tắt màn hình hoàn toàn!",
                                            fontSize = 10.sp,
                                            color = Color(0xFFBAE6FD),
                                            lineHeight = 14.sp
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))
                            if (isAdminActive) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = Color(0xFF065F46).copy(alpha = 0.3f),
                                    border = BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.5f))
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                    ) {
                                        Icon(Icons.Default.Check, contentDescription = null, tint = Color(0xFF34D399), modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            "Đã cấp quyền Quản trị viên - Màn hình sẽ tự động khóa tức thì",
                                            fontSize = 11.sp,
                                            color = Color(0xFF6EE7B7)
                                        )
                                    }
                                }
                            } else {
                                Button(
                                    onClick = {
                                        try {
                                            context.startActivity(viewModel.getDeviceAdminPromptIntent(context))
                                        } catch (e: Exception) {
                                            Toast.makeText(context, "Không thể mở cài đặt Quản trị viên", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB45309)),
                                    modifier = Modifier.fillMaxWidth(),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Kích hoạt quyền Quản trị viên (Khóa tức thì)", fontSize = 11.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                }

                // Chi tiết cho Chế độ Âm thanh (Tắt âm thanh / Rung / Bật chuông)
                if (actionType in listOf("SILENT_MODE", "VIBRATE_MODE", "NORMAL_SOUND")) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF1E293B).copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, Color(0xFFEAB308).copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = when (actionType) {
                                    "SILENT_MODE" -> "🔇 Tự động TẮT ÂM THANH (Im lặng) lúc $time"
                                    "VIBRATE_MODE" -> "📳 Tự động CHUYỂN SANG RUNG lúc $time"
                                    else -> "🔔 Tự động BẬT LẠI CHUÔNG BÌNH THƯỜNG lúc $time"
                                },
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = Color(0xFFFDE68A)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = when (actionType) {
                                    "SILENT_MODE" -> "Đến đúng $time, điện thoại sẽ tự động tắt tiếng chuông và thông báo để bạn tập trung làm việc hoặc đi ngủ yên tĩnh (ví dụ: cài 22:00)."
                                    "VIBRATE_MODE" -> "Đến đúng $time, điện thoại sẽ tự động chuyển sang chế độ chỉ Rung khi có cuộc gọi / thông báo."
                                    else -> "Đến đúng $time, điện thoại sẽ tự động khôi phục chuông reo bình thường để bạn không bỏ lỡ cuộc gọi (ví dụ: cài 07:00 thức dậy)."
                                },
                                fontSize = 10.sp,
                                color = TextSecondary,
                                lineHeight = 14.sp
                            )

                            if (!isDndGranted) {
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = {
                                        try {
                                            context.startActivity(viewModel.getNotificationPolicyAccessIntent())
                                        } catch (e: Exception) {
                                            Toast.makeText(context, "Không thể mở cài đặt Không làm phiền", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFDE68A))
                                ) {
                                    Text("Cấp quyền Không làm phiền (Để tự động đổi âm thanh)", fontSize = 11.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                }

                // Chi tiết cho Bluetooth
                if (actionType == "BLUETOOTH_ON" || actionType == "BLUETOOTH_OFF") {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF1E3A8A).copy(alpha = 0.35f),
                        border = BorderStroke(1.dp, Color(0xFF3B82F6).copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = if (actionType == "BLUETOOTH_ON") "🔵 Tự động BẬT Bluetooth lúc $time" else "🔵 Tự động TẮT Bluetooth lúc $time",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = Color(0xFF93C5FD)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (actionType == "BLUETOOTH_ON") {
                                    "Đến đúng $time, điện thoại sẽ tự động kích hoạt Bluetooth để sẵn sàng kết nối tai nghe, đồng hồ hoặc thiết bị ngoại vi."
                                } else {
                                    "Đến đúng $time, điện thoại sẽ tự động tắt Bluetooth giúp tiết kiệm pin và ngắt kết nối an toàn."
                                },
                                fontSize = 10.sp,
                                color = TextSecondary,
                                lineHeight = 14.sp
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xFF1E293B).copy(alpha = 0.6f),
                                border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Text("💡", fontSize = 12.sp)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        "Lưu ý riêng trên Samsung (One UI): Nếu máy đang kết nối Đồng hồ (Galaxy Watch/Gear S) hoặc bật Dò tìm thiết bị, hệ thống Samsung sẽ chặn ứng dụng tắt ngầm phần cứng. Ứng dụng sẽ tự động mở trang Cài đặt Bluetooth để bạn gạt tắt 1 chạm!",
                                        fontSize = 10.sp,
                                        color = Color(0xFFBAE6FD),
                                        lineHeight = 14.sp
                                    )
                                }
                            }
                        }
                    }
                }

                // Chi tiết cho Wi-Fi & Mạng di động
                if (actionType == "WIFI_PANEL" || actionType == "MOBILE_DATA_PANEL") {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF0F766E).copy(alpha = 0.35f),
                        border = BorderStroke(1.dp, Color(0xFF14B8A6).copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = if (actionType == "WIFI_PANEL") "📶 Bật/Tắt Wi-Fi nhanh lúc $time" else "🌐 Bật/Tắt Mạng di động (4G/5G) lúc $time",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = Color(0xFF99F6E4)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Đến đúng $time, hệ thống sẽ mở bảng điều khiển nhanh hoặc gửi thông báo có nút bấm 1 chạm để bạn bật/tắt kết nối Internet ngay lập tức.",
                                fontSize = 10.sp,
                                color = TextSecondary,
                                lineHeight = 14.sp
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Tên công việc / Hoạt động") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = instruction,
                    onValueChange = { instruction = it },
                    label = { Text("Hướng dẫn chi tiết (Tùy chọn)") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(80.dp),
                    maxLines = 3
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text("Mức độ ưu tiên:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Bình thường", "Cao", "Thấp").forEach { p ->
                        FilterChip(
                            selected = priority == p,
                            onClick = { priority = p },
                            label = { Text(p) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Chọn thứ trong tuần được phép phát thông báo
                Text(
                    "📅 Thứ được phát thông báo khi ca đang chạy:",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ShiftLightBlue
                )
                Spacer(modifier = Modifier.height(4.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = selectedDays.isEmpty(),
                        onClick = { selectedDays = emptySet() },
                        label = { Text("Mỗi ngày", fontSize = 11.sp) },
                        modifier = Modifier.testTag("task_days_every_day_chip")
                    )
                    (1..7).forEach { dayIso ->
                        val isDaySelected = selectedDays.contains(dayIso)
                        FilterChip(
                            selected = isDaySelected,
                            onClick = {
                                val updated = if (isDaySelected) selectedDays - dayIso else selectedDays + dayIso
                                selectedDays = if (updated.size >= 7) emptySet() else updated
                            },
                            label = { Text(com.example.utils.ShiftAlarmHelper.dayShortLabel(dayIso), fontSize = 11.sp) },
                            modifier = Modifier.testTag("task_day_chip_$dayIso")
                        )
                    }
                }
                Text(
                    text = if (selectedDays.isEmpty()) {
                        "Phát thông báo vào tất cả các ngày trong tuần khi ca bắt đầu."
                    } else {
                        "Chỉ phát thông báo vào: ${com.example.utils.ShiftAlarmHelper.formatActiveDaysLabel(com.example.utils.ShiftAlarmHelper.formatActiveDays(selectedDays))}. Các thứ khác sẽ không báo."
                    },
                    fontSize = 10.sp,
                    color = if (selectedDays.isEmpty()) TextSecondary else Color(0xFF93C5FD)
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Trạng thái Ẩn / Hiện thông báo
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isHidden) DarkSubCard else Color(0xFF075D8C).copy(alpha = 0.25f),
                    border = BorderStroke(1.dp, if (isHidden) DarkBorder else ShiftBlue.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { isHidden = !isHidden }
                        .padding(vertical = 2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            if (isHidden) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = null,
                            tint = if (isHidden) TextSecondary else Color(0xFF38BDF8)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (isHidden) "👁‍🗨 Đang ẨN (Không phát thông báo)" else "🔔 Đang HIỆN (Phát thông báo khi vào ca)",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = if (isHidden) TextSecondary else TextPrimary
                            )
                            Text(
                                if (isHidden) "Công việc sẽ không kêu chuông dù ca làm có bắt đầu hay không" else "Phát thông báo bình thường khi đã bấm Bắt đầu ca",
                                fontSize = 10.sp,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = !isHidden,
                            onCheckedChange = { isHidden = !it }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Chuông to / êm
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (hasLoudAlarm) Color(0xFF7F1D1D).copy(alpha = 0.4f) else DarkSubCard,
                    border = BorderStroke(1.dp, if (hasLoudAlarm) Color(0xFFEF4444).copy(alpha = 0.5f) else DarkBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { hasLoudAlarm = !hasLoudAlarm }
                        .padding(vertical = 2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            if (hasLoudAlarm) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone,
                            contentDescription = null,
                            tint = if (hasLoudAlarm) Color(0xFFFCA5A5) else TextSecondary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (hasLoudAlarm) "🔔 Bật chuông báo thức to (Kho cá)" else "🔕 Thông báo tiêu chuẩn (Ca làm)",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = if (hasLoudAlarm) Color(0xFFFCA5A5) else TextPrimary
                            )
                            Text(
                                if (hasLoudAlarm) "Phát chuông lớn + rung để không ngủ quên" else "Chỉ tạo thông báo nhẹ như cũ",
                                fontSize = 10.sp,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = hasLoudAlarm,
                            onCheckedChange = { hasLoudAlarm = it }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Hủy", color = TextSecondary) }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (title.isNotBlank()) {
                                val formattedDays = com.example.utils.ShiftAlarmHelper.formatActiveDays(selectedDays)
                                onSave(time.trim(), title.trim(), instruction.trim(), priority, false, hasLoudAlarm, isHidden, actionType, targetPackageName, targetAppName, formattedDays)
                            } else {
                                Toast.makeText(context, "Vui lòng nhập tên công việc!", Toast.LENGTH_SHORT).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ShiftBlue)
                    ) {
                        Text("Lưu")
                    }
                }
            }
        }
    }

    if (showAppPickerDialog) {
        AppPickerDialog(
            installedApps = remember { viewModel.getInstalledApps(context) },
            onDismiss = { showAppPickerDialog = false },
            onSelectApp = { app ->
                targetPackageName = app.packageName
                targetAppName = app.appName
                if (title.isBlank() || title.startsWith("Mở ")) {
                    title = "Mở ${app.appName}"
                }
                showAppPickerDialog = false
            }
        )
    }
}

@Composable
fun AppPickerDialog(
    installedApps: List<InstalledAppItem>,
    onDismiss: () -> Unit,
    onSelectApp: (InstalledAppItem) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val filteredApps = remember(installedApps, searchQuery) {
        if (searchQuery.isBlank()) installedApps
        else installedApps.filter {
            it.appName.contains(searchQuery, ignoreCase = true) ||
            it.packageName.contains(searchQuery, ignoreCase = true)
        }
    }

    val popularKeywords = listOf("TikTok", "YouTube", "Facebook", "Zalo", "Chrome", "Báo", "Clock", "Nhạc")
    val popularApps = remember(installedApps) {
        installedApps.filter { app ->
            popularKeywords.any { kw -> app.appName.contains(kw, ignoreCase = true) }
        }.take(8)
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = DarkCard),
            border = BorderStroke(1.dp, DarkBorder),
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .padding(vertical = 16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Chọn ứng dụng cần hẹn giờ mở",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = TextPrimary
                )
                Text(
                    text = "Hệ thống sẽ tự động bật ứng dụng này khi đến giờ hẹn trong ca.",
                    fontSize = 11.sp,
                    color = TextSecondary
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Tìm ứng dụng (ví dụ: TikTok, YouTube)...", fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = ShiftLightBlue) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                if (popularApps.isNotEmpty() && searchQuery.isBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Gợi ý phổ biến:", fontSize = 11.sp, color = ShiftLightBlue, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(4.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(popularApps) { app ->
                            SuggestionChip(
                                onClick = { onSelectApp(app) },
                                label = { Text(app.appName, fontSize = 11.sp) }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Tất cả ứng dụng (${filteredApps.size}):",
                    fontSize = 11.sp,
                    color = TextSecondary,
                    fontWeight = FontWeight.Medium
                )

                Spacer(modifier = Modifier.height(6.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (filteredApps.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("Không tìm thấy ứng dụng phù hợp", color = TextSecondary, fontSize = 13.sp)
                            }
                        }
                    } else {
                        items(filteredApps) { app ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = DarkSubCard,
                                border = BorderStroke(1.dp, DarkBorder.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectApp(app) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = ShiftBlue.copy(alpha = 0.35f),
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = app.appName.firstOrNull()?.uppercase() ?: "📱",
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 16.sp,
                                                color = Color.White
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.width(10.dp))

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = app.appName,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 14.sp,
                                            color = TextPrimary
                                        )
                                        Text(
                                            text = app.packageName,
                                            fontSize = 10.sp,
                                            color = TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Icon(
                                        Icons.Default.Launch,
                                        contentDescription = null,
                                        tint = ShiftLightBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) {
                        Text("Đóng", color = TextSecondary)
                    }
                }
            }
        }
    }
}

