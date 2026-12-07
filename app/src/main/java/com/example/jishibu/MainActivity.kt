package com.example.jishibu

import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.animation.doOnEnd
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.R as MaterialR
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var tvMonthTitle: TextView
    private lateinit var weekdayRow: LinearLayout
    private lateinit var gridDays: GridLayout
    private lateinit var tvEventTitle: TextView
    private lateinit var tvEventEmpty: TextView
    private lateinit var rvEvents: RecyclerView
    private lateinit var chipContainer: LinearLayout
    private lateinit var chipScroll: HorizontalScrollView
    private lateinit var btnAddEvent: ImageButton

    // 全局事件标签（不随选中日期变化）
    private val globalEvents = mutableListOf<CalendarEvent>()
    // 当前选中日期已添加的事件记录（事件 + 当天次数）
    private val dayEvents = mutableListOf<DayEvent>()
    // 当前选中日期各事件的备注（事件 id -> 备注）
    private val dayNotes = mutableMapOf<Long, String>()
    // 当前展开左滑菜单的记录项
    private var openSwipeRow: SwipeRevealLayout? = null
    // 当前处于「确认删除」状态的按钮
    private var confirmDeleteView: TextView? = null
    // 当前展开操作条的事件 id
    private var expandedEventId: Long? = null
    // 当前展开的操作条，用于判断点击是否在操作条外
    private var expandedActionView: View? = null
    // 需要在当天列表中出现时做动画的事件 id
    private var pendingAnimatedEventId: Long? = null
    // 标签与操作条之间的宽度/高度过渡动画
    private var widthAnimator: ValueAnimator? = null
    // 屏幕上方短暂显示的信息条
    private var infoBar: TextView? = null
    // 高亮模式：点击事件记录后，高亮日历中所有做过该事件的日期
    private var highlightedEventId: Long? = null
    private val highlightedDates = mutableSetOf<String>()
    private lateinit var eventAdapter: EventAdapter

    private val eventPrefs by lazy { getSharedPreferences(PREFS_EVENTS, MODE_PRIVATE) }

    // 当前展示的年、月（月从 0 开始，与 Calendar 保持一致）
    private var displayYear = 0
    private var displayMonth = 0

    // 当前选中的日期
    private var selectedYear = 0
    private var selectedMonth = 0
    private var selectedDay = 1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)

        // 处理沉浸式状态栏/导航栏内边距
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        tvMonthTitle = findViewById(R.id.tvMonthTitle)
        weekdayRow = findViewById(R.id.weekdayRow)
        gridDays = findViewById(R.id.gridDays)
        tvEventTitle = findViewById(R.id.tvEventTitle)
        tvEventEmpty = findViewById(R.id.tvEventEmpty)
        rvEvents = findViewById(R.id.rvEvents)
        chipContainer = findViewById(R.id.chipContainer)
        chipScroll = findViewById(R.id.chipScroll)
        btnAddEvent = findViewById(R.id.btnAddEvent)

        restoreOrInitState(savedInstanceState)
        setupWeekdayRow()
        setupEventList()

        findViewById<ImageButton>(R.id.btnPrevMonth).setOnClickListener { changeMonth(-1) }
        findViewById<ImageButton>(R.id.btnNextMonth).setOnClickListener { changeMonth(1) }
        tvMonthTitle.setOnClickListener { showMonthYearPicker() }
        btnAddEvent.setOnClickListener { showAddEventDialog() }
        findViewById<MaterialButton>(R.id.btnToday).setOnClickListener {
            val today = Calendar.getInstance()
            selectedYear = today.get(Calendar.YEAR)
            selectedMonth = today.get(Calendar.MONTH)
            selectedDay = today.get(Calendar.DAY_OF_MONTH)
            displayYear = selectedYear
            displayMonth = selectedMonth
            renderMonth()
            refreshEvents()
        }

        renderMonth()
        refreshEvents()
        // 从桌面组件的「添加事件」按钮进入时，直接弹出添加事件弹窗
        if (intent?.getBooleanExtra(EventsWidgetProvider.EXTRA_SHOW_ADD_EVENT, false) == true) {
            intent.removeExtra(EventsWidgetProvider.EXTRA_SHOW_ADD_EVENT)
            showAddEventDialog()
        }
    }

    override fun onResume() {
        super.onResume()
        // 桌面组件的 +1 可能修改了当天的记录，回到应用时同步刷新
        refreshEvents()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EventsWidgetProvider.EXTRA_SHOW_ADD_EVENT, false)) {
            intent.removeExtra(EventsWidgetProvider.EXTRA_SHOW_ADD_EVENT)
            showAddEventDialog()
        }
    }

    /** 恢复旋转屏幕前的状态；首次进入时默认展示并选中今天 */
    private fun restoreOrInitState(state: Bundle?) {
        val today = Calendar.getInstance()
        displayYear = today.get(Calendar.YEAR)
        displayMonth = today.get(Calendar.MONTH)
        selectedYear = displayYear
        selectedMonth = displayMonth
        selectedDay = today.get(Calendar.DAY_OF_MONTH)

        if (state != null) {
            displayYear = state.getInt(KEY_DISPLAY_YEAR, displayYear)
            displayMonth = state.getInt(KEY_DISPLAY_MONTH, displayMonth)
            selectedYear = state.getInt(KEY_SELECTED_YEAR, selectedYear)
            selectedMonth = state.getInt(KEY_SELECTED_MONTH, selectedMonth)
            selectedDay = state.getInt(KEY_SELECTED_DAY, selectedDay)
        }
    }

    /** 构建星期标题行（日 一 二 三 四 五 六） */
    private fun setupWeekdayRow() {
        val labels = resources.getStringArray(R.array.calendar_weekdays)
        val textColor = MaterialColors.getColor(weekdayRow, MaterialR.attr.colorOnSurfaceVariant)
        weekdayRow.removeAllViews()
        labels.forEach { label ->
            val item = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 12f
                setTextColor(textColor)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            }
            weekdayRow.addView(item)
        }
    }

    /** 按当前展示的年月重绘日期网格 */
    private fun renderMonth() {
        tvMonthTitle.text = getString(R.string.calendar_month_title, displayYear, displayMonth + 1)
        gridDays.removeAllViews()

        val firstDay = Calendar.getInstance().apply {
            clear()
            set(displayYear, displayMonth, 1)
        }
        // 本月 1 号是星期几，以周日为 0：0..6
        val leading = firstDay.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY
        val daysInMonth = firstDay.getActualMaximum(Calendar.DAY_OF_MONTH)
        // 按实际周数生成行数，避免出现整行空白
        val cellCount = ((leading + daysInMonth + 6) / 7) * 7

        val daysInPrevMonth = Calendar.getInstance().apply {
            clear()
            set(displayYear, displayMonth, 1)
            add(Calendar.MONTH, -1)
        }.getActualMaximum(Calendar.DAY_OF_MONTH)

        val onSurface = MaterialColors.getColor(gridDays, MaterialR.attr.colorOnSurface)
        val onSurfaceVariant = MaterialColors.getColor(gridDays, MaterialR.attr.colorOnSurfaceVariant)
        val primary = MaterialColors.getColor(gridDays, MaterialR.attr.colorPrimary)
        val onPrimary = MaterialColors.getColor(gridDays, MaterialR.attr.colorOnPrimary)
        val primaryContainer = MaterialColors.getColor(gridDays, MaterialR.attr.colorPrimaryContainer)
        val onPrimaryContainer = MaterialColors.getColor(gridDays, MaterialR.attr.colorOnPrimaryContainer)
        val surfaceVariant = MaterialColors.getColor(gridDays, MaterialR.attr.colorSurfaceVariant)

        val today = Calendar.getInstance()
        val todayYear = today.get(Calendar.YEAR)
        val todayMonth = today.get(Calendar.MONTH)
        val todayDay = today.get(Calendar.DAY_OF_MONTH)

        for (index in 0 until cellCount) {
            // 相对本月 1 号的偏移：0 表示 1 号
            val offset = index - leading
            var cellYear = displayYear
            var cellMonth = displayMonth
            var cellDay: Int
            var inCurrentMonth = true

            when {
                offset < 0 -> {
                    // 上个月末尾的日期
                    cellDay = daysInPrevMonth + offset + 1
                    cellMonth = displayMonth - 1
                    if (cellMonth < 0) {
                        cellMonth = 11
                        cellYear -= 1
                    }
                    inCurrentMonth = false
                }

                offset >= daysInMonth -> {
                    // 下个月开头的日期
                    cellDay = offset - daysInMonth + 1
                    cellMonth = displayMonth + 1
                    if (cellMonth > 11) {
                        cellMonth = 0
                        cellYear += 1
                    }
                    inCurrentMonth = false
                }

                else -> cellDay = offset + 1
            }

            val isToday = cellYear == todayYear && cellMonth == todayMonth && cellDay == todayDay
            val isSelected =
                cellYear == selectedYear && cellMonth == selectedMonth && cellDay == selectedDay
            val isHighlighted = highlightedEventId != null &&
                    highlightedDates.contains(dateKeyOf(cellYear, cellMonth, cellDay))

            // 数字放在固定尺寸的容器中，保证选中圆圈为正圆
            val dayText = TextView(this).apply {
                text = cellDay.toString()
                gravity = Gravity.CENTER
                textSize = 15f
                when {
                    // 高亮模式：做过该事件的日期用灰色圆圈，选中日期文字仍用主色
                    isHighlighted -> {
                        setTextColor(if (isSelected) primary else onSurfaceVariant)
                        background = circleDrawable(surfaceVariant)
                    }
                    // 今天且被选中：主色实心圆 + 反色文字
                    isToday && isSelected -> {
                        setTextColor(onPrimary)
                        background = circleDrawable(primary)
                    }
                    // 选中其他日期：浅主色圆 + 深色文字
                    isSelected -> {
                        setTextColor(onPrimaryContainer)
                        background = circleDrawable(primaryContainer)
                    }
                    // 仅今天：不填充背景，只改变数字颜色
                    isToday -> setTextColor(primary)
                    else -> setTextColor(
                        if (inCurrentMonth) onSurface
                        else ColorUtils.setAlphaComponent(onSurfaceVariant, 0x66)
                    )
                }
            }

            val cell = FrameLayout(this).apply {
                isClickable = true
                isFocusable = true
                setOnClickListener { selectDate(cellYear, cellMonth, cellDay) }
            }
            cell.addView(dayText, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER))

            val params = GridLayout.LayoutParams().apply {
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                width = 0
                height = dp(44)
                setMargins(dp(2), dp(2), dp(2), dp(2))
            }
            gridDays.addView(cell, params)
        }
    }

    /** 选中某一天；若该天属于相邻月份，则同时切换到对应月份 */
    private fun selectDate(year: Int, month: Int, day: Int) {
        // 点击不含高亮事件的日期时退出高亮模式
        if (highlightedEventId != null &&
            !highlightedDates.contains(dateKeyOf(year, month, day))
        ) {
            clearEventHighlight()
        }
        selectedYear = year
        selectedMonth = month
        selectedDay = day
        displayYear = year
        displayMonth = month
        renderMonth()
        refreshEvents()
    }

    /** 切换事件高亮：再次点击同一事件或点击不含该事件的日期时退出 */
    private fun toggleEventHighlight(event: CalendarEvent) {
        if (highlightedEventId == event.id) {
            clearEventHighlight()
            return
        }
        highlightedEventId = event.id
        highlightedDates.clear()
        highlightedDates.addAll(loadEventDates(event.id))
        renderMonth()
        eventAdapter.notifyDataSetChanged()
    }

    private fun clearEventHighlight() {
        if (highlightedEventId == null) return
        highlightedEventId = null
        highlightedDates.clear()
        renderMonth()
        eventAdapter.notifyDataSetChanged()
    }

    /** 读取所有做过指定事件的日期（yyyy-MM-dd） */
    private fun loadEventDates(eventId: Long): Set<String> {
        val prefs = getSharedPreferences(PREFS_EVENTS, MODE_PRIVATE)
        val idKey = eventId.toString()
        return prefs.all.keys
            .filter { it.startsWith("record_") }
            .filter { key ->
                val json = prefs.getString(key, null) ?: return@filter false
                try {
                    JSONObject(json).has(idKey)
                } catch (e: JSONException) {
                    false
                }
            }
            .map { it.removePrefix("record_") }
            .toSet()
    }

    /** 日期存储键 yyyy-MM-dd */
    private fun dateKeyOf(year: Int, month: Int, day: Int): String =
        String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day)

    /** 初始化事件列表 */
    private fun setupEventList() {
        eventAdapter = EventAdapter()
        rvEvents.layoutManager = LinearLayoutManager(this)
        rvEvents.adapter = eventAdapter
        // 列表滚动时收起左滑菜单
        rvEvents.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState != RecyclerView.SCROLL_STATE_IDLE) closeSwipeMenu()
            }
        })
        // 点击列表下方的空白区域退出高亮模式
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var blankGesture = false
        var downX = 0f
        var downY = 0f
        rvEvents.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // 只有在空白处按下时才接管手势，不影响列表项点击与滚动
                    blankGesture =
                        (view as RecyclerView).findChildViewUnder(event.x, event.y) == null
                    downX = event.x
                    downY = event.y
                    blankGesture
                }

                MotionEvent.ACTION_UP -> {
                    if (blankGesture) {
                        val moved = abs(event.x - downX) > touchSlop ||
                                abs(event.y - downY) > touchSlop
                        if (!moved) clearEventHighlight()
                    }
                    val consumed = blankGesture
                    blankGesture = false
                    consumed
                }

                MotionEvent.ACTION_CANCEL -> {
                    blankGesture = false
                    false
                }

                else -> blankGesture
            }
        }
    }

    /** 刷新全局事件标签与当天事件记录 */
    private fun refreshEvents() {
        globalEvents.clear()
        globalEvents.addAll(loadEvents())
        renderEventChips()
        updateAddButtonAppearance()
        refreshDayEvents()
    }

    /** 渲染事件标签：点击标签会就地展开为「+1 / 重命名 / 删除」操作条 */
    private fun renderEventChips() {
        chipContainer.removeAllViews()
        expandedActionView = null
        globalEvents.forEach { event ->
            if (event.id == expandedEventId) {
                chipContainer.addView(createEventActions(event))
            } else {
                chipContainer.addView(createChipView(event))
            }
        }
    }

    /** 创建事件标签，并记录事件 id 以便动画结束后判断是否已还原 */
    private fun createChipView(event: CalendarEvent): TextView {
        val chip = layoutInflater.inflate(R.layout.item_chip, chipContainer, false) as TextView
        chip.text = event.text
        chip.tag = event.id
        chip.setOnClickListener { expandEventActions(event, chip) }
        return chip
    }

    /** 事件展开后的操作条：+1（绿）、重命名（黄）、删除（红） */
    private fun createEventActions(event: CalendarEvent): View {
        val actions = layoutInflater.inflate(R.layout.item_event_action, chipContainer, false)
        expandedActionView = actions
        // 点击操作条空白处收起
        actions.setOnClickListener { collapseEventActions() }
        actions.findViewById<TextView>(R.id.btnAddToday).setOnClickListener {
            if (loadRecords().containsKey(event.id)) {
                // 每天每个事件只允许记录一次
                showInfoBar(getString(R.string.calendar_event_already_added))
            } else {
                addRecordForSelectedDay(event.id)
                // 让新增的记录在列表中带出现动画
                pendingAnimatedEventId = event.id
                refreshDayEvents()
            }
            // 点击 +1 后自动收起操作条
            collapseEventActions()
        }
        actions.findViewById<TextView>(R.id.btnHighlight).setOnClickListener {
            toggleEventHighlight(event)
            // 高亮后收起操作条
            collapseEventActions()
        }
        actions.findViewById<TextView>(R.id.btnRename).setOnClickListener {
            showRenameEventDialog(event)
        }
        actions.findViewById<TextView>(R.id.btnDelete).setOnClickListener {
            showDeleteEventDialog(event)
        }
        return actions
    }

    /** 标签原地展开为操作条：长宽自然过渡，同时渐显按钮 */
    private fun expandEventActions(event: CalendarEvent, chip: TextView) {
        val startWidth = chip.width
        val startHeight = chip.height

        // 先解除旧操作条引用，避免其动画回调干扰新状态
        // 旧操作条平滑收缩，切换事件时其余标签平滑移动
        val oldActions = expandedActionView
        val oldEvent = globalEvents.firstOrNull { it.id == expandedEventId }
        expandedActionView = null
        widthAnimator?.cancel()
        if (oldActions != null) {
            oldActions.animate().cancel()
            val oldParams = oldActions.layoutParams as? LinearLayout.LayoutParams
            if (oldParams != null) {
                val oldWidth = oldActions.width
                val oldHeight = oldActions.height
                val chipWidth = oldEvent?.let { measureChipWidth(it) } ?: 0
                val chipHeight = dp(42)
                ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = ACTION_ANIM_DURATION
                    addUpdateListener { animator ->
                        val fraction = animator.animatedFraction
                        oldParams.width =
                            (oldWidth + (chipWidth - oldWidth) * fraction).toInt()
                        oldParams.height =
                            (oldHeight + (chipHeight - oldHeight) * fraction).toInt()
                        oldActions.layoutParams = oldParams
                        oldActions.alpha = 1f - fraction
                    }
                    doOnEnd {
                        if (oldActions.parent !== chipContainer) return@doOnEnd
                        val oldIndex = chipContainer.indexOfChild(oldActions)
                        chipContainer.removeViewAt(oldIndex)
                        // 收缩到标签宽度后立即还原旧事件标签，避免标签消失
                        if (oldEvent != null &&
                            chipContainer.findViewWithTag<View>(oldEvent.id) == null
                        ) {
                            chipContainer.addView(
                                createChipView(oldEvent),
                                oldIndex.coerceAtMost(chipContainer.childCount)
                            )
                        }
                    }
                    start()
                }
            } else if (oldActions.parent === chipContainer) {
                chipContainer.removeView(oldActions)
            }
        }

        val index = chipContainer.indexOfChild(chip)
        if (index < 0) return

        expandedEventId = event.id
        val actions = createEventActions(event)
        val params = actions.layoutParams as LinearLayout.LayoutParams
        params.width = startWidth
        params.height = startHeight
        actions.layoutParams = params
        actions.alpha = 0f
        chipContainer.removeViewAt(index)
        chipContainer.addView(actions, index)

        val targetWidth = dp(ACTION_WIDTH)
        val targetHeight = dp(48)
        widthAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ACTION_ANIM_DURATION
            addUpdateListener { animator ->
                val fraction = animator.animatedFraction
                params.width = (startWidth + (targetWidth - startWidth) * fraction).toInt()
                params.height = (startHeight + (targetHeight - startHeight) * fraction).toInt()
                actions.layoutParams = params
            }
            doOnEnd {
                // 仅在需要时最小幅度滚动，保证操作条两侧完整可见
                if (actions === expandedActionView) ensureActionVisible(actions)
            }
            start()
        }
        actions.animate().alpha(1f).setDuration(ACTION_ANIM_DURATION).start()
    }

    /** 操作条超出可视区域时，滚动到刚好完整显示，不强行移到最前 */
    private fun ensureActionVisible(actions: View) {
        if (actions.parent !== chipContainer) return
        val current = chipScroll.scrollX
        val left = actions.left
        val right = left + actions.width
        val target = when {
            left < current -> left
            right > current + chipScroll.width -> right - chipScroll.width
            else -> return
        }
        chipScroll.smoothScrollTo(target.coerceAtLeast(0), 0)
    }

    /** 收起操作条：长宽还原为标签尺寸，同时渐隐按钮 */
    private fun collapseEventActions() {
        if (expandedEventId == null) return
        val actions = expandedActionView ?: run {
            expandedEventId = null
            renderEventChips()
            return
        }
        val event = globalEvents.firstOrNull { it.id == expandedEventId }
        expandedEventId = null

        val params = actions.layoutParams as? LinearLayout.LayoutParams ?: run {
            expandedActionView = null
            renderEventChips()
            return
        }
        widthAnimator?.cancel()
        actions.animate().alpha(0f).setDuration(ACTION_ANIM_DURATION).start()

        val startWidth = actions.width
        val startHeight = actions.height
        val targetWidth = event?.let { measureChipWidth(it) } ?: 0
        val targetHeight = dp(42)
        widthAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ACTION_ANIM_DURATION
            addUpdateListener { animator ->
                val fraction = animator.animatedFraction
                params.width = (startWidth + (targetWidth - startWidth) * fraction).toInt()
                params.height = (startHeight + (targetHeight - startHeight) * fraction).toInt()
                actions.layoutParams = params
            }
            doOnEnd {
                // 若期间已展开其它事件，则交给新状态处理
                if (actions !== expandedActionView) return@doOnEnd
                if (actions.parent === chipContainer) chipContainer.removeView(actions)
                expandedActionView = null
                renderEventChips()
            }
            start()
        }
    }

    /** 估算事件标签还原后的宽度，用于收起动画的终点 */
    private fun measureChipWidth(event: CalendarEvent): Int {
        val chip = layoutInflater.inflate(R.layout.item_chip, chipContainer, false) as TextView
        chip.text = event.text
        chip.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(dp(42), View.MeasureSpec.EXACTLY)
        )
        return chip.measuredWidth
    }

    /** 根据是否有点击落在操作条外，收起操作条 */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            val actionView = expandedActionView
            if (expandedEventId != null && actionView != null &&
                !isTouchInside(actionView, ev) && !isTouchOnChip(ev)
            ) {
                collapseEventActions()
            }
            // 点击记录项以外的位置时收起左滑菜单
            openSwipeRow?.takeIf { it.isOpen }?.let { row ->
                if (!isTouchInside(row, ev)) closeSwipeMenu()
            }
            // 点击「确认删除」以外的位置时取消删除确认状态
            confirmDeleteView?.let { view ->
                if (!isTouchInside(view, ev)) cancelDeleteConfirm()
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    /** 点击是否落在其他事件标签上（由标签点击直接切换，不先收起） */
    private fun isTouchOnChip(ev: MotionEvent): Boolean {
        for (i in 0 until chipContainer.childCount) {
            val child = chipContainer.getChildAt(i)
            if (child is TextView && isTouchInside(child, ev)) return true
        }
        return false
    }

    private fun isTouchInside(view: View, ev: MotionEvent): Boolean {
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        return ev.rawX >= location[0] && ev.rawX <= location[0] + view.width &&
                ev.rawY >= location[1] && ev.rawY <= location[1] + view.height
    }

    /** 在屏幕中央偏上显示短暂信息条，不影响其他操作 */
    private fun showInfoBar(message: String) {
        val root = findViewById<ViewGroup>(android.R.id.content) ?: return
        infoBar?.let { old ->
            old.animate().cancel()
            (old.parent as? ViewGroup)?.removeView(old)
        }
        val bar = TextView(this).apply {
            text = message
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(12), dp(20), dp(12))
            background = roundedRectDrawable(
                MaterialColors.getColor(this, MaterialR.attr.colorSurfaceVariant)
            )
            setTextColor(MaterialColors.getColor(this, MaterialR.attr.colorOnSurfaceVariant))
            alpha = 0f
            isClickable = false
            isFocusable = false
        }
        val params = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        )
        params.topMargin = (resources.displayMetrics.heightPixels * 0.40f).toInt()
        root.addView(bar, params)
        infoBar = bar
        bar.animate().alpha(1f).setDuration(180L).start()
        bar.postDelayed({
            bar.animate().alpha(0f).setDuration(200L).withEndAction {
                if (bar.parent === root) root.removeView(bar)
                if (infoBar === bar) infoBar = null
            }.start()
        }, 1500L)
    }

    /** 没有事件标签时，加号横向铺满整行；有标签时恢复为右侧圆形按钮 */
    private fun updateAddButtonAppearance() {
        val isEmpty = globalEvents.isEmpty()
        chipScroll.isVisible = !isEmpty
        val params = btnAddEvent.layoutParams as LinearLayout.LayoutParams
        params.height = dp(48)
        if (isEmpty) {
            params.width = LinearLayout.LayoutParams.MATCH_PARENT
            params.marginStart = 0
            btnAddEvent.background = ContextCompat.getDrawable(this, R.drawable.bg_add_full)
        } else {
            params.width = dp(48)
            params.marginStart = dp(8)
            btnAddEvent.background = ContextCompat.getDrawable(this, R.drawable.bg_circle_accent)
        }
        btnAddEvent.layoutParams = params
    }

    /** 读取全局事件，按创建时间倒序（最新创建的标签在最前） */
    private fun loadEvents(): List<CalendarEvent> {
        val raw = eventPrefs.getString(KEY_EVENTS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            val events = mutableListOf<CalendarEvent>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val text = item.optString("text")
                if (text.isNotEmpty()) {
                    events.add(CalendarEvent(item.optLong("id", i.toLong()), text))
                }
            }
            events.sortedByDescending { it.id }
        } catch (e: JSONException) {
            emptyList()
        }
    }

    private fun saveEvents(events: List<CalendarEvent>) {
        val editor = eventPrefs.edit()
        if (events.isEmpty()) {
            editor.remove(KEY_EVENTS)
        } else {
            val array = JSONArray()
            events.forEach { event ->
                array.put(JSONObject().apply {
                    put("id", event.id)
                    put("text", event.text)
                })
            }
            editor.putString(KEY_EVENTS, array.toString())
        }
        editor.apply()
        // 事件变化后同步刷新桌面组件
        EventsWidgetProvider.refreshAll(this)
    }

    /** 读取选中日期的记录：事件 id -> 当天次数 */
    private fun loadRecords(): Map<Long, Int> {
        val raw = eventPrefs.getString(recordKey(), null) ?: return emptyMap()
        return try {
            val json = JSONObject(raw)
            json.keys().asSequence().associate { key -> key.toLong() to json.optInt(key) }
        } catch (e: JSONException) {
            emptyMap()
        }
    }

    private fun saveRecords(records: Map<Long, Int>) {
        val editor = eventPrefs.edit()
        if (records.isEmpty()) {
            editor.remove(recordKey())
        } else {
            val json = JSONObject()
            records.forEach { (id, count) -> json.put(id.toString(), count) }
            editor.putString(recordKey(), json.toString())
        }
        editor.apply()
        // 当天记录变化后同步刷新桌面组件
        EventsWidgetProvider.refreshAll(this)
    }

    /** 事件 +1：在选中日期上累加一次记录 */
    private fun addRecordForSelectedDay(eventId: Long) {
        val records = loadRecords().toMutableMap()
        records[eventId] = (records[eventId] ?: 0) + 1
        saveRecords(records)
    }

    /** 读取选中日期的事件备注：事件 id -> 备注 */
    private fun loadNotes(): Map<Long, String> {
        val raw = eventPrefs.getString(notesKey(), null) ?: return emptyMap()
        return try {
            val json = JSONObject(raw)
            json.keys().asSequence().mapNotNull { key ->
                key.toLongOrNull()?.let { id -> id to json.optString(key) }
            }.filter { it.second.isNotEmpty() }.toMap()
        } catch (e: JSONException) {
            emptyMap()
        }
    }

    private fun saveNotes(notes: Map<Long, String>) {
        val editor = eventPrefs.edit()
        if (notes.isEmpty()) {
            editor.remove(notesKey())
        } else {
            val json = JSONObject()
            notes.forEach { (id, note) -> json.put(id.toString(), note) }
            editor.putString(notesKey(), json.toString())
        }
        editor.apply()
    }

    /** 当天备注存储键：note_yyyy-MM-dd */
    private fun notesKey(): String = "note_" + dateKeyOf(selectedYear, selectedMonth, selectedDay)

    /** 刷新下方当天事件列表，按标签创建时间倒序 */
    private fun refreshDayEvents() {
        val records = loadRecords()
        dayEvents.clear()
        records.forEach { (id, count) ->
            globalEvents.firstOrNull { it.id == id }?.let { dayEvents.add(DayEvent(it, count)) }
        }
        dayEvents.sortByDescending { it.event.id }
        dayNotes.clear()
        dayNotes.putAll(loadNotes())
        eventAdapter.notifyDataSetChanged()
        tvEventTitle.text = getString(R.string.calendar_events_title, selectedMonth + 1, selectedDay)
        tvEventEmpty.isVisible = dayEvents.isEmpty()
        rvEvents.isVisible = dayEvents.isNotEmpty()
    }

    /** 当天记录存储键：record_yyyy-MM-dd */
    private fun recordKey(): String = "record_" + dateKeyOf(selectedYear, selectedMonth, selectedDay)

    /** 添加 / 重命名事件的通用输入弹窗，禁止重名 */
    private fun showEventNameDialog(
        title: String,
        initialText: String,
        positiveRes: Int,
        excludeId: Long? = null,
        onConfirm: (String) -> Unit
    ) {
        val input = EditText(this).apply {
            hint = getString(R.string.calendar_event_hint)
            setText(initialText)
            setSelection(text.length)
            minLines = 2
            gravity = Gravity.TOP or Gravity.START
        }
        val container = FrameLayout(this).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
        }
        container.addView(
            input,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(container)
            .setNegativeButton(R.string.calendar_cancel, null)
            .setPositiveButton(positiveRes, null)
            .create()

        // 手动处理确认点击：名称为空或重复时留在弹窗内提示，不关闭
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val text = input.text.toString().trim()
                when {
                    text.isEmpty() -> input.error = getString(R.string.calendar_event_name_empty)
                    loadEvents().any { it.id != excludeId && it.text == text } ->
                        input.error = getString(R.string.calendar_event_name_duplicate)

                    else -> {
                        dialog.dismiss()
                        onConfirm(text)
                    }
                }
            }
        }
        dialog.show()
    }

    /** 添加全局事件（不随日期变化） */
    private fun showAddEventDialog() {
        showEventNameDialog(
            getString(R.string.calendar_add_event_title),
            "",
            R.string.calendar_add
        ) { text ->
            val events = loadEvents().toMutableList()
            events.add(CalendarEvent(System.currentTimeMillis(), text))
            saveEvents(events)
            refreshEvents()
        }
    }

    /** 重命名事件标签 */
    private fun showRenameEventDialog(event: CalendarEvent) {
        showEventNameDialog(
            getString(R.string.calendar_rename_event_title),
            event.text,
            R.string.calendar_save,
            event.id
        ) { text ->
            val events = loadEvents().toMutableList()
            val index = events.indexOfFirst { it.id == event.id }
            if (index >= 0) {
                events[index] = events[index].copy(text = text)
                saveEvents(events)
                refreshEvents()
            }
        }
    }

    /** 删除事件标签（全局删除）：无标题，提示文字使用标题字号 */
    private fun showDeleteEventDialog(event: CalendarEvent) {
        val message = TextView(this).apply {
            text = getString(R.string.calendar_delete_event_message, event.text)
            textSize = 22f
        }
        val container = FrameLayout(this).apply {
            setPadding(dp(24), dp(24), dp(24), dp(8))
        }
        container.addView(
            message,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        message.setTextColor(MaterialColors.getColor(container, MaterialR.attr.colorOnSurface))

        MaterialAlertDialogBuilder(this)
            .setView(container)
            .setNegativeButton(R.string.calendar_cancel, null)
            .setPositiveButton(R.string.calendar_delete) { _, _ ->
                val events = loadEvents().toMutableList()
                events.removeAll { it.id == event.id }
                saveEvents(events)
                if (expandedEventId == event.id) expandedEventId = null
                if (highlightedEventId == event.id) {
                    highlightedEventId = null
                    highlightedDates.clear()
                    renderMonth()
                }
                refreshEvents()
            }
            .show()
    }

    /** 事件列表适配器，展示当天事件记录 */
    private inner class EventAdapter : RecyclerView.Adapter<EventHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): EventHolder {
            val view = layoutInflater.inflate(R.layout.item_event, parent, false)
            return EventHolder(view)
        }

        override fun onBindViewHolder(holder: EventHolder, position: Int) {
            val item = dayEvents[position]
            holder.textView.text = item.event.text
            val note = dayNotes[item.event.id].orEmpty()
            holder.tvNote.isVisible = note.isNotEmpty()
            holder.tvNote.text = note
            // 高亮模式：被选中的事件行使用灰色背景
            holder.contentView.background = ContextCompat.getDrawable(
                this@MainActivity,
                if (item.event.id == highlightedEventId) {
                    R.drawable.bg_event_content_highlight
                } else {
                    R.drawable.bg_event_content
                }
            )
            // 复用前复位左滑状态
            if (openSwipeRow === holder.swipeRow) openSwipeRow = null
            holder.swipeRow.reset()
            holder.swipeRow.onSwipeStateChanged = { row, isOpen ->
                if (isOpen) {
                    if (openSwipeRow !== row) {
                        openSwipeRow?.close()
                        openSwipeRow = row
                    }
                } else if (openSwipeRow === row) {
                    openSwipeRow = null
                }
            }
            holder.contentView.setOnClickListener {
                if (holder.swipeRow.isOpen) {
                    // 点击已展开菜单的记录项本身：收起菜单
                    holder.swipeRow.close()
                } else if (!holder.suppressClick) {
                    toggleEventHighlight(item.event)
                }
            }
            setupLongPress(holder)
            // 复用前复位删除确认状态
            holder.swipeRow.isEnabled = true
            holder.confirmDeleteView.animate().cancel()
            holder.confirmDeleteView.isVisible = false
            if (confirmDeleteView === holder.confirmDeleteView) confirmDeleteView = null
            holder.confirmDeleteView.setOnClickListener {
                cancelDeleteConfirm()
                deleteRecord(item.event)
            }
            holder.btnRemark.setOnClickListener {
                holder.swipeRow.close()
                showRemarkDialog(item.event)
            }
            holder.btnDeleteRecord.setOnClickListener {
                holder.swipeRow.close()
                showDeleteConfirm(holder)
            }
            // +1 后对应记录带淡入上移动画出现，其余情况保持静止
            holder.itemView.animate().cancel()
            if (item.event.id == pendingAnimatedEventId) {
                pendingAnimatedEventId = null
                holder.itemView.alpha = 0f
                holder.itemView.translationY = dp(12).toFloat()
                holder.itemView.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(220L)
                    .start()
            } else {
                holder.itemView.alpha = 1f
                holder.itemView.translationY = 0f
            }
        }

        override fun getItemCount(): Int = dayEvents.size
    }

    /** 记录项长按：延长响应时间，触发时取消按住效果并屏蔽随后的点击（与左滑手势相互独立） */
    private fun setupLongPress(holder: EventHolder) {
        var pressRunnable: Runnable? = null
        holder.contentView.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    holder.suppressClick = false
                    pressRunnable = Runnable {
                        holder.suppressClick = true
                        view.isPressed = false
                    }
                    view.postDelayed(pressRunnable!!, LONG_PRESS_TIMEOUT)
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    pressRunnable?.let { view.removeCallbacks(it) }
                    pressRunnable = null
                }
            }
            false
        }
    }

    /** 收起当前展开的左滑菜单 */
    private fun closeSwipeMenu() {
        openSwipeRow?.close()
        openSwipeRow = null
    }

    /** 编辑当天记录的备注 */
    private fun showRemarkDialog(event: CalendarEvent) {
        val input = EditText(this).apply {
            hint = getString(R.string.calendar_remark_hint)
            setText(dayNotes[event.id].orEmpty())
            setSelection(text.length)
        }
        val container = FrameLayout(this).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
        }
        container.addView(
            input,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.calendar_remark_title)
            .setView(container)
            .setNegativeButton(R.string.calendar_cancel, null)
            .setPositiveButton(R.string.calendar_save) { _, _ ->
                val notes = loadNotes().toMutableMap()
                val text = input.text.toString().trim()
                if (text.isEmpty()) notes.remove(event.id) else notes[event.id] = text
                saveNotes(notes)
                refreshDayEvents()
            }
            .show()
    }

    /** 左滑菜单「删除」第一次按下：整条记录变为「确认删除」按钮 */
    private fun showDeleteConfirm(holder: EventHolder) {
        cancelDeleteConfirm()
        holder.swipeRow.isEnabled = false
        confirmDeleteView = holder.confirmDeleteView
        holder.confirmDeleteView.isVisible = true
        holder.confirmDeleteView.alpha = 0f
        holder.confirmDeleteView.animate().alpha(1f).setDuration(120L).start()
    }

    /** 取消删除确认状态 */
    private fun cancelDeleteConfirm() {
        val view = confirmDeleteView ?: return
        confirmDeleteView = null
        (view.parent as? SwipeRevealLayout)?.isEnabled = true
        view.animate()
            .alpha(0f)
            .setDuration(100L)
            .withEndAction { view.isVisible = false }
            .start()
    }

    /** 删除当天记录（同时清除备注，保留全局事件标签） */
    private fun deleteRecord(event: CalendarEvent) {
        val records = loadRecords().toMutableMap()
        records.remove(event.id)
        saveRecords(records)
        // 同步清除该记录的备注
        val notes = loadNotes().toMutableMap()
        if (notes.remove(event.id) != null) saveNotes(notes)
        refreshDayEvents()
        if (highlightedEventId == event.id) {
            highlightedDates.clear()
            highlightedDates.addAll(loadEventDates(event.id))
            renderMonth()
        }
    }

    private class EventHolder(view: View) : RecyclerView.ViewHolder(view) {
        val swipeRow: SwipeRevealLayout = view.findViewById(R.id.swipeRow)
        val textView: TextView = view.findViewById(R.id.tvEventText)
        val tvNote: TextView = view.findViewById(R.id.tvNote)
        val contentView: View = view.findViewById(R.id.swipeContent)
        val btnRemark: TextView = view.findViewById(R.id.btnRemark)
        val btnDeleteRecord: TextView = view.findViewById(R.id.btnDeleteRecord)
        val confirmDeleteView: TextView = view.findViewById(R.id.tvConfirmDelete)

        /** 长按触发后屏蔽随后的点击 */
        var suppressClick = false
    }

    /** 切换展示月份，delta 为 -1 表示上个月，1 表示下个月 */
    private fun changeMonth(delta: Int) {
        val target = Calendar.getInstance().apply {
            clear()
            set(displayYear, displayMonth, 1)
            add(Calendar.MONTH, delta)
        }
        displayYear = target.get(Calendar.YEAR)
        displayMonth = target.get(Calendar.MONTH)
        renderMonth()
    }

    /** 点击月份标题弹出年月快速选择面板（仿 iQOO 日历） */
    private fun showMonthYearPicker() {
        val sheet = BottomSheetDialog(this)
        val content = layoutInflater.inflate(R.layout.dialog_month_year_picker, null)
        val rvYears = content.findViewById<RecyclerView>(R.id.rvYears)
        val gridMonths = content.findViewById<GridLayout>(R.id.gridMonths)

        // 年份固定范围，便于快速定位
        val years = (YEAR_MIN..YEAR_MAX).toList()
        rvYears.layoutManager = LinearLayoutManager(this)
        rvYears.adapter = YearAdapter(years, displayYear) { year ->
            // 点击年份只刷新右侧月份高亮，不关闭面板
            buildMonthGrid(gridMonths, sheet, year)
        }

        val currentIndex = (displayYear - YEAR_MIN).coerceIn(years.indices)
        rvYears.scrollToPosition(currentIndex)
        buildMonthGrid(gridMonths, sheet, displayYear)

        sheet.setContentView(content)
        sheet.show()
    }

    /** 年份列表适配器：选中项使用浅主色圆角背景 */
    private inner class YearAdapter(
        private val years: List<Int>,
        initialYear: Int,
        private val onYearSelected: (Int) -> Unit
    ) : RecyclerView.Adapter<YearHolder>() {

        private var selectedYear = initialYear

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): YearHolder {
            val view = layoutInflater.inflate(R.layout.item_year, parent, false) as TextView
            return YearHolder(view)
        }

        override fun onBindViewHolder(holder: YearHolder, position: Int) {
            val year = years[position]
            val textView = holder.textView
            val isSelected = year == selectedYear
            val onSurface = MaterialColors.getColor(textView, MaterialR.attr.colorOnSurface)
            val primaryContainer =
                MaterialColors.getColor(textView, MaterialR.attr.colorPrimaryContainer)
            val onPrimaryContainer =
                MaterialColors.getColor(textView, MaterialR.attr.colorOnPrimaryContainer)

            textView.text = getString(R.string.calendar_year_label, year)
            textView.setTextColor(if (isSelected) onPrimaryContainer else onSurface)
            textView.background = if (isSelected) roundedRectDrawable(primaryContainer) else null
            textView.setOnClickListener {
                if (year == selectedYear) return@setOnClickListener
                val previous = years.indexOf(selectedYear)
                selectedYear = year
                if (previous >= 0) notifyItemChanged(previous)
                notifyItemChanged(position)
                onYearSelected(year)
            }
        }

        override fun getItemCount(): Int = years.size
    }

    private class YearHolder(val textView: TextView) : RecyclerView.ViewHolder(textView)

    /** 生成 12 个月的选择网格，点击后跳转并关闭面板 */
    private fun buildMonthGrid(grid: GridLayout, sheet: BottomSheetDialog, year: Int) {
        grid.removeAllViews()
        val onSurface = MaterialColors.getColor(grid, MaterialR.attr.colorOnSurface)
        val primaryContainer = MaterialColors.getColor(grid, MaterialR.attr.colorPrimaryContainer)
        val onPrimaryContainer = MaterialColors.getColor(grid, MaterialR.attr.colorOnPrimaryContainer)

        for (month in 0 until 12) {
            val isCurrent = year == displayYear && month == displayMonth
            val cell = TextView(this).apply {
                text = getString(R.string.calendar_month_label, month + 1)
                gravity = Gravity.CENTER
                textSize = 15f
                isClickable = true
                setTextColor(if (isCurrent) onPrimaryContainer else onSurface)
                if (isCurrent) background = roundedRectDrawable(primaryContainer)
                setOnClickListener {
                    displayYear = year
                    displayMonth = month
                    renderMonth()
                    sheet.dismiss()
                }
            }
            val params = GridLayout.LayoutParams().apply {
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                width = 0
                height = dp(54)
                setMargins(dp(2), dp(2), dp(2), dp(2))
            }
            grid.addView(cell, params)
        }
    }

    private fun roundedRectDrawable(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(16).toFloat()
        setColor(color)
    }

    private fun circleDrawable(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_DISPLAY_YEAR, displayYear)
        outState.putInt(KEY_DISPLAY_MONTH, displayMonth)
        outState.putInt(KEY_SELECTED_YEAR, selectedYear)
        outState.putInt(KEY_SELECTED_MONTH, selectedMonth)
        outState.putInt(KEY_SELECTED_DAY, selectedDay)
    }

    companion object {
        private const val YEAR_MIN = 1900
        private const val YEAR_MAX = 2100
        private const val PREFS_EVENTS = "calendar_events"
        private const val KEY_EVENTS = "events"
        private const val ACTION_WIDTH = 216
        private const val ACTION_ANIM_DURATION = 200L

        /** 事件记录项的长按响应时间（长于系统默认的 500ms） */
        private const val LONG_PRESS_TIMEOUT = 900L

        private const val KEY_DISPLAY_YEAR = "display_year"
        private const val KEY_DISPLAY_MONTH = "display_month"
        private const val KEY_SELECTED_YEAR = "selected_year"
        private const val KEY_SELECTED_MONTH = "selected_month"
        private const val KEY_SELECTED_DAY = "selected_day"
    }
}

/** 全局事件标签：id 为创建时间戳，用于排序与删除定位 */
private data class CalendarEvent(val id: Long, val text: String)

/** 当天的事件记录：事件标签 + 当天累计次数 */
private data class DayEvent(val event: CalendarEvent, val count: Int)
