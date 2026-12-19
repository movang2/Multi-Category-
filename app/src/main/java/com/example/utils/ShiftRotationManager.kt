package com.example.utils

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.AppDatabase
import com.example.data.ShiftDayAssignment
import com.example.data.ShiftRotationConfig
import com.example.data.ShiftStation
import com.example.data.ShiftTask
import com.example.receivers.ReminderReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Date
import java.util.Locale

object ShiftRotationManager {

    private const val PREFS_NAME = "notes_app_prefs"
    private const val KEY_CONFIG_JSON = "shift_rotation_config_json"
    private const val KEY_LAST_ROTATED_IDENTITY = "last_rotated_station_identity"
    private const val ROTATION_ALARM_REQUEST_CODE = 8881
    private const val ROTATION_NOTIFICATION_CHANNEL_ID = "shift_rotation_channel"

    fun getMondayOfDate(timeMs: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = timeMs
            firstDayOfWeek = Calendar.MONDAY
            set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun getDayOfWeek1To7(cal: Calendar): Int {
        return when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> 1
            Calendar.TUESDAY -> 2
            Calendar.WEDNESDAY -> 3
            Calendar.THURSDAY -> 4
            Calendar.FRIDAY -> 5
            Calendar.SATURDAY -> 6
            Calendar.SUNDAY -> 7
            else -> 1
        }
    }

    fun getDayName(dayOfWeek: Int): String {
        return when (dayOfWeek) {
            1 -> "Thứ Hai"
            2 -> "Thứ Ba"
            3 -> "Thứ Tư"
            4 -> "Thứ Năm"
            5 -> "Thứ Sáu"
            6 -> "Thứ Bảy"
            7 -> "Chủ Nhật"
            else -> "Thứ $dayOfWeek"
        }
    }

    fun getWeekIndex(anchorMondayMs: Long, targetMs: Long, totalWeeks: Int): Int {
        if (totalWeeks <= 1) return 0
        val targetMonday = getMondayOfDate(targetMs)
        val diffWeeks = ((targetMonday - anchorMondayMs) / (7L * 24 * 60 * 60 * 1000L)).toInt()
        val normalized = diffWeeks % totalWeeks
        return if (normalized < 0) normalized + totalWeeks else normalized
    }

    fun parseTimeToMinutes(timeStr: String): Int? {
        val parts = timeStr.trim().replace("h", ":").split(":")
        val h = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
        return h * 60 + m
    }

    fun formatMinutesToTime(minutes: Int): String {
        val h = (minutes / 60) % 24
        val m = minutes % 60
        return String.format(Locale.getDefault(), "%02d:%02d", h, m)
    }

    fun getEffectiveStartTime(
        config: ShiftRotationConfig,
        stationName: String,
        stationId: String? = null,
        allTasks: List<ShiftTask>? = null
    ): String {
        val cleanName = stationName.trim().lowercase(Locale.getDefault())

        // 1. Kiểm tra cấu hình giờ bắt đầu riêng cho từng ca trong config
        config.stationStartTimes.entries.find { (k, v) ->
            (k.trim().equals(cleanName, ignoreCase = true) || cleanName.contains(k.trim().lowercase(Locale.getDefault()))) && v.isNotBlank()
        }?.value?.let {
            val v = it.trim()
            if (v != "06:00") return v // Loại bỏ mốc 06:00 cũ
        }

        // 2. Tự động lấy mốc giờ của công việc sớm nhất trong ca nếu có
        if (!allTasks.isNullOrEmpty()) {
            val stationTasks = if (!stationId.isNullOrBlank()) {
                allTasks.filter { it.stationId == stationId && it.timeScheduled.isNotBlank() }
            } else {
                allTasks.filter { cleanName.contains(it.stationId.lowercase(Locale.getDefault())) || cleanName.contains("ngày") || cleanName.contains("đêm") }
            }
            val earliestMinutes = stationTasks
                .mapNotNull { parseTimeToMinutes(it.timeScheduled) }
                .minOrNull()
            if (earliestMinutes != null) {
                return formatMinutesToTime(earliestMinutes)
            }
        }

        // 3. Mặc định giờ bắt đầu nếu chưa thiết lập
        return if (config.switchTimeStr.isBlank() || config.switchTimeStr == "06:00") "07:30" else config.switchTimeStr
    }

    fun loadConfig(context: Context): ShiftRotationConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val jsonStr = prefs.getString(KEY_CONFIG_JSON, null)
        if (jsonStr.isNullOrBlank()) {
            return createDefault2WeekConfig(getMondayOfDate(System.currentTimeMillis()))
        }

        return try {
            val root = JSONObject(jsonStr)
            val isEnabled = root.optBoolean("isEnabled", false)
            val cycleWeeks = root.optInt("cycleWeeks", 2).coerceAtLeast(1)
            val anchor = root.optLong("anchorMondayMillis", getMondayOfDate(System.currentTimeMillis()))
            var switchTime = root.optString("switchTimeStr", "07:30")
            if (switchTime == "06:00" || switchTime.isBlank()) {
                switchTime = "07:30"
            }
            val notify = root.optBoolean("notifyOnSwitch", true)
            val notifyOnlyOnChange = root.optBoolean("notifyOnlyOnShiftChange", true)

            val startTimesMap = mutableMapOf<String, String>()
            val startTimesObj = root.optJSONObject("stationStartTimes")
            if (startTimesObj != null) {
                val keys = startTimesObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = startTimesObj.optString(k, "")
                    if (v.isNotBlank()) {
                        startTimesMap[k] = if (v == "06:00") "07:30" else v
                    }
                }
            }

            val assignmentsList = mutableListOf<ShiftDayAssignment>()
            val arr = root.optJSONArray("assignments")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    assignmentsList.add(
                        ShiftDayAssignment(
                            weekIndex = obj.optInt("weekIndex", 0),
                            dayOfWeek = obj.optInt("dayOfWeek", 1),
                            stationId = obj.optString("stationId").takeIf { it.isNotBlank() },
                            targetStationName = obj.optString("targetStationName", ""),
                            customStartTime = obj.optString("customStartTime").takeIf { it.isNotBlank() && it != "06:00" }
                        )
                    )
                }
            }

            ShiftRotationConfig(
                isEnabled = isEnabled,
                cycleWeeks = cycleWeeks,
                anchorMondayMillis = anchor,
                switchTimeStr = switchTime,
                notifyOnSwitch = notify,
                notifyOnlyOnShiftChange = notifyOnlyOnChange,
                stationStartTimes = startTimesMap,
                assignments = assignmentsList
            )
        } catch (e: Exception) {
            Log.e("ShiftRotationManager", "Failed to parse rotation config", e)
            createDefault2WeekConfig(getMondayOfDate(System.currentTimeMillis()))
        }
    }

    fun saveConfig(context: Context, config: ShiftRotationConfig) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        try {
            val root = JSONObject().apply {
                put("isEnabled", config.isEnabled)
                put("cycleWeeks", config.cycleWeeks)
                put("anchorMondayMillis", config.anchorMondayMillis)
                put("switchTimeStr", if (config.switchTimeStr == "06:00") "07:30" else config.switchTimeStr)
                put("notifyOnSwitch", config.notifyOnSwitch)
                put("notifyOnlyOnShiftChange", config.notifyOnlyOnShiftChange)

                val startTimesObj = JSONObject()
                config.stationStartTimes.forEach { (k, v) ->
                    if (v.isNotBlank()) {
                        startTimesObj.put(k, if (v == "06:00") "07:30" else v)
                    }
                }
                put("stationStartTimes", startTimesObj)

                val arr = JSONArray()
                config.assignments.forEach { a ->
                    val obj = JSONObject().apply {
                        put("weekIndex", a.weekIndex)
                        put("dayOfWeek", a.dayOfWeek)
                        put("stationId", a.stationId ?: "")
                        put("targetStationName", a.targetStationName)
                        if (!a.customStartTime.isNullOrBlank()) {
                            put("customStartTime", if (a.customStartTime == "06:00") "07:30" else a.customStartTime)
                        }
                    }
                    arr.put(obj)
                }
                put("assignments", arr)
            }
            prefs.edit().putString(KEY_CONFIG_JSON, root.toString()).apply()

            if (config.isEnabled) {
                scheduleNextRotationAlarm(context, config)
            } else {
                cancelRotationAlarm(context)
            }
        } catch (e: Exception) {
            Log.e("ShiftRotationManager", "Failed to save rotation config", e)
        }
    }

    fun createDefault2WeekConfig(anchorMonday: Long): ShiftRotationConfig {
        val assignments = mutableListOf<ShiftDayAssignment>()
        for (w in 0..1) {
            for (day in 1..7) {
                assignments.add(ShiftDayAssignment(w, day, null, "Nghỉ", null))
            }
        }
        return ShiftRotationConfig(
            isEnabled = false,
            cycleWeeks = 2,
            anchorMondayMillis = anchorMonday,
            switchTimeStr = "07:30",
            notifyOnSwitch = true,
            notifyOnlyOnShiftChange = true,
            stationStartTimes = emptyMap(),
            assignments = assignments
        )
    }

    fun scheduleNextRotationAlarm(context: Context, switchTimeStr: String) {
        val safeTime = if (switchTimeStr == "06:00" || switchTimeStr.isBlank()) "07:30" else switchTimeStr
        val config = loadConfig(context).copy(switchTimeStr = safeTime)
        scheduleNextRotationAlarm(context, config)
    }

    fun scheduleNextRotationAlarm(context: Context, configOverride: ShiftRotationConfig? = null) {
        try {
            val config = configOverride ?: loadConfig(context)
            if (!config.isEnabled) {
                cancelRotationAlarm(context)
                return
            }

            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val nowMs = System.currentTimeMillis()

            val db = AppDatabase.getDatabase(context)
            val allTasks = runCatching {
                kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                    db.shiftDao().getAllTasksDirect()
                }
            }.getOrNull() ?: emptyList()

            var nextTriggerMs: Long? = null

            // Quét từ hôm nay (offset 0) đến 14 ngày tới để tìm mốc chuyển ca kế tiếp trong tương lai
            for (offset in 0..14) {
                val targetCal = Calendar.getInstance().apply {
                    timeInMillis = nowMs
                    add(Calendar.DAY_OF_YEAR, offset)
                }
                val weekIdx = getWeekIndex(config.anchorMondayMillis, targetCal.timeInMillis, config.cycleWeeks)
                val dayOfWeek = getDayOfWeek1To7(targetCal)
                val assignment = config.assignments.find { it.weekIndex == weekIdx && it.dayOfWeek == dayOfWeek }
                val targetStationName = assignment?.targetStationName ?: if (dayOfWeek in 6..7) "Nghỉ" else "ca ngày"
                val targetStationId = assignment?.stationId

                val timeStr = assignment?.customStartTime
                    ?: getEffectiveStartTime(config, targetStationName, targetStationId, allTasks)

                val minutes = parseTimeToMinutes(timeStr) ?: (7 * 60 + 30)
                val hour = minutes / 60
                val min = minutes % 60

                targetCal.set(Calendar.HOUR_OF_DAY, hour)
                targetCal.set(Calendar.MINUTE, min)
                targetCal.set(Calendar.SECOND, 0)
                targetCal.set(Calendar.MILLISECOND, 0)

                // Cần nằm trong tương lai ít nhất 15 giây
                if (targetCal.timeInMillis > nowMs + 15_000L) {
                    nextTriggerMs = targetCal.timeInMillis
                    Log.d("ShiftRotationManager", "Next rotation trigger: day offset $offset, ca '$targetStationName' lúc ${targetCal.time}")
                    break
                }
            }

            if (nextTriggerMs == null) {
                val fallbackCal = Calendar.getInstance().apply {
                    add(Calendar.DAY_OF_YEAR, 1)
                    val parts = config.switchTimeStr.replace("h", ":").split(":")
                    set(Calendar.HOUR_OF_DAY, parts.getOrNull(0)?.toIntOrNull() ?: 7)
                    set(Calendar.MINUTE, parts.getOrNull(1)?.toIntOrNull() ?: 30)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                nextTriggerMs = fallbackCal.timeInMillis
            }

            val intent = Intent(context, ReminderReceiver::class.java).apply {
                putExtra("IS_SHIFT_ROTATION_CHECK", true)
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                ROTATION_ALARM_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        nextTriggerMs,
                        pendingIntent
                    )
                } else {
                    alarmManager.setExact(
                        AlarmManager.RTC_WAKEUP,
                        nextTriggerMs,
                        pendingIntent
                    )
                }
            } catch (se: SecurityException) {
                alarmManager.set(
                    AlarmManager.RTC_WAKEUP,
                    nextTriggerMs,
                    pendingIntent
                )
            }
            Log.d("ShiftRotationManager", "Scheduled next rotation alarm at: ${Date(nextTriggerMs)}")
        } catch (e: Exception) {
            Log.e("ShiftRotationManager", "Failed to schedule rotation alarm", e)
        }
    }

    fun cancelRotationAlarm(context: Context) {
        try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, ReminderReceiver::class.java)
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                ROTATION_ALARM_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarmManager.cancel(pendingIntent)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun applyRotationForToday(context: Context, forceImmediate: Boolean = false): Pair<ShiftStation?, String> = withContext(Dispatchers.IO) {
        val config = loadConfig(context)
        if (!config.isEnabled) {
            return@withContext Pair(null, "Tự động xoay ca đang tắt")
        }

        val now = Calendar.getInstance()
        val currentWeek = getWeekIndex(config.anchorMondayMillis, now.timeInMillis, config.cycleWeeks)
        val dayOfWeek = getDayOfWeek1To7(now)
        val dayName = getDayName(dayOfWeek)

        val assignment = config.assignments.find { it.weekIndex == currentWeek && it.dayOfWeek == dayOfWeek }
        if (assignment == null) {
            return@withContext Pair(null, "Không có lịch phân bổ cho hôm nay")
        }

        val db = AppDatabase.getDatabase(context)
        val stations = db.shiftDao().getAllStationsDirect()
        val allTasks = db.shiftDao().getAllTasksDirect()

        // Xác định giờ bắt đầu của ca hôm nay
        val targetStationName = assignment.targetStationName.ifBlank { "Nghỉ" }
        val targetStationId = assignment.stationId
        val effectiveStartTime = assignment.customStartTime
            ?: getEffectiveStartTime(config, targetStationName, targetStationId, allTasks)
        val startMinutes = parseTimeToMinutes(effectiveStartTime) ?: (7 * 60 + 30)

        val todayStartCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, startMinutes / 60)
            set(Calendar.MINUTE, startMinutes % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        // Nếu chạy tự động và chưa đến giờ bắt đầu của ca hôm nay (ví dụ: sáng thứ 2 chưa đến 19h ca đêm)
        if (!forceImmediate && now.timeInMillis < todayStartCal.timeInMillis - 120_000L) {
            Log.d("ShiftRotationManager", "Chưa đến giờ bắt đầu ca '$targetStationName' ($effectiveStartTime). Lên lịch hẹn đúng $effectiveStartTime.")
            scheduleNextRotationAlarm(context, config)
            return@withContext Pair<ShiftStation?, String>(
                null,
                "Chưa đến giờ bắt đầu ca '$targetStationName' ($effectiveStartTime). Sẽ tự động kích hoạt vào $effectiveStartTime."
            )
        }

        // Match station by ID or by name
        val isExplicitOff = assignment.stationId == null && assignment.targetStationName.trim().equals("Nghỉ", ignoreCase = true)
        val matchedStation = if (isExplicitOff) {
            null
        } else {
            stations.find { it.id == assignment.stationId }
                ?: stations.find {
                    it.name.trim().equals(assignment.targetStationName.trim(), ignoreCase = true)
                }
                ?: if (!assignment.targetStationName.trim().equals("Nghỉ", ignoreCase = true)) {
                    stations.find {
                        val sName = it.name.lowercase(Locale.getDefault())
                        val tName = assignment.targetStationName.lowercase(Locale.getDefault())
                        sName.contains(tName) || tName.contains(sName)
                    }
                } else null
        }

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        // 1. Xác định phân bổ ca của ngày hôm qua theo chu kỳ xoay ca
        val yesterdayCal = (now.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, -1)
        }
        val yesterdayWeek = getWeekIndex(config.anchorMondayMillis, yesterdayCal.timeInMillis, config.cycleWeeks)
        val yesterdayDayOfWeek = getDayOfWeek1To7(yesterdayCal)
        val yesterdayAssignment = config.assignments.find { it.weekIndex == yesterdayWeek && it.dayOfWeek == yesterdayDayOfWeek }

        fun normalizeShiftIdentity(stId: String?, stName: String): String {
            val clean = stName.trim().lowercase(Locale.getDefault())
            return when {
                clean.isBlank() || clean.contains("nghỉ") || clean == "off" -> "nghỉ"
                !stId.isNullOrBlank() -> "id:${stId.trim()}"
                else -> "name:$clean"
            }
        }

        val todayIdentity = normalizeShiftIdentity(
            assignment.stationId ?: matchedStation?.id,
            matchedStation?.name ?: assignment.targetStationName
        )
        val yesterdayIdentity = normalizeShiftIdentity(
            yesterdayAssignment?.stationId,
            yesterdayAssignment?.targetStationName ?: if (yesterdayDayOfWeek in 6..7) "nghỉ" else "ca ngày"
        )

        // So sánh: ca hôm nay có trùng loại ca với hôm qua theo lịch không?
        val isSameAsYesterday = (todayIdentity == yesterdayIdentity)
        val lastIdentity = prefs.getString(KEY_LAST_ROTATED_IDENTITY, null)
        val isSameAsLastRotated = lastIdentity != null && lastIdentity == todayIdentity

        // Nếu ca hôm nay giống hệt hôm qua theo lịch (VD: Thứ 3 giống Thứ 2, Thứ 4 giống Thứ 3)
        // -> Chắc chắn KHÔNG PHẢI đổi loại ca (isShiftChanged = false)!
        val isShiftChanged = if (isSameAsYesterday) {
            false
        } else {
            lastIdentity == null || !isSameAsLastRotated
        }

        // Chống lặp lại thông báo nhiều lần trong cùng 1 ngày
        val todayDateStr = String.format(Locale.getDefault(), "%04d-%02d-%02d", now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH))
        val lastNotifiedDate = prefs.getString("last_shift_rotation_notified_date", null)
        val alreadyNotifiedToday = (lastNotifiedDate == todayDateStr)

        val shouldNotify = config.notifyOnSwitch &&
            (!config.notifyOnlyOnShiftChange || isShiftChanged || forceImmediate) &&
            (!alreadyNotifiedToday || forceImmediate)

        if (matchedStation != null) {
            // Nếu ca được kích hoạt bởi chu kỳ xoay ca đang nằm trong kho ẩn, tự động đưa ra danh sách hoạt động
            if (!matchedStation.isActive) {
                db.shiftDao().insertStation(matchedStation.copy(isActive = true))
            }

            // Kích hoạt ca làm việc này và hủy ca khác
            val oldStartedIds = prefs.getStringSet("started_station_ids", emptySet()) ?: emptySet()

            oldStartedIds.filter { it != matchedStation.id }.forEach { oldStationId ->
                val oldTasks = allTasks.filter { it.stationId == oldStationId }
                oldTasks.forEach { task ->
                    cancelTaskAlarmDirect(context, task)
                }
            }

            // Lưu ca đang hoạt động
            val newStartedIds = setOf(matchedStation.id)
            prefs.edit()
                .putStringSet("started_station_ids", newStartedIds)
                .putBoolean("is_shift_started", true)
                .putString("selected_station_id", matchedStation.id)
                .putString("active_shift_time", "Chu kỳ xoay ca ($effectiveStartTime)")
                .putString(KEY_LAST_ROTATED_IDENTITY, todayIdentity)
                .apply()

            // Lên lịch các việc trong ca
            val currentTasks = allTasks.filter { it.stationId == matchedStation.id && !it.isHidden && !it.isCompleted }
            currentTasks.forEach { task ->
                scheduleTaskAlarmDirect(context, task)
            }

            val cleanStationName = ReminderReceiver.cleanNotificationText(matchedStation.name)
            val msg = "Hôm nay là $dayName (Tuần ${currentWeek + 1}): Đã tự động kích hoạt ca '$cleanStationName' (Bắt đầu lúc $effectiveStartTime)"

            if (shouldNotify) {
                prefs.edit().putString("last_shift_rotation_notified_date", todayDateStr).apply()
                sendRotationNotification(
                    context,
                    title = "Chu kỳ ca: Bắt đầu ca hôm nay",
                    message = msg
                )
            } else {
                Log.d("ShiftRotationManager", "Cùng loại ca '$cleanStationName' với hôm trước ($yesterdayIdentity). Đã tự động kích hoạt im lặng, không làm phiền.")
            }

            // Lên lịch cho ca tiếp theo
            scheduleNextRotationAlarm(context, config)

            return@withContext Pair<ShiftStation?, String>(matchedStation, msg)
        } else {
            // Nghỉ ngơi -> Dừng các ca cũ để không phát chuông
            val oldStartedIds = prefs.getStringSet("started_station_ids", emptySet()) ?: emptySet()
            if (oldStartedIds.isNotEmpty()) {
                oldStartedIds.forEach { oldStationId ->
                    val oldTasks = allTasks.filter { it.stationId == oldStationId }
                    oldTasks.forEach { task ->
                        cancelTaskAlarmDirect(context, task)
                    }
                }
                prefs.edit()
                    .putStringSet("started_station_ids", emptySet())
                    .putBoolean("is_shift_started", false)
                    .putString(KEY_LAST_ROTATED_IDENTITY, todayIdentity)
                    .apply()
            } else {
                prefs.edit().putString(KEY_LAST_ROTATED_IDENTITY, todayIdentity).apply()
            }

            val isOff = assignment.stationId == null || assignment.targetStationName.trim().equals("nghỉ", ignoreCase = true)
            val cleanTargetName = ReminderReceiver.cleanNotificationText(assignment.targetStationName)
            val msg = "Hôm nay là $dayName (Tuần ${currentWeek + 1}): ${if (isOff) "Nghỉ ngơi" else cleanTargetName.ifBlank { "Nghỉ ngơi" }}"

            if (shouldNotify) {
                prefs.edit().putString("last_shift_rotation_notified_date", todayDateStr).apply()
                sendRotationNotification(
                    context,
                    title = "Chu kỳ ca: Ngày nghỉ",
                    message = msg
                )
            } else {
                Log.d("ShiftRotationManager", "Cùng là ngày nghỉ với hôm trước ($yesterdayIdentity). Đã im lặng không gửi thông báo trùng lặp.")
            }

            scheduleNextRotationAlarm(context, config)
            return@withContext Pair<ShiftStation?, String>(null, msg)
        }
    }

    fun getNextRotationStatusSummary(
        config: ShiftRotationConfig,
        allTasks: List<ShiftTask> = emptyList()
    ): String {
        if (!config.isEnabled) {
            return "Tự động xoay ca đang Tắt • Chạm để cài đặt"
        }

        val now = Calendar.getInstance()
        val currentWeek = getWeekIndex(config.anchorMondayMillis, now.timeInMillis, config.cycleWeeks)
        val dayOfWeek = getDayOfWeek1To7(now)

        val assignment = config.assignments.find { it.weekIndex == currentWeek && it.dayOfWeek == dayOfWeek }
        val targetStationName = assignment?.targetStationName?.ifBlank { "Nghỉ" } ?: (if (dayOfWeek in 6..7) "Nghỉ" else "ca ngày")
        val targetStationId = assignment?.stationId
        val effectiveStartTime = assignment?.customStartTime
            ?: getEffectiveStartTime(config, targetStationName, targetStationId, allTasks)
        val startMinutes = parseTimeToMinutes(effectiveStartTime) ?: (7 * 60 + 30)

        val todayStartCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, startMinutes / 60)
            set(Calendar.MINUTE, startMinutes % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        val isOffToday = targetStationName.trim().equals("Nghỉ", ignoreCase = true) || targetStationName.trim().lowercase(Locale.getDefault()).contains("nghỉ")

        // Nếu chưa đến giờ bắt đầu của ca hôm nay (ví dụ: sáng 11:08 trước ca đêm 15:00)
        if (now.timeInMillis < todayStartCal.timeInMillis - 60_000L) {
            return if (isOffToday) {
                "Hôm nay: Ngày nghỉ (bắt đầu lúc $effectiveStartTime) • Chạm để tùy chỉnh"
            } else {
                "Sẽ bắt đầu ca mới lúc $effectiveStartTime ('$targetStationName') • Chạm để tùy chỉnh"
            }
        }

        // Đã qua giờ bắt đầu ca hôm nay -> Tìm ca tiếp theo ở các ngày tới
        var nextDayInfo = ""
        for (offset in 1..7) {
            val nextCal = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, offset)
            }
            val nWeek = getWeekIndex(config.anchorMondayMillis, nextCal.timeInMillis, config.cycleWeeks)
            val nDay = getDayOfWeek1To7(nextCal)
            val nAssign = config.assignments.find { it.weekIndex == nWeek && it.dayOfWeek == nDay }
            val nName = nAssign?.targetStationName?.ifBlank { "Nghỉ" } ?: (if (nDay in 6..7) "Nghỉ" else "ca ngày")
            val nTime = nAssign?.customStartTime
                ?: getEffectiveStartTime(config, nName, nAssign?.stationId, allTasks)
            val dayLabel = if (offset == 1) "Ngày mai" else getDayName(nDay)
            nextDayInfo = "$dayLabel lúc $nTime ('$nName')"
            break
        }

        return if (isOffToday) {
            if (nextDayInfo.isNotBlank()) "Hôm nay: Ngày nghỉ • Tiếp theo: $nextDayInfo • Chạm để tùy chỉnh"
            else "Hôm nay: Ngày nghỉ • Chạm để tùy chỉnh"
        } else {
            if (nextDayInfo.isNotBlank()) "Đang trong '$targetStationName' • Tiếp theo: $nextDayInfo • Chạm để tùy chỉnh"
            else "Đang trong '$targetStationName' (lúc $effectiveStartTime) • Chạm để tùy chỉnh"
        }
    }

    private fun scheduleTaskAlarmDirect(context: Context, task: ShiftTask) {
        ShiftAlarmHelper.scheduleShiftTaskAlarm(context, task)
    }

    private fun cancelTaskAlarmDirect(context: Context, task: ShiftTask) {
        ShiftAlarmHelper.cancelShiftTaskAlarm(context, task)
    }

    fun sendRotationNotification(context: Context, title: String, message: String) {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                ROTATION_NOTIFICATION_CHANNEL_ID,
                "Thông báo Chu kỳ Ca làm",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Thông báo khi hệ thống tự động đổi ca theo chu kỳ tuần"
                enableVibration(true)
            }
            notificationManager.createNotificationChannel(channel)
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(NotificationLaunchRouter.EXTRA_TARGET_TYPE, NotificationLaunchRouter.TYPE_SHIFT_MANAGER)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            ROTATION_ALARM_REQUEST_CODE + 1,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cleanT = ReminderReceiver.cleanNotificationText(title)
        val cleanM = ReminderReceiver.cleanNotificationText(message)

        val notification = NotificationCompat.Builder(context, ROTATION_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(cleanT)
            .setContentText(cleanM)
            .setStyle(NotificationCompat.BigTextStyle().bigText(cleanM))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setLocalOnly(false)
            .extend(NotificationCompat.WearableExtender())
            .build()

        notificationManager.notify(ROTATION_ALARM_REQUEST_CODE, notification)
    }
}
