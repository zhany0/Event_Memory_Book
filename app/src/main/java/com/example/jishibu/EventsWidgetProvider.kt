package com.example.jishibu

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import org.json.JSONException
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

/**
 * 桌面组件：展示所有已创建的事件，每行右侧可 +1（记录到今天），
 * 底部固定一行「添加事件」按钮，点击后打开应用并弹出添加事件弹窗。
 */
class EventsWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        appWidgetIds.forEach { id ->
            appWidgetManager.updateAppWidget(id, buildViews(context))
        }
        appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widgetList)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_ADD_TODAY) {
            val eventId = intent.getLongExtra(EXTRA_EVENT_ID, -1L)
            if (eventId >= 0) {
                addTodayRecord(context, eventId)
                refreshAll(context)
            }
        }
    }

    companion object {
        const val ACTION_ADD_TODAY = "com.example.jishibu.action.WIDGET_ADD_TODAY"
        const val EXTRA_EVENT_ID = "event_id"
        const val ACTION_SHOW_ADD_EVENT = "com.example.jishibu.action.SHOW_ADD_EVENT"
        const val EXTRA_SHOW_ADD_EVENT = "show_add_event"
        const val PREFS_EVENTS = "calendar_events"

        /** 通知所有桌面组件刷新（事件或记录变化后调用） */
        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(
                ComponentName(context, EventsWidgetProvider::class.java)
            )
            if (ids.isEmpty()) return
            ids.forEach { id -> manager.updateAppWidget(id, remoteViewsFor(context)) }
            manager.notifyAppWidgetViewDataChanged(ids, R.id.widgetList)
        }

        private fun remoteViewsFor(context: Context): RemoteViews = buildViews(context)

        /** 构建桌面组件视图：列表 + 底部添加事件按钮 */
        private fun buildViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_events)
            // 列表数据由 RemoteViewsService 提供，支持上下滑动
            views.setRemoteAdapter(
                R.id.widgetList,
                Intent(context, EventsWidgetService::class.java)
            )
            views.setEmptyView(R.id.widgetList, R.id.widgetEmpty)

            // 列表项点击模板：填充事件 id 后广播给本组件
            val mutableFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE
            } else {
                0
            }
            val template = PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, EventsWidgetProvider::class.java).setAction(ACTION_ADD_TODAY),
                PendingIntent.FLAG_UPDATE_CURRENT or mutableFlag
            )
            views.setPendingIntentTemplate(R.id.widgetList, template)

            // 底部「添加事件」：打开应用并弹出添加事件弹窗
            val immutableFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_IMMUTABLE
            } else {
                0
            }
            val addIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_SHOW_ADD_EVENT
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_SHOW_ADD_EVENT, true)
            }
            views.setOnClickPendingIntent(
                R.id.widgetAddEvent,
                PendingIntent.getActivity(
                    context,
                    1,
                    addIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or immutableFlag
                )
            )
            return views
        }

        /** 今天记录存储键：record_yyyy-MM-dd */
        fun todayRecordKey(): String {
            val today = Calendar.getInstance()
            return "record_" + String.format(
                Locale.US,
                "%04d-%02d-%02d",
                today.get(Calendar.YEAR),
                today.get(Calendar.MONTH) + 1,
                today.get(Calendar.DAY_OF_MONTH)
            )
        }

        /** 在今天的记录中添加一次（每天每个事件只记录一次） */
        private fun addTodayRecord(context: Context, eventId: Long) {
            val prefs = context.getSharedPreferences(PREFS_EVENTS, Context.MODE_PRIVATE)
            val key = todayRecordKey()
            val json = try {
                prefs.getString(key, null)?.let { JSONObject(it) }
            } catch (e: JSONException) {
                null
            } ?: JSONObject()
            val idKey = eventId.toString()
            if (json.has(idKey)) return
            json.put(idKey, 1)
            prefs.edit().putString(key, json.toString()).apply()
        }
    }
}
