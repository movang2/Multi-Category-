package com.example.ui

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.MainActivity
import com.example.receivers.AppDeviceAdminReceiver
import com.example.receivers.ReminderReceiver
import com.example.data.Category
import com.example.data.Note
import com.example.data.QuickNote
import com.example.data.ShiftStation
import com.example.data.ShiftTask
import com.example.data.ShiftHandover
import com.example.data.NoteRepository
import com.example.data.AppDatabase
import com.example.utils.StorageUtils
import com.example.ai.AiScheduleService
import com.example.ai.AiScheduleStep
import com.example.ai.AiSchedulePlan
import com.example.ai.AiChatMessage
import com.example.data.Roadmap
import com.example.data.RoadmapTask
import com.example.ai.AiRoadmapPlan
import com.example.ai.AiRoadmapChatMessage
import com.example.ai.AiRoadmapTaskStep
import com.example.ai.RoadmapPlanType
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import com.example.utils.QuickNoteAlarmHelper
import com.example.data.ShiftRotationConfig
import com.example.data.ShiftDayAssignment
import com.example.utils.ShiftRotationManager
import com.example.ai.AiRotationPlan

enum class SortOrder {
    NEWEST,
    OLDEST
}

enum class QuickSortOrder {
    CREATED_DESC,
    CREATED_ASC,
    UPDATED_DESC,
    UPDATED_ASC
}

class NotesViewModel(val repository: NoteRepository, val appContext: Context? = null) : ViewModel() {

    private val prefs = appContext?.getSharedPreferences("notes_app_prefs", Context.MODE_PRIVATE)

    companion object {
        fun provideFactory(context: Context): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val appCtx = context.applicationContext
                val db = AppDatabase.getDatabase(appCtx)
                val repo = NoteRepository(db.noteDao(), db.quickNoteDao(), db.shiftDao(), db.roadmapDao())
                @Suppress("UNCHECKED_CAST")
                return NotesViewModel(repo, appCtx) as T
            }
        }

        fun resolveShiftMergePlan(
            sourceStation: ShiftStation,
            sourceTaskCount: Int,
            targetStation: ShiftStation,
            targetTaskCount: Int
        ): ShiftMergePlan {
            val keepSource = sourceTaskCount > targetTaskCount
            return if (keepSource) {
                ShiftMergePlan(
                    keptStation = sourceStation,
                    keptOriginalCount = sourceTaskCount,
                    deletedStation = targetStation,
                    deletedOriginalCount = targetTaskCount,
                    isEqualCount = false
                )
            } else {
                ShiftMergePlan(
                    keptStation = targetStation,
                    keptOriginalCount = targetTaskCount,
                    deletedStation = sourceStation,
                    deletedOriginalCount = sourceTaskCount,
                    isEqualCount = (sourceTaskCount == targetTaskCount)
                )
            }
        }

        fun isRoadmapDateBeforeToday(scheduledDate: String, todayDateStr: String): Boolean {
            if (scheduledDate.isBlank() || todayDateStr.isBlank()) return false
            return try {
                val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
                val taskDate = sdf.parse(scheduledDate.trim())
                val todayDate = sdf.parse(todayDateStr.trim())
                if (taskDate != null && todayDate != null) {
                    taskDate.before(todayDate)
                } else {
                    scheduledDate.trim() < todayDateStr.trim()
                }
            } catch (e: Exception) {
                scheduledDate.trim() < todayDateStr.trim()
            }
        }

        fun isRoadmapTaskAutoHidden(task: RoadmapTask, todayDateStr: String): Boolean {
            return task.isCompleted || isRoadmapDateBeforeToday(task.scheduledDate, todayDateStr)
        }

        fun isRoadmapEntirelyPast(roadmap: Roadmap, tasks: List<RoadmapTask>, todayDateStr: String): Boolean {
            if (tasks.isNotEmpty()) {
                return tasks.all { isRoadmapDateBeforeToday(it.scheduledDate, todayDateStr) }
            }
            return try {
                val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
                val start = sdf.parse(roadmap.startDate.trim()) ?: return false
                val cal = Calendar.getInstance().apply {
                    time = start
                    add(Calendar.DAY_OF_YEAR, (roadmap.totalDays - 1).coerceAtLeast(0))
                }
                val endDateStr = sdf.format(cal.time)
                isRoadmapDateBeforeToday(endDateStr, todayDateStr)
            } catch (e: Exception) {
                false
            }
        }

        data class RoadmapDailyDigestResult(
            val targetDate: String?,
            val isToday: Boolean,
            val daysUntilTarget: Int,
            val pendingTasks: List<RoadmapTask>,
            val completedTodayTasks: List<RoadmapTask>
        )

        fun parseRoadmapDateMillis(dateStr: String): Long? {
            if (dateStr.isBlank()) return null
            return try {
                val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
                sdf.parse(dateStr.trim())?.time
            } catch (e: Exception) {
                null
            }
        }

        private fun normalizeRoadmapTimeKey(timeStr: String): String {
            val clean = timeStr.trim()
            val parts = clean.split(":")
            val h = parts.getOrNull(0)?.toIntOrNull() ?: return clean
            val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
            return String.format(Locale.US, "%02d:%02d", h, m)
        }

        fun buildRoadmapDailyDigest(
            tasks: List<RoadmapTask>,
            allowedRoadmapIds: Set<String>,
            todayDateStr: String
        ): RoadmapDailyDigestResult {
            val todayClean = todayDateStr.trim()
            val scopedTasks = if (allowedRoadmapIds.isEmpty()) {
                emptyList()
            } else {
                tasks.filter { it.roadmapId in allowedRoadmapIds }
            }

            val timeComparator = Comparator<RoadmapTask> { a, b ->
                val cmpTime = normalizeRoadmapTimeKey(a.scheduledTime)
                    .compareTo(normalizeRoadmapTimeKey(b.scheduledTime))
                if (cmpTime != 0) cmpTime else a.title.compareTo(b.title, ignoreCase = true)
            }

            val completedTodayTasks = scopedTasks
                .filter { it.isCompleted && it.scheduledDate.trim() == todayClean }
                .sortedWith(timeComparator)

            val upcomingPending = scopedTasks
                .filter { !it.isCompleted && !isRoadmapDateBeforeToday(it.scheduledDate, todayClean) }

            val todayPending = upcomingPending
                .filter { it.scheduledDate.trim() == todayClean }
                .sortedWith(timeComparator)

            if (todayPending.isNotEmpty()) {
                return RoadmapDailyDigestResult(
                    targetDate = todayClean,
                    isToday = true,
                    daysUntilTarget = 0,
                    pendingTasks = todayPending,
                    completedTodayTasks = completedTodayTasks
                )
            }

            val nearestTask = upcomingPending.minWithOrNull { a, b ->
                val ma = parseRoadmapDateMillis(a.scheduledDate)
                val mb = parseRoadmapDateMillis(b.scheduledDate)
                when {
                    ma != null && mb != null -> ma.compareTo(mb)
                    else -> a.scheduledDate.trim().compareTo(b.scheduledDate.trim())
                }
            }

            if (nearestTask == null) {
                return RoadmapDailyDigestResult(
                    targetDate = if (completedTodayTasks.isNotEmpty()) todayClean else null,
                    isToday = completedTodayTasks.isNotEmpty(),
                    daysUntilTarget = 0,
                    pendingTasks = emptyList(),
                    completedTodayTasks = completedTodayTasks
                )
            }

            val nearestDate = nearestTask.scheduledDate.trim()
            val nearestTasks = upcomingPending
                .filter { it.scheduledDate.trim() == nearestDate }
                .sortedWith(timeComparator)

            val todayMs = parseRoadmapDateMillis(todayClean)
            val nearestMs = parseRoadmapDateMillis(nearestDate)
            val daysUntil = if (todayMs != null && nearestMs != null && nearestMs > todayMs) {
                kotlin.math.round((nearestMs - todayMs) / (1000.0 * 60 * 60 * 24)).toInt().coerceAtLeast(1)
            } else {
                1
            }

            return RoadmapDailyDigestResult(
                targetDate = nearestDate,
                isToday = false,
                daysUntilTarget = daysUntil,
                pendingTasks = nearestTasks,
                completedTodayTasks = completedTodayTasks
            )
        }

        /**
         * Sắp xếp toàn bộ mốc công việc (AI tạo lẫn tự thêm thủ công) thành 1 danh sách chung:
         * - Việc chưa xong từ hôm nay trở đi xếp lên trước, ngày gần nhất -> xa dần, cùng ngày xếp theo giờ sớm -> muộn.
         * - Việc đã qua ngày hoặc đã xong (nếu người dùng bật hiển thị) xếp ở phía dưới, mới nhất lên trước.
         */
        fun sortRoadmapTasksNearestFirst(
            tasks: List<RoadmapTask>,
            todayDateStr: String
        ): List<RoadmapTask> {
            val todayClean = todayDateStr.trim()
            return tasks.sortedWith { a, b ->
                val aPastOrDone = a.isCompleted || isRoadmapDateBeforeToday(a.scheduledDate, todayClean)
                val bPastOrDone = b.isCompleted || isRoadmapDateBeforeToday(b.scheduledDate, todayClean)
                if (aPastOrDone != bPastOrDone) {
                    return@sortedWith if (aPastOrDone) 1 else -1
                }

                val ma = parseRoadmapDateMillis(a.scheduledDate)
                val mb = parseRoadmapDateMillis(b.scheduledDate)
                val dateCmp = when {
                    ma != null && mb != null -> ma.compareTo(mb)
                    else -> a.scheduledDate.trim().compareTo(b.scheduledDate.trim())
                }
                if (dateCmp != 0) {
                    return@sortedWith if (aPastOrDone) -dateCmp else dateCmp
                }

                val ta = normalizeRoadmapTimeKey(a.scheduledTime)
                val tb = normalizeRoadmapTimeKey(b.scheduledTime)
                val timeCmp = ta.compareTo(tb)
                if (timeCmp != 0) {
                    return@sortedWith if (aPastOrDone) -timeCmp else timeCmp
                }

                val offsetCmp = a.dayOffset.compareTo(b.dayOffset)
                if (offsetCmp != 0) offsetCmp else a.title.compareTo(b.title, ignoreCase = true)
            }
        }

        /**
         * Tạo danh sách ô ngày cho 1 tháng (bắt đầu từ Thứ 2 -> Chủ Nhật),
         * mỗi phần tử là chuỗi "yyyy-MM-dd" hoặc null (ô trống đầu/cuối tháng).
         */
        fun buildCalendarMonthCells(year: Int, monthZeroBased: Int): List<String?> {
            val cal = java.util.Calendar.getInstance().apply {
                clear()
                set(java.util.Calendar.YEAR, year)
                set(java.util.Calendar.MONTH, monthZeroBased)
                set(java.util.Calendar.DAY_OF_MONTH, 1)
            }
            val daysInMonth = cal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH)
            // Calendar.DAY_OF_WEEK: SUNDAY=1, MONDAY=2, ..., SATURDAY=7 -> chuyển sang Mon=0..Sun=6
            val firstDow = cal.get(java.util.Calendar.DAY_OF_WEEK)
            val leadingEmpty = (firstDow + 5) % 7

            val cells = mutableListOf<String?>()
            repeat(leadingEmpty) { cells.add(null) }
            for (day in 1..daysInMonth) {
                cells.add(String.format(Locale.US, "%04d-%02d-%02d", year, monthZeroBased + 1, day))
            }
            val trailingEmpty = (7 - (cells.size % 7)) % 7
            repeat(trailingEmpty) { cells.add(null) }
            return cells
        }

        /**
         * Nhóm toàn bộ công việc lộ trình theo ngày "yyyy-MM-dd", mỗi ngày sắp xếp theo giờ tăng dần.
         */
        fun groupRoadmapTasksByDate(tasks: List<RoadmapTask>): Map<String, List<RoadmapTask>> {
            return tasks
                .filter { it.scheduledDate.isNotBlank() }
                .groupBy { it.scheduledDate.trim() }
                .mapValues { (_, dayTasks) ->
                    dayTasks.sortedWith { a, b ->
                        if (a.isCompleted != b.isCompleted) {
                            return@sortedWith if (a.isCompleted) 1 else -1
                        }
                        val timeCmp = normalizeRoadmapTimeKey(a.scheduledTime)
                            .compareTo(normalizeRoadmapTimeKey(b.scheduledTime))
                        if (timeCmp != 0) timeCmp else a.title.compareTo(b.title, ignoreCase = true)
                    }
                }
        }

        fun formatVietnameseDateWithWeekday(dateStr: String): String {
            val ms = parseRoadmapDateMillis(dateStr) ?: return dateStr
            val cal = java.util.Calendar.getInstance().apply { timeInMillis = ms }
            val weekday = when (cal.get(java.util.Calendar.DAY_OF_WEEK)) {
                java.util.Calendar.MONDAY -> "Thứ Hai"
                java.util.Calendar.TUESDAY -> "Thứ Ba"
                java.util.Calendar.WEDNESDAY -> "Thứ Tư"
                java.util.Calendar.THURSDAY -> "Thứ Năm"
                java.util.Calendar.FRIDAY -> "Thứ Sáu"
                java.util.Calendar.SATURDAY -> "Thứ Bảy"
                java.util.Calendar.SUNDAY -> "Chủ Nhật"
                else -> ""
            }
            val displayDate = SimpleDateFormat("dd/MM/yyyy", Locale.US).format(cal.time)
            return if (weekday.isNotBlank()) "$weekday, $displayDate" else displayDate
        }
    }

    init {
        viewModelScope.launch {
            try {
                val cleanedUpDefaultSamples = prefs?.getBoolean("has_removed_default_samples_v2", false) ?: false
                if (!cleanedUpDefaultSamples) {
                    repository.removeDefaultSampleStations()
                    prefs?.edit()?.putBoolean("has_removed_default_samples_v2", true)?.apply()
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    val allNotesList = MutableStateFlow<List<Note>>(emptyList())

    init {
        viewModelScope.launch {
            repository.allNotes.collect {
                allNotesList.value = it
            }
        }
    }

    // --- State Observables ---
    val categories: StateFlow<List<Category>> = repository.categories
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val selectedCategory = MutableStateFlow<Category?>(null)
    val searchQuery = MutableStateFlow("")
    val filterTag = MutableStateFlow<String?>(null)
    val sortOrder = MutableStateFlow(SortOrder.NEWEST)

    val quickSearchQuery = MutableStateFlow("")
    val quickSortOrder = MutableStateFlow(QuickSortOrder.CREATED_DESC)

    val allQuickNotesList: StateFlow<List<QuickNote>> = repository.allQuickNotes
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val targetQuickNoteId = MutableStateFlow<String?>(null)
    fun setTargetQuickNoteId(id: String?) {
        targetQuickNoteId.value = id
    }

    val targetShiftTaskLaunch = MutableStateFlow<Pair<String?, String>?>(null)
    fun setTargetShiftTaskLaunch(stationId: String?, taskId: String?) {
        targetShiftTaskLaunch.value = if (taskId.isNullOrBlank()) null else Pair(stationId, taskId)
    }

    val targetRoadmapTaskLaunch = MutableStateFlow<Pair<String?, String>?>(null)
    fun setTargetRoadmapTaskLaunch(roadmapId: String?, taskId: String?) {
        targetRoadmapTaskLaunch.value = if (taskId.isNullOrBlank()) null else Pair(roadmapId, taskId)
    }

    val filteredQuickNotes: StateFlow<List<QuickNote>> = combine(
        repository.allQuickNotes,
        quickSearchQuery,
        quickSortOrder
    ) { notes, query, order ->
        var list = notes

        if (query.isNotBlank()) {
            list = list.filter { it.text.contains(query, ignoreCase = true) }
        }

        list.sortedWith { a, b ->
            if (a.pinned != b.pinned) {
                if (a.pinned) -1 else 1
            } else {
                when (order) {
                    QuickSortOrder.CREATED_DESC -> b.createdAt.compareTo(a.createdAt)
                    QuickSortOrder.CREATED_ASC -> a.createdAt.compareTo(b.createdAt)
                    QuickSortOrder.UPDATED_DESC -> b.updatedAt.compareTo(a.updatedAt)
                    QuickSortOrder.UPDATED_ASC -> a.updatedAt.compareTo(b.updatedAt)
                }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Combined notes with intelligent search filter, tags filter, category filter, and sorting
    val filteredNotes: StateFlow<List<Note>> = combine(
        repository.allNotes,
        selectedCategory,
        searchQuery,
        filterTag,
        sortOrder
    ) { notes, currentCategory, query, tag, order ->
        var list = notes

        // 1. Filter by category
        if (currentCategory != null) {
            list = list.filter { it.categoryName.equals(currentCategory.name, ignoreCase = true) }
        }

        // 2. Filter by search query (text or tag search)
        if (query.isNotBlank()) {
            list = list.filter {
                it.text.contains(query, ignoreCase = true) ||
                        it.tags.any { t -> t.contains(query, ignoreCase = true) }
            }
        }

        // 3. Filter by selected chip tag
        if (tag != null) {
            list = list.filter { it.tags.any { t -> t.equals(tag, ignoreCase = true) } }
        }

        // 4. Sort: Pinned notes are ALWAYS kept on top, then sorted according to order preference
        list.sortedWith { a, b ->
            if (a.pinned != b.pinned) {
                if (a.pinned) -1 else 1
            } else {
                when (order) {
                    SortOrder.NEWEST -> b.createdAt.compareTo(a.createdAt)
                    SortOrder.OLDEST -> a.createdAt.compareTo(b.createdAt)
                }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // All distinct tags mined from existing notes to provide quick-filter options
    val allTags: StateFlow<List<String>> = repository.allNotes
        .map { notes ->
            notes.flatMap { it.tags }.distinct().sorted()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // --- Actions ---

    fun selectCategory(category: Category?) {
        selectedCategory.value = category
        // Clear active tag filter when category changes
        filterTag.value = null
    }

    fun addCategory(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.insertCategory(Category(name = name))
            if (selectedCategory.value == null) {
                selectedCategory.value = Category(name = name)
            }
        }
    }

    fun deleteCategory(category: Category) {
        viewModelScope.launch {
            repository.deleteCategory(category)
            if (selectedCategory.value?.name == category.name) {
                selectedCategory.value = null
            }
        }
    }

    fun renameCategory(oldName: String, newName: String) {
        if (newName.isBlank()) return
        viewModelScope.launch {
            repository.renameCategory(oldName, newName)
            if (selectedCategory.value?.name == oldName) {
                selectedCategory.value = Category(name = newName)
            }
        }
    }

    private fun cancelReminderAlarm(context: Context, noteId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            noteId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
    }

    fun saveNote(
        context: Context,
        id: String? = null,
        categoryName: String,
        text: String,
        images: List<String>,
        pinned: Boolean,
        isLocked: Boolean = false,
        passwordHash: String? = null,
        voicePath: String? = null,
        audioDurationMs: Long = 0L,
        reminderTime: Long? = null
    ) {
        viewModelScope.launch {
            // Mine tags automatically from the written note text (extract words starting with #)
            val textTags = mutableListOf<String>()
            val pattern = Regex("#([a-zA-Z0-9_À-ỹ]+)")
            pattern.findAll(text).forEach { match ->
                textTags.add(match.groupValues[1])
            }

            val oldNote = id?.let { repository.getNoteById(it) }

            val note = Note(
                id = id ?: java.util.UUID.randomUUID().toString(),
                categoryName = categoryName,
                text = text,
                images = images,
                tags = textTags.distinct(),
                pinned = pinned,
                createdAt = oldNote?.createdAt ?: System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                reminderTime = reminderTime,
                isLocked = isLocked,
                passwordHash = passwordHash,
                voicePath = voicePath,
                audioDurationMs = audioDurationMs
            )

            // 1. Cancel previous alarm if any
            cancelReminderAlarm(context, note.id)

            // 2. Save note to DB
            repository.insertNote(note)

            // 3. Schedule new alarm if reminderTime is present and in the future
            if (reminderTime != null && reminderTime > System.currentTimeMillis()) {
                val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                val intent = Intent(context, ReminderReceiver::class.java).apply {
                    putExtra("NOTE_ID", note.id)
                    putExtra("NOTE_TEXT", note.text)
                    putExtra("CATEGORY_NAME", note.categoryName)
                }
                val pendingIntent = PendingIntent.getBroadcast(
                    context,
                    note.id.hashCode(),
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        alarmManager.setExactAndAllowWhileIdle(
                            AlarmManager.RTC_WAKEUP,
                            reminderTime,
                            pendingIntent
                        )
                    } else {
                        alarmManager.setExact(
                            AlarmManager.RTC_WAKEUP,
                            reminderTime,
                            pendingIntent
                        )
                    }
                } catch (e: SecurityException) {
                    alarmManager.set(
                        AlarmManager.RTC_WAKEUP,
                        reminderTime,
                        pendingIntent
                    )
                }
            }
        }
    }

    fun deleteNote(context: Context, note: Note) {
        viewModelScope.launch {
            cancelReminderAlarm(context, note.id)
            repository.deleteNote(note)
        }
    }

    fun togglePin(note: Note) {
        viewModelScope.launch {
            val updated = note.copy(pinned = !note.pinned, updatedAt = System.currentTimeMillis())
            repository.insertNote(updated)
        }
    }

    fun toggleLock(note: Note, passwordPin: String?) {
        viewModelScope.launch {
            val updated = note.copy(
                isLocked = passwordPin != null,
                passwordHash = passwordPin,
                updatedAt = System.currentTimeMillis()
            )
            repository.insertNote(updated)
        }
    }

    // --- Reminders & Notifications Scheduling ---

    fun scheduleReminder(context: Context, note: Note, triggerTimeMs: Long) {
        val now = System.currentTimeMillis()
        if (triggerTimeMs <= now + 1000) {
            // If scheduled for immediate/past, trigger notification right now
            ReminderReceiver.sendNotificationNow(context, "Nhắc nhở: ${note.categoryName}", note.text)
        } else {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, ReminderReceiver::class.java).apply {
                putExtra("NOTE_ID", note.id)
                putExtra("NOTE_TEXT", note.text)
                putExtra("CATEGORY_NAME", note.categoryName)
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                note.id.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerTimeMs,
                        pendingIntent
                    )
                } else {
                    alarmManager.setExact(
                        AlarmManager.RTC_WAKEUP,
                        triggerTimeMs,
                        pendingIntent
                    )
                }
            } catch (e: SecurityException) {
                // Fallback for permission errors on API 31+ exact alarm
                alarmManager.set(
                    AlarmManager.RTC_WAKEUP,
                    triggerTimeMs,
                    pendingIntent
                )
            }
        }

        viewModelScope.launch {
            val updated = note.copy(reminderTime = triggerTimeMs, updatedAt = System.currentTimeMillis())
            repository.insertNote(updated)
        }
    }

    fun triggerTestNotification(
        context: Context,
        title: String = "Nhắc nhở ca làm việc",
        message: String = "Ứng dụng vừa gửi thông báo thử nghiệm thành công trên Android!",
        hasLoudAlarm: Boolean = false
    ) {
        ReminderReceiver.sendNotificationNow(context, title, message, hasLoudAlarm)
    }

    fun clearReminder(context: Context, note: Note) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            note.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)

        viewModelScope.launch {
            val updated = note.copy(reminderTime = null, updatedAt = System.currentTimeMillis())
            repository.insertNote(updated)
        }
    }

    // --- JSON Backup Imports ---

    fun importBackup(jsonText: String) {
        viewModelScope.launch {
            try {
                val (importedCategories, importedNotes) = StorageUtils.importDataFromJson(jsonText)
                for (cat in importedCategories) {
                    repository.insertCategory(cat)
                }
                for (nt in importedNotes) {
                    repository.insertNote(nt)
                }
                if (selectedCategory.value == null && importedCategories.isNotEmpty()) {
                    selectedCategory.value = importedCategories.first()
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun importBackupFromZip(context: Context, backupData: com.example.utils.ImportedZipData) {
        viewModelScope.launch {
            try {
                for (cat in backupData.categories) {
                    repository.insertCategory(cat)
                }
                for (nt in backupData.notes) {
                    repository.insertNote(nt)
                }
                for (qn in backupData.quickNotes) {
                    repository.insertQuickNote(qn)
                }
                for (st in backupData.shiftStations) {
                    repository.insertStation(st)
                }
                for (task in backupData.shiftTasks) {
                    repository.insertTask(task)
                    if (isShiftStarted.value && !task.isCompleted && task.stationId == selectedStationId.value) {
                        scheduleShiftTaskAlarm(context, task)
                    }
                }
                for (ho in backupData.shiftHandovers) {
                    repository.insertHandover(ho)
                }
                for (rm in backupData.roadmaps) {
                    repository.insertRoadmap(rm)
                }
                for (rt in backupData.roadmapTasks) {
                    repository.insertRoadmapTask(rt)
                    if (rt.hasReminder && !rt.isCompleted) {
                        scheduleRoadmapTaskAlarm(context, rt)
                    }
                }
                if (selectedCategory.value == null && backupData.categories.isNotEmpty()) {
                    selectedCategory.value = backupData.categories.first()
                }

                // Khôi phục cấu hình xoay ca tự động nếu có trong file ZIP
                if (!backupData.shiftRotationConfigJson.isNullOrBlank()) {
                    try {
                        val prefs = context.getSharedPreferences("notes_app_prefs", Context.MODE_PRIVATE)
                        prefs.edit().putString("shift_rotation_config_json", backupData.shiftRotationConfigJson).apply()

                        if (!backupData.activeShiftStateJson.isNullOrBlank()) {
                            val activeObj = org.json.JSONObject(backupData.activeShiftStateJson)
                            val editor = prefs.edit()
                            if (activeObj.has("is_shift_started")) {
                                val started = activeObj.optBoolean("is_shift_started", false)
                                editor.putBoolean("is_shift_started", started)
                                isShiftStarted.value = started
                            }
                            if (activeObj.has("selected_station_id")) {
                                val stId = activeObj.optString("selected_station_id", "")
                                if (stId.isNotBlank()) {
                                    editor.putString("selected_station_id", stId)
                                    selectedStationId.value = stId
                                }
                            }
                            if (activeObj.has("active_shift_time")) {
                                editor.putString("active_shift_time", activeObj.optString("active_shift_time", ""))
                            }
                            if (activeObj.has("started_station_ids")) {
                                val arr = activeObj.optJSONArray("started_station_ids")
                                if (arr != null) {
                                    val set = mutableSetOf<String>()
                                    for (i in 0 until arr.length()) {
                                        set.add(arr.getString(i))
                                    }
                                    editor.putStringSet("started_station_ids", set)
                                    startedStationIds.value = set
                                }
                            }
                            editor.apply()
                        }

                        reloadShiftRotationConfig(context)
                        val loadedConfig = com.example.utils.ShiftRotationManager.loadConfig(context)
                        if (loadedConfig.isEnabled) {
                            com.example.utils.ShiftRotationManager.scheduleNextRotationAlarm(context, loadedConfig)
                        } else {
                            com.example.utils.ShiftRotationManager.cancelRotationAlarm(context)
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    // --- QUICK NOTES ---
    fun saveQuickNote(
        context: Context? = null,
        id: String? = null,
        text: String,
        pinned: Boolean = false,
        hasNotification: Boolean = false,
        reminderTime: Long? = null,
        hasLoudAlarm: Boolean = false
    ) {
        viewModelScope.launch {
            try {
                val oldNote = id?.let { repository.getQuickNoteById(it) }
                val qnId = id ?: oldNote?.id ?: java.util.UUID.randomUUID().toString()

                if (context != null && oldNote != null && oldNote.hasNotification) {
                    cancelQuickNoteAlarm(context, oldNote.id)
                }

                val validReminder = hasNotification && reminderTime != null
                val isTriggered = if (validReminder && reminderTime != null && reminderTime > System.currentTimeMillis()) {
                    false
                } else {
                    oldNote?.isNotificationTriggered ?: false
                }

                val quickNote = QuickNote(
                    id = qnId,
                    text = text,
                    pinned = pinned,
                    createdAt = oldNote?.createdAt ?: System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                    hasNotification = validReminder,
                    reminderTime = if (validReminder) reminderTime else null,
                    isNotificationTriggered = isTriggered,
                    hasLoudAlarm = validReminder && hasLoudAlarm
                )
                repository.insertQuickNote(quickNote)

                if (context != null && validReminder && reminderTime != null && reminderTime > System.currentTimeMillis()) {
                    scheduleQuickNoteAlarm(context, quickNote)
                }
                if (context != null) {
                    QuickNoteAlarmHelper.updateWidget(context)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun toggleQuickNoteLoudAlarm(context: Context, note: QuickNote) {
        viewModelScope.launch {
            try {
                val newLoud = !note.hasLoudAlarm
                val updated = note.copy(
                    hasLoudAlarm = newLoud,
                    updatedAt = System.currentTimeMillis()
                )
                QuickNoteAlarmHelper.saveOrUpdateNote(context.applicationContext, updated)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun deleteQuickNote(context: Context? = null, quickNote: QuickNote) {
        viewModelScope.launch {
            try {
                if (context != null && quickNote.hasNotification) {
                    cancelQuickNoteAlarm(context, quickNote.id)
                }
                repository.deleteQuickNote(quickNote)
                if (context != null) {
                    QuickNoteAlarmHelper.updateWidget(context)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun togglePinQuickNote(quickNote: QuickNote) {
        togglePinQuickNote(null, quickNote)
    }

    fun togglePinQuickNote(context: Context? = null, quickNote: QuickNote) {
        viewModelScope.launch {
            repository.insertQuickNote(
                quickNote.copy(
                    pinned = !quickNote.pinned,
                    updatedAt = System.currentTimeMillis()
                )
            )
            if (context != null) {
                QuickNoteAlarmHelper.updateWidget(context)
            }
        }
    }

    fun scheduleQuickNoteAlarm(context: Context, note: QuickNote) {
        QuickNoteAlarmHelper.scheduleAlarm(context, note)
    }

    fun cancelQuickNoteAlarm(context: Context, noteId: String) {
        QuickNoteAlarmHelper.cancelAlarm(context, noteId)
    }

    fun updateQuickNoteReminder(context: Context, note: QuickNote, newReminderTime: Long?, enabled: Boolean) {
        viewModelScope.launch {
            cancelQuickNoteAlarm(context, note.id)
            val valid = enabled && newReminderTime != null
            val updated = note.copy(
                hasNotification = valid,
                reminderTime = if (valid) newReminderTime else null,
                hasLoudAlarm = if (valid) note.hasLoudAlarm else false,
                isNotificationTriggered = false,
                updatedAt = System.currentTimeMillis()
            )
            repository.insertQuickNote(updated)
            if (valid && newReminderTime != null && newReminderTime > System.currentTimeMillis()) {
                scheduleQuickNoteAlarm(context, updated)
            }
            QuickNoteAlarmHelper.updateWidget(context)
        }
    }

    // --- SHIFT & HANDOVER MANAGEMENT ---
    val allShiftStations: StateFlow<List<ShiftStation>> = repository.allShiftStations
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val allShiftTasks: StateFlow<List<ShiftTask>> = repository.allShiftTasks
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val allShiftHandovers: StateFlow<List<ShiftHandover>> = repository.allShiftHandovers
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val legacyStationIds = setOf("station_may_a", "station_may_b", "station_dong_goi", "station_ve_sinh", "station_kiem_tra")

    val selectedStationId = MutableStateFlow<String?>(
        prefs?.getString("selected_station_id", null)?.takeIf { it !in legacyStationIds }
    )
    val startedStationIds = MutableStateFlow<Set<String>>(
        (prefs?.getStringSet("started_station_ids", null)?.toSet() ?: emptySet())
            .filter { it !in legacyStationIds }.toSet()
    )
    val isShiftStarted = MutableStateFlow(startedStationIds.value.isNotEmpty())
    val activeShiftTime = MutableStateFlow(prefs?.getString("active_shift_time", "08:00 - 20:00") ?: "08:00 - 20:00")

    val selectedStation: StateFlow<ShiftStation?> = combine(allShiftStations, selectedStationId) { stations, id ->
        stations.find { it.id == id } ?: stations.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val tasksForSelectedStation: StateFlow<List<ShiftTask>> = selectedStation
        .flatMapLatest { station ->
            if (station != null) repository.getTasksForStation(station.id) else flowOf(emptyList())
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val handoversForSelectedStation: StateFlow<List<ShiftHandover>> = selectedStation
        .flatMapLatest { station ->
            if (station != null) repository.getHandoversForStation(station.id) else flowOf(emptyList())
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val prefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "started_station_ids" || key == "is_shift_started" || key == "selected_station_id" || key == "active_shift_time") {
            reloadShiftStateFromPrefs()
        }
    }

    fun reloadShiftStateFromPrefs() {
        val rawStarted = prefs?.getStringSet("started_station_ids", null)?.toSet() ?: emptySet()
        val filtered = rawStarted.filter { it !in legacyStationIds }.toSet()
        startedStationIds.value = filtered
        isShiftStarted.value = filtered.isNotEmpty()
        val selId = prefs?.getString("selected_station_id", null)?.takeIf { it !in legacyStationIds }
        if (selId != null) {
            selectedStationId.value = selId
        }
        val actTime = prefs?.getString("active_shift_time", "08:00 - 20:00") ?: "08:00 - 20:00"
        activeShiftTime.value = actTime
    }

    init {
        try {
            prefs?.registerOnSharedPreferenceChangeListener(prefsListener)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        viewModelScope.launch {
            try {
                allShiftStations.collect { stations ->
                    if (stations.isNotEmpty()) {
                        val activeStations = stations.filter { it.isActive }
                        val pool = if (activeStations.isNotEmpty()) activeStations else stations
                        val currentId = selectedStationId.value
                        val currentStation = stations.find { it.id == currentId }
                        val started = startedStationIds.value
                        val startedStation = pool.firstOrNull { started.contains(it.id) }
                            ?: stations.firstOrNull { started.contains(it.id) }
                        if (startedStation != null && (currentId == null || !started.contains(currentId))) {
                            selectedStationId.value = startedStation.id
                            prefs?.edit()?.putString("selected_station_id", startedStation.id)?.apply()
                        } else if (currentId == null || currentStation == null || (activeStations.isNotEmpty() && !currentStation.isActive)) {
                            val firstId = pool.first().id
                            selectedStationId.value = firstId
                            prefs?.edit()?.putString("selected_station_id", firstId)?.apply()
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        try {
            prefs?.unregisterOnSharedPreferenceChangeListener(prefsListener)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun isStationStarted(stationId: String): Boolean {
        return startedStationIds.value.contains(stationId)
    }

    fun selectStartedStationIfAvailable() {
        val started = startedStationIds.value
        val stations = allShiftStations.value
        if (started.isNotEmpty()) {
            val currentId = selectedStationId.value
            if (currentId == null || !started.contains(currentId)) {
                val activeStation = stations.firstOrNull { it.isActive && started.contains(it.id) }
                    ?: stations.firstOrNull { started.contains(it.id) }
                if (activeStation != null) {
                    selectStation(activeStation.id)
                }
            }
        }
    }

    fun selectStation(stationId: String, context: Context? = null) {
        selectedStationId.value = stationId
        prefs?.edit()?.putString("selected_station_id", stationId)?.apply()
    }

    fun startShiftForStation(stationId: String, shiftTime: String = "08:00 - 20:00", context: Context? = null, resetCompleted: Boolean = false) {
        val newSet = startedStationIds.value + stationId
        startedStationIds.value = newSet
        isShiftStarted.value = true
        activeShiftTime.value = shiftTime
        prefs?.edit()
            ?.putStringSet("started_station_ids", HashSet(newSet))
            ?.putBoolean("is_shift_started", true)
            ?.putString("active_shift_time", shiftTime)
            ?.commit()

        val ctx = context ?: appContext
        if (ctx != null) {
            viewModelScope.launch {
                // Đọc trực tiếp từ cơ sở dữ liệu SQLite để bảo đảm lấy đầy đủ thông tin tiêu đề và hướng dẫn chi tiết mới nhất
                val tasks = repository.getTasksForStationDirect(stationId)
                val shouldReset = resetCompleted || (tasks.isNotEmpty() && tasks.all { it.isCompleted || it.isHidden })
                val finalTasks = if (shouldReset) {
                    tasks.map { task ->
                        if (task.isCompleted) {
                            val reset = task.copy(isCompleted = false, completedAt = null)
                            repository.updateTask(reset)
                            reset
                        } else task
                    }
                } else {
                    tasks
                }

                finalTasks.filter { !it.isHidden && !it.isCompleted }.forEach { task ->
                    scheduleShiftTaskAlarm(ctx, task)
                }
            }
        }
    }

    fun endShiftForStation(stationId: String, context: Context? = null) {
        val newSet = startedStationIds.value - stationId
        startedStationIds.value = newSet
        isShiftStarted.value = newSet.isNotEmpty()
        prefs?.edit()
            ?.putStringSet("started_station_ids", HashSet(newSet))
            ?.putBoolean("is_shift_started", newSet.isNotEmpty())
            ?.commit()

        val ctx = context ?: appContext
        if (ctx != null) {
            viewModelScope.launch {
                val dbTasks = repository.getTasksForStation(stationId).firstOrNull() ?: allShiftTasks.value.filter { it.stationId == stationId }
                dbTasks.forEach { task ->
                    cancelShiftTaskAlarm(ctx, task)
                }
            }
        }
    }

    fun startShift(shiftTime: String = "08:00 - 20:00", context: Context? = null) {
        selectedStationId.value?.let { stId ->
            startShiftForStation(stId, shiftTime, context)
        }
    }

    fun endShift(context: Context? = null) {
        selectedStationId.value?.let { stId ->
            endShiftForStation(stId, context)
        }
    }

    fun toggleTaskHidden(context: Context, task: ShiftTask) {
        viewModelScope.launch {
            val updated = task.copy(isHidden = !task.isHidden)
            repository.updateTask(updated)
            if (updated.isHidden) {
                // Khi người dùng ấn ẨN: HỦY thông báo ngay lập tức, không cho phép báo thức bất kể có bắt đầu ca hay không
                cancelShiftTaskAlarm(context, updated)
            } else {
                // Khi người dùng ấn HIỆN: Nếu ca làm đang được Bắt đầu thì phát thông báo bình thường như các việc khác
                if (startedStationIds.value.contains(task.stationId) && !updated.isCompleted) {
                    scheduleShiftTaskAlarm(context, updated)
                }
            }
        }
    }

    fun toggleTaskCompletion(context: Context, task: ShiftTask) {
        viewModelScope.launch {
            val updated = task.copy(
                isCompleted = !task.isCompleted,
                completedAt = if (!task.isCompleted) System.currentTimeMillis() else null
            )
            repository.updateTask(updated)
            if (updated.isCompleted) {
                cancelShiftTaskAlarm(context, updated)
            } else if (startedStationIds.value.contains(task.stationId) && !updated.isHidden) {
                scheduleShiftTaskAlarm(context, updated)
            }
        }
    }

    fun parseHourMinute(timeStr: String): Pair<Int, Int>? {
        return com.example.utils.ShiftAlarmHelper.parseHourMinute(timeStr)
    }

    fun parseMultipleTimes(input: String): List<String> {
        return com.example.utils.ShiftAlarmHelper.parseMultipleTimes(input)
    }

    fun saveShiftTask(
        context: Context,
        stationId: String,
        taskId: String? = null,
        timeScheduled: String,
        title: String,
        instruction: String,
        priority: String,
        requiresConfirmation: Boolean,
        isCompleted: Boolean = false,
        completedAt: Long? = null,
        hasLoudAlarm: Boolean = false,
        isHidden: Boolean = false,
        actionType: String = "",
        targetPackageName: String = "",
        targetAppName: String = "",
        activeDaysOfWeek: String = ""
    ) {
        viewModelScope.launch {
            val timeList = parseMultipleTimes(timeScheduled)
            val times = if (timeList.isNotEmpty()) timeList else {
                val parsed = parseHourMinute(timeScheduled)
                if (parsed != null) {
                    listOf(String.format(java.util.Locale.getDefault(), "%02d:%02d", parsed.first, parsed.second))
                } else {
                    listOf(timeScheduled.trim())
                }
            }

            val firstTime = times.firstOrNull() ?: "08:00"
            val primaryTaskId = taskId ?: java.util.UUID.randomUUID().toString()
            val primaryTask = ShiftTask(
                id = primaryTaskId,
                stationId = stationId,
                timeScheduled = firstTime,
                title = title,
                instruction = instruction,
                priority = priority,
                requiresConfirmation = requiresConfirmation,
                isCompleted = isCompleted,
                completedAt = completedAt,
                hasLoudAlarm = hasLoudAlarm,
                isHidden = isHidden,
                actionType = actionType,
                targetPackageName = targetPackageName,
                targetAppName = targetAppName,
                activeDaysOfWeek = activeDaysOfWeek
            )

            // Nếu sửa việc cũ, hủy alarm cũ trước khi lưu và đặt lại
            if (taskId != null) {
                cancelShiftTaskAlarm(context, primaryTask)
            }

            repository.insertTask(primaryTask)

            // Đảm bảo chọn vị trí hiện tại để danh sách cập nhật hiển thị ngay lập tức
            selectedStationId.value = stationId
            prefs?.edit()?.putString("selected_station_id", stationId)?.apply()

            // Lên lịch chuông báo cho việc chính nếu ca làm của vị trí này đang BẮT ĐẦU và không bị ẩn
            if (startedStationIds.value.contains(stationId) && !primaryTask.isHidden && !primaryTask.isCompleted) {
                scheduleShiftTaskAlarm(context, primaryTask)
            }

            // Nếu người dùng nhập nhiều mốc giờ (ví dụ: 7:30, 9:20, 10:11, 12:18 hoặc 7h30, 9h20, 10h11, 12h18):
            // Tự động tạo thêm các công việc tương ứng cho từng mốc giờ còn lại với đầy đủ thiết lập và chuông báo độc lập!
            if (times.size > 1) {
                times.drop(1).forEach { extraTime ->
                    val extraTask = ShiftTask(
                        id = java.util.UUID.randomUUID().toString(),
                        stationId = stationId,
                        timeScheduled = extraTime,
                        title = title,
                        instruction = instruction,
                        priority = priority,
                        requiresConfirmation = requiresConfirmation,
                        isCompleted = false,
                        completedAt = null,
                        hasLoudAlarm = hasLoudAlarm,
                        isHidden = isHidden,
                        actionType = actionType,
                        targetPackageName = targetPackageName,
                        targetAppName = targetAppName,
                        activeDaysOfWeek = activeDaysOfWeek
                    )
                    repository.insertTask(extraTask)

                    if (startedStationIds.value.contains(stationId) && !extraTask.isHidden) {
                        scheduleShiftTaskAlarm(context, extraTask)
                    }
                }
            }
        }
    }

    fun scheduleShiftTaskAlarm(context: Context, task: ShiftTask) {
        val stName = allShiftStations.value.find { it.id == task.stationId }?.name ?: ""
        com.example.utils.ShiftAlarmHelper.scheduleShiftTaskAlarm(context, task, stName)
    }

    fun cancelShiftTaskAlarm(context: Context, task: ShiftTask) {
        com.example.utils.ShiftAlarmHelper.cancelShiftTaskAlarm(context, task)
    }

    fun deleteShiftTask(context: Context, task: ShiftTask) {
        viewModelScope.launch {
            cancelShiftTaskAlarm(context, task)
            repository.deleteTask(task)
        }
    }

    fun saveShiftHandover(
        stationId: String,
        stationName: String,
        shiftTitle: String,
        content: String,
        senderName: String
    ) {
        viewModelScope.launch {
            val handover = ShiftHandover(
                stationId = stationId,
                stationName = stationName,
                shiftTitle = shiftTitle,
                handoverContent = content,
                senderName = senderName,
                timestamp = System.currentTimeMillis()
            )
            repository.insertHandover(handover)
        }
    }

    fun deleteShiftHandover(handover: ShiftHandover) {
        viewModelScope.launch {
            repository.deleteHandover(handover)
        }
    }

    fun saveShiftStation(
        id: String? = null,
        name: String,
        icon: String,
        description: String,
        qrCode: String,
        isActive: Boolean? = null,
        context: Context? = null
    ) {
        viewModelScope.launch {
            val stationId = id ?: java.util.UUID.randomUUID().toString()
            val existing = if (id != null) repository.getStationById(stationId) else null
            val resolvedIsActive = isActive ?: (existing?.isActive ?: true)

            if (!resolvedIsActive && startedStationIds.value.contains(stationId)) {
                endShiftForStation(stationId, context ?: appContext)
            }

            val station = ShiftStation(
                id = stationId,
                name = name,
                icon = icon,
                description = description,
                qrCode = if (qrCode.isBlank()) "STATION_${name.uppercase().replace(" ", "_")}" else qrCode,
                isActive = resolvedIsActive
            )
            repository.insertStation(station)

            if (resolvedIsActive) {
                selectedStationId.value = stationId
                prefs?.edit()?.putString("selected_station_id", stationId)?.apply()
            } else if (selectedStationId.value == stationId) {
                val remainingActive = repository.getAllShiftStationsDirect().firstOrNull { it.isActive && it.id != stationId }
                val fallbackId = remainingActive?.id ?: stationId
                selectedStationId.value = fallbackId
                prefs?.edit()?.putString("selected_station_id", fallbackId)?.apply()
            }
        }
    }

    fun hideShiftStation(
        context: Context,
        station: ShiftStation,
        onComplete: ((Boolean) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val wasRunning = startedStationIds.value.contains(station.id)
            if (wasRunning) {
                val newSet = startedStationIds.value - station.id
                startedStationIds.value = newSet
                isShiftStarted.value = newSet.isNotEmpty()
                prefs?.edit()
                    ?.putStringSet("started_station_ids", HashSet(newSet))
                    ?.putBoolean("is_shift_started", newSet.isNotEmpty())
                    ?.commit()

                val dbTasks = repository.getTasksForStationDirect(station.id)
                dbTasks.forEach { task ->
                    cancelShiftTaskAlarm(context, task)
                }
            }

            repository.insertStation(station.copy(isActive = false))

            if (selectedStationId.value == station.id) {
                val nextVisible = repository.getAllShiftStationsDirect().firstOrNull { it.isActive && it.id != station.id }
                val nextId = nextVisible?.id
                selectedStationId.value = nextId
                prefs?.edit()?.putString("selected_station_id", nextId ?: "")?.apply()
            }

            onComplete?.invoke(wasRunning)
        }
    }

    fun unhideShiftStation(
        context: Context,
        station: ShiftStation,
        startShiftImmediately: Boolean = false
    ) {
        selectStation(station.id, context)
        viewModelScope.launch {
            repository.insertStation(station.copy(isActive = true))
            if (startShiftImmediately) {
                startShiftForStation(station.id, context = context, resetCompleted = true)
            }
        }
    }

    fun deleteShiftStation(station: ShiftStation) {
        viewModelScope.launch {
            val ctx = appContext
            if (ctx != null) {
                val dbTasks = repository.getTasksForStationDirect(station.id)
                dbTasks.forEach { task ->
                    cancelShiftTaskAlarm(ctx, task)
                }
            }
            repository.deleteStationAndRelatedData(station)
            val remaining = repository.getAllShiftStationsDirect()
            if (selectedStationId.value == station.id) {
                val nextId = remaining.firstOrNull { it.isActive }?.id ?: remaining.firstOrNull()?.id
                selectedStationId.value = nextId
                prefs?.edit()?.putString("selected_station_id", nextId ?: "")?.apply()
            }
            val newStarted = startedStationIds.value - station.id
            startedStationIds.value = newStarted
            isShiftStarted.value = newStarted.isNotEmpty()
            prefs?.edit()
                ?.putStringSet("started_station_ids", HashSet(newStarted))
                ?.putBoolean("is_shift_started", newStarted.isNotEmpty())
                ?.apply()
        }
    }

    data class ShiftMergeOutcome(
        val keptStation: ShiftStation,
        val deletedStation: ShiftStation,
        val movedTaskCount: Int,
        val totalTaskCount: Int
    )

    fun mergeShiftStations(
        context: Context,
        sourceStationId: String,
        targetStationId: String,
        onResult: ((ShiftMergeOutcome?) -> Unit)? = null
    ) {
        if (sourceStationId == targetStationId) {
            onResult?.invoke(null)
            return
        }
        viewModelScope.launch {
            val sourceStation = repository.getStationById(sourceStationId)
            val targetStation = repository.getStationById(targetStationId)
            if (sourceStation == null || targetStation == null) {
                onResult?.invoke(null)
                return@launch
            }

            val sourceTasks = repository.getTasksForStationDirect(sourceStationId)
            val targetTasks = repository.getTasksForStationDirect(targetStationId)

            val plan = resolveShiftMergePlan(
                sourceStation = sourceStation,
                sourceTaskCount = sourceTasks.size,
                targetStation = targetStation,
                targetTaskCount = targetTasks.size
            )
            val stationToKeep = plan.keptStation
            val stationToDelete = plan.deletedStation
            val tasksToMove = if (stationToDelete.id == sourceStation.id) sourceTasks else targetTasks

            val ctx = context ?: appContext
            if (ctx != null) {
                tasksToMove.forEach { task ->
                    cancelShiftTaskAlarm(ctx, task)
                }
            }

            repository.mergeShiftStations(fromStation = stationToDelete, toStation = stationToKeep)

            val wasDeletedStarted = startedStationIds.value.contains(stationToDelete.id)
            val isKeptStarted = startedStationIds.value.contains(stationToKeep.id)
            if (wasDeletedStarted) {
                val newStarted = startedStationIds.value - stationToDelete.id
                startedStationIds.value = newStarted
                isShiftStarted.value = newStarted.isNotEmpty()
                prefs?.edit()
                    ?.putStringSet("started_station_ids", HashSet(newStarted))
                    ?.putBoolean("is_shift_started", newStarted.isNotEmpty())
                    ?.apply()
            }

            if (ctx != null && isKeptStarted) {
                tasksToMove.filter { !it.isHidden && !it.isCompleted }.forEach { movedTask ->
                    val updatedTask = movedTask.copy(stationId = stationToKeep.id)
                    com.example.utils.ShiftAlarmHelper.scheduleShiftTaskAlarm(ctx, updatedTask, stationToKeep.name)
                }
            }

            if (selectedStationId.value == stationToDelete.id) {
                selectedStationId.value = stationToKeep.id
                prefs?.edit()?.putString("selected_station_id", stationToKeep.id)?.apply()
            }

            val currentRotation = shiftRotationConfig.value
            val hasDeletedInRotation = currentRotation.assignments.any { it.stationId == stationToDelete.id }
            if (hasDeletedInRotation) {
                val updatedAssignments = currentRotation.assignments.map { assign ->
                    if (assign.stationId == stationToDelete.id) {
                        assign.copy(stationId = stationToKeep.id, targetStationName = stationToKeep.name)
                    } else {
                        assign
                    }
                }
                val updatedConfig = currentRotation.copy(assignments = updatedAssignments)
                ShiftRotationManager.saveConfig(context, updatedConfig)
                shiftRotationConfig.value = updatedConfig
            }

            onResult?.invoke(
                ShiftMergeOutcome(
                    keptStation = stationToKeep,
                    deletedStation = stationToDelete,
                    movedTaskCount = tasksToMove.size,
                    totalTaskCount = sourceTasks.size + targetTasks.size
                )
            )
        }
    }

    data class ShiftMergePlan(
        val keptStation: ShiftStation,
        val keptOriginalCount: Int,
        val deletedStation: ShiftStation,
        val deletedOriginalCount: Int,
        val isEqualCount: Boolean
    )

    suspend fun exportAllDataToZip(context: Context): java.io.File? {
        val cats = repository.getCategoriesDirect()
        val notes = repository.getAllNotesDirect()
        val quickNotes = repository.getAllQuickNotesDirect()
        val stations = repository.getAllShiftStationsDirect()
        val tasks = repository.getAllShiftTasksDirect()
        val handovers = repository.getAllShiftHandoversDirect()
        val roadmaps = repository.getAllRoadmapsDirect()
        val roadmapTasks = repository.getAllRoadmapTasksDirect()

        return com.example.utils.StorageUtils.exportDataToZip(
            context = context,
            categories = cats,
            notes = notes,
            quickNotes = quickNotes,
            shiftStations = stations,
            shiftTasks = tasks,
            shiftHandovers = handovers,
            roadmaps = roadmaps,
            roadmapTasks = roadmapTasks
        )
    }

    suspend fun selectStationByQrCode(qrCode: String, context: Context? = null): Boolean {
        val station = repository.getStationByQrCode(qrCode)
        return if (station != null) {
            selectStation(station.id, context)
            true
        } else {
            false
        }
    }

    // --- AI SCHEDULE PLANNER ---
    private val aiScheduleService = AiScheduleService()

    private val initialAiGreeting = AiChatMessage(
        isUser = false,
        text = "Xin chào! Tôi là Trợ lý AI Lập lịch trình thông minh. Bạn có thể trò chuyện với tôi để lên lịch cho 1 ngày học tập & vui chơi, chia nhỏ quy trình kho cá theo từng phút, hoặc lập danh mục công việc cho ca trực máy. Tôi sẽ tự động sắp xếp các mốc thời gian và bạn có thể chỉnh sửa tùy ý!",
        plan = null
    )

    val aiChatMessages = MutableStateFlow<List<AiChatMessage>>(listOf(initialAiGreeting))
    val isAiThinking = MutableStateFlow(false)

    fun sendAiSchedulePrompt(userPrompt: String) {
        val prompt = userPrompt.trim()
        if (prompt.isBlank()) return

        val userMessage = AiChatMessage(
            isUser = true,
            text = prompt
        )
        aiChatMessages.value = aiChatMessages.value + userMessage
        isAiThinking.value = true

        viewModelScope.launch {
            try {
                val resp = aiScheduleService.generateSchedule(prompt, aiChatMessages.value)
                val aiMessage = AiChatMessage(
                    isUser = false,
                    text = resp.text,
                    plan = resp.plan,
                    rotationPlan = resp.rotationPlan
                )
                aiChatMessages.value = aiChatMessages.value + aiMessage
            } catch (e: Exception) {
                val fallback = aiScheduleService.generateSmartLocalSchedule(prompt)
                aiChatMessages.value = aiChatMessages.value + AiChatMessage(
                    isUser = false,
                    text = fallback.text,
                    plan = fallback.plan,
                    rotationPlan = fallback.rotationPlan
                )
            } finally {
                isAiThinking.value = false
            }
        }
    }

    val shiftRotationConfig = MutableStateFlow<ShiftRotationConfig>(
        appContext?.let { ShiftRotationManager.loadConfig(it) }
            ?: ShiftRotationManager.createDefault2WeekConfig(System.currentTimeMillis())
    )

    fun reloadShiftRotationConfig(context: Context) {
        shiftRotationConfig.value = ShiftRotationManager.loadConfig(context)
    }

    fun saveShiftRotationConfig(context: Context, config: ShiftRotationConfig, forceNow: Boolean = false) {
        viewModelScope.launch {
            ShiftRotationManager.saveConfig(context, config)
            shiftRotationConfig.value = config
            if (config.isEnabled) {
                val result = ShiftRotationManager.applyRotationForToday(context, forceImmediate = forceNow)
                if (result.first != null) {
                    val newSet = setOf(result.first!!.id)
                    startedStationIds.value = newSet
                    selectedStationId.value = result.first!!.id
                    isShiftStarted.value = true
                    prefs?.edit()
                        ?.putStringSet("started_station_ids", HashSet(newSet))
                        ?.putBoolean("is_shift_started", true)
                        ?.putString("selected_station_id", result.first!!.id)
                        ?.apply()
                }
            }
        }
    }

    fun forceApplyRotationToday(context: Context) {
        viewModelScope.launch {
            val result = ShiftRotationManager.applyRotationForToday(context, forceImmediate = true)
            if (result.first != null) {
                val newSet = setOf(result.first!!.id)
                startedStationIds.value = newSet
                selectedStationId.value = result.first!!.id
                isShiftStarted.value = true
                prefs?.edit()
                    ?.putStringSet("started_station_ids", HashSet(newSet))
                    ?.putBoolean("is_shift_started", true)
                    ?.putString("selected_station_id", result.first!!.id)
                    ?.apply()
            }
            android.widget.Toast.makeText(context, result.second, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun applyRotationPlanFromAi(context: Context, plan: AiRotationPlan) {
        viewModelScope.launch {
            val existingStations = repository.getAllShiftStationsDirect()
            val stationMap = mutableMapOf<String, String>() // name -> id

            // Ensure stations mentioned in the plan ("ca ngày", "ca đêm", "ngày nghỉ") exist in DB
            plan.weeks.flatMap { it.days }.map { it.stationName.trim() }.distinct().forEach { stName ->
                val match = existingStations.find { it.name.trim().equals(stName, ignoreCase = true) }
                if (match != null) {
                    stationMap[stName.lowercase()] = match.id
                } else {
                    val icon = when {
                        stName.contains("ngày", ignoreCase = true) -> "☀️"
                        stName.contains("đêm", ignoreCase = true) -> "🌙"
                        stName.contains("nghỉ", ignoreCase = true) -> "🌴"
                        else -> "🏭"
                    }
                    val newSt = ShiftStation(
                        name = stName,
                        icon = icon,
                        description = "Tự động tạo theo chu kỳ xoay ca"
                    )
                    repository.insertStation(newSt)
                    stationMap[stName.lowercase()] = newSt.id
                }
            }

            val currentMonday = ShiftRotationManager.getMondayOfDate(System.currentTimeMillis())
            val assignments = mutableListOf<ShiftDayAssignment>()

            plan.weeks.forEachIndexed { wIdx, week ->
                week.days.forEach { day ->
                    val stId = stationMap[day.stationName.trim().lowercase()]
                    assignments.add(
                        ShiftDayAssignment(
                            weekIndex = wIdx,
                            dayOfWeek = day.dayOfWeek,
                            stationId = stId,
                            targetStationName = day.stationName
                        )
                    )
                }
            }

            val newConfig = ShiftRotationConfig(
                isEnabled = true,
                cycleWeeks = plan.cycleWeeks,
                anchorMondayMillis = currentMonday,
                switchTimeStr = "07:30",
                notifyOnSwitch = true,
                notifyOnlyOnShiftChange = true,
                stationStartTimes = mapOf("ca ngày" to "07:30", "ca đêm" to "19:00"),
                assignments = assignments
            )

            ShiftRotationManager.saveConfig(context, newConfig)
            shiftRotationConfig.value = newConfig

            val applied = ShiftRotationManager.applyRotationForToday(context)
            if (applied.first != null) {
                val newSet = setOf(applied.first!!.id)
                startedStationIds.value = newSet
                selectedStationId.value = applied.first!!.id
                isShiftStarted.value = true
                prefs?.edit()
                    ?.putStringSet("started_station_ids", HashSet(newSet))
                    ?.putBoolean("is_shift_started", true)
                    ?.putString("selected_station_id", applied.first!!.id)
                    ?.apply()
            }

            android.widget.Toast.makeText(context, "🔄 Đã kích hoạt chu kỳ xoay ca: ${plan.title}!", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    fun clearAiChat() {
        aiChatMessages.value = listOf(initialAiGreeting)
    }

    fun generateExternalPrompt(topic: String, startTime: String = "", endTime: String = ""): String {
        return aiScheduleService.generateExternalPrompt(topic, startTime, endTime)
    }

    fun importExternalAiSchedule(rawText: String): Pair<Boolean, String> {
        val (plan, errorMsg) = aiScheduleService.parseExternalSchedule(rawText)
        if (plan != null) {
            val userMsg = AiChatMessage(
                isUser = true,
                text = "📥 [Đã nạp lịch trình từ AI ngoài: ${plan.title}]"
            )
            val aiMsg = AiChatMessage(
                isUser = false,
                text = "🎉 **Đã nhập thành công lịch trình từ AI ngoài!**\n\n📌 **Tiêu đề:** ${plan.title}\n📍 **Vị trí đề xuất:** ${plan.suggestedIcon} ${plan.suggestedStationName}\n⏱️ **Số lượng bước:** ${plan.steps.size} bước công việc.\n\nBạn có thể nhấn **'Bắt đầu BÂY GIỜ'** để tịnh tiến thời gian về hiện tại, nhấn vào từng bước để chỉnh sửa hoặc nhấn nút **'Tạo vị trí mới'** bên dưới.",
                plan = plan
            )
            aiChatMessages.value = aiChatMessages.value + userMsg + aiMsg
            return Pair(true, "Đã nhập thành công ${plan.steps.size} bước công việc!")
        } else {
            return Pair(false, errorMsg ?: "Không thể phân tích cú pháp lịch trình.")
        }
    }

    fun applyAiScheduleToStation(
        context: Context,
        stationId: String,
        steps: List<AiScheduleStep>,
        startShiftImmediately: Boolean = false
    ) {
        viewModelScope.launch {
            val targetStation = repository.getStationById(stationId)
            if (startShiftImmediately && targetStation != null && !targetStation.isActive) {
                repository.insertStation(targetStation.copy(isActive = true))
            }

            val isAlreadyStarted = startedStationIds.value.contains(stationId)
            steps.forEach { step ->
                val timeList = parseMultipleTimes(step.timeScheduled)
                val times = if (timeList.isNotEmpty()) timeList else {
                    val parsed = parseHourMinute(step.timeScheduled)
                    if (parsed != null) listOf(String.format(java.util.Locale.getDefault(), "%02d:%02d", parsed.first, parsed.second))
                    else listOf(step.timeScheduled.trim())
                }

                times.forEach { singleTime ->
                    val task = ShiftTask(
                        id = java.util.UUID.randomUUID().toString(),
                        stationId = stationId,
                        timeScheduled = singleTime,
                        title = step.title,
                        instruction = step.instruction,
                        priority = step.priority,
                        requiresConfirmation = false,
                        isCompleted = false,
                        hasLoudAlarm = step.hasLoudAlarm,
                        actionType = step.actionType,
                        targetPackageName = step.targetPackageName,
                        targetAppName = step.targetAppName
                    )
                    repository.insertTask(task)

                    // Nếu ca làm của vị trí này ĐÃ BẮT ĐẦU hoặc người dùng chọn Bắt đầu ca ngay:
                    // Lập tức hẹn giờ chuông báo thức cho từng tác vụ mới thêm!
                    if ((isAlreadyStarted || startShiftImmediately) && !task.isHidden && !task.isCompleted) {
                        scheduleShiftTaskAlarm(context, task)
                    }
                }
            }
            if (targetStation?.isActive != false || startShiftImmediately) {
                selectStation(stationId, context)
            }

            if (startShiftImmediately && !isAlreadyStarted) {
                startShiftForStation(stationId, "Lịch trình AI", context)
            }
        }
    }
    fun insertStationDirect(name: String, icon: String = "🏭", description: String = "Ca làm việc") {
        viewModelScope.launch {
            val existing = repository.getAllShiftStationsDirect().find { it.name.trim().equals(name.trim(), ignoreCase = true) }
            if (existing == null) {
                val newId = "station_" + java.util.UUID.randomUUID().toString().take(8)
                val st = ShiftStation(
                    id = newId,
                    name = name,
                    icon = icon,
                    description = description,
                    qrCode = "STATION_${newId.take(8)}"
                )
                repository.insertStation(st)
                if (selectedStationId.value == null) {
                    selectedStationId.value = newId
                    prefs?.edit()?.putString("selected_station_id", newId)?.apply()
                }
            }
        }
    }

    fun createStationAndApplyAiSchedule(
        context: Context,
        stationName: String,
        stationIcon: String = "✨",
        steps: List<AiScheduleStep>,
        startShiftImmediately: Boolean = false,
        saveToHidden: Boolean = false
    ) {
        viewModelScope.launch {
            val newStationId = java.util.UUID.randomUUID().toString()
            val shouldStartImmediately = startShiftImmediately && !saveToHidden
            val station = ShiftStation(
                id = newStationId,
                name = stationName.ifBlank { "Lịch trình AI" },
                icon = stationIcon.ifBlank { "✨" },
                description = "Lập bởi Trợ lý AI",
                qrCode = "STATION_${newStationId.take(8)}",
                isActive = !saveToHidden
            )
            repository.insertStation(station)
            if (!saveToHidden) {
                selectedStationId.value = newStationId
                prefs?.edit()?.putString("selected_station_id", newStationId)?.apply()
            }

            val insertedTasks = mutableListOf<ShiftTask>()
            steps.forEach { step ->
                val timeList = parseMultipleTimes(step.timeScheduled)
                val times = if (timeList.isNotEmpty()) timeList else {
                    val parsed = parseHourMinute(step.timeScheduled)
                    if (parsed != null) listOf(String.format(java.util.Locale.getDefault(), "%02d:%02d", parsed.first, parsed.second))
                    else listOf(step.timeScheduled.trim())
                }

                times.forEach { singleTime ->
                    val task = ShiftTask(
                        id = java.util.UUID.randomUUID().toString(),
                        stationId = newStationId,
                        timeScheduled = singleTime,
                        title = step.title,
                        instruction = step.instruction,
                        priority = step.priority,
                        requiresConfirmation = false,
                        isCompleted = false,
                        hasLoudAlarm = step.hasLoudAlarm,
                        actionType = step.actionType,
                        targetPackageName = step.targetPackageName,
                        targetAppName = step.targetAppName
                    )
                    repository.insertTask(task)
                    insertedTasks.add(task)
                }
            }

            if (shouldStartImmediately) {
                startShiftForStation(newStationId, "Lịch trình AI", context)
                insertedTasks.filter { !it.isHidden && !it.isCompleted }.forEach { task ->
                    scheduleShiftTaskAlarm(context, task)
                }
            }
        }
    }

    fun toggleTaskLoudAlarm(task: ShiftTask, context: Context) {
        viewModelScope.launch {
            val updated = task.copy(hasLoudAlarm = !task.hasLoudAlarm)
            repository.updateTask(updated)
            if (startedStationIds.value.contains(task.stationId)) {
                cancelShiftTaskAlarm(context, task)
                if (!updated.isHidden && !updated.isCompleted) {
                    scheduleShiftTaskAlarm(context, updated)
                }
            }
        }
    }

    fun setStationAllTasksLoudAlarm(stationId: String, enableLoud: Boolean, context: Context) {
        viewModelScope.launch {
            val tasks = repository.getAllShiftTasksDirect().filter { it.stationId == stationId }
            tasks.forEach { task ->
                val updated = task.copy(hasLoudAlarm = enableLoud)
                repository.updateTask(updated)
                if (startedStationIds.value.contains(stationId)) {
                    cancelShiftTaskAlarm(context, task)
                    if (!updated.isHidden && !updated.isCompleted) {
                        scheduleShiftTaskAlarm(context, updated)
                    }
                }
            }
        }
    }

    fun rescheduleStationTasks(
        context: Context,
        stationId: String,
        newStartTimeStr: String,
        resetCompleted: Boolean = true
    ) {
        viewModelScope.launch {
            val tasks = repository.getTasksForStationDirect(stationId)
            if (tasks.isEmpty()) return@launch

            val parsedNewStart = parseHourMinute(newStartTimeStr) ?: return@launch
            val newStartMinutes = parsedNewStart.first * 60 + parsedNewStart.second

            // Sort tasks by current scheduled time
            val sortedTasks = tasks.sortedBy { task ->
                parseHourMinute(task.timeScheduled)?.let { it.first * 60 + it.second } ?: 0
            }

            val firstTaskMinutes = parseHourMinute(sortedTasks.first().timeScheduled)?.let {
                it.first * 60 + it.second
            } ?: newStartMinutes

            sortedTasks.forEach { task ->
                // Cancel existing alarm
                cancelShiftTaskAlarm(context, task)

                val taskMinutes = parseHourMinute(task.timeScheduled)?.let {
                    it.first * 60 + it.second
                } ?: firstTaskMinutes

                val diffFromFirst = (taskMinutes - firstTaskMinutes).let {
                    if (it < 0) it + 1440 else it
                }

                val targetMinutes = (newStartMinutes + diffFromFirst) % 1440
                val newHour = targetMinutes / 60
                val newMin = targetMinutes % 60
                val newTimeScheduled = String.format(java.util.Locale.getDefault(), "%02d:%02d", newHour, newMin)

                val updatedTask = task.copy(
                    timeScheduled = newTimeScheduled,
                    isCompleted = if (resetCompleted) false else task.isCompleted,
                    completedAt = if (resetCompleted) null else task.completedAt
                )
                repository.updateTask(updatedTask)

                if (startedStationIds.value.contains(stationId) && !updatedTask.isHidden && !updatedTask.isCompleted) {
                    scheduleShiftTaskAlarm(context, updatedTask)
                }
            }
        }
    }

    fun shiftAiPlanSteps(steps: List<AiScheduleStep>, newStartTimeStr: String): List<AiScheduleStep> {
        if (steps.isEmpty()) return steps
        val parsedNewStart = parseHourMinute(newStartTimeStr) ?: return steps
        val newStartMinutes = parsedNewStart.first * 60 + parsedNewStart.second

        val firstMinutes = parseHourMinute(steps.first().timeScheduled)?.let {
            it.first * 60 + it.second
        } ?: newStartMinutes

        return steps.map { step ->
            val curMinutes = parseHourMinute(step.timeScheduled)?.let {
                it.first * 60 + it.second
            } ?: firstMinutes
            val diff = (curMinutes - firstMinutes).let { if (it < 0) it + 1440 else it }
            val targetMin = (newStartMinutes + diff) % 1440
            val h = targetMin / 60
            val m = targetMin % 60
            step.copy(timeScheduled = String.format(java.util.Locale.getDefault(), "%02d:%02d", h, m))
        }
    }

    fun getInstalledApps(context: Context): List<InstalledAppItem> {
        return try {
            val pm = context.packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val apps = pm.queryIntentActivities(mainIntent, 0)
            apps.mapNotNull { resolveInfo ->
                val pkg = resolveInfo.activityInfo?.packageName ?: return@mapNotNull null
                val name = resolveInfo.loadLabel(pm)?.toString() ?: pkg
                InstalledAppItem(packageName = pkg, appName = name)
            }.distinctBy { it.packageName }
             .sortedBy { it.appName.lowercase() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun isDeviceAdminActive(context: Context): Boolean {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? android.app.admin.DevicePolicyManager ?: return false
        val comp = android.content.ComponentName(context, AppDeviceAdminReceiver::class.java)
        return dpm.isAdminActive(comp)
    }

    fun getDeviceAdminPromptIntent(context: Context): Intent {
        val comp = android.content.ComponentName(context, AppDeviceAdminReceiver::class.java)
        return Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN, comp)
            putExtra(android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Cho phép ứng dụng tự động khóa màn hình và đóng ứng dụng khi đến giờ hẹn đi ngủ.")
        }
    }

    fun canDrawOverlays(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }
    }

    fun getOverlayPermissionIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
        } else {
            Intent()
        }
    }

    fun isNotificationPolicyAccessGranted(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.isNotificationPolicyAccessGranted ?: true
        } else {
            true
        }
    }

    fun getNotificationPolicyAccessIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
        } else {
            Intent()
        }
    }

    // =========================================================================
    // --- ROADMAP & MULTI-MONTH AI PLANNING (LỘ TRÌNH & KẾ HOẠCH ĐA THÁNG) ---
    // =========================================================================

    val allRoadmaps: StateFlow<List<Roadmap>> = repository.allRoadmaps
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val allRoadmapTasks: StateFlow<List<RoadmapTask>> = repository.allRoadmapTasks
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val selectedRoadmapId = MutableStateFlow<String?>(null)

    val selectedRoadmap: StateFlow<Roadmap?> = combine(allRoadmaps, selectedRoadmapId) { roadmaps, id ->
        if (id != null) roadmaps.find { it.id == id } else null
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val selectedRoadmapTasks: StateFlow<List<RoadmapTask>> = selectedRoadmap
        .flatMapLatest { roadmap ->
            if (roadmap == null) flowOf(emptyList()) else repository.getTasksForRoadmap(roadmap.id)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val initialRoadmapGreeting = AiRoadmapChatMessage(
        isUser = false,
        text = "Xin chào! Tôi là Trợ lý AI Lập lộ trình & Kế hoạch Đa tháng. Bạn có thể trò chuyện với tôi để lên lịch trình chi tiết trải dài nhiều tháng: từ kế hoạch nông nghiệp (trồng ngô, trồng lúa 3 tháng, chăm sóc hoa màu theo đợt bón phân/phun thuốc), đến hành trình du lịch phượt 1 tháng xuyên Việt, ôn thi, rèn luyện thể chất hay xây dựng dự án. Tôi sẽ tự động tính toán các mốc ngày và hẹn giờ thông báo cho bạn!",
        roadmapPlan = null
    )

    val aiRoadmapChatMessages = MutableStateFlow<List<AiRoadmapChatMessage>>(listOf(initialRoadmapGreeting))
    val isAiRoadmapThinking = MutableStateFlow(false)

    fun selectRoadmap(id: String?) {
        selectedRoadmapId.value = id
    }

    fun sendRoadmapChatMessage(userPrompt: String, startDateStr: String) {
        val prompt = userPrompt.trim()
        if (prompt.isBlank()) return

        val userMessage = AiRoadmapChatMessage(
            isUser = true,
            text = prompt
        )
        aiRoadmapChatMessages.value = aiRoadmapChatMessages.value + userMessage
        isAiRoadmapThinking.value = true

        viewModelScope.launch {
            try {
                val (replyText, plan) = aiScheduleService.generateRoadmapPlan(
                    userPrompt = prompt,
                    startDateStr = startDateStr,
                    history = aiRoadmapChatMessages.value
                )
                val aiMessage = AiRoadmapChatMessage(
                    isUser = false,
                    text = replyText,
                    roadmapPlan = plan
                )
                aiRoadmapChatMessages.value = aiRoadmapChatMessages.value + aiMessage
            } catch (e: Exception) {
                e.printStackTrace()
                aiRoadmapChatMessages.value = aiRoadmapChatMessages.value + AiRoadmapChatMessage(
                    isUser = false,
                    text = "Không thể kết nối AI, vui lòng thử lại: ${e.localizedMessage ?: "Lỗi mạng"}"
                )
            } finally {
                isAiRoadmapThinking.value = false
            }
        }
    }

    fun clearRoadmapChat() {
        aiRoadmapChatMessages.value = listOf(initialRoadmapGreeting)
    }

    fun generateExternalRoadmapPrompt(
        topic: String,
        startDate: String = "2026-10-29",
        durationDays: Int? = null,
        category: String = "Nông nghiệp",
        planType: RoadmapPlanType = RoadmapPlanType.AUTO
    ): String {
        return aiScheduleService.generateExternalRoadmapPrompt(topic, startDate, durationDays, category, planType)
    }

    fun analyzeRoadmapIntent(
        topic: String,
        currentDurationDays: Int? = null,
        selectedPlanType: RoadmapPlanType = RoadmapPlanType.AUTO
    ): AiScheduleService.RoadmapIntentAnalysis {
        return aiScheduleService.analyzeRoadmapIntent(topic, currentDurationDays, selectedPlanType)
    }

    fun importExternalAiRoadmap(rawText: String): Pair<Boolean, String> {
        val (plan, errorMsg) = aiScheduleService.parseExternalRoadmap(rawText)
        if (plan != null) {
            val typeLabel = when (plan.planType) {
                "SHORT_EVENT" -> "⚡ Sự kiện ngắn"
                "TIME_BOUND" -> "⏱️ Có thời hạn"
                "HYBRID" -> "🔀 Lịch trình hỗn hợp"
                else -> "📅 Kế hoạch đa tháng"
            }
            val userMsg = AiRoadmapChatMessage(
                isUser = true,
                text = "📥 [Đã nạp lộ trình từ AI ngoài: ${plan.title}]"
            )
            val aiMsg = AiRoadmapChatMessage(
                isUser = false,
                text = "🎉 **Đã nhập thành công lộ trình từ AI ngoài!**\n\n📌 **Lộ trình:** ${plan.icon} ${plan.title}\n🏷️ **Phân loại:** $typeLabel\n📂 **Danh mục:** ${plan.category}\n📅 **Thời lượng:** ${plan.totalDays} ngày (${plan.tasks.size} mốc công việc)${if (plan.eventDate != null) "\n⏰ **Sự kiện:** ${plan.eventDate} ${plan.eventTime ?: ""}" else ""}${if (plan.timezone != null) "\n🌏 **Múi giờ:** ${plan.timezone}" else ""}\n📝 **Mô tả:** ${plan.description}\n\nBạn có thể kiểm tra danh sách các mốc bên dưới và nhấn **'Áp dụng và lưu lộ trình'** để bắt đầu theo dõi.",
                roadmapPlan = plan
            )
            aiRoadmapChatMessages.value = aiRoadmapChatMessages.value + userMsg + aiMsg
            return Pair(true, "Đã nhập thành công lộ trình '${plan.title}' ($typeLabel) với ${plan.tasks.size} mốc công việc!")
        } else {
            return Pair(false, errorMsg ?: "Không thể phân tích cú pháp lộ trình.")
        }
    }

    fun applyAndSaveRoadmap(plan: AiRoadmapPlan, startDateStr: String, context: Context) {
        viewModelScope.launch {
            try {
                val startCal = java.util.Calendar.getInstance()
                val sdfDate = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
                try {
                    val parsed = sdfDate.parse(startDateStr)
                    if (parsed != null) startCal.time = parsed
                } catch (e: Exception) {
                    e.printStackTrace()
                }

                val roadmap = Roadmap(
                    title = plan.title,
                    category = plan.category,
                    icon = plan.icon,
                    startDate = startDateStr,
                    totalDays = plan.totalDays,
                    description = plan.description
                )
                repository.insertRoadmap(roadmap)

                val tasks = plan.tasks.map { step ->
                    val taskCal = startCal.clone() as java.util.Calendar
                    taskCal.add(java.util.Calendar.DAY_OF_YEAR, step.dayOffset)
                    val dateFormatted = sdfDate.format(taskCal.time)

                    RoadmapTask(
                        roadmapId = roadmap.id,
                        dayOffset = step.dayOffset,
                        scheduledDate = dateFormatted,
                        scheduledTime = step.scheduledTime,
                        title = step.title,
                        instruction = step.instruction,
                        phase = step.phase,
                        priority = step.priority,
                        hasReminder = true,
                        hasLoudAlarm = step.hasLoudAlarm
                    )
                }

                repository.insertRoadmapTasks(tasks)
                selectedRoadmapId.value = roadmap.id

                // Schedule notification alarms for all upcoming tasks
                for (t in tasks) {
                    scheduleRoadmapTaskAlarm(context, t)
                }

                android.widget.Toast.makeText(
                    context,
                    "🎉 Đã lưu lộ trình '${roadmap.title}' (${tasks.size} công việc) và kích hoạt nhắc nhở!",
                    android.widget.Toast.LENGTH_LONG
                ).show()
            } catch (e: Exception) {
                e.printStackTrace()
                android.widget.Toast.makeText(context, "Lỗi khi lưu lộ trình: ${e.message}", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun toggleRoadmapTaskCompleted(task: RoadmapTask, context: Context) {
        viewModelScope.launch {
            val isNowCompleted = !task.isCompleted
            val updated = task.copy(
                isCompleted = isNowCompleted,
                completedAt = if (isNowCompleted) System.currentTimeMillis() else null
            )
            repository.updateRoadmapTask(updated)
            if (isNowCompleted) {
                cancelRoadmapTaskAlarm(context, task)
            } else {
                scheduleRoadmapTaskAlarm(context, updated)
            }
        }
    }

    fun updateRoadmapTask(task: RoadmapTask, context: Context) {
        viewModelScope.launch {
            repository.updateRoadmapTask(task)
            if (task.isCompleted || !task.hasReminder) {
                cancelRoadmapTaskAlarm(context, task)
            } else {
                scheduleRoadmapTaskAlarm(context, task)
            }
        }
    }

    fun setRoadmapAllTasksLoudAlarm(roadmapId: String, enableLoud: Boolean, context: Context) {
        viewModelScope.launch {
            val tasks = repository.getAllRoadmapTasksDirect().filter { it.roadmapId == roadmapId }
            if (tasks.isEmpty()) return@launch

            val updatedTasks = tasks.map { task ->
                if (enableLoud) {
                    task.copy(hasLoudAlarm = true, hasReminder = true)
                } else {
                    task.copy(hasLoudAlarm = false)
                }
            }
            repository.insertRoadmapTasks(updatedTasks)

            updatedTasks.forEachIndexed { idx, updated ->
                val oldTask = tasks[idx]
                cancelRoadmapTaskAlarm(context, oldTask)
                if (!updated.isCompleted && updated.hasReminder) {
                    scheduleRoadmapTaskAlarm(context, updated)
                }
            }
        }
    }

    fun deleteRoadmapTask(task: RoadmapTask, context: Context) {
        viewModelScope.launch {
            cancelRoadmapTaskAlarm(context, task)
            repository.deleteRoadmapTask(task)
        }
    }

    fun addCustomRoadmapTask(task: RoadmapTask, context: Context) {
        viewModelScope.launch {
            repository.insertRoadmapTask(task)
            if (task.hasReminder && !task.isCompleted) {
                scheduleRoadmapTaskAlarm(context, task)
            }
        }
    }

    fun updateRoadmap(roadmap: Roadmap, context: Context) {
        viewModelScope.launch {
            repository.updateRoadmap(roadmap)
            android.widget.Toast.makeText(context, "Đã cập nhật thông tin lộ trình", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun deleteRoadmap(roadmap: Roadmap, context: Context) {
        viewModelScope.launch {
            val tasks = repository.getAllRoadmapTasksDirect().filter { it.roadmapId == roadmap.id }
            for (t in tasks) {
                cancelRoadmapTaskAlarm(context, t)
            }
            repository.deleteRoadmap(roadmap)
            if (selectedRoadmapId.value == roadmap.id) {
                selectedRoadmapId.value = null
            }
            android.widget.Toast.makeText(context, "Đã xóa lộ trình '${roadmap.title}'", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    fun scheduleRoadmapTaskAlarm(context: Context, task: RoadmapTask) {
        if (task.isCompleted || !task.hasReminder) return

        try {
            val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            val date = sdf.parse("${task.scheduledDate} ${task.scheduledTime}") ?: return
            val triggerTimeMs = date.time
            val now = System.currentTimeMillis()

            // If time is more than 30s in the past, do not ring
            if (triggerTimeMs < now - 30_000) return

            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, ReminderReceiver::class.java).apply {
                putExtra("NOTE_ID", task.id)
                putExtra("NOTE_TEXT", "${task.title}\n${task.instruction}")
                putExtra("CATEGORY_NAME", "Lộ trình (${task.scheduledTime})")
                putExtra("IS_ROADMAP_TASK", true)
                putExtra("ROADMAP_ID", task.roadmapId)
                putExtra("HAS_LOUD_ALARM", task.hasLoudAlarm)
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                task.id.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTimeMs,
                    pendingIntent
                )
            } else {
                alarmManager.setExact(
                    AlarmManager.RTC_WAKEUP,
                    triggerTimeMs,
                    pendingIntent
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun cancelRoadmapTaskAlarm(context: Context, task: RoadmapTask) {
        try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, ReminderReceiver::class.java)
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                task.id.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarmManager.cancel(pendingIntent)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}

data class InstalledAppItem(
    val packageName: String,
    val appName: String
)

