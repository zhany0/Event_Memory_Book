package com.example.jishibu

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.R as MaterialR
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 上下滑动选择的时分滚轮对话框：小时 00–23、分钟 00–59 均循环滚动，
 * 中间一行为选中项，松手后自动对齐到中间。
 */
object TimeWheelPickerDialog {

    /** 每个数字项的高度（dp），与布局中的选中行高度一致 */
    private const val ITEM_HEIGHT_DP = 44

    /** 可见行数（奇数，中间行为选中项） */
    private const val VISIBLE_ITEMS = 5

    /** 循环滚动的重复段数，保证向上、向下都能连续滑动 */
    private const val REPEAT_COUNT = 1000

    fun show(activity: AppCompatActivity, hour: Int, minute: Int, onConfirm: (Int, Int) -> Unit) {
        val view = activity.layoutInflater.inflate(R.layout.dialog_time_wheel_picker, null)
        val hourWheel = WheelController(activity, view.findViewById(R.id.rvHour), 24, hour)
        val minuteWheel = WheelController(activity, view.findViewById(R.id.rvMinute), 60, minute)

        val band = selectionDrawable(activity)
        view.findViewById<View>(R.id.hourSelection).background = band
        view.findViewById<View>(R.id.minuteSelection).background = band

        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.menu_reminder_time_picker_title)
            .setView(view)
            .setNegativeButton(R.string.calendar_cancel, null)
            .setPositiveButton(R.string.calendar_confirm) { _, _ ->
                onConfirm(hourWheel.selectedValue(), minuteWheel.selectedValue())
            }
            .show()
    }

    /** 选中行的浅色圆角背景，与 Material 3 列表选中行一致 */
    private fun selectionDrawable(context: Context) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(context, 12).toFloat()
        setColor(
            MaterialColors.getColor(context, MaterialR.attr.colorSurfaceVariant, 0x1F000000)
        )
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).roundToInt()

    /** 单个滚轮：循环列表 + 中间吸附 + 距离中心越远越淡 */
    private class WheelController(
        context: Context,
        private val recyclerView: RecyclerView,
        private val columns: Int,
        initialValue: Int
    ) {
        private val itemHeight = dp(context, ITEM_HEIGHT_DP)
        private val baseCount = columns * REPEAT_COUNT
        private val snapHelper = LinearSnapHelper()
        private val layoutManager = LinearLayoutManager(context).apply {
            orientation = RecyclerView.VERTICAL
        }

        init {
            recyclerView.layoutManager = layoutManager
            recyclerView.adapter = NumberAdapter(context, columns, baseCount, itemHeight)
            // 上下留出 (可见行数-1)/2 行的高度，使首尾数字也能停在中间
            val verticalPadding = itemHeight * ((VISIBLE_ITEMS - 1) / 2)
            recyclerView.setPadding(0, verticalPadding, 0, verticalPadding)
            recyclerView.clipToPadding = false
            snapHelper.attachToRecyclerView(recyclerView)

            // 从中间一段的当前值开始，向上、向下都还有大量可滚动空间
            val start = (baseCount / 2 / columns) * columns + initialValue.coerceIn(0, columns - 1)
            layoutManager.scrollToPositionWithOffset(start, 0)
            recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    updateAlpha(rv)
                }
            })
            recyclerView.post { updateAlpha(recyclerView) }
        }

        /** 当前停在中间的数字 */
        fun selectedValue(): Int {
            val snapView = snapHelper.findSnapView(layoutManager) ?: return 0
            val position = recyclerView.getChildAdapterPosition(snapView)
            return if (position >= 0) position % columns else 0
        }

        private fun updateAlpha(recyclerView: RecyclerView) {
            val center = recyclerView.height / 2f
            val maxDistance = itemHeight * (VISIBLE_ITEMS / 2).toFloat()
            for (i in 0 until recyclerView.childCount) {
                val child = recyclerView.getChildAt(i)
                val distance = abs((child.top + child.bottom) / 2f - center)
                child.alpha = (1f - distance / maxDistance * 0.65f).coerceIn(0.2f, 1f)
            }
        }
    }

    /** 数字列表：位置对列数取余得到循环数字 */
    private class NumberAdapter(
        context: Context,
        private val columns: Int,
        private val totalCount: Int,
        private val itemHeight: Int
    ) : RecyclerView.Adapter<NumberAdapter.Holder>() {

        private val textColor =
            MaterialColors.getColor(context, MaterialR.attr.colorOnSurface, Color.BLACK)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val text = TextView(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    itemHeight
                )
                gravity = Gravity.CENTER
                textSize = 20f
                setTextColor(textColor)
                includeFontPadding = false
            }
            return Holder(text)
        }

        override fun getItemCount(): Int = totalCount

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.text.text = String.format(Locale.US, "%02d", position % columns)
        }

        class Holder(val text: TextView) : RecyclerView.ViewHolder(text)
    }
}
