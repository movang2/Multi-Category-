package com.example.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.Roadmap
import com.example.data.RoadmapTask
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RoadmapManagementView(
    viewModel: NotesViewModel,
    innerPadding: PaddingValues,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val roadmaps by viewModel.allRoadmaps.collectAsStateWithLifecycle()
    val allRoadmapTasks by viewModel.allRoadmapTasks.collectAsStateWithLifecycle()
    val selectedRoadmap by viewModel.selectedRoadmap.collectAsStateWithLifecycle()
    val tasks by viewModel.selectedRoadmapTasks.collectAsStateWithLifecycle()

    var showAiPlannerDialog by remember { mutableStateOf(false) }
    var initialAiPromptForDialog by remember { mutableStateOf<String?>(null) }
    var showEditRoadmapDialog by remember { mutableStateOf(false) }
    var roadmapToEdit by remember { mutableStateOf<Roadmap?>(null) }
    var showDeleteConfirmDialog by remember { mutableStateOf<Roadmap?>(null) }

    var showTaskDialog by remember { mutableStateOf(false) }
    var taskToEdit by remember { mutableStateOf<RoadmapTask?>(null) }
    var taskToDeleteConfirm by remember { mutableStateOf<RoadmapTask?>(null) }
    var showCalendarDialog by remember { mutableStateOf(false) }
    var calendarInitialDate by remember { mutableStateOf<String?>(null) }
    var prefilledDateForNewTask by remember { mutableStateOf<String?>(null) }
    var prefilledRoadmapForNewTask by remember { mutableStateOf<Roadmap?>(null) }

    // Filter state: "TODAY_OR_NEXT", "ALL", "PENDING", "COMPLETED"
    var taskFilter by remember { mutableStateOf("TODAY_OR_NEXT") }
    var showPastAndCompletedTasks by rememberSaveable { mutableStateOf(false) }
    var showPastRoadmaps by rememberSaveable { mutableStateOf(false) }
    var showCompletedTodayInOverview by rememberSaveable { mutableStateOf(false) }
    var pendingKeepAllFilterOnce by remember { mutableStateOf(false) }
    val targetRoadmapTaskLaunch by viewModel.targetRoadmapTaskLaunch.collectAsStateWithLifecycle()

    LaunchedEffect(selectedRoadmap?.id) {
        if (selectedRoadmap != null) {
            if (pendingKeepAllFilterOnce) {
                pendingKeepAllFilterOnce = false
            } else {
                taskFilter = "TODAY_OR_NEXT"
            }
        }
    }

    var todayDateStr by remember {
        mutableStateOf(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                todayDateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val roadmapById = remember(roadmaps) {
        roadmaps.associateBy { it.id }
    }
    val tasksByRoadmapId = remember(allRoadmapTasks) {
        allRoadmapTasks.groupBy { it.roadmapId }
    }
    val activeRoadmaps = remember(roadmaps, tasksByRoadmapId, todayDateStr) {
        roadmaps.filter { rm ->
            !NotesViewModel.isRoadmapEntirelyPast(rm, tasksByRoadmapId[rm.id].orEmpty(), todayDateStr)
        }
    }
    val pastRoadmaps = remember(roadmaps, tasksByRoadmapId, todayDateStr) {
        roadmaps.filter { rm ->
            NotesViewModel.isRoadmapEntirelyPast(rm, tasksByRoadmapId[rm.id].orEmpty(), todayDateStr)
        }
    }
    val displayedRoadmaps = if (showPastRoadmaps) roadmaps else activeRoadmaps

    LaunchedEffect(activeRoadmaps, pastRoadmaps, selectedRoadmap, showPastRoadmaps) {
        if (!showPastRoadmaps && selectedRoadmap != null && activeRoadmaps.isNotEmpty()) {
            val isSelectedPast = pastRoadmaps.any { it.id == selectedRoadmap!!.id }
            if (isSelectedPast) {
                viewModel.selectRoadmap(null)
            }
        }
    }

    LaunchedEffect(targetRoadmapTaskLaunch, allRoadmapTasks, roadmaps, pastRoadmaps) {
        val launch = targetRoadmapTaskLaunch ?: return@LaunchedEffect
        val (roadmapId, taskId) = launch
        val targetTask = allRoadmapTasks.find { it.id == taskId }
        if (targetTask != null) {
            val resolvedRoadmapId = targetTask.roadmapId.ifBlank { roadmapId ?: "" }
            if (resolvedRoadmapId.isNotBlank()) {
                if (pastRoadmaps.any { it.id == resolvedRoadmapId }) {
                    showPastRoadmaps = true
                }
                pendingKeepAllFilterOnce = true
                taskFilter = "ALL"
                showPastAndCompletedTasks = true
                viewModel.selectRoadmap(resolvedRoadmapId)
            }
            taskToEdit = targetTask
            prefilledDateForNewTask = null
            prefilledRoadmapForNewTask = roadmaps.find { it.id == targetTask.roadmapId }
            showTaskDialog = true
            viewModel.setTargetRoadmapTaskLaunch(null, null)
        } else if (allRoadmapTasks.isNotEmpty() && !roadmapId.isNullOrBlank() && roadmaps.any { it.id == roadmapId }) {
            if (pastRoadmaps.any { it.id == roadmapId }) {
                showPastRoadmaps = true
            }
            pendingKeepAllFilterOnce = true
            taskFilter = "ALL"
            showPastAndCompletedTasks = true
            viewModel.selectRoadmap(roadmapId)
            viewModel.setTargetRoadmapTaskLaunch(null, null)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(innerPadding)
            .background(Color(0xFF0F1115))
            .testTag("roadmap_management_view")
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            // --- TOP HORIZONTAL BAR: LỘ TRÌNH SWITCHER ---
            Surface(
                color = Color(0xFF161920),
                modifier = Modifier.fillMaxWidth(),
                tonalElevation = 2.dp
            ) {
                Column(modifier = Modifier.padding(vertical = 12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFF065F46).copy(alpha = 0.45f),
                                border = BorderStroke(1.dp, Color(0xFF34D399).copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .clickable {
                                        calendarInitialDate = todayDateStr
                                        showCalendarDialog = true
                                    }
                                    .testTag("btn_open_roadmap_calendar_top")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(text = "📅", fontSize = 18.sp)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Lịch",
                                        color = Color(0xFF6EE7B7),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Text(
                                text = "Lộ trình & Kế hoạch Đa tháng",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Button(
                            onClick = {
                                initialAiPromptForDialog = null
                                showAiPlannerDialog = true
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF10B981),
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("btn_open_ai_roadmap_planner")
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Tạo với AI", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // List of roadmaps chips
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (displayedRoadmaps.isNotEmpty()) {
                            item(key = "today_overview_chip") {
                                val isOverviewSelected = selectedRoadmap == null
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (isOverviewSelected) Color(0xFF065F46) else Color(0xFF232732),
                                    border = if (isOverviewSelected) BorderStroke(1.dp, Color(0xFF34D399)) else BorderStroke(0.5.dp, Color(0xFF374151)),
                                    modifier = Modifier
                                        .clickable { viewModel.selectRoadmap(null) }
                                        .testTag("roadmap_chip_today_all")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("📌", fontSize = 15.sp, modifier = Modifier.padding(end = 6.dp))
                                        Text(
                                            text = "Hôm nay (Tất cả)",
                                            color = if (isOverviewSelected) Color.White else Color(0xFFD1D5DB),
                                            fontWeight = if (isOverviewSelected) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 13.sp,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        items(displayedRoadmaps, key = { it.id }) { roadmap ->
                            val isSelected = selectedRoadmap?.id == roadmap.id
                            val isPastRm = pastRoadmaps.any { it.id == roadmap.id }
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = when {
                                    isSelected -> Color(0xFF065F46)
                                    isPastRm -> Color(0xFF1A1D24)
                                    else -> Color(0xFF232732)
                                },
                                border = if (isSelected) BorderStroke(1.dp, Color(0xFF34D399)) else BorderStroke(0.5.dp, Color(0xFF374151)),
                                modifier = Modifier
                                    .clickable { viewModel.selectRoadmap(roadmap.id) }
                                    .testTag("roadmap_chip_${roadmap.id}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(roadmap.icon, fontSize = 16.sp, modifier = Modifier.padding(end = 6.dp))
                                    Text(
                                        text = if (isPastRm) "${roadmap.title} (Đã qua)" else roadmap.title,
                                        color = if (isSelected) Color.White else if (isPastRm) Color(0xFF9CA3AF) else Color(0xFFD1D5DB),
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        if (pastRoadmaps.isNotEmpty()) {
                            item(key = "toggle_past_roadmaps") {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (showPastRoadmaps) Color(0xFF1E3A8A) else Color(0xFF1F2937),
                                    border = BorderStroke(
                                        1.dp,
                                        if (showPastRoadmaps) Color(0xFF60A5FA) else Color(0xFF4B5563)
                                    ),
                                    modifier = Modifier
                                        .clickable { showPastRoadmaps = !showPastRoadmaps }
                                        .testTag("btn_toggle_past_roadmaps")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            if (showPastRoadmaps) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = null,
                                            tint = Color(0xFF93C5FD),
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = if (showPastRoadmaps) {
                                                "Ẩn lộ trình đã qua (${pastRoadmaps.size})"
                                            } else {
                                                "Hiện lộ trình đã qua (${pastRoadmaps.size})"
                                            },
                                            color = Color(0xFF93C5FD),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = Color(0xFF1F2937),
                                border = BorderStroke(1.dp, Color(0xFF4B5563)),
                                modifier = Modifier
                                    .clickable {
                                        initialAiPromptForDialog = null
                                        showAiPlannerDialog = true
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, tint = Color(0xFF34D399), modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Lộ trình mới", color = Color(0xFF34D399), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }
            }

            // --- MAIN CONTENT ---
            if (roadmaps.isEmpty()) {
                // Empty state with inspiration presets
                RoadmapEmptyState(
                    onSelectPreset = { presetPrompt ->
                        initialAiPromptForDialog = presetPrompt
                        showAiPlannerDialog = true
                    },
                    onOpenAiChat = {
                        initialAiPromptForDialog = null
                        showAiPlannerDialog = true
                    }
                )
            } else if (!showPastRoadmaps && activeRoadmaps.isEmpty() && pastRoadmaps.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("📅", fontSize = 40.sp)
                        Text(
                            text = "Không có lộ trình nào đang diễn ra",
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Bạn có ${pastRoadmaps.size} lộ trình đã qua ngày và đang được tự động ẩn cho gọn.",
                            color = Color(0xFF9CA3AF),
                            fontSize = 13.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = { showPastRoadmaps = true },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Color(0xFF60A5FA)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF93C5FD)),
                                modifier = Modifier.testTag("btn_show_past_roadmaps_empty")
                            ) {
                                Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Hiện lộ trình đã qua (${pastRoadmaps.size})", fontWeight = FontWeight.SemiBold)
                            }
                            Button(
                                onClick = {
                                    initialAiPromptForDialog = null
                                    showAiPlannerDialog = true
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981))
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Tạo mới")
                            }
                        }
                    }
                }
            } else if (selectedRoadmap == null) {
                val scopedRoadmaps = if (showPastRoadmaps) roadmaps else activeRoadmaps
                val allowedIds = remember(scopedRoadmaps) { scopedRoadmaps.map { it.id }.toSet() }
                val digest = remember(allRoadmapTasks, allowedIds, todayDateStr) {
                    NotesViewModel.buildRoadmapDailyDigest(allRoadmapTasks, allowedIds, todayDateStr)
                }
                val involvedRoadmapCount = remember(digest.pendingTasks) {
                    digest.pendingTasks.map { it.roadmapId }.distinct().size
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("roadmap_today_overview_list"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "daily_digest_banner") {
                        val isShowingToday = digest.isToday && digest.pendingTasks.isNotEmpty()
                        val isShowingNearest = !digest.isToday && digest.targetDate != null
                        val isAllDoneToday = digest.pendingTasks.isEmpty() && digest.completedTodayTasks.isNotEmpty()

                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = when {
                                    isShowingToday -> Color(0xFF0F2922)
                                    isShowingNearest -> Color(0xFF172033)
                                    else -> Color(0xFF1A1F2C)
                                }
                            ),
                            border = BorderStroke(
                                1.dp,
                                when {
                                    isShowingToday -> Color(0xFF10B981).copy(alpha = 0.55f)
                                    isShowingNearest -> Color(0xFF60A5FA).copy(alpha = 0.5f)
                                    else -> Color(0xFF374151)
                                }
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                when {
                                                    isShowingToday -> Color(0xFF065F46)
                                                    isShowingNearest -> Color(0xFF1E3A8A)
                                                    else -> Color(0xFF1F2937)
                                                }
                                            )
                                            .border(
                                                1.dp,
                                                Color(0xFF34D399).copy(alpha = 0.65f),
                                                RoundedCornerShape(12.dp)
                                            )
                                            .clickable {
                                                calendarInitialDate = digest.targetDate ?: todayDateStr
                                                showCalendarDialog = true
                                            }
                                            .testTag("btn_open_roadmap_calendar_banner"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = when {
                                                isShowingToday -> "📅"
                                                isShowingNearest -> "📅"
                                                isAllDoneToday -> "📅"
                                                else -> "🗓️"
                                            },
                                            fontSize = 22.sp
                                        )
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = when {
                                                isShowingToday -> "Sự kiện hôm nay • ${formatDateDisplay(todayDateStr)}"
                                                isShowingNearest -> "Sắp tới gần nhất • ${formatDateDisplay(digest.targetDate!!)}"
                                                isAllDoneToday -> "Đã xong hết việc hôm nay!"
                                                else -> "Chưa có sự kiện hôm nay hoặc sắp tới"
                                            },
                                            color = Color.White,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Text(
                                            text = when {
                                                isShowingToday ->
                                                    "${digest.pendingTasks.size} sự kiện đang chờ từ $involvedRoadmapCount lộ trình (tự ẩn khi hoàn thành)"
                                                isShowingNearest ->
                                                    "Hôm nay trống • Còn ${digest.daysUntilTarget} ngày • ${digest.pendingTasks.size} sự kiện từ $involvedRoadmapCount lộ trình"
                                                isAllDoneToday ->
                                                    "${digest.completedTodayTasks.size} sự kiện hôm nay đã hoàn thành. Chưa có lịch trình sắp tới."
                                                else ->
                                                    "Chạm vào từng lộ trình ở trên hoặc bấm 'Tạo với AI' để lên kế hoạch mới."
                                            },
                                            color = when {
                                                isShowingToday -> Color(0xFF6EE7B7)
                                                isShowingNearest -> Color(0xFF93C5FD)
                                                else -> Color(0xFF9CA3AF)
                                            },
                                            fontSize = 12.sp,
                                            lineHeight = 17.sp
                                        )
                                    }
                                }

                                if (digest.completedTodayTasks.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    FilterChip(
                                        selected = showCompletedTodayInOverview,
                                        onClick = { showCompletedTodayInOverview = !showCompletedTodayInOverview },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (showCompletedTodayInOverview) Icons.Default.VisibilityOff else Icons.Default.CheckCircle,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        },
                                        label = {
                                            Text(
                                                if (showCompletedTodayInOverview) "Ẩn việc đã xong hôm nay (${digest.completedTodayTasks.size})"
                                                else "Đã xong hôm nay (${digest.completedTodayTasks.size})"
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = Color(0xFF065F46),
                                            selectedLabelColor = Color(0xFFA7F3D0),
                                            selectedLeadingIconColor = Color(0xFFA7F3D0),
                                            containerColor = Color(0xFF1F2937),
                                            labelColor = Color(0xFFD1D5DB),
                                            iconColor = Color(0xFF34D399)
                                        ),
                                        modifier = Modifier.testTag("btn_toggle_completed_today")
                                    )
                                }
                            }
                        }
                    }

                    if (digest.pendingTasks.isNotEmpty()) {
                        items(digest.pendingTasks, key = { "digest_${it.id}" }) { task ->
                            val parentRoadmap = roadmapById[task.roadmapId]
                            val badgeText = parentRoadmap?.let { "${it.icon} ${it.title}" }
                            RoadmapTaskCard(
                                task = task,
                                isPastDate = false,
                                roadmapBadge = badgeText,
                                onRoadmapBadgeClick = { viewModel.selectRoadmap(task.roadmapId) },
                                onToggleCompleted = { viewModel.toggleRoadmapTaskCompleted(task, context) },
                                onEdit = {
                                    taskToEdit = task
                                    showTaskDialog = true
                                },
                                onDelete = { taskToDeleteConfirm = task },
                                onToggleReminder = {
                                    val updated = task.copy(hasReminder = !task.hasReminder)
                                    viewModel.updateRoadmapTask(updated, context)
                                    Toast.makeText(
                                        context,
                                        if (updated.hasReminder) "Đã bật nhắc nhở cho việc này" else "Đã tắt nhắc nhở",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                onToggleLoudAlarm = {
                                    val nextLoud = !task.hasLoudAlarm
                                    val updated = if (nextLoud) {
                                        task.copy(hasLoudAlarm = true, hasReminder = true)
                                    } else {
                                        task.copy(hasLoudAlarm = false)
                                    }
                                    viewModel.updateRoadmapTask(updated, context)
                                    Toast.makeText(
                                        context,
                                        if (nextLoud) "🔔 Đã bật chuông báo thức to cho '${task.title}'"
                                        else "🔕 Đã hủy chuông to cho '${task.title}'",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            )
                        }
                    }

                    if (showCompletedTodayInOverview && digest.completedTodayTasks.isNotEmpty()) {
                        item(key = "completed_today_header") {
                            Text(
                                text = "✅ Đã xong hôm nay (${digest.completedTodayTasks.size})",
                                color = Color(0xFF6EE7B7),
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                            )
                        }
                        items(digest.completedTodayTasks, key = { "done_today_${it.id}" }) { task ->
                            val parentRoadmap = roadmapById[task.roadmapId]
                            val badgeText = parentRoadmap?.let { "${it.icon} ${it.title}" }
                            RoadmapTaskCard(
                                task = task,
                                isPastDate = false,
                                roadmapBadge = badgeText,
                                onRoadmapBadgeClick = { viewModel.selectRoadmap(task.roadmapId) },
                                onToggleCompleted = { viewModel.toggleRoadmapTaskCompleted(task, context) },
                                onEdit = {
                                    taskToEdit = task
                                    showTaskDialog = true
                                },
                                onDelete = { taskToDeleteConfirm = task },
                                onToggleReminder = {
                                    val updated = task.copy(hasReminder = !task.hasReminder)
                                    viewModel.updateRoadmapTask(updated, context)
                                },
                                onToggleLoudAlarm = {
                                    val nextLoud = !task.hasLoudAlarm
                                    val updated = if (nextLoud) {
                                        task.copy(hasLoudAlarm = true, hasReminder = true)
                                    } else {
                                        task.copy(hasLoudAlarm = false)
                                    }
                                    viewModel.updateRoadmapTask(updated, context)
                                }
                            )
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(40.dp))
                    }
                }
            } else {
                val current = selectedRoadmap!!
                val completedCount = tasks.count { it.isCompleted }
                val totalCount = tasks.size
                val progress = if (totalCount > 0) completedCount.toFloat() / totalCount.toFloat() else 0f
                val hiddenPastOrDoneCount = remember(tasks, todayDateStr) {
                    tasks.count { NotesViewModel.isRoadmapTaskAutoHidden(it, todayDateStr) }
                }
                val hiddenPastPendingCount = remember(tasks, todayDateStr) {
                    tasks.count { !it.isCompleted && NotesViewModel.isRoadmapDateBeforeToday(it.scheduledDate, todayDateStr) }
                }
                val singleDigest = remember(tasks, current.id, todayDateStr) {
                    NotesViewModel.buildRoadmapDailyDigest(tasks, setOf(current.id), todayDateStr)
                }

                val filteredTasks = when (taskFilter) {
                    "TODAY_OR_NEXT" -> singleDigest.pendingTasks
                    "COMPLETED" -> tasks.filter { it.isCompleted }
                    "PENDING" -> {
                        val pending = tasks.filter { !it.isCompleted }
                        if (showPastAndCompletedTasks) pending
                        else pending.filter { !NotesViewModel.isRoadmapDateBeforeToday(it.scheduledDate, todayDateStr) }
                    }
                    else -> {
                        if (showPastAndCompletedTasks) tasks
                        else tasks.filter { !NotesViewModel.isRoadmapTaskAutoHidden(it, todayDateStr) }
                    }
                }
                val sortedTasks = remember(filteredTasks, todayDateStr) {
                    NotesViewModel.sortRoadmapTasksNearestFirst(filteredTasks, todayDateStr)
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("roadmap_tasks_list"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Header Card of Active Roadmap
                    item {
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF1A1F2C)),
                            border = BorderStroke(1.dp, Color(0xFF059669).copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(18.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(Color(0xFF065F46)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(current.icon, fontSize = 24.sp)
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column {
                                            Text(
                                                text = current.title,
                                                color = Color.White,
                                                fontSize = 17.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = Color(0xFF047857).copy(alpha = 0.3f)
                                            ) {
                                                Text(
                                                    text = current.category,
                                                    color = Color(0xFF6EE7B7),
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }

                                    Row {
                                        IconButton(
                                            onClick = {
                                                calendarInitialDate = singleDigest.targetDate ?: todayDateStr
                                                showCalendarDialog = true
                                            },
                                            modifier = Modifier.testTag("btn_open_roadmap_calendar_single")
                                        ) {
                                            Icon(Icons.Default.CalendarMonth, contentDescription = "Xem lịch", tint = Color(0xFF34D399), modifier = Modifier.size(20.dp))
                                        }
                                        IconButton(
                                            onClick = {
                                                roadmapToEdit = current
                                                showEditRoadmapDialog = true
                                            }
                                        ) {
                                            Icon(Icons.Default.Edit, contentDescription = "Chỉnh sửa", tint = Color(0xFF9CA3AF), modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(
                                            onClick = { showDeleteConfirmDialog = current }
                                        ) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = "Xóa", tint = Color(0xFFEF4444), modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }

                                if (current.description.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = current.description,
                                        color = Color(0xFF9CA3AF),
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp
                                    )
                                }

                                Spacer(modifier = Modifier.height(14.dp))

                                // Date & Days badges
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.DateRange, contentDescription = null, tint = Color(0xFF10B981), modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Bắt đầu: ${formatDateDisplay(current.startDate)}",
                                            color = Color(0xFFE5E7EB),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Schedule, contentDescription = null, tint = Color(0xFF10B981), modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Tổng: ${current.totalDays} ngày",
                                            color = Color(0xFFE5E7EB),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(14.dp))

                                // Progress Bar
                                Column {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Tiến độ thực hiện", color = Color(0xFF9CA3AF), fontSize = 12.sp)
                                        Text(
                                            "$completedCount/$totalCount hoàn thành (${(progress * 100).toInt()}%)",
                                            color = Color(0xFF34D399),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    LinearProgressIndicator(
                                        progress = { progress },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(8.dp)
                                            .clip(RoundedCornerShape(4.dp)),
                                        color = Color(0xFF10B981),
                                        trackColor = Color(0xFF2E384D)
                                    )
                                }

                                Spacer(modifier = Modifier.height(14.dp))

                                // Action Buttons Row
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            initialAiPromptForDialog = "Tôi đang thực hiện lộ trình: ${current.title}. Hãy giúp tôi tối ưu hoặc tư vấn thêm các lưu ý quan trọng:"
                                            showAiPlannerDialog = true
                                        },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, Color(0xFF059669)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF34D399))
                                    ) {
                                        Icon(Icons.Default.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Chat cùng AI", fontSize = 12.sp)
                                    }

                                    Button(
                                        onClick = {
                                            taskToEdit = null
                                            showTaskDialog = true
                                        },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669), contentColor = Color.White)
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Thêm việc", fontSize = 12.sp)
                                    }
                                }

                                if (tasks.isNotEmpty()) {
                                    val loudCount = tasks.count { it.hasLoudAlarm }
                                    val allLoud = loudCount == tasks.size
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (loudCount > 0) Color(0xFF7F1D1D).copy(alpha = 0.28f) else Color(0xFF141821),
                                        border = BorderStroke(
                                            1.dp,
                                            if (loudCount > 0) Color(0xFFEF4444).copy(alpha = 0.45f) else Color(0xFF2D3748)
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = if (loudCount > 0) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone,
                                                    contentDescription = "Chuông báo thức to (quan trọng)",
                                                    tint = if (loudCount > 0) Color(0xFFFCA5A5) else Color(0xFF9CA3AF),
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Column {
                                                    Text(
                                                        text = "Chuông báo thức to (quan trọng)",
                                                        color = Color.White,
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                    Text(
                                                        text = "Đang bật cho $loudCount/$totalCount mốc công việc",
                                                        color = if (loudCount > 0) Color(0xFFFCA5A5) else Color(0xFF9CA3AF),
                                                        fontSize = 11.sp
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Button(
                                                    onClick = {
                                                        viewModel.setRoadmapAllTasksLoudAlarm(current.id, true, context)
                                                        Toast.makeText(
                                                            context,
                                                            "🔔 Đã bật chuông báo thức to cho tất cả $totalCount công việc!",
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    },
                                                    enabled = !allLoud,
                                                    shape = RoundedCornerShape(10.dp),
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = Color(0xFFDC2626),
                                                        contentColor = Color.White,
                                                        disabledContainerColor = Color(0xFF7F1D1D).copy(alpha = 0.5f),
                                                        disabledContentColor = Color(0xFFFCA5A5)
                                                    ),
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .heightIn(min = 48.dp)
                                                        .testTag("btn_roadmap_loud_alarm_apply_all")
                                                ) {
                                                    Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(15.dp))
                                                    Spacer(modifier = Modifier.width(5.dp))
                                                    Text(
                                                        text = if (allLoud) "Đã bật tất cả" else "Áp dụng tất cả",
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }

                                                OutlinedButton(
                                                    onClick = {
                                                        viewModel.setRoadmapAllTasksLoudAlarm(current.id, false, context)
                                                        Toast.makeText(
                                                            context,
                                                            "🔕 Đã hủy chuông to tất cả (chuyển về thông báo thường)",
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    },
                                                    enabled = loudCount > 0,
                                                    shape = RoundedCornerShape(10.dp),
                                                    border = BorderStroke(
                                                        1.dp,
                                                        if (loudCount > 0) Color(0xFFEF4444).copy(alpha = 0.7f) else Color(0xFF374151)
                                                    ),
                                                    colors = ButtonDefaults.outlinedButtonColors(
                                                        contentColor = Color(0xFFFCA5A5),
                                                        disabledContentColor = Color(0xFF6B7280)
                                                    ),
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .heightIn(min = 48.dp)
                                                        .testTag("btn_roadmap_loud_alarm_cancel_all")
                                                ) {
                                                    Icon(Icons.Default.NotificationsOff, contentDescription = null, modifier = Modifier.size(15.dp))
                                                    Spacer(modifier = Modifier.width(5.dp))
                                                    Text(
                                                        text = "Hủy chuông to tất cả",
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.SemiBold,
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

                    // Filter Chips Bar
                    item {
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = taskFilter == "TODAY_OR_NEXT",
                                onClick = { taskFilter = "TODAY_OR_NEXT" },
                                label = {
                                    Text(
                                        if (singleDigest.isToday && singleDigest.pendingTasks.isNotEmpty()) {
                                            "Hôm nay (${singleDigest.pendingTasks.size})"
                                        } else if (!singleDigest.isToday && singleDigest.targetDate != null) {
                                            "Gần nhất (${singleDigest.pendingTasks.size})"
                                        } else {
                                            "Hôm nay / Gần nhất"
                                        }
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Color(0xFF047857),
                                    selectedLabelColor = Color.White,
                                    containerColor = Color(0xFF1F2937),
                                    labelColor = Color(0xFF9CA3AF)
                                ),
                                modifier = Modifier.testTag("btn_filter_roadmap_today_or_next")
                            )
                            FilterChip(
                                selected = taskFilter == "ALL",
                                onClick = { taskFilter = "ALL" },
                                label = { Text("Tất cả ($totalCount)") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Color(0xFF047857),
                                    selectedLabelColor = Color.White,
                                    containerColor = Color(0xFF1F2937),
                                    labelColor = Color(0xFF9CA3AF)
                                )
                            )
                            FilterChip(
                                selected = taskFilter == "PENDING",
                                onClick = { taskFilter = "PENDING" },
                                label = { Text("Cần làm (${totalCount - completedCount})") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Color(0xFF047857),
                                    selectedLabelColor = Color.White,
                                    containerColor = Color(0xFF1F2937),
                                    labelColor = Color(0xFF9CA3AF)
                                )
                            )
                            FilterChip(
                                selected = taskFilter == "COMPLETED",
                                onClick = { taskFilter = "COMPLETED" },
                                label = { Text("Đã xong ($completedCount)") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Color(0xFF047857),
                                    selectedLabelColor = Color.White,
                                    containerColor = Color(0xFF1F2937),
                                    labelColor = Color(0xFF9CA3AF)
                                )
                            )
                            val toggleCount = if (taskFilter == "PENDING") hiddenPastPendingCount else hiddenPastOrDoneCount
                            if ((taskFilter == "ALL" || taskFilter == "PENDING") && (toggleCount > 0 || showPastAndCompletedTasks)) {
                                FilterChip(
                                    selected = showPastAndCompletedTasks,
                                    onClick = { showPastAndCompletedTasks = !showPastAndCompletedTasks },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (showPastAndCompletedTasks) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            if (showPastAndCompletedTasks) "Ẩn mốc đã qua ($toggleCount)"
                                            else "Hiện mốc đã qua ($toggleCount)"
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color(0xFF1E3A8A),
                                        selectedLabelColor = Color(0xFFBFDBFE),
                                        selectedLeadingIconColor = Color(0xFFBFDBFE),
                                        containerColor = Color(0xFF1F2937),
                                        labelColor = Color(0xFF93C5FD),
                                        iconColor = Color(0xFF93C5FD)
                                    ),
                                    modifier = Modifier.testTag("btn_toggle_past_roadmap_tasks")
                                )
                            }
                        }
                    }

                    if (taskFilter == "TODAY_OR_NEXT" && singleDigest.pendingTasks.isNotEmpty()) {
                        item(key = "single_roadmap_digest_caption") {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (singleDigest.isToday) Color(0xFF065F46).copy(alpha = 0.28f) else Color(0xFF1E3A8A).copy(alpha = 0.28f),
                                border = BorderStroke(
                                    1.dp,
                                    if (singleDigest.isToday) Color(0xFF10B981).copy(alpha = 0.4f) else Color(0xFF60A5FA).copy(alpha = 0.4f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = if (singleDigest.isToday) {
                                        "📅 Đang hiển thị sự kiện hôm nay (${formatDateDisplay(todayDateStr)})"
                                    } else {
                                        "⏭️ Hôm nay trống — Hiển thị ngày sắp tới gần nhất: ${formatDateDisplay(singleDigest.targetDate!!)} (Còn ${singleDigest.daysUntilTarget} ngày)"
                                    },
                                    color = if (singleDigest.isToday) Color(0xFF6EE7B7) else Color(0xFF93C5FD),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }

                    // Task Items grouped by Phase or chronological
                    if (filteredTasks.isEmpty()) {
                        item {
                            val hiddenHereCount = if (taskFilter == "PENDING") hiddenPastPendingCount else hiddenPastOrDoneCount
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = when {
                                        taskFilter == "TODAY_OR_NEXT" ->
                                            "Hôm nay và sắp tới chưa có sự kiện nào đang chờ trong lộ trình này."
                                        taskFilter == "COMPLETED" -> "Chưa có công việc nào hoàn thành."
                                        hiddenHereCount > 0 && !showPastAndCompletedTasks ->
                                            "Tất cả $hiddenHereCount mốc đã qua ngày hoặc đã thông báo hoàn thành và đang được ẩn."
                                        else -> "Không có công việc nào trong mục này."
                                    },
                                    color = Color(0xFF9CA3AF),
                                    fontSize = 14.sp,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                                if (taskFilter == "TODAY_OR_NEXT" && totalCount > 0) {
                                    OutlinedButton(
                                        onClick = { taskFilter = "ALL" },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, Color(0xFF34D399)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF6EE7B7))
                                    ) {
                                        Text("Xem toàn bộ ($totalCount)", fontWeight = FontWeight.SemiBold)
                                    }
                                } else if (taskFilter != "COMPLETED" && hiddenHereCount > 0 && !showPastAndCompletedTasks) {
                                    OutlinedButton(
                                        onClick = { showPastAndCompletedTasks = true },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, Color(0xFF60A5FA)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF93C5FD)),
                                        modifier = Modifier.testTag("btn_show_past_roadmap_tasks_empty")
                                    ) {
                                        Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Hiện $hiddenHereCount mốc đã qua", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    } else {
                        // Hiển thị chung 1 danh sách thống nhất (cả việc AI tạo và việc tự thêm), xếp ngày gần nhất lên trước
                        items(sortedTasks, key = { it.id }) { task ->
                            val isPastTask = NotesViewModel.isRoadmapDateBeforeToday(task.scheduledDate, todayDateStr)
                            RoadmapTaskCard(
                                task = task,
                                isPastDate = isPastTask,
                                onToggleCompleted = { viewModel.toggleRoadmapTaskCompleted(task, context) },
                                onEdit = {
                                    taskToEdit = task
                                    showTaskDialog = true
                                },
                                onDelete = { taskToDeleteConfirm = task },
                                onToggleReminder = {
                                    val updated = task.copy(hasReminder = !task.hasReminder)
                                    viewModel.updateRoadmapTask(updated, context)
                                    Toast.makeText(
                                        context,
                                        if (updated.hasReminder) "Đã bật nhắc nhở cho việc này" else "Đã tắt nhắc nhở",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                onToggleLoudAlarm = {
                                    val nextLoud = !task.hasLoudAlarm
                                    val updated = if (nextLoud) {
                                        task.copy(hasLoudAlarm = true, hasReminder = true)
                                    } else {
                                        task.copy(hasLoudAlarm = false)
                                    }
                                    viewModel.updateRoadmapTask(updated, context)
                                    Toast.makeText(
                                        context,
                                        if (nextLoud) "🔔 Đã bật chuông báo thức to cho '${task.title}'"
                                        else "🔕 Đã hủy chuông to cho '${task.title}'",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            )
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(40.dp))
                    }
                }
            }
        }
    }

    // --- DIALOGS ---
    if (showAiPlannerDialog) {
        AiRoadmapPlannerDialog(
            viewModel = viewModel,
            initialPrompt = initialAiPromptForDialog,
            onDismiss = { showAiPlannerDialog = false },
            onRoadmapSaved = {
                showAiPlannerDialog = false
            }
        )
    }

    val taskDialogRoadmap = prefilledRoadmapForNewTask
        ?: selectedRoadmap
        ?: taskToEdit?.let { roadmapById[it.roadmapId] }
        ?: displayedRoadmaps.firstOrNull()
        ?: roadmaps.firstOrNull()
    val selectableRoadmapsForAdd = if (taskToEdit == null && selectedRoadmap == null) {
        displayedRoadmaps.ifEmpty { roadmaps }
    } else {
        emptyList()
    }

    if (showCalendarDialog) {
        val scopedRoadmaps = if (showPastRoadmaps) roadmaps else activeRoadmaps
        RoadmapCalendarDialog(
            allRoadmaps = scopedRoadmaps.ifEmpty { roadmaps },
            allTasks = allRoadmapTasks,
            selectedRoadmap = selectedRoadmap,
            todayDateStr = todayDateStr,
            initialSelectedDate = calendarInitialDate ?: todayDateStr,
            roadmapById = roadmapById,
            onDismiss = { showCalendarDialog = false },
            onAddEventOnDate = { dateStr, defaultRoadmap ->
                if (roadmaps.isEmpty()) {
                    Toast.makeText(context, "Hãy tạo ít nhất 1 lộ trình trước khi thêm sự kiện!", Toast.LENGTH_SHORT).show()
                } else {
                    taskToEdit = null
                    prefilledDateForNewTask = dateStr
                    prefilledRoadmapForNewTask = defaultRoadmap
                    showTaskDialog = true
                }
            },
            onSelectRoadmap = { roadmapId ->
                showCalendarDialog = false
                viewModel.selectRoadmap(roadmapId)
            },
            onToggleCompleted = { task -> viewModel.toggleRoadmapTaskCompleted(task, context) },
            onEditTask = { task ->
                taskToEdit = task
                prefilledDateForNewTask = null
                prefilledRoadmapForNewTask = null
                showTaskDialog = true
            },
            onDeleteTask = { task -> taskToDeleteConfirm = task },
            onToggleReminder = { task ->
                val updated = task.copy(hasReminder = !task.hasReminder)
                viewModel.updateRoadmapTask(updated, context)
                Toast.makeText(
                    context,
                    if (updated.hasReminder) "Đã bật nhắc nhở cho việc này" else "Đã tắt nhắc nhở",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onToggleLoudAlarm = { task ->
                val nextLoud = !task.hasLoudAlarm
                val updated = if (nextLoud) {
                    task.copy(hasLoudAlarm = true, hasReminder = true)
                } else {
                    task.copy(hasLoudAlarm = false)
                }
                viewModel.updateRoadmapTask(updated, context)
                Toast.makeText(
                    context,
                    if (nextLoud) "🔔 Đã bật chuông báo thức to cho '${task.title}'"
                    else "🔕 Đã hủy chuông to cho '${task.title}'",
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
    }

    if (showTaskDialog && taskDialogRoadmap != null) {
        AddEditRoadmapTaskDialog(
            roadmap = taskDialogRoadmap,
            task = taskToEdit,
            availableRoadmaps = selectableRoadmapsForAdd,
            initialDateOverride = prefilledDateForNewTask,
            onDismiss = {
                showTaskDialog = false
                prefilledDateForNewTask = null
                prefilledRoadmapForNewTask = null
            },
            onSave = { newTask ->
                if (taskToEdit == null) {
                    viewModel.addCustomRoadmapTask(newTask, context)
                } else {
                    viewModel.updateRoadmapTask(newTask, context)
                }
                showTaskDialog = false
                prefilledDateForNewTask = null
                prefilledRoadmapForNewTask = null
            },
            onApplyLoudAlarmAll = { enableLoud ->
                viewModel.setRoadmapAllTasksLoudAlarm(taskDialogRoadmap.id, enableLoud, context)
                Toast.makeText(
                    context,
                    if (enableLoud) "🔔 Đã áp dụng chuông báo thức to cho tất cả công việc trong lộ trình!"
                    else "🔕 Đã hủy chuông báo thức to cho tất cả công việc trong lộ trình!",
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
    }

    if (showEditRoadmapDialog && roadmapToEdit != null) {
        EditRoadmapInfoDialog(
            roadmap = roadmapToEdit!!,
            onDismiss = { showEditRoadmapDialog = false },
            onSave = { updated ->
                viewModel.updateRoadmap(updated, context)
                showEditRoadmapDialog = false
            }
        )
    }

    if (showDeleteConfirmDialog != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = null },
            title = { Text("Xác nhận xóa lộ trình") },
            text = { Text("Bạn có chắc chắn muốn xóa toàn bộ lộ trình '${showDeleteConfirmDialog?.title}' cùng tất cả các mốc công việc và báo thức liên quan?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val toDelete = showDeleteConfirmDialog
                        showDeleteConfirmDialog = null
                        if (toDelete != null) {
                            viewModel.deleteRoadmap(toDelete, context)
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFEF4444))
                ) {
                    Text("Xóa lộ trình", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmDialog = null }) {
                    Text("Hủy")
                }
            }
        )
    }

    if (taskToDeleteConfirm != null) {
        AlertDialog(
            onDismissRequest = { taskToDeleteConfirm = null },
            title = { Text("Xóa công việc") },
            text = { Text("Bạn có muốn xóa mốc công việc '${taskToDeleteConfirm?.title}'?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val t = taskToDeleteConfirm
                        taskToDeleteConfirm = null
                        if (t != null) {
                            viewModel.deleteRoadmapTask(t, context)
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFEF4444))
                ) {
                    Text("Xóa", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { taskToDeleteConfirm = null }) {
                    Text("Hủy")
                }
            }
        )
    }
}

@Composable
fun RoadmapTaskCard(
    task: RoadmapTask,
    isPastDate: Boolean = false,
    roadmapBadge: String? = null,
    onRoadmapBadgeClick: (() -> Unit)? = null,
    onToggleCompleted: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleReminder: () -> Unit,
    onToggleLoudAlarm: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isDone = task.isCompleted
    var expanded by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isDone || isPastDate) Color(0xFF14171E) else Color(0xFF1E222D)
        ),
        border = BorderStroke(
            1.dp,
            if (isDone || isPastDate) Color(0xFF262E3D) else if (task.priority == "Cao") Color(0xFFDC2626).copy(alpha = 0.5f) else Color(0xFF333D50)
        ),
        modifier = modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
            .testTag("roadmap_task_card_${task.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            if (!roadmapBadge.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFF065F46).copy(alpha = 0.4f),
                    border = BorderStroke(0.5.dp, Color(0xFF34D399).copy(alpha = 0.45f)),
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .then(
                            if (onRoadmapBadgeClick != null) Modifier.clickable { onRoadmapBadgeClick() }
                            else Modifier
                        )
                        .testTag("roadmap_task_source_badge_${task.id}")
                ) {
                    Text(
                        text = roadmapBadge,
                        color = Color(0xFFA7F3D0),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Checkbox
                Checkbox(
                    checked = isDone,
                    onCheckedChange = { onToggleCompleted() },
                    colors = CheckboxDefaults.colors(
                        checkedColor = Color(0xFF10B981),
                        uncheckedColor = Color(0xFF6B7280),
                        checkmarkColor = Color.White
                    ),
                    modifier = Modifier.size(24.dp)
                )

                Spacer(modifier = Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = Color(0xFF10B981).copy(alpha = 0.2f)
                        ) {
                            Text(
                                text = "Ngày ${task.dayOffset + 1} (${formatDateDisplay(task.scheduledDate)})",
                                color = Color(0xFF6EE7B7),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(6.dp))

                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = Color(0xFF374151)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.AccessTime, contentDescription = null, tint = Color(0xFFD1D5DB), modifier = Modifier.size(11.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = task.scheduledTime,
                                    color = Color(0xFFD1D5DB),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        if (isPastDate && !isDone) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = Color(0xFF374151).copy(alpha = 0.7f)
                            ) {
                                Text(
                                    text = "Đã qua ngày",
                                    color = Color(0xFF9CA3AF),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                        }

                        if (task.priority == "Cao") {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = Color(0xFF7F1D1D).copy(alpha = 0.5f)
                            ) {
                                Text(
                                    text = "Ưu tiên cao",
                                    color = Color(0xFFFCA5A5),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = task.title,
                        color = if (isDone) Color(0xFF6B7280) else Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = if (isDone) TextDecoration.LineThrough else TextDecoration.None
                    )
                }

                IconButton(
                    onClick = onToggleReminder,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = if (task.hasReminder) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff,
                        contentDescription = "Nhắc nhở",
                        tint = if (task.hasReminder) Color(0xFFFBBF24) else Color(0xFF4B5563),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (task.instruction.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = task.instruction,
                    color = if (isDone) Color(0xFF4B5563) else Color(0xFF9CA3AF),
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    Divider(color = Color(0xFF262E3D), thickness = 0.5.dp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (task.hasLoudAlarm) Color(0xFF7F1D1D).copy(alpha = 0.45f) else Color(0xFF1F2937),
                            border = BorderStroke(
                                1.dp,
                                if (task.hasLoudAlarm) Color(0xFFEF4444).copy(alpha = 0.6f) else Color(0xFF374151)
                            ),
                            modifier = Modifier
                                .clickable { onToggleLoudAlarm() }
                                .testTag("roadmap_task_loud_toggle_${task.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (task.hasLoudAlarm) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone,
                                    contentDescription = if (task.hasLoudAlarm) "Chuông báo thức to" else "Thông báo thường",
                                    tint = if (task.hasLoudAlarm) Color(0xFFFCA5A5) else Color(0xFF9CA3AF),
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (task.hasLoudAlarm) "Chuông to: BẬT" else "Chuông to: TẮT",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (task.hasLoudAlarm) Color(0xFFFCA5A5) else Color(0xFF9CA3AF)
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = onEdit) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Chỉnh sửa", fontSize = 12.sp)
                            }
                            TextButton(
                                onClick = onDelete,
                                colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFEF4444))
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Xóa", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            if (task.hasLoudAlarm) {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color(0xFF7F1D1D).copy(alpha = 0.35f),
                    border = BorderStroke(0.5.dp, Color(0xFFEF4444).copy(alpha = 0.5f)),
                    modifier = Modifier.clickable { onToggleLoudAlarm() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.NotificationsActive,
                            contentDescription = "Chuông báo thức to",
                            tint = Color(0xFFFCA5A5),
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Chuông báo thức to (quan trọng)",
                            color = Color(0xFFFCA5A5),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun RoadmapEmptyState(
    onSelectPreset: (String) -> Unit,
    onOpenAiChat: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(20.dp))
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            listOf(Color(0xFF10B981).copy(alpha = 0.3f), Color(0xFF047857).copy(alpha = 0.05f))
                        )
                    )
                    .border(2.dp, Color(0xFF34D399), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text("🌱", fontSize = 38.sp)
            }
        }

        item {
            Text(
                text = "Lập Lộ trình & Lịch trình Đa tháng với AI",
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Bạn muốn theo dõi quy trình trồng trọt nhiều tháng, phượt xuyên Việt 1 tháng, kế hoạch học tập hay chăm sóc gia đình? AI sẽ chia nhỏ từng mốc ngày, giờ và hẹn giờ báo thức chuẩn xác!",
                color = Color(0xFF9CA3AF),
                fontSize = 13.sp,
                lineHeight = 19.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }

        item {
            Button(
                onClick = onOpenAiChat,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF10B981),
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("btn_empty_create_ai_roadmap")
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Chat với AI để lập kế hoạch ngay", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }

        item {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "💡 GỢI Ý MẪU LỘ TRÌNH PHỔ BIẾN (NHẤN ĐỂ TẠO NHANH)",
                color = Color(0xFF6EE7B7),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }

        val presets = listOf(
            Triple("🌽 Trồng ngô lai năng suất cao (90 ngày)", "Lập lịch trình canh tác và bón phân cho vụ trồng ngô lai 90 ngày từ làm đất, bón lót, tỉa dặm đến thu hoạch.", "Nông nghiệp"),
            Triple("🛵 Phượt Xuyên Việt 30 ngày (Bắc - Nam)", "Lập lịch trình du lịch phượt khắp Việt Nam trong vòng 1 tháng từ Hà Nội qua các tỉnh miền Trung đến Đất Mũi Cà Mau.", "Du lịch"),
            Triple("🌾 Canh tác lúa nước chất lượng cao (100 ngày)", "Tạo lịch chăm sóc lúa nước 100 ngày gồm các đợt bón phân đón đòng, phòng sâu rầy và ngày gặt.", "Nông nghiệp"),
            Triple("📚 Tự học Tiếng Anh giao tiếp cấp tốc (60 ngày)", "Lập lộ trình tự học tiếng Anh giao tiếp và từ vựng trong vòng 2 tháng.", "Học tập"),
            Triple("🏋️ Lộ trình Giảm mỡ & Rèn thể lực (60 ngày)", "Lập kế hoạch tập luyện thể thao và dinh dưỡng cải thiện sức khỏe trong 2 tháng.", "Sức khỏe")
        )

        items(presets) { (title, prompt, category) ->
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E222D)),
                border = BorderStroke(1.dp, Color(0xFF374151)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectPreset(prompt) }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = prompt,
                            color = Color(0xFF9CA3AF),
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        Icons.Default.ArrowForwardIos,
                        contentDescription = null,
                        tint = Color(0xFF10B981),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun AddEditRoadmapTaskDialog(
    roadmap: Roadmap,
    task: RoadmapTask?,
    availableRoadmaps: List<Roadmap> = emptyList(),
    initialDateOverride: String? = null,
    onDismiss: () -> Unit,
    onSave: (RoadmapTask) -> Unit,
    onApplyLoudAlarmAll: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val todayDefaultStr = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    var targetRoadmap by remember(roadmap, availableRoadmaps) { mutableStateOf(roadmap) }
    val initialDate = remember(task, targetRoadmap.startDate, todayDefaultStr, initialDateOverride) {
        task?.scheduledDate
            ?: initialDateOverride
            ?: if (targetRoadmap.startDate >= todayDefaultStr) targetRoadmap.startDate else todayDefaultStr
    }
    var title by remember { mutableStateOf(task?.title ?: "") }
    var instruction by remember { mutableStateOf(task?.instruction ?: "") }
    val preservedPhase = remember(task) { task?.phase ?: "" }
    var scheduledDate by remember { mutableStateOf(initialDate) }
    var scheduledTime by remember { mutableStateOf(task?.scheduledTime ?: "08:00") }
    var priority by remember { mutableStateOf(task?.priority ?: "Bình thường") }
    var hasReminder by remember { mutableStateOf(task?.hasReminder ?: true) }
    var hasLoudAlarm by remember { mutableStateOf(task?.hasLoudAlarm ?: false) }
    var isCompleted by remember(task) { mutableStateOf(task?.isCompleted ?: false) }

    val cal = Calendar.getInstance()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (task == null) "Thêm công việc vào lộ trình" else "Chỉnh sửa công việc") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (task == null && availableRoadmaps.size > 1) {
                    Text(
                        text = "Chọn lộ trình lưu sự kiện:",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF9CA3AF)
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(availableRoadmaps, key = { it.id }) { rm ->
                            val isChosen = rm.id == targetRoadmap.id
                            FilterChip(
                                selected = isChosen,
                                onClick = { targetRoadmap = rm },
                                label = {
                                    Text(
                                        text = "${rm.icon} ${rm.title}",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        fontSize = 12.sp
                                    )
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Tên công việc") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Date button
                    OutlinedButton(
                        onClick = {
                            val parts = scheduledDate.split("-")
                            val y = parts.getOrNull(0)?.toIntOrNull() ?: cal.get(Calendar.YEAR)
                            val m = (parts.getOrNull(1)?.toIntOrNull() ?: (cal.get(Calendar.MONTH) + 1)) - 1
                            val d = parts.getOrNull(2)?.toIntOrNull() ?: cal.get(Calendar.DAY_OF_MONTH)

                            DatePickerDialog(context, { _, year, month, dayOfMonth ->
                                scheduledDate = String.format(Locale.getDefault(), "%04d-%02d-%02d", year, month + 1, dayOfMonth)
                                if (isCompleted && hasReminder) isCompleted = false
                            }, y, m, d).show()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.CalendarToday, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(formatDateDisplay(scheduledDate), fontSize = 12.sp)
                    }

                    // Time button
                    OutlinedButton(
                        onClick = {
                            val parts = scheduledTime.split(":")
                            val h = parts.getOrNull(0)?.toIntOrNull() ?: 8
                            val m = parts.getOrNull(1)?.toIntOrNull() ?: 0

                            TimePickerDialog(context, { _, hourOfDay, minute ->
                                scheduledTime = String.format(Locale.getDefault(), "%02d:%02d", hourOfDay, minute)
                                if (isCompleted && hasReminder) isCompleted = false
                            }, h, m, true).show()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.AccessTime, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(scheduledTime, fontSize = 12.sp)
                    }
                }

                OutlinedTextField(
                    value = instruction,
                    onValueChange = { instruction = it },
                    label = { Text("Hướng dẫn / Lưu ý chi tiết") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Bật chuông / thông báo nhắc nhở", fontSize = 13.sp)
                    Switch(
                        checked = hasReminder,
                        onCheckedChange = { hasReminder = it }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Chuông báo thức to (quan trọng)", fontSize = 13.sp)
                    Switch(
                        checked = hasLoudAlarm,
                        onCheckedChange = {
                            hasLoudAlarm = it
                            if (it) hasReminder = true
                        }
                    )
                }

                if (task != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Đã hoàn thành", fontSize = 13.sp)
                            Text(
                                text = if (isCompleted) "Tắt nếu muốn hẹn nhắc lại mốc này" else "Đang bật lịch chờ nhắc nhở",
                                fontSize = 11.sp,
                                color = Color(0xFF9CA3AF)
                            )
                        }
                        Switch(
                            checked = isCompleted,
                            onCheckedChange = { isCompleted = it }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            hasLoudAlarm = true
                            hasReminder = true
                            onApplyLoudAlarmAll(true)
                        },
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = Color(0xFF7F1D1D).copy(alpha = 0.6f),
                            contentColor = Color(0xFFFEE2E2)
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("btn_dialog_loud_alarm_apply_all")
                    ) {
                        Text(
                            text = "Áp dụng tất cả",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            hasLoudAlarm = false
                            onApplyLoudAlarmAll(false)
                        },
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, Color(0xFF4B5563)),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("btn_dialog_loud_alarm_cancel_all")
                    ) {
                        Text(
                            text = "Hủy chuông to tất cả",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isBlank()) {
                        Toast.makeText(context, "Vui lòng nhập tên công việc", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
                    val startCal = Calendar.getInstance()
                    val targetCal = Calendar.getInstance()
                    try {
                        startCal.time = sdf.parse(targetRoadmap.startDate) ?: Date()
                        targetCal.time = sdf.parse(scheduledDate) ?: Date()
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                    val diffDays = ((targetCal.timeInMillis - startCal.timeInMillis) / (1000 * 60 * 60 * 24)).toInt().coerceAtLeast(0)

                    val updated = task?.copy(
                        title = title.trim(),
                        instruction = instruction.trim(),
                        phase = preservedPhase,
                        scheduledDate = scheduledDate,
                        scheduledTime = scheduledTime,
                        dayOffset = diffDays,
                        priority = priority,
                        hasReminder = hasReminder,
                        hasLoudAlarm = hasLoudAlarm,
                        isCompleted = isCompleted,
                        completedAt = if (isCompleted) (task.completedAt ?: System.currentTimeMillis()) else null
                    ) ?: RoadmapTask(
                        roadmapId = targetRoadmap.id,
                        dayOffset = diffDays,
                        scheduledDate = scheduledDate,
                        scheduledTime = scheduledTime,
                        title = title.trim(),
                        instruction = instruction.trim(),
                        phase = "",
                        priority = priority,
                        hasReminder = hasReminder,
                        hasLoudAlarm = hasLoudAlarm
                    )
                    onSave(updated)
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981))
            ) {
                Text("Lưu công việc", fontWeight = FontWeight.Bold)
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
fun EditRoadmapInfoDialog(
    roadmap: Roadmap,
    onDismiss: () -> Unit,
    onSave: (Roadmap) -> Unit
) {
    val context = LocalContext.current
    var title by remember { mutableStateOf(roadmap.title) }
    var description by remember { mutableStateOf(roadmap.description) }
    var category by remember { mutableStateOf(roadmap.category) }
    var icon by remember { mutableStateOf(roadmap.icon) }
    var totalDaysStr by remember { mutableStateOf(roadmap.totalDays.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chỉnh sửa lộ trình") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = icon,
                        onValueChange = { icon = it },
                        label = { Text("Icon") },
                        modifier = Modifier.width(70.dp),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Tên lộ trình") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }

                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("Lĩnh vực (Nông nghiệp, Du lịch, Học tập...)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = totalDaysStr,
                    onValueChange = { totalDaysStr = it },
                    label = { Text("Tổng số ngày") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Mô tả tóm tắt") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isBlank()) {
                        Toast.makeText(context, "Vui lòng nhập tên lộ trình", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    val days = totalDaysStr.toIntOrNull() ?: roadmap.totalDays
                    val updated = roadmap.copy(
                        title = title.trim(),
                        icon = icon.ifBlank { "🌱" },
                        category = category.ifBlank { "Khác" },
                        totalDays = days,
                        description = description.trim()
                    )
                    onSave(updated)
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981))
            ) {
                Text("Lưu thay đổi", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Hủy")
            }
        }
    )
}

fun formatDateDisplay(dateStr: String): String {
    return try {
        val sdfIn = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val date = sdfIn.parse(dateStr)
        if (date != null) {
            val sdfOut = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
            sdfOut.format(date)
        } else {
            dateStr
        }
    } catch (e: Exception) {
        dateStr
    }
}

@Composable
fun RoadmapCalendarDialog(
    allRoadmaps: List<Roadmap>,
    allTasks: List<RoadmapTask>,
    selectedRoadmap: Roadmap?,
    todayDateStr: String,
    initialSelectedDate: String,
    roadmapById: Map<String, Roadmap>,
    onDismiss: () -> Unit,
    onAddEventOnDate: (String, Roadmap?) -> Unit,
    onSelectRoadmap: (String) -> Unit,
    onToggleCompleted: (RoadmapTask) -> Unit,
    onEditTask: (RoadmapTask) -> Unit,
    onDeleteTask: (RoadmapTask) -> Unit,
    onToggleReminder: (RoadmapTask) -> Unit,
    onToggleLoudAlarm: (RoadmapTask) -> Unit
) {
    var selectedDateStr by remember(initialSelectedDate) { mutableStateOf(initialSelectedDate) }
    var scopeSingleRoadmap by remember(selectedRoadmap?.id) { mutableStateOf(selectedRoadmap != null) }

    val initialCal = remember(initialSelectedDate) {
        val ms = NotesViewModel.parseRoadmapDateMillis(initialSelectedDate) ?: System.currentTimeMillis()
        Calendar.getInstance().apply { timeInMillis = ms }
    }
    var displayYear by remember(initialSelectedDate) { mutableStateOf(initialCal.get(Calendar.YEAR)) }
    var displayMonth by remember(initialSelectedDate) { mutableStateOf(initialCal.get(Calendar.MONTH)) }

    val allowedRoadmapIds = remember(scopeSingleRoadmap, selectedRoadmap?.id, allRoadmaps) {
        if (scopeSingleRoadmap && selectedRoadmap != null) {
            setOf(selectedRoadmap.id)
        } else {
            allRoadmaps.map { it.id }.toSet()
        }
    }

    val scopedTasks = remember(allTasks, allowedRoadmapIds) {
        if (allowedRoadmapIds.isEmpty()) emptyList()
        else allTasks.filter { it.roadmapId in allowedRoadmapIds }
    }
    val tasksByDate = remember(scopedTasks) {
        NotesViewModel.groupRoadmapTasksByDate(scopedTasks)
    }
    val monthCells = remember(displayYear, displayMonth) {
        NotesViewModel.buildCalendarMonthCells(displayYear, displayMonth)
    }
    val monthPrefix = remember(displayYear, displayMonth) {
        String.format(Locale.US, "%04d-%02d-", displayYear, displayMonth + 1)
    }
    val monthEventCount = remember(tasksByDate, monthPrefix) {
        tasksByDate.entries
            .filter { it.key.startsWith(monthPrefix) }
            .sumOf { it.value.size }
    }
    val selectedDayTasks = tasksByDate[selectedDateStr].orEmpty()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFF131720),
            border = BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .widthIn(max = 520.dp)
                .fillMaxHeight(0.9f)
                .safeDrawingPadding()
                .testTag("roadmap_calendar_dialog")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF171D28))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "📅 Lịch Sự kiện Lộ trình",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (scopeSingleRoadmap && selectedRoadmap != null) {
                                "${selectedRoadmap.icon} ${selectedRoadmap.title}"
                            } else {
                                "Hiển thị tất cả (${allRoadmaps.size} lộ trình)"
                            },
                            color = Color(0xFF6EE7B7),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("btn_close_roadmap_calendar")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Đóng lịch", tint = Color(0xFF9CA3AF))
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (selectedRoadmap != null && allRoadmaps.size > 1) {
                        item(key = "calendar_scope_toggle") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = scopeSingleRoadmap,
                                    onClick = { scopeSingleRoadmap = true },
                                    label = { Text("${selectedRoadmap.icon} Lộ trình này", fontSize = 12.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color(0xFF065F46),
                                        selectedLabelColor = Color.White,
                                        containerColor = Color(0xFF1F2937),
                                        labelColor = Color(0xFF9CA3AF)
                                    )
                                )
                                FilterChip(
                                    selected = !scopeSingleRoadmap,
                                    onClick = { scopeSingleRoadmap = false },
                                    label = { Text("Tất cả lộ trình", fontSize = 12.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Color(0xFF065F46),
                                        selectedLabelColor = Color.White,
                                        containerColor = Color(0xFF1F2937),
                                        labelColor = Color(0xFF9CA3AF)
                                    )
                                )
                            }
                        }
                    }

                    // Month switcher bar
                    item(key = "calendar_month_bar") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            IconButton(
                                onClick = {
                                    if (displayMonth == 0) {
                                        displayMonth = 11
                                        displayYear -= 1
                                    } else {
                                        displayMonth -= 1
                                    }
                                },
                                modifier = Modifier
                                    .size(44.dp)
                                    .testTag("btn_calendar_prev_month")
                            ) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = "Tháng trước", tint = Color.White)
                            }

                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "Tháng ${displayMonth + 1} / $displayYear",
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (monthEventCount > 0) "$monthEventCount sự kiện trong tháng" else "Chưa có sự kiện trong tháng",
                                    color = if (monthEventCount > 0) Color(0xFF6EE7B7) else Color(0xFF9CA3AF),
                                    fontSize = 11.sp
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = {
                                        val todayMs = NotesViewModel.parseRoadmapDateMillis(todayDateStr) ?: System.currentTimeMillis()
                                        val tc = Calendar.getInstance().apply { timeInMillis = todayMs }
                                        displayYear = tc.get(Calendar.YEAR)
                                        displayMonth = tc.get(Calendar.MONTH)
                                        selectedDateStr = todayDateStr
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("btn_calendar_today")
                                ) {
                                    Text("Hôm nay", color = Color(0xFF60A5FA), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                                IconButton(
                                    onClick = {
                                        if (displayMonth == 11) {
                                            displayMonth = 0
                                            displayYear += 1
                                        } else {
                                            displayMonth += 1
                                        }
                                    },
                                    modifier = Modifier
                                        .size(44.dp)
                                        .testTag("btn_calendar_next_month")
                                ) {
                                    Icon(Icons.Default.ChevronRight, contentDescription = "Tháng sau", tint = Color.White)
                                }
                            }
                        }
                    }

                    // Weekday headers (T2 -> CN)
                    item(key = "calendar_weekdays") {
                        val weekdays = listOf("T2", "T3", "T4", "T5", "T6", "T7", "CN")
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            weekdays.forEachIndexed { idx, label ->
                                Box(
                                    modifier = Modifier.weight(1f),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        color = if (idx == 6) Color(0xFFFCA5A5) else Color(0xFF9CA3AF),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    // Calendar Grid (weeks)
                    item(key = "calendar_grid") {
                        val weeks = remember(monthCells) { monthCells.chunked(7) }
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            weeks.forEach { week ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    week.forEach { dateStr ->
                                        if (dateStr == null) {
                                            Spacer(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(54.dp)
                                            )
                                        } else {
                                            val dayTasks = tasksByDate[dateStr].orEmpty()
                                            val totalCount = dayTasks.size
                                            val hasPending = dayTasks.any { !it.isCompleted }
                                            val hasUrgent = dayTasks.any { !it.isCompleted && (it.priority == "Cao" || it.hasLoudAlarm) }
                                            val isSelected = dateStr == selectedDateStr
                                            val isToday = dateStr == todayDateStr
                                            val dayNum = dateStr.substringAfterLast("-").toIntOrNull()?.toString() ?: dateStr

                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = when {
                                                    isSelected -> Color(0xFF065F46)
                                                    isToday -> Color(0xFF172554)
                                                    totalCount > 0 -> Color(0xFF1B2230)
                                                    else -> Color(0xFF161A23)
                                                },
                                                border = BorderStroke(
                                                    width = if (isSelected) 1.5.dp else if (isToday) 1.dp else 0.5.dp,
                                                    color = when {
                                                        isSelected -> Color(0xFF34D399)
                                                        isToday -> Color(0xFF60A5FA)
                                                        totalCount > 0 -> Color(0xFF334155)
                                                        else -> Color(0xFF232936)
                                                    }
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 54.dp)
                                                    .clickable { selectedDateStr = dateStr }
                                                    .testTag("calendar_day_$dateStr")
                                            ) {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 2.dp, vertical = 5.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Text(
                                                        text = dayNum,
                                                        color = when {
                                                            isSelected -> Color.White
                                                            isToday -> Color(0xFF93C5FD)
                                                            totalCount > 0 -> Color(0xFFF3F4F6)
                                                            else -> Color(0xFF9CA3AF)
                                                        },
                                                        fontSize = 13.sp,
                                                        fontWeight = if (isSelected || isToday || totalCount > 0) FontWeight.Bold else FontWeight.Normal
                                                    )

                                                    if (totalCount > 0) {
                                                        Spacer(modifier = Modifier.height(3.dp))
                                                        Surface(
                                                            shape = RoundedCornerShape(6.dp),
                                                            color = when {
                                                                hasUrgent -> Color(0xFF7F1D1D).copy(alpha = 0.85f)
                                                                hasPending -> Color(0xFF047857).copy(alpha = 0.75f)
                                                                else -> Color(0xFF374151)
                                                            }
                                                        ) {
                                                            Text(
                                                                text = "$totalCount việc",
                                                                color = when {
                                                                    hasUrgent -> Color(0xFFFEE2E2)
                                                                    hasPending -> Color(0xFFA7F3D0)
                                                                    else -> Color(0xFFD1D5DB)
                                                                },
                                                                fontSize = 9.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                maxLines = 1,
                                                                softWrap = false,
                                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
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

                    // Selected Day Header + Add Event Button
                    item(key = "calendar_selected_day_header") {
                        HorizontalDivider(color = Color(0xFF262E3D), modifier = Modifier.padding(vertical = 4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = NotesViewModel.formatVietnameseDateWithWeekday(selectedDateStr),
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (selectedDateStr == todayDateStr) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = Color(0xFF1E3A8A)
                                        ) {
                                            Text(
                                                text = "Hôm nay",
                                                color = Color(0xFF93C5FD),
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = if (selectedDayTasks.isNotEmpty()) {
                                        "${selectedDayTasks.size} sự kiện trong ngày (chạm vào thẻ để xem chi tiết)"
                                    } else {
                                        "Ngày này chưa có sự kiện nào"
                                    },
                                    color = Color(0xFF9CA3AF),
                                    fontSize = 11.sp
                                )
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            Button(
                                onClick = {
                                    val defaultRoadmap = selectedRoadmap
                                        ?: selectedDayTasks.firstOrNull()?.let { roadmapById[it.roadmapId] }
                                        ?: allRoadmaps.firstOrNull()
                                    onAddEventOnDate(selectedDateStr, defaultRoadmap)
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF059669),
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .heightIn(min = 40.dp)
                                    .testTag("btn_calendar_add_event_on_day")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Thêm sự kiện", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // Selected Day Event List or Empty State
                    if (selectedDayTasks.isEmpty()) {
                        item(key = "calendar_selected_day_empty") {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = Color(0xFF181D27),
                                border = BorderStroke(1.dp, Color(0xFF283142)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(18.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Chưa có sự kiện vào ${formatDateDisplay(selectedDateStr)}",
                                        color = Color(0xFF9CA3AF),
                                        fontSize = 13.sp
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            val defaultRoadmap = selectedRoadmap ?: allRoadmaps.firstOrNull()
                                            onAddEventOnDate(selectedDateStr, defaultRoadmap)
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, Color(0xFF10B981)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF6EE7B7))
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Thêm sự kiện thủ công vào ngày này", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    } else {
                        val isPastSelectedDay = NotesViewModel.isRoadmapDateBeforeToday(selectedDateStr, todayDateStr)
                        items(selectedDayTasks, key = { "cal_${it.id}" }) { task ->
                            val parentRoadmap = roadmapById[task.roadmapId]
                            val badgeText = if (!scopeSingleRoadmap) {
                                parentRoadmap?.let { "${it.icon} ${it.title}" }
                            } else {
                                null
                            }
                            RoadmapTaskCard(
                                task = task,
                                isPastDate = isPastSelectedDay,
                                roadmapBadge = badgeText,
                                onRoadmapBadgeClick = { onSelectRoadmap(task.roadmapId) },
                                onToggleCompleted = { onToggleCompleted(task) },
                                onEdit = { onEditTask(task) },
                                onDelete = { onDeleteTask(task) },
                                onToggleReminder = { onToggleReminder(task) },
                                onToggleLoudAlarm = { onToggleLoudAlarm(task) }
                            )
                        }
                    }
                }
            }
        }
    }
}

