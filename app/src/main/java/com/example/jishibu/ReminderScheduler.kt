package com.example.jishibu

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.util.Calendar

/**
 * 每日记事提醒：保存开关与提醒时间，按天调度系统闹钟并在到点时发送通知。
 */
object ReminderScheduler {

    /** 闹钟广播动作 */
    const val ACTION_REMINDER = "com.example.jishibu.action.DAILY_REMINDER"

    private const val PREFS_REMINDER = "reminder_settings"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_HOUR = "hour"
    private const val KEY_MINUTE = "minute"

    /** 默认提醒时间：晚上 20:00 */
    private const val DEFAULT_HOUR = 20
    private const val DEFAULT_MINUTE = 0

    private const val CHANNEL_ID = "daily_reminder_v2"

    /** 旧渠道（默认重要性、无悬浮与锁屏详情），创建新渠道后删除 */
    private const val LEGACY_CHANNEL_ID = "daily_reminder"
    private const val NOTIFICATION_ID = 1001
    private const val ALARM_REQUEST_CODE = 1001

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_REMINDER, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun getHour(context: Context): Int = prefs(context).getInt(KEY_HOUR, DEFAULT_HOUR)

    fun getMinute(context: Context): Int = prefs(context).getInt(KEY_MINUTE, DEFAULT_MINUTE)

    /** 开关状态变化：开启时建好通知渠道并安排下一次提醒，关闭时取消闹钟与已有通知 */
    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (enabled) {
            ensureChannel(context)
            scheduleNext(context)
        } else {
            cancel(context)
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        }
    }

    /** 修改提醒时间；开关开启时立即按新时间重新安排 */
    fun setTime(context: Context, hour: Int, minute: Int) {
        prefs(context).edit().putInt(KEY_HOUR, hour).putInt(KEY_MINUTE, minute).apply()
        if (isEnabled(context)) scheduleNext(context)
    }

    /** 开机、应用更新、回到应用或权限变化后，按保存的设置重新调度 */
    fun reschedule(context: Context) {
        if (isEnabled(context)) scheduleNext(context)
    }

    /** 是否可以安排精确闹钟（Android 12+ 需要「闹钟和提醒」权限） */
    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val manager = context.getSystemService(AlarmManager::class.java) ?: return false
        return manager.canScheduleExactAlarms()
    }

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).setAction(ACTION_REMINDER)
        return PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** 安排下一次提醒：今天该时刻已过则顺延到明天 */
    private fun scheduleNext(context: Context) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, getHour(context))
            set(Calendar.MINUTE, getMinute(context))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (next.timeInMillis <= System.currentTimeMillis()) {
            next.add(Calendar.DAY_OF_YEAR, 1)
        }
        val pending = pendingIntent(context)
        if (canScheduleExact(context)) {
            // 闹钟型提醒不受 Doze / 省电策略限制，最可靠地按时送达
            manager.setAlarmClock(
                AlarmManager.AlarmClockInfo(next.timeInMillis, activityIntent(context)),
                pending
            )
        } else {
            // 未授予精确闹钟权限时退回普通闹钟，系统可能延迟送达
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.timeInMillis, pending)
        }
    }

    /** 点击状态栏闹钟图标时打开应用 */
    private fun activityIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun cancel(context: Context) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        manager.cancel(pendingIntent(context))
    }

    /** 发送每日提醒通知；没有通知权限时静默跳过 */
    @SuppressLint("MissingPermission")
    fun showNotification(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannel(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(R.string.reminder_notification_text))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            // Android 8 以下没有渠道，用默认声音、震动与高优先级取得横幅提醒
            .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(LEGACY_CHANNEL_ID) != null) {
            manager.deleteNotificationChannel(LEGACY_CHANNEL_ID)
        }
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val audioAttributes = AudioAttributes.Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .build()
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.reminder_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.reminder_channel_description)
            // 锁屏通知、悬浮通知、声音、震动默认开启
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                audioAttributes
            )
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }
}
