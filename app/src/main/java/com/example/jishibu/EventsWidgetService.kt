package com.example.jishibu

import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * 桌面组件事件列表的数据源：读取全部全局事件，并标注今天是否已记录。
 */
class EventsWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        EventsWidgetFactory(applicationContext)
}

private class EventsWidgetFactory(private val context: Context) :
    RemoteViewsService.RemoteViewsFactory {

    private data class WidgetEvent(val id: Long, val text: String)

    private val events = mutableListOf<WidgetEvent>()
    private var todayRecordedIds = emptySet<Long>()

    private val prefs by lazy {
        context.getSharedPreferences(EventsWidgetProvider.PREFS_EVENTS, Context.MODE_PRIVATE)
    }

    override fun onCreate() = Unit

    override fun onDataSetChanged() {
        events.clear()
        events.addAll(loadEvents())
        todayRecordedIds = loadTodayRecordedIds()
    }

    override fun onDestroy() {
        events.clear()
        todayRecordedIds = emptySet()
    }

    override fun getCount(): Int = events.size

    override fun getViewAt(position: Int): RemoteViews? {
        val item = events.getOrNull(position) ?: return null
        val views = RemoteViews(context.packageName, R.layout.widget_event_item)
        views.setTextViewText(R.id.widgetEventName, item.text)
        if (item.id in todayRecordedIds) {
            // 今天已记录：按钮置灰且不响应点击
            views.setTextViewText(R.id.widgetAddOne, context.getString(R.string.widget_added_today))
            views.setInt(R.id.widgetAddOne, "setBackgroundResource", R.drawable.bg_widget_add_one_done)
            views.setTextColor(
                R.id.widgetAddOne,
                context.getColor(R.color.widget_done_text)
            )
        } else {
            views.setTextViewText(R.id.widgetAddOne, context.getString(R.string.event_action_add))
            views.setInt(R.id.widgetAddOne, "setBackgroundResource", R.drawable.bg_widget_add_one)
            views.setTextColor(R.id.widgetAddOne, context.getColor(R.color.white))
            views.setOnClickFillInIntent(
                R.id.widgetAddOne,
                Intent().putExtra(EventsWidgetProvider.EXTRA_EVENT_ID, item.id)
            )
        }
        return views
    }

    override fun getItemId(position: Int): Long = events.getOrNull(position)?.id ?: position.toLong()

    override fun hasStableIds(): Boolean = true

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    /** 读取全部全局事件，最新创建的在前（与应用内一致） */
    private fun loadEvents(): List<WidgetEvent> {
        val raw = prefs.getString(KEY_EVENTS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            val result = mutableListOf<WidgetEvent>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val text = item.optString("text")
                if (text.isNotEmpty()) {
                    result.add(WidgetEvent(item.optLong("id", i.toLong()), text))
                }
            }
            result.sortedByDescending { it.id }
        } catch (e: JSONException) {
            emptyList()
        }
    }

    /** 读取今天已记录的事件 id */
    private fun loadTodayRecordedIds(): Set<Long> {
        val raw = prefs.getString(EventsWidgetProvider.todayRecordKey(), null) ?: return emptySet()
        return try {
            val json = JSONObject(raw)
            json.keys().asSequence().mapNotNull { it.toLongOrNull() }.toSet()
        } catch (e: JSONException) {
            emptySet()
        }
    }

    companion object {
        private const val KEY_EVENTS = "events"
    }
}
