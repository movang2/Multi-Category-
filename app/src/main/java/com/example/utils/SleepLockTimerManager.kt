package com.example.utils

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.StatusBarManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.TileService
import android.widget.Toast
import com.example.R
import com.example.SleepLockTileService
import com.example.receivers.AppDeviceAdminReceiver
import com.example.receivers.ReminderReceiver
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class SleepLockState(
    val isActive: Boolean = false,
    val targetLockTimeMs: Long = 0L,
    val leadWarningMinutes: Int = 1,
    val lastDurationMinutes: Int = 30,
    val lastInputMode: Int = 0
)

/**
 * Trình quản lý Hẹn giờ Khóa màn hình & Tắt app (Đi ngủ) độc lập hoàn toàn với Ca làm việc.
 * - Chỉ áp dụng 1 lần cho lần hẹn hôm nay, tự động tắt sau khi hoàn tất hoặc khi bị hủy.
 * - Hỗ trợ hẹn theo số phút đếm ngược hoặc theo mốc giờ cụ thể.
 * - Hỗ trợ cảnh báo trước 1–5 phút kèm tùy chọn trì hoãn (gia hạn thêm số phút tùy ý).
 */
object SleepLockTimerManager {

    private const val PREFS_NAME = "sleep_lock_timer_prefs"
    private const val KEY_IS_ACTIVE = "is_active"
    private const val KEY_TARGET_TIME_MS = "target_lock_time_ms"
    private const val KEY_LEAD_WARNING_MINUTES = "lead_warning_minutes"
    private const val KEY_LAST_DURATION_MINUTES = "last_duration_minutes"
    private const val KEY_LAST_INPUT_MODE = "last_input_mode"

    const val PRE_WARNING_REQUEST_CODE = 95001
    const val EXECUTE_LOCK_REQUEST_CODE = 95002
    const val SLEEP_WARNING_NOTIF_ID = 95003
    const val SLEEP_WARNING_CHANNEL_ID = "sleep_lock_quick_warning"

    const val ACTION_CLOSE_SLEEP_LOCK_UI = "com.example.ACTION_CLOSE_SLEEP_LOCK_UI"

    fun getState(context: Context, nowMs: Long = System.currentTimeMillis()): SleepLockState {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawActive = prefs.getBoolean(KEY_IS_ACTIVE, false)
        val targetMs = prefs.getLong(KEY_TARGET_TIME_MS, 0L)
        val leadMinutes = prefs.getInt(KEY_LEAD_WARNING_MINUTES, 1).coerceIn(1, 5)
        val lastDuration = prefs.getInt(KEY_LAST_DURATION_MINUTES, 30).coerceIn(1, 720)
        val lastMode = prefs.getInt(KEY_LAST_INPUT_MODE, 0).coerceIn(0, 1)

        // Nếu thời điểm khóa đã trôi qua quá 10 giây mà chưa được dọn (ví dụ máy tắt nguồn), tự reset về Tắt
        if (rawActive && targetMs <= nowMs - 10_000L) {
            prefs.edit().putBoolean(KEY_IS_ACTIVE, false).apply()
            return SleepLockState(
                isActive = false,
                targetLockTimeMs = 0L,
                leadWarningMinutes = leadMinutes,
                lastDurationMinutes = lastDuration,
                lastInputMode = lastMode
            )
        }

        return SleepLockState(
            isActive = rawActive && targetMs > 0L,
            targetLockTimeMs = targetMs,
            leadWarningMinutes = leadMinutes,
            lastDurationMinutes = lastDuration,
            lastInputMode = lastMode
        )
    }

    fun computeTargetTimeFromMinutes(minutes: Int, nowMs: Long = System.currentTimeMillis()): Long {
        val safeMinutes = minutes.coerceIn(1, 720)
        return nowMs + safeMinutes * 60_000L
    }

    fun computeTargetTimeFromClock(hour: Int, minute: Int, nowMs: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        // Nếu giờ chọn đã trôi qua trong ngày hôm nay (vd hiện tại 23:50, chọn 00:30), tính cho rạng sáng hôm sau (trong 24h tới)
        if (cal.timeInMillis <= nowMs + 10_000L) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    fun computePreWarningTimeMs(targetLockTimeMs: Long, leadMinutes: Int, nowMs: Long = System.currentTimeMillis()): Long? {
        val safeLead = leadMinutes.coerceIn(1, 5)
        val idealPreMs = targetLockTimeMs - safeLead * 60_000L
        val remainingMs = targetLockTimeMs - nowMs
        return when {
            idealPreMs > nowMs + 5_000L -> idealPreMs
            // Nếu tổng thời gian hẹn ngắn (vd hẹn 1–2 phút với báo trước 1–5 phút), vẫn báo trước ít nhất 20 giây cuối để kịp trì hoãn
            remainingMs > 30_000L -> maxOf(nowMs + 5_000L, targetLockTimeMs - 25_000L)
            else -> null
        }
    }

    fun scheduleForMinutes(
        context: Context,
        minutes: Int,
        leadWarningMinutes: Int,
        nowMs: Long = System.currentTimeMillis()
    ): SleepLockState {
        val safeMinutes = minutes.coerceIn(1, 720)
        val safeLead = leadWarningMinutes.coerceIn(1, 5)
        val targetMs = computeTargetTimeFromMinutes(safeMinutes, nowMs)
        return applySchedule(
            context = context,
            targetLockTimeMs = targetMs,
            leadWarningMinutes = safeLead,
            lastDurationMinutes = safeMinutes,
            lastInputMode = 0,
            nowMs = nowMs
        )
    }

    fun scheduleForClockTime(
        context: Context,
        hour: Int,
        minute: Int,
        leadWarningMinutes: Int,
        nowMs: Long = System.currentTimeMillis()
    ): SleepLockState {
        val safeLead = leadWarningMinutes.coerceIn(1, 5)
        val targetMs = computeTargetTimeFromClock(hour, minute, nowMs)
        val existing = getState(context, nowMs)
        return applySchedule(
            context = context,
            targetLockTimeMs = targetMs,
            leadWarningMinutes = safeLead,
            lastDurationMinutes = existing.lastDurationMinutes,
            lastInputMode = 1,
            nowMs = nowMs
        )
    }

    fun delayByMinutes(
        context: Context,
        extraMinutes: Int,
        nowMs: Long = System.currentTimeMillis()
    ): SleepLockState {
        val safeExtra = extraMinutes.coerceIn(1, 240)
        val current = getState(context, nowMs)
        val baseTimeMs = if (current.isActive && current.targetLockTimeMs > nowMs) {
            current.targetLockTimeMs
        } else {
            nowMs
        }
        val newTargetMs = baseTimeMs + safeExtra * 60_000L

        cancelNotificationAndUi(context)

        return applySchedule(
            context = context,
            targetLockTimeMs = newTargetMs,
            leadWarningMinutes = current.leadWarningMinutes,
            lastDurationMinutes = current.lastDurationMinutes,
            lastInputMode = current.lastInputMode,
            nowMs = nowMs
        )
    }

    private fun applySchedule(
        context: Context,
        targetLockTimeMs: Long,
        leadWarningMinutes: Int,
        lastDurationMinutes: Int,
        lastInputMode: Int,
        nowMs: Long
    ): SleepLockState {
        val appContext = context.applicationContext
        cancelAlarmsOnly(appContext)
        cancelNotificationOnly(appContext)

        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_IS_ACTIVE, true)
            .putLong(KEY_TARGET_TIME_MS, targetLockTimeMs)
            .putInt(KEY_LEAD_WARNING_MINUTES, leadWarningMinutes)
            .putInt(KEY_LAST_DURATION_MINUTES, lastDurationMinutes)
            .putInt(KEY_LAST_INPUT_MODE, lastInputMode)
            .apply()

        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        if (alarmManager != null) {
            val preWarningMs = computePreWarningTimeMs(targetLockTimeMs, leadWarningMinutes, nowMs)
            if (preWarningMs != null) {
                scheduleExactAlarm(alarmManager, preWarningMs, buildPreWarningPendingIntent(appContext, targetLockTimeMs))
            }
            scheduleExactAlarm(alarmManager, targetLockTimeMs, buildExecutePendingIntent(appContext))
        }

        requestTileUpdate(appContext)

        return SleepLockState(
            isActive = true,
            targetLockTimeMs = targetLockTimeMs,
            leadWarningMinutes = leadWarningMinutes,
            lastDurationMinutes = lastDurationMinutes,
            lastInputMode = lastInputMode
        )
    }

    fun cancelTimer(context: Context) {
        val appContext = context.applicationContext
        cancelAlarmsOnly(appContext)
        cancelNotificationAndUi(appContext)

        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_IS_ACTIVE, false)
            .putLong(KEY_TARGET_TIME_MS, 0L)
            .apply()

        requestTileUpdate(appContext)
    }

    fun rescheduleOnBootIfNeeded(context: Context) {
        val appContext = context.applicationContext
        val nowMs = System.currentTimeMillis()
        val state = getState(appContext, nowMs)
        if (state.isActive && state.targetLockTimeMs > nowMs + 2_000L) {
            applySchedule(
                context = appContext,
                targetLockTimeMs = state.targetLockTimeMs,
                leadWarningMinutes = state.leadWarningMinutes,
                lastDurationMinutes = state.lastDurationMinutes,
                lastInputMode = state.lastInputMode,
                nowMs = nowMs
            )
        } else {
            cancelAlarmsOnly(appContext)
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_IS_ACTIVE, false)
                .apply()
            requestTileUpdate(appContext)
        }
    }

    fun executeLockAndCloseApps(context: Context) {
        val appContext = context.applicationContext
        cancelAlarmsOnly(appContext)
        cancelNotificationAndUi(appContext)

        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_IS_ACTIVE, false)
            .putLong(KEY_TARGET_TIME_MS, 0L)
            .apply()

        requestTileUpdate(appContext)

        try {
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            appContext.startActivity(homeIntent)
        } catch (e: Exception) {
            e.printStackTrace()
        }

        if (!ReminderReceiver.isEmulator()) {
            try {
                val dpm = appContext.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                val comp = ComponentName(appContext, AppDeviceAdminReceiver::class.java)
                if (dpm != null && dpm.isAdminActive(comp)) {
                    dpm.lockNow()
                } else {
                    Handler(Looper.getMainLooper()).post {
                        Toast.makeText(
                            appContext,
                            "🌙 Đã đóng app về Màn hình chính. Hãy bật quyền Quản trị thiết bị để tự động khóa tắt màn hình.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        } else {
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(
                    appContext,
                    "🌙 Hẹn giờ Đi ngủ: Đã đóng ứng dụng về Home Screen. (Trên máy thật sẽ khóa tắt màn hình)",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun formatTimeHHmm(timeMs: Long): String {
        if (timeMs <= 0L) return "--:--"
        return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timeMs))
    }

    fun formatRemainingCountdown(targetTimeMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val diffSec = ((targetTimeMs - nowMs).coerceAtLeast(0L) / 1000L).toInt()
        val hours = diffSec / 3600
        val mins = (diffSec % 3600) / 60
        val secs = diffSec % 60
        return when {
            hours > 0 -> String.format(Locale.getDefault(), "%d giờ %02d phút %02d giây", hours, mins, secs)
            mins > 0 -> String.format(Locale.getDefault(), "%d phút %02d giây", mins, secs)
            else -> String.format(Locale.getDefault(), "%d giây", secs)
        }
    }

    fun requestTileUpdate(context: Context) {
        try {
            TileService.requestListeningState(
                context.applicationContext,
                ComponentName(context.applicationContext, SleepLockTileService::class.java)
            )
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun requestAddQuickSettingsTile(context: Context, onUnsupported: (() -> Unit)? = null) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                val statusBarManager = context.getSystemService(StatusBarManager::class.java)
                val comp = ComponentName(context, SleepLockTileService::class.java)
                val label = context.getString(R.string.sleep_lock_tile_label)
                val icon = Icon.createWithResource(context, R.drawable.ic_notif_sleep)
                statusBarManager?.requestAddTileService(
                    comp,
                    label,
                    icon,
                    context.mainExecutor
                ) { resultCode ->
                    val msg = when (resultCode) {
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                            "Đã thêm nút '$label' vào thanh Bật tắt nhanh!"
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                            "Nút '$label' đã có sẵn trên thanh Bật tắt nhanh!"
                        else -> null
                    }
                    if (msg != null) {
                        Handler(Looper.getMainLooper()).post {
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                onUnsupported?.invoke()
            }
        } else {
            onUnsupported?.invoke()
        }
    }

    private fun cancelAlarmsOnly(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        alarmManager.cancel(buildPreWarningPendingIntent(context, 0L))
        alarmManager.cancel(buildExecutePendingIntent(context))
    }

    private fun cancelNotificationOnly(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(SLEEP_WARNING_NOTIF_ID)
    }

    private fun cancelNotificationAndUi(context: Context) {
        cancelNotificationOnly(context)
        try {
            val closeIntent = Intent(ACTION_CLOSE_SLEEP_LOCK_UI).apply {
                setPackage(context.packageName)
            }
            context.sendBroadcast(closeIntent)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun buildPreWarningPendingIntent(context: Context, targetLockTimeMs: Long): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_SLEEP_LOCK_PRE_WARNING
            putExtra("TARGET_LOCK_TIME_MS", targetLockTimeMs)
        }
        return PendingIntent.getBroadcast(
            context,
            PRE_WARNING_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildExecutePendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_SLEEP_LOCK_EXECUTE
        }
        return PendingIntent.getBroadcast(
            context,
            EXECUTE_LOCK_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun scheduleExactAlarm(alarmManager: AlarmManager, triggerMs: Long, pendingIntent: PendingIntent) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pendingIntent)
            } else {
                alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerMs, pendingIntent)
            }
        } catch (_: SecurityException) {
            alarmManager.set(AlarmManager.RTC_WAKEUP, triggerMs, pendingIntent)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
