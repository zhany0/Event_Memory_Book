package com.example.jishibu

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 每日提醒闹钟：到点发送通知，并顺延安排第二天的提醒；
 * 开机、应用更新或精确闹钟权限变化后按保存的设置恢复调度。
 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ReminderScheduler.ACTION_REMINDER -> {
                if (!ReminderScheduler.isEnabled(context)) return
                ReminderScheduler.showNotification(context)
                // 单次闹钟执行后需要重新安排下一天
                ReminderScheduler.reschedule(context)
            }

            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED ->
                ReminderScheduler.reschedule(context)
        }
    }
}
