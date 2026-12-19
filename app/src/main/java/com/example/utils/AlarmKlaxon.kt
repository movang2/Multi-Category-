package com.example.utils

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Trình phát chuông báo thức to (Alarm Klaxon) chuyên dụng:
 * - Sử dụng STREAM_ALARM và AudioAttributes.USAGE_ALARM để đảm bảo kêu to ngay cả khi điện thoại
 *   đang ở chế độ Rung (Vibrate) hoặc Im lặng (Silent / DND).
 * - Sử dụng MediaPlayer lặp lại liên tục (isLooping = true) cho việc kho cá / việc khẩn cấp chống ngủ quên.
 * - Đảm bảo tự động tắt ngay lập tức khi người dùng xóa / vuốt bỏ thông báo hoặc nhấn nút Tắt chuông.
 * - Tự động giới hạn thời gian phát (45 giây) để không làm cạn kiệt pin nếu người dùng để quên máy.
 */
object AlarmKlaxon {
    private const val TAG = "AlarmKlaxon"
    private const val TIMEOUT_MILLIS = 45_000L

    @Volatile
    private var mediaPlayer: MediaPlayer? = null

    @Volatile
    private var ringtoneFallback: Ringtone? = null

    @Volatile
    private var toneGenerator: ToneGenerator? = null

    @Volatile
    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile
    private var isAlarmActive: Boolean = false

    @Volatile
    private var currentNotificationId: Int? = null

    private var autoStopJob: Job? = null
    private var notificationWatcherJob: Job? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    fun isPlaying(): Boolean = isAlarmActive

    fun stopIfTracking(context: Context, notificationId: Int) {
        if (isAlarmActive && (currentNotificationId == null || currentNotificationId == notificationId)) {
            stop(context)
        }
    }

    @Synchronized
    fun start(
        context: Context,
        customSoundUri: Uri? = null,
        trackedNotificationId: Int? = null
    ) {
        val appContext = context.applicationContext
        stop(appContext)

        isAlarmActive = true
        currentNotificationId = trackedNotificationId

        // 1. Giữ CPU hoạt động trong lúc phát chuông để không bị ngắt quãng khi màn hình tắt
        try {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MultiCategoryNotes:AlarmKlaxonWakeLock")?.apply {
                setReferenceCounted(false)
                acquire(TIMEOUT_MILLIS + 5_000L)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error acquiring wake lock", e)
        }

        // 2. Tự động kiểm tra và nâng âm lượng kênh Báo thức (STREAM_ALARM)
        // Nếu điện thoại đang để âm lượng báo thức về mức 0 hoặc quá nhỏ, tự nâng lên 75%
        val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        try {
            audioManager?.let { am ->
                val maxAlarmVol = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                val currentAlarmVol = am.getStreamVolume(AudioManager.STREAM_ALARM)
                val targetVol = (maxAlarmVol * 0.75f).toInt().coerceAtLeast(1)
                if (currentAlarmVol < targetVol) {
                    am.setStreamVolume(AudioManager.STREAM_ALARM, targetVol, 0)
                }

                // Yêu cầu Audio Focus để các âm thanh khác nhường quyền cho chuông báo
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ALARM)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        .build()
                    audioFocusRequest = req
                    am.requestAudioFocus(req)
                } else {
                    @Suppress("DEPRECATION")
                    am.requestAudioFocus(null, AudioManager.STREAM_ALARM, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error configuring audio manager volume/focus", e)
        }

        // 3. Khởi chạy Rung chu kỳ liên tục
        startVibration(appContext)

        // 4. Phát âm thanh chuông to bằng MediaPlayer (Looping) với chuỗi dự phòng (Fallback)
        val started = playWithMediaPlayer(appContext, customSoundUri)
        if (!started) {
            // Dự phòng 1: Thử phát bằng RingtoneManager
            val ringtoneStarted = playWithRingtone(appContext, customSoundUri)
            if (!ringtoneStarted) {
                // Dự phòng 2: ToneGenerator tiếng bíp báo động tần số cao âm lượng lớn
                playWithToneGenerator()
            }
        }

        // 5. Theo dõi thông báo trên thanh trạng thái: nếu người dùng vuốt bỏ / xóa thông báo thì tắt chuông ngay
        notificationWatcherJob?.cancel()
        if (trackedNotificationId != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            notificationWatcherJob = CoroutineScope(Dispatchers.Default).launch {
                var seenNotification = false
                val startWaitAt = System.currentTimeMillis()
                delay(120L)
                while (isAlarmActive && currentNotificationId == trackedNotificationId) {
                    try {
                        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                        if (nm != null) {
                            val isActive = nm.activeNotifications.any { it.id == trackedNotificationId }
                            if (isActive) {
                                seenNotification = true
                            } else if (seenNotification) {
                                stop(appContext)
                                break
                            } else if (System.currentTimeMillis() - startWaitAt > 1_500L) {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && nm.areNotificationsEnabled()) {
                                    stop(appContext)
                                }
                                break
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Error watching active notification", e)
                    }
                    delay(250L)
                }
            }
        }

        // 6. Tự động dừng chuông sau 45 giây để tránh làm phiền nếu bỏ quên điện thoại
        autoStopJob?.cancel()
        autoStopJob = CoroutineScope(Dispatchers.Default).launch {
            delay(TIMEOUT_MILLIS)
            stop(appContext)
        }
    }

    private fun playWithMediaPlayer(context: Context, customSoundUri: Uri?): Boolean {
        val candidateUris = mutableListOf<Uri>()
        customSoundUri?.let { candidateUris.add(it) }

        try {
            val actualAlarm = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM)
            if (actualAlarm != null && !candidateUris.contains(actualAlarm)) candidateUris.add(actualAlarm)
        } catch (_: Exception) {}

        val defaultAlarm = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        if (defaultAlarm != null && !candidateUris.contains(defaultAlarm)) candidateUris.add(defaultAlarm)

        candidateUris.add(Settings.System.DEFAULT_ALARM_ALERT_URI)

        val defaultRingtone = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        if (defaultRingtone != null && !candidateUris.contains(defaultRingtone)) candidateUris.add(defaultRingtone)

        val defaultNotif = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        if (defaultNotif != null && !candidateUris.contains(defaultNotif)) candidateUris.add(defaultNotif)

        for (uri in candidateUris) {
            try {
                val player = MediaPlayer()
                player.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                @Suppress("DEPRECATION")
                player.setAudioStreamType(AudioManager.STREAM_ALARM)
                player.setDataSource(context, uri)
                player.isLooping = true
                player.setVolume(1.0f, 1.0f)
                player.prepare()
                player.start()
                mediaPlayer = player
                return true
            } catch (e: Exception) {
                Log.w(TAG, "Failed playing candidate uri: $uri", e)
            }
        }
        return false
    }

    private fun playWithRingtone(context: Context, customSoundUri: Uri?): Boolean {
        val candidateUris = listOfNotNull(
            customSoundUri,
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        )
        for (uri in candidateUris) {
            try {
                val rt = RingtoneManager.getRingtone(context, uri)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    rt.audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    rt.isLooping = true
                }
                rt.play()
                ringtoneFallback = rt
                return true
            } catch (e: Exception) {
                Log.w(TAG, "Ringtone fallback failed for uri $uri", e)
            }
        }
        return false
    }

    private fun playWithToneGenerator() {
        try {
            val tg = ToneGenerator(AudioManager.STREAM_ALARM, 100)
            tg.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, TIMEOUT_MILLIS.toInt())
            toneGenerator = tg
        } catch (e: Exception) {
            Log.e(TAG, "ToneGenerator fallback failed", e)
        }
    }

    private fun startVibration(context: Context) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            val pattern = longArrayOf(0, 1000, 400, 1000, 400, 1000, 400)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0)) // 0 = lặp lại liên tục
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(pattern, 0)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error starting vibration", e)
        }
    }

    private fun stopVibration(context: Context) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator?.cancel()
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping vibration", e)
        }
    }

    @Synchronized
    fun stop(context: Context? = null) {
        isAlarmActive = false
        currentNotificationId = null
        autoStopJob?.cancel()
        autoStopJob = null
        notificationWatcherJob?.cancel()
        notificationWatcherJob = null

        // 1. Dừng MediaPlayer
        try {
            mediaPlayer?.let { player ->
                if (player.isPlaying) {
                    player.stop()
                }
                player.reset()
                player.release()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping MediaPlayer", e)
        } finally {
            mediaPlayer = null
        }

        // 2. Dừng Ringtone
        try {
            ringtoneFallback?.let { rt ->
                if (rt.isPlaying) {
                    rt.stop()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping Ringtone", e)
        } finally {
            ringtoneFallback = null
        }

        // 3. Dừng ToneGenerator
        try {
            toneGenerator?.let { tg ->
                tg.stopTone()
                tg.release()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping ToneGenerator", e)
        } finally {
            toneGenerator = null
        }

        // 4. Dừng rung
        context?.let { stopVibration(it) }

        // 5. Trả lại Audio Focus
        try {
            context?.let { ctx ->
                val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    audioFocusRequest?.let { audioManager?.abandonAudioFocusRequest(it) }
                } else {
                    @Suppress("DEPRECATION")
                    audioManager?.abandonAudioFocus(null)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error abandoning audio focus", e)
        } finally {
            audioFocusRequest = null
        }

        // 6. Nhả WakeLock
        try {
            wakeLock?.let { wl ->
                if (wl.isHeld) {
                    wl.release()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error releasing wake lock", e)
        } finally {
            wakeLock = null
        }
    }
}
