package com.example.utils

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.QuickNoteWidgetProvider
import com.example.data.AppDatabase
import com.example.data.QuickNote
import com.example.receivers.ReminderReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.TimeZone

object QuickNoteAlarmHelper {

    fun extractYmdFromUtcDatePickerMillis(utcMillis: Long): Triple<Int, Int, Int> {
        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = utcMillis
        }
        return Triple(
            utcCal.get(Calendar.YEAR),
            utcCal.get(Calendar.MONTH),
            utcCal.get(Calendar.DAY_OF_MONTH)
        )
    }

    fun computeSpecificReminderTimeMs(
        selectedDateType: Int,
        customYear: Int,
        customMonth: Int,
        customDayOfMonth: Int,
        selectedHour: Int,
        selectedMinute: Int,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            when (selectedDateType) {
                0 -> {} // Hôm nay
                1 -> add(Calendar.DAY_OF_YEAR, 1) // Ngày mai
                2 -> {
                    set(Calendar.YEAR, customYear)
                    set(Calendar.MONTH, customMonth)
                    set(Calendar.DAY_OF_MONTH, customDayOfMonth)
                }
            }
            set(Calendar.HOUR_OF_DAY, selectedHour)
            set(Calendar.MINUTE, selectedMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (selectedDateType == 0 && cal.timeInMillis <= nowMs) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    fun scheduleAlarm(context: Context, note: QuickNote) {
        val triggerTimeMs = note.reminderTime ?: return
        val now = System.currentTimeMillis()
        if (triggerTimeMs <= now) return

        val appCtx = context.applicationContext
        try {
            val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(appCtx, ReminderReceiver::class.java).apply {
                putExtra("NOTE_ID", note.id)
                putExtra("NOTE_TEXT", note.text)
                putExtra("CATEGORY_NAME", if (note.hasLoudAlarm) "Chuông báo to • Ghi chú nhanh" else "Ghi chú nhanh")
                putExtra("IS_QUICK_NOTE", true)
                putExtra("HAS_LOUD_ALARM", note.hasLoudAlarm)
            }
            val pendingIntent = PendingIntent.getBroadcast(
                appCtx,
                note.id.hashCode() + 5001,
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
            } catch (secEx: SecurityException) {
                alarmManager.set(
                    AlarmManager.RTC_WAKEUP,
                    triggerTimeMs,
                    pendingIntent
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun cancelAlarm(context: Context, noteId: String) {
        val appCtx = context.applicationContext
        try {
            val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(appCtx, ReminderReceiver::class.java)
            val pendingIntent = PendingIntent.getBroadcast(
                appCtx,
                noteId.hashCode() + 5001,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarmManager.cancel(pendingIntent)
            val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(noteId.hashCode())
            AlarmKlaxon.stopIfTracking(appCtx, noteId.hashCode())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun updateWidget(context: Context) {
        val appCtx = context.applicationContext
        try {
            val intent = Intent(appCtx, QuickNoteWidgetProvider::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
            }
            val ids = AppWidgetManager.getInstance(appCtx)
                .getAppWidgetIds(ComponentName(appCtx, QuickNoteWidgetProvider::class.java))
            if (ids != null && ids.isNotEmpty()) {
                intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                appCtx.sendBroadcast(intent)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    suspend fun saveOrUpdateNote(
        context: Context,
        note: QuickNote,
        previousNoteId: String? = null
    ) = withContext(Dispatchers.IO + NonCancellable) {
        val appCtx = context.applicationContext
        val db = AppDatabase.getDatabase(appCtx)
        if (previousNoteId != null && previousNoteId != note.id) {
            cancelAlarm(appCtx, previousNoteId)
        } else {
            cancelAlarm(appCtx, note.id)
        }

        db.quickNoteDao().insertQuickNote(note)

        // Flush SQLite WAL so the quick note survives an immediate device reboot
        try {
            db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        if (note.hasNotification && note.reminderTime != null && note.reminderTime > System.currentTimeMillis()) {
            scheduleAlarm(appCtx, note)
        }
        updateWidget(appCtx)
    }

    suspend fun rearmAlarm(
        context: Context,
        note: QuickNote,
        addMinutes: Int
    ) = withContext(Dispatchers.IO + NonCancellable) {
        val newReminderTime = System.currentTimeMillis() + (addMinutes * 60 * 1000L)
        val updatedNote = note.copy(
            hasNotification = true,
            reminderTime = newReminderTime,
            isNotificationTriggered = false,
            updatedAt = System.currentTimeMillis()
        )
        saveOrUpdateNote(context.applicationContext, updatedNote)
        updatedNote
    }
}
