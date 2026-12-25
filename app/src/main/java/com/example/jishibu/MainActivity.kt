package com.example.jishibu

import android.Manifest
import android.animation.ValueAnimator
import android.app.Dialog
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.transition.AutoTransition
import android.transition.TransitionManager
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.animation.doOnEnd
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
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
import com.google.android.material.materialswitch.MaterialSwitch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

class MainActivity : AppCompatActivity() {

    private lateinit var tvMonthTitle: TextView
    private lateinit var weekdayRow: LinearLayout
    private lateinit var gridDays: GridLayout
    // 日历左右滑动切换时的预览页容器与前后月份网格
    private lateinit var calendarPager: FrameLayout
    private lateinit var gridDaysPrev: GridLayout
    private lateinit var gridDaysNext: GridLayout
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
    // 当前选中日期各事件的照片路径（事件 id -> 照片列表，最多四张）
    private val dayPhotos = mutableMapOf<Long, List<String>>()
    // 等待照片选择结果的事件 id
    private var pendingPhotoEventId: Long? = null
    // 照片编辑模式：长按照片后进入，显示可删除标记
    private var photoEditEventId: Long? = null
    // 当前显示的照片删除标记，用于判断点击是否落在标记上
    private val photoDeleteBadges = mutableListOf<View>()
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
    // 左侧抽屉菜单、抽屉遮罩与主内容：菜单从左侧滑出盖在内容之上
    private lateinit var drawerMenu: View
    private lateinit var drawerScrim: View

    // 抽屉中的通知提醒设置：开关、下拉箭头、展开的提醒时间区域
    private lateinit var switchReminder: MaterialSwitch
    private lateinit var btnReminderExpand: ImageButton
    private lateinit var reminderDetail: View
    private lateinit var tvReminderTime: TextView
    // 代码同步开关状态时避免触发开关监听
    private var updatingReminderSwitch = false

    // 水平滑动统一使用与记录项左滑相同的手势规则
    private lateinit var swipeGesture: HorizontalSwipeGesture
    // 当前手势作用区域（0 无、1 日历、2 抽屉）
    private var swipeMode = SWIPE_NONE
    private var swipeConsuming = false
    // 抽屉开始拖动时菜单层的位移
    private var swipeStartDrawerX = 0f
    private var drawerOpen = false
    private var drawerAnimating = false
    // 抽屉展开时点击外部关闭，吞掉本次点击
    private var dismissDrawerTap = false
    // 日历切换动画进行中
    private var calendarAnimating = false

    private val eventPrefs by lazy { getSharedPreferences(PREFS_EVENTS, MODE_PRIVATE) }

    // 从系统相册选择照片（支持多选），选择后复制到应用内部存储
    private val pickPhotosLauncher = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(MAX_PHOTOS_PER_RECORD)
    ) { uris ->
        val eventId = pendingPhotoEventId
        pendingPhotoEventId = null
        if (uris.isNullOrEmpty() || eventId == null) return@registerForActivityResult
        addPhotosToRecord(eventId, uris)
    }

    // 保存照片到相册前等待授权的照片路径与承载提示的容器（Android 10 以下需要写外部存储权限）
    private var pendingSavePhotoPath: String? = null
    private var pendingSavePhotoHost: ViewGroup? = null

    private val savePhotoPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val path = pendingSavePhotoPath
        val host = pendingSavePhotoHost
        pendingSavePhotoPath = null
        pendingSavePhotoHost = null
        if (path == null) return@registerForActivityResult
        if (granted) {
            doSavePhotoToGallery(path, host)
        } else {
            showBottomMessage(getString(R.string.photo_save_failed), host)
        }
    }

    // 导入：从系统文件选择器读取备份包
    private val openBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) prepareImport(uri)
    }

    // 打开通知提醒开关前申请通知权限（Android 13+），拒绝时把开关退回关闭
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            ReminderScheduler.setEnabled(this, true)
            requestExactAlarmPermission()
        } else {
            updateReminderSwitch(false)
            showInfoBar(getString(R.string.reminder_permission_denied))
        }
    }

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
            // 抽屉背景铺满全屏，内容避开状态栏和导航栏
            findViewById<View>(R.id.drawerMenu)
                .setPadding(0, systemBars.top, 0, systemBars.bottom)
            insets
        }

        tvMonthTitle = findViewById(R.id.tvMonthTitle)
        weekdayRow = findViewById(R.id.weekdayRow)
        gridDays = findViewById(R.id.gridDays)
        calendarPager = findViewById(R.id.calendarPager)
        gridDaysPrev = findViewById(R.id.gridDaysPrev)
        gridDaysNext = findViewById(R.id.gridDaysNext)
        tvEventTitle = findViewById(R.id.tvEventTitle)
        tvEventEmpty = findViewById(R.id.tvEventEmpty)
        rvEvents = findViewById(R.id.rvEvents)
        chipContainer = findViewById(R.id.chipContainer)
        chipScroll = findViewById(R.id.chipScroll)
        btnAddEvent = findViewById(R.id.btnAddEvent)

        // 左上角三横按钮与左侧数据备份抽屉
        drawerMenu = findViewById(R.id.drawerMenu)
        drawerScrim = findViewById(R.id.drawerScrim)
        // 初始状态：菜单整体移出左侧屏幕外
        drawerMenu.translationX = -dp(DRAWER_MENU_WIDTH_DP).toFloat()
        swipeGesture = HorizontalSwipeGesture(this)
        findViewById<ImageButton>(R.id.btnMenu).setOnClickListener {
            openDrawer()
        }
        findViewById<ImageButton>(R.id.btnCloseDrawer).setOnClickListener {
            closeDrawer()
        }
        findViewById<View>(R.id.btnExport).setOnClickListener {
            closeDrawer()
            exportBackup()
        }
        findViewById<View>(R.id.btnImport).setOnClickListener {
            closeDrawer()
            showImportDialog()
        }
        setupReminderSettings()
        // 系统返回按钮 / 返回手势：依次关闭抽屉、退出照片编辑模式
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (drawerOpen) {
                    closeDrawer()
                } else if (photoEditEventId != null) {
                    exitPhotoEditMode()
                } else {
                    // 没有需要关闭的抽屉时交还给系统默认返回
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })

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
        // 从微信 / QQ 等「用其他应用打开」进入时直接导入备份
        if (savedInstanceState == null) handleBackupIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // 桌面组件的 +1 可能修改了当天的记录，回到应用时同步刷新
        refreshEvents()
        // 重新安排每日提醒：修正被系统清理的闹钟，并在刚授予精确闹钟权限后升级为闹钟型提醒
        ReminderScheduler.reschedule(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EventsWidgetProvider.EXTRA_SHOW_ADD_EVENT, false)) {
            intent.removeExtra(EventsWidgetProvider.EXTRA_SHOW_ADD_EVENT)
            showAddEventDialog()
        }
        handleBackupIntent(intent)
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
        renderMonthInto(gridDays, displayYear, displayMonth)
        // 清理滑动切换时显示的左右预览页
        gridDaysPrev.visibility = View.GONE
        gridDaysNext.visibility = View.GONE
        gridDaysPrev.translationX = 0f
        gridDaysNext.translationX = 0f
        gridDays.translationX = 0f
        gridDays.alpha = 1f
        calendarPager.layoutParams = calendarPager.layoutParams.apply {
            height = ViewGroup.LayoutParams.WRAP_CONTENT
        }
        calendarPager.requestLayout()
    }

    /** 将指定年月渲染到目标网格（主网格或左右预览页） */
    private fun renderMonthInto(target: GridLayout, year: Int, month: Int) {
        target.removeAllViews()

        val firstDay = Calendar.getInstance().apply {
            clear()
            set(year, month, 1)
        }
        // 本月 1 号是星期几，以周日为 0：0..6
        val leading = firstDay.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY
        val daysInMonth = firstDay.getActualMaximum(Calendar.DAY_OF_MONTH)
        // 固定 6 行（42 格），避免切换月份时日历高度变化导致上下跳动
        val cellCount = 42

        val daysInPrevMonth = Calendar.getInstance().apply {
            clear()
            set(year, month, 1)
            add(Calendar.MONTH, -1)
        }.getActualMaximum(Calendar.DAY_OF_MONTH)

        val onSurface = MaterialColors.getColor(target, MaterialR.attr.colorOnSurface)
        val onSurfaceVariant = MaterialColors.getColor(target, MaterialR.attr.colorOnSurfaceVariant)
        val primary = MaterialColors.getColor(target, MaterialR.attr.colorPrimary)
        val onPrimary = MaterialColors.getColor(target, MaterialR.attr.colorOnPrimary)
        val primaryContainer = MaterialColors.getColor(target, MaterialR.attr.colorPrimaryContainer)
        val onPrimaryContainer = MaterialColors.getColor(target, MaterialR.attr.colorOnPrimaryContainer)
        val surfaceVariant = MaterialColors.getColor(target, MaterialR.attr.colorSurfaceVariant)

        val today = Calendar.getInstance()
        val todayYear = today.get(Calendar.YEAR)
        val todayMonth = today.get(Calendar.MONTH)
        val todayDay = today.get(Calendar.DAY_OF_MONTH)

        // 每个日期记录的事件 id，以及按创建时间排序前 12 个事件（用于日期周围色点）
        val recordedByDate = loadRecordedEventIdsByDate()
        val eventsById = globalEvents.associateBy { it.id }
        val dotEventIds = globalEvents.sortedBy { it.id }
            .take(EVENT_COLORS.size)
            .map { it.id }
            .toSet()

        for (index in 0 until cellCount) {
            // 相对本月 1 号的偏移：0 表示 1 号
            val offset = index - leading
            var cellYear = year
            var cellMonth = month
            var cellDay: Int
            var inCurrentMonth = true

            when {
                offset < 0 -> {
                    // 上个月末尾的日期
                    cellDay = daysInPrevMonth + offset + 1
                    cellMonth = month - 1
                    if (cellMonth < 0) {
                        cellMonth = 11
                        cellYear -= 1
                    }
                    inCurrentMonth = false
                }

                offset >= daysInMonth -> {
                    // 下个月开头的日期
                    cellDay = offset - daysInMonth + 1
                    cellMonth = month + 1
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
                // 日期周围的色点会略微超出格子，需允许绘制到边界外
                clipChildren = false
                setOnClickListener { selectDate(cellYear, cellMonth, cellDay) }
            }
            cell.addView(dayText, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER))

            // 在日期四周绘制当天记录过的事件色点（同一事件在所有日期上位置固定）
            val recordedIds = recordedByDate[dateKeyOf(cellYear, cellMonth, cellDay)]
            if (!recordedIds.isNullOrEmpty()) {
                recordedIds.filter { it in dotEventIds }
                    .mapNotNull { eventsById[it] }
                    .filter { it.colorIndex in EVENT_COLORS.indices }
                    .forEach { event -> addEventDot(cell, event) }
            }

            val params = GridLayout.LayoutParams().apply {
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                width = 0
                height = dp(44)
                setMargins(dp(2), dp(2), dp(2), dp(2))
            }
            target.addView(cell, params)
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

    /** 读取所有日期记录过的事件 id：yyyy-MM-dd -> 事件 id 集合 */
    private fun loadRecordedEventIdsByDate(): Map<String, Set<Long>> {
        val result = mutableMapOf<String, Set<Long>>()
        eventPrefs.all.forEach { (key, value) ->
            if (key.startsWith("record_") && value is String) {
                try {
                    val json = JSONObject(value)
                    val ids = json.keys().asSequence()
                        .mapNotNull { it.toLongOrNull() }
                        .filter { json.optInt(it.toString()) > 0 }
                        .toSet()
                    if (ids.isNotEmpty()) result[key.removePrefix("record_")] = ids
                } catch (e: JSONException) {
                    // 忽略损坏的记录
                }
            }
        }
        return result
    }

    /** 按事件颜色索引把色点排在日期周围的圆环上：0 号在正上方，顺时针每 30° 一个 */
    private fun addEventDot(cell: FrameLayout, event: CalendarEvent) {
        // 圆环半径 16dp，色点直径 6dp，外缘 19dp 仍在选中日期 20dp 半径的圆圈内
        val radius = dp(DOT_RING_RADIUS_DP).toDouble()
        val angleDeg = -90.0 + event.colorIndex.coerceIn(0, 11) * 30.0
        val angle = Math.toRadians(angleDeg)
        val dx = (radius * cos(angle)).roundToInt()
        val dy = (radius * sin(angle)).roundToInt()
        val dot = View(this).apply {
            background = dotDrawable(eventColor(event), DOT_SHAPE_ROUNDNESS)
            // 水滴尖头默认朝上，旋转后指向日期圆心
            rotation = (angleDeg - 90.0).toFloat()
        }
        val params = FrameLayout.LayoutParams(dp(6), dp(6), Gravity.CENTER).apply {
            // 以格子中心为原点偏移，保证同一事件的色点在每个日期上位置一致
            leftMargin = dx
            topMargin = dy
        }
        cell.addView(dot, params)
    }

    /** 事件对应的固定颜色 */
    private fun eventColor(event: CalendarEvent): Int =
        EVENT_COLORS[event.colorIndex.coerceIn(EVENT_COLORS.indices)]

    /** 按与黑色的对比度选择黑/白文字，保证标签文字可读 */
    private fun textColorOn(color: Int): Int =
        if (ColorUtils.calculateContrast(Color.BLACK, color) >= 4.5) Color.BLACK else Color.WHITE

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
        // 事件的颜色/顺序可能变化，同步重绘日期色点
        renderMonth()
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
        // 每个事件使用固定配色，文字颜色按对比度自动取黑/白
        val color = eventColor(event)
        chip.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(21).toFloat()
            setColor(color)
        }
        chip.setTextColor(textColorOn(color))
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
        // 抽屉展开时，点击抽屉以外的区域直接关闭，不触发下层内容
        if (drawerOpen && ev.actionMasked == MotionEvent.ACTION_DOWN &&
            !isTouchInside(drawerMenu, ev)
        ) {
            dismissDrawerTap = true
            closeDrawer()
            return true
        }
        if (dismissDrawerTap) {
            if (ev.actionMasked == MotionEvent.ACTION_UP ||
                ev.actionMasked == MotionEvent.ACTION_CANCEL
            ) {
                dismissDrawerTap = false
            }
            return true
        }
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
            // 照片编辑模式：点中叉号则确认删除该照片，点其他任意位置退出
            if (photoEditEventId != null) {
                val badge = photoDeleteBadges.firstOrNull { badge ->
                    badge.isAttachedToWindow && isTouchInside(badge, ev)
                }
                if (badge != null) {
                    val pair = badge.tag as Pair<Long, String>
                    showPhotoDeleteDialog(pair.first, pair.second)
                    return true
                }
                exitPhotoEditMode()
            }
        }
        if (handleHorizontalSwipeGesture(ev)) return true
        return super.dispatchTouchEvent(ev)
    }

    /**
     * 水平滑动：日历上左右滑动切换月份，其余区域右滑打开左侧抽屉。
     * 判定规则统一使用 [HorizontalSwipeGesture]，与记录项左滑完全一致。
     */
    private fun handleHorizontalSwipeGesture(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeConsuming = false
                swipeMode = SWIPE_NONE
                if (calendarAnimating || drawerAnimating) return false
                val onChipScroll = chipScroll.isVisible && isTouchInside(chipScroll, ev)
                val onCalendar = (gridDays.isVisible && isTouchInside(gridDays, ev)) ||
                        (weekdayRow.isVisible && isTouchInside(weekdayRow, ev))
                swipeMode = when {
                    photoEditEventId != null || onChipScroll -> SWIPE_NONE
                    // 抽屉展开时只允许左滑收起
                    drawerOpen -> SWIPE_DRAWER
                    onCalendar -> SWIPE_CALENDAR
                    openSwipeRow?.isOpen != true -> SWIPE_DRAWER
                    else -> SWIPE_NONE
                }
                if (swipeMode == SWIPE_NONE) return false
                drawerMenu.animate().cancel()
                drawerScrim.animate().cancel()
                swipeStartDrawerX = drawerMenu.translationX
                swipeGesture.onDown(ev)
                return false
            }

            MotionEvent.ACTION_MOVE -> {
                if (swipeMode == SWIPE_NONE) return false
                if (swipeConsuming) {
                    when (swipeMode) {
                        SWIPE_CALENDAR -> {
                            // 左月份、当前月、右月份三页一起跟随手指移动
                            val width = gridDays.width.toFloat()
                            val dx = swipeGesture.onMove(ev).coerceIn(-width, width)
                            gridDays.translationX = dx
                            gridDaysPrev.translationX = dx - width
                            gridDaysNext.translationX = dx + width
                        }

                        SWIPE_DRAWER -> {
                            val width = drawerMenu.width.coerceAtLeast(1).toFloat()
                            val translation =
                                (swipeStartDrawerX + swipeGesture.onMove(ev))
                                    .coerceIn(-width, 0f)
                            drawerMenu.translationX = translation
                            updateDrawerScrim(translation)
                        }
                    }
                    return true
                }
                // 抽屉关闭时只接管右滑，展开时只接管左滑，反方向留给记录项左滑
                val direction = when {
                    swipeMode == SWIPE_CALENDAR -> 0
                    drawerOpen -> -1
                    else -> 1
                }
                if (!swipeGesture.shouldStart(ev, direction)) return false
                swipeConsuming = true
                cancelChildTouch(ev)
                when (swipeMode) {
                    SWIPE_CALENDAR -> startCalendarPagerDrag(swipeGesture.travel)
                    SWIPE_DRAWER -> {
                        val width = drawerMenu.width.coerceAtLeast(1).toFloat()
                        val translation =
                            (swipeStartDrawerX + swipeGesture.travel).coerceIn(-width, 0f)
                        drawerMenu.translationX = translation
                        updateDrawerScrim(translation)
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (swipeConsuming) {
                    when (swipeMode) {
                        SWIPE_CALENDAR -> finishCalendarSwipe(ev)
                        SWIPE_DRAWER -> finishDrawerSwipe(ev)
                    }
                    resetSwipe()
                    return true
                }
                resetSwipe()
                return false
            }

            MotionEvent.ACTION_CANCEL -> {
                val consuming = swipeConsuming
                if (consuming) {
                    when (swipeMode) {
                        SWIPE_CALENDAR -> endCalendarPagerDrag()
                        SWIPE_DRAWER -> setDrawerOpen(drawerOpen)
                    }
                }
                resetSwipe()
                return consuming
            }
        }
        return false
    }

    /** 通知子 View 手势取消，避免松手时误触日期或按钮 */
    private fun cancelChildTouch(ev: MotionEvent) {
        val cancel = MotionEvent.obtain(ev)
        cancel.action = MotionEvent.ACTION_CANCEL
        super.dispatchTouchEvent(cancel)
        cancel.recycle()
    }

    /** 准备左右月份预览页，并锁定高度避免行数不同导致布局跳动 */
    private fun startCalendarPagerDrag(initialDx: Float) {
        val width = gridDays.width
        if (width <= 0 || gridDays.height <= 0) return
        calendarPager.layoutParams = calendarPager.layoutParams.apply { height = gridDays.height }
        calendarPager.requestLayout()

        val prev = monthOffset(-1)
        val next = monthOffset(1)
        renderMonthInto(gridDaysPrev, prev.first, prev.second)
        renderMonthInto(gridDaysNext, next.first, next.second)
        gridDaysPrev.visibility = View.VISIBLE
        gridDaysNext.visibility = View.VISIBLE
        gridDays.translationX = initialDx
        gridDaysPrev.translationX = initialDx - width
        gridDaysNext.translationX = initialDx + width
    }

    /** 相对当前展示月份偏移指定月份 */
    private fun monthOffset(delta: Int): Pair<Int, Int> {
        val cal = Calendar.getInstance().apply {
            clear()
            set(displayYear, displayMonth, 1)
            add(Calendar.MONTH, delta)
        }
        return cal.get(Calendar.YEAR) to cal.get(Calendar.MONTH)
    }

    /** 松手后按统一手势规则决定翻到相邻月份或回弹 */
    private fun finishCalendarSwipe(ev: MotionEvent) {
        val width = gridDays.width.coerceAtLeast(1).toFloat()
        val direction = swipeGesture.settle(ev, width)
        calendarAnimating = true
        when (direction) {
            // 向左滑动翻到下个月，向右滑动翻到上个月
            -1 -> animateCalendarPager(-width, width) {
                changeMonth(1)
                calendarAnimating = false
            }

            1 -> animateCalendarPager(width, width) {
                changeMonth(-1)
                calendarAnimating = false
            }

            else -> animateCalendarPager(0f, width) { endCalendarPagerDrag() }
        }
    }

    private fun animateCalendarPager(target: Float, width: Float, onEnd: () -> Unit) {
        val duration = HorizontalSwipeGesture.ANIM_DURATION
        gridDays.animate().translationX(target).setDuration(duration).start()
        gridDaysPrev.animate().translationX(target - width).setDuration(duration).start()
        gridDaysNext.animate().translationX(target + width).setDuration(duration)
            .withEndAction(onEnd)
            .start()
    }

    /** 结束拖动，隐藏预览页并恢复自适应高度 */
    private fun endCalendarPagerDrag() {
        gridDaysPrev.visibility = View.GONE
        gridDaysNext.visibility = View.GONE
        gridDaysPrev.translationX = 0f
        gridDaysNext.translationX = 0f
        gridDays.translationX = 0f
        calendarPager.layoutParams = calendarPager.layoutParams.apply {
            height = ViewGroup.LayoutParams.WRAP_CONTENT
        }
        calendarPager.requestLayout()
        calendarAnimating = false
    }

    /** 松手后按统一手势规则决定展开或收起抽屉 */
    private fun finishDrawerSwipe(ev: MotionEvent) {
        val width = drawerMenu.width.coerceAtLeast(1).toFloat()
        val direction = swipeGesture.settle(ev, width)
        val open = when (direction) {
            // 向右滑动展开，向左滑动收起；方向为 0 时回到拖动前的状态
            1 -> true
            -1 -> false
            else -> drawerOpen
        }
        setDrawerOpen(open)
    }

    /** 抽屉展开 / 收起：菜单从左侧滑出，与记录项左滑采用同一动画时长 */
    private fun setDrawerOpen(open: Boolean) {
        val width = drawerMenu.width.coerceAtLeast(1).toFloat()
        drawerOpen = open
        drawerAnimating = true
        drawerMenu.animate()
            .translationX(if (open) 0f else -width)
            .setDuration(HorizontalSwipeGesture.ANIM_DURATION)
            .withEndAction { drawerAnimating = false }
            .start()
        drawerScrim.animate()
            .alpha(if (open) DRAWER_SCRIM_ALPHA else 0f)
            .setDuration(HorizontalSwipeGesture.ANIM_DURATION)
            .start()
    }

    /** 遮罩透明度跟随菜单滑出进度变化 */
    private fun updateDrawerScrim(translationX: Float) {
        val width = drawerMenu.width.coerceAtLeast(1).toFloat()
        drawerScrim.alpha = ((translationX + width) / width).coerceIn(0f, 1f) * DRAWER_SCRIM_ALPHA
    }

    private fun openDrawer() {
        setDrawerOpen(true)
    }

    private fun closeDrawer() {
        setDrawerOpen(false)
    }

    /** 初始化抽屉中的通知提醒设置：开关、下拉展开与提醒时间 */
    private fun setupReminderSettings() {
        switchReminder = findViewById(R.id.switchReminder)
        btnReminderExpand = findViewById(R.id.btnReminderExpand)
        reminderDetail = findViewById(R.id.reminderDetail)
        tvReminderTime = findViewById(R.id.tvReminderTime)

        updateReminderSwitch(ReminderScheduler.isEnabled(this))
        updateReminderTimeText()

        switchReminder.setOnCheckedChangeListener { _, checked ->
            if (updatingReminderSwitch) return@setOnCheckedChangeListener
            if (checked) {
                enableReminder()
            } else {
                ReminderScheduler.setEnabled(this, false)
            }
        }
        // 点击整行或右侧箭头展开 / 收起提醒时间
        findViewById<View>(R.id.rowReminder).setOnClickListener { toggleReminderDetail() }
        btnReminderExpand.setOnClickListener { toggleReminderDetail() }
        findViewById<View>(R.id.btnReminderTime).setOnClickListener {
            showReminderTimePicker()
        }
        findViewById<View>(R.id.btnNotificationSettings).setOnClickListener {
            openNotificationSettings()
        }
    }

    /** 由代码同步开关状态，避免再次触发开关监听 */
    private fun updateReminderSwitch(enabled: Boolean) {
        updatingReminderSwitch = true
        switchReminder.isChecked = enabled
        updatingReminderSwitch = false
    }

    /** 打开提醒：Android 13+ 先申请通知权限，已授权则直接开启 */
    private fun enableReminder() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            ReminderScheduler.setEnabled(this, true)
            requestExactAlarmPermission()
        }
    }

    /** Android 12+ 未授予精确闹钟权限时，非精确提醒会被系统推迟，引导用户去开启 */
    private fun requestExactAlarmPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ReminderScheduler.canScheduleExact(this)
        ) {
            return
        }
        // 无标题弹窗，说明文字使用标题字号
        val message = TextView(this).apply {
            text = getString(R.string.reminder_exact_alarm_message)
            textSize = 18f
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
        MaterialAlertDialogBuilder(this)
            .setView(container)
            .setNegativeButton(R.string.reminder_exact_alarm_later, null)
            .setPositiveButton(R.string.reminder_exact_alarm_go) { _, _ ->
                openExactAlarmSettings()
            }
            .show()
    }

    /** 打开系统的「闹钟和提醒」权限页；部分系统没有该页面时退回应用详情 */
    private fun openExactAlarmSettings() {
        val packageUri = Uri.parse("package:$packageName")
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri))
        } catch (e: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri))
            } catch (ignored: Exception) {
            }
        }
    }

    /** 跳转系统通知设置中的应用通知页，可调整锁屏、悬浮、声音等 */
    private fun openNotificationSettings() {
        val packageUri = Uri.parse("package:$packageName")
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                )
            } else {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri))
            }
        } catch (e: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri))
            } catch (ignored: Exception) {
            }
        }
    }

    /** 展开 / 收起提醒时间设置，箭头同步旋转 */
    private fun toggleReminderDetail() {
        val expand = !reminderDetail.isVisible
        TransitionManager.beginDelayedTransition(
            drawerMenu as ViewGroup,
            AutoTransition().setDuration(REMINDER_DETAIL_ANIM_DURATION)
        )
        reminderDetail.isVisible = expand
        btnReminderExpand.animate()
            .rotation(if (expand) 180f else 0f)
            .setDuration(REMINDER_DETAIL_ANIM_DURATION)
            .start()
    }

    private fun updateReminderTimeText() {
        tvReminderTime.text = getString(
            R.string.menu_notify_time_value,
            ReminderScheduler.getHour(this),
            ReminderScheduler.getMinute(this)
        )
    }

    /** 上下滑动滚轮选择每日提醒时间：小时 00–23、分钟 00–59 循环 */
    private fun showReminderTimePicker() {
        TimeWheelPickerDialog.show(
            this,
            ReminderScheduler.getHour(this),
            ReminderScheduler.getMinute(this)
        ) { hour, minute ->
            ReminderScheduler.setTime(this, hour, minute)
            updateReminderTimeText()
        }
    }

    private fun resetSwipe() {
        swipeConsuming = false
        swipeMode = SWIPE_NONE
        swipeGesture.cancel()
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

    /** 在屏幕底部弹出短暂消息；host 为空或已脱离窗口时使用 Activity 内容根布局 */
    private fun showBottomMessage(message: String, host: ViewGroup? = null) {
        val container = host?.takeIf { it.isAttachedToWindow }
            ?: findViewById<ViewGroup>(android.R.id.content)
            ?: return
        // 同一容器内的旧提示先移除，避免多条消息叠加
        container.findViewWithTag<View>(BOTTOM_MESSAGE_TAG)?.let { container.removeView(it) }
        val bar = TextView(this).apply {
            tag = BOTTOM_MESSAGE_TAG
            text = message
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(12), dp(20), dp(12))
            background = capsuleDrawable(Color.argb(230, 32, 32, 32))
            setTextColor(Color.WHITE)
            alpha = 0f
            translationY = dp(12).toFloat()
            isClickable = false
            isFocusable = false
        }
        val params = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        )
        params.bottomMargin = dp(64)
        container.addView(bar, params)
        bar.animate().alpha(1f).translationY(0f).setDuration(180L).start()
        bar.postDelayed({
            bar.animate().alpha(0f).translationY(dp(12).toFloat()).setDuration(200L)
                .withEndAction { (bar.parent as? ViewGroup)?.removeView(bar) }
                .start()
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
                    events.add(
                        CalendarEvent(
                            item.optLong("id", i.toLong()),
                            text,
                            item.optInt("color", -1)
                        )
                    )
                }
            }
            // 旧数据没有颜色：按创建时间顺序补齐最小的空闲颜色槽位，保证颜色固定
            events.sortBy { it.id }
            val used = events.map { it.colorIndex }
                .filter { it in EVENT_COLORS.indices }
                .toMutableSet()
            events.forEachIndexed { index, event ->
                if (event.colorIndex !in EVENT_COLORS.indices) {
                    var slot = 0
                    while (used.contains(slot)) slot++
                    val assigned = slot % EVENT_COLORS.size
                    used.add(assigned)
                    events[index] = event.copy(colorIndex = assigned)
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
                    put("color", event.colorIndex)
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
        // 新记录会让日期周围出现对应事件色点
        renderMonth()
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

    /** 读取选中日期各事件的照片路径：事件 id -> 照片列表 */
    private fun loadPhotos(): Map<Long, List<String>> {
        val raw = eventPrefs.getString(photosKey(), null) ?: return emptyMap()
        return try {
            val json = JSONObject(raw)
            json.keys().asSequence().mapNotNull { key ->
                val id = key.toLongOrNull() ?: return@mapNotNull null
                val array = json.optJSONArray(key) ?: return@mapNotNull null
                val paths = (0 until array.length()).mapNotNull { array.optString(it) }
                    .filter { it.isNotEmpty() }
                if (paths.isEmpty()) null else id to paths
            }.toMap()
        } catch (e: JSONException) {
            emptyMap()
        }
    }

    private fun savePhotos(photos: Map<Long, List<String>>) {
        val editor = eventPrefs.edit()
        if (photos.isEmpty()) {
            editor.remove(photosKey())
        } else {
            val json = JSONObject()
            photos.forEach { (id, paths) ->
                json.put(id.toString(), JSONArray(paths))
            }
            editor.putString(photosKey(), json.toString())
        }
        editor.apply()
    }

    /** 当天照片存储键：photos_yyyy-MM-dd */
    private fun photosKey(): String = "photos_" + dateKeyOf(selectedYear, selectedMonth, selectedDay)

    /** 把选中的多张照片复制到应用内部存储并关联到当天记录（总数不超过四张） */
    private fun addPhotosToRecord(eventId: Long, uris: List<Uri>) {
        val photos = loadPhotos().toMutableMap()
        val current = photos[eventId].orEmpty().toMutableList()
        val remaining = MAX_PHOTOS_PER_RECORD - current.size
        if (remaining <= 0) {
            showInfoBar(getString(R.string.calendar_photo_limit))
            return
        }
        val dir = File(filesDir, PHOTO_DIR)
        if (!dir.exists() && !dir.mkdirs()) return
        var added = 0
        uris.take(remaining).forEachIndexed { index, uri ->
            val target = File(
                dir,
                "${dateKeyOf(selectedYear, selectedMonth, selectedDay)}_${eventId}_" +
                    "${System.currentTimeMillis()}_$index.jpg"
            )
            try {
                contentResolver.openInputStream(uri)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                } ?: return@forEachIndexed
            } catch (e: Exception) {
                target.delete()
                return@forEachIndexed
            }
            current.add(target.absolutePath)
            added++
        }
        if (added > 0) {
            photos[eventId] = current
            savePhotos(photos)
            refreshDayEvents()
        }
        // 选择的照片超过剩余可添加数量时提示
        if (uris.size > remaining) showInfoBar(getString(R.string.calendar_photo_limit))
    }

    /** 解码缩略图并按 EXIF 方向转正，避免照片显示为横躺状态 */
    private fun decodeThumbnail(path: String, targetPx: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            while (bounds.outWidth / sample > targetPx * 2 ||
                bounds.outHeight / sample > targetPx * 2
            ) {
                sample *= 2
            }
            val bitmap = BitmapFactory.decodeFile(
                path,
                BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: return null
            rotateByExif(bitmap, path)
        } catch (e: Exception) {
            null
        }
    }

    /** 按 EXIF 方向信息旋转缩略图 */
    @Suppress("DEPRECATION")
    private fun rotateByExif(bitmap: Bitmap, path: String): Bitmap {
        val orientation = try {
            ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } catch (e: Exception) {
            return bitmap
        }
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bitmap
        }
        val matrix = Matrix().apply { postRotate(degrees) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    /** 生成记录项右侧的照片缩略图（带圆角）：点击放大查看，长按进入照片编辑模式 */
    private fun createPhotoThumb(
        eventId: Long,
        path: String,
        photos: List<String>,
        photoIndex: Int,
        editable: Boolean
    ): View {
        val size = dp(40)
        val placeholderColor =
            MaterialColors.getColor(rvEvents, MaterialR.attr.colorSurfaceVariant)
        val container = FrameLayout(this).apply {
            // 照片之间留出间距，避免叉号贴到下一张照片
            layoutParams = LinearLayout.LayoutParams(size, size).apply { marginStart = dp(12) }
            // 叉号会越过缩略图边界，需允许绘制到边界外
            clipChildren = false
        }
        val image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(6).toFloat()
                setColor(placeholderColor)
            }
            clipToOutline = true
            decodeThumbnail(path, size)?.let { setImageBitmap(it) }
            // 点击照片不再冒泡到记录项：编辑模式下退出，平时放大查看
            setOnClickListener {
                if (editable) exitPhotoEditMode() else showPhotoViewer(photos, photoIndex)
            }
            setOnLongClickListener {
                if (!editable) enterPhotoEditMode(eventId)
                true
            }
        }
        container.addView(
            image,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        if (editable) {
            // 编辑模式：右上角红色圆圈叉号，点击后确认删除该照片
            val badgeSize = dp(16)
            val badge = FrameLayout(this).apply {
                background = circleDrawable(
                    ContextCompat.getColor(this@MainActivity, R.color.event_action_delete)
                )
                contentDescription = getString(R.string.calendar_delete)
                // 叉号大半位于照片外，点击事件在 dispatchTouchEvent 中按坐标处理
                tag = eventId to path
            }
            val cross = TextView(this).apply {
                text = "×"
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
            }
            // 红圈位置不动，仅把叉号字形在圈内略微上移，视觉更居中
            badge.addView(
                cross,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                ).apply { topMargin = -dp(2) }
            )
            container.addView(
                badge,
                FrameLayout.LayoutParams(badgeSize, badgeSize, Gravity.TOP or Gravity.END).apply {
                    // 红圈中心落在缩略图右上角圆角附近（一半在照片外）
                    topMargin = -badgeSize / 2
                    marginEnd = -badgeSize / 2
                }
            )
            photoDeleteBadges.add(badge)
        }
        return container
    }

    /** 进入照片编辑模式：该条记录的照片显示删除标记 */
    private fun enterPhotoEditMode(eventId: Long) {
        if (photoEditEventId == eventId) return
        photoEditEventId = eventId
        refreshDayEvents()
    }

    /** 退出照片编辑模式 */
    private fun exitPhotoEditMode() {
        if (photoEditEventId == null) return
        photoEditEventId = null
        photoDeleteBadges.clear()
        // 事件分发中不宜立即重建列表，放到下一帧执行
        rvEvents.post { eventAdapter.notifyDataSetChanged() }
    }

    /** 全屏查看照片：左右滑动切换，长按底部弹出「保存图片 / 取消」，未长按时点击关闭 */
    private fun showPhotoViewer(paths: List<String>, startIndex: Int) {
        if (paths.isEmpty()) return
        val dialog = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        var index = startIndex.coerceIn(paths.indices)
        val pageWidth = resources.displayMetrics.widthPixels.coerceAtLeast(1).toFloat()

        // 三个图片层：当前照片与左右相邻照片，拖动时一起平移
        val currentImage = createViewerImage()
        val prevImage = createViewerImage()
        val nextImage = createViewerImage()
        currentImage.setImageBitmap(decodeThumbnail(paths[index], VIEWER_MAX_PX))
        prevImage.visibility = View.GONE
        nextImage.visibility = View.GONE
        listOf(prevImage, nextImage, currentImage).forEach { image ->
            root.addView(
                image,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }

        // 底部操作条：长按照片后弹出
        val actionBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            alpha = 0f
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = capsuleDrawable(Color.argb(230, 32, 32, 32))
        }
        val btnSave = TextView(this).apply {
            text = getString(R.string.photo_viewer_save)
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Color.BLACK)
            setPadding(dp(28), dp(10), dp(28), dp(10))
            background = capsuleDrawable(Color.WHITE)
            isClickable = true
        }
        val btnCancel = TextView(this).apply {
            text = getString(R.string.calendar_cancel)
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(dp(28), dp(10), dp(28), dp(10))
            background = capsuleDrawable(Color.argb(64, 255, 255, 255))
            isClickable = true
        }
        actionBar.addView(
            btnSave,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(12) }
        )
        actionBar.addView(
            btnCancel,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        root.addView(
            actionBar,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply { bottomMargin = dp(40) }
        )

        val swipe = HorizontalSwipeGesture(this)
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var dragging = false
        var usedLongPress = false
        var longPressRunnable: Runnable? = null

        fun showActionBar() {
            if (actionBar.visibility == View.VISIBLE) return
            actionBar.visibility = View.VISIBLE
            actionBar.translationY = dp(16).toFloat()
            actionBar.animate().alpha(1f).translationY(0f).setDuration(150L).start()
        }

        fun hideActionBar() {
            if (actionBar.visibility != View.VISIBLE) return
            actionBar.animate().alpha(0f).translationY(dp(16).toFloat()).setDuration(120L)
                .withEndAction { actionBar.visibility = View.GONE }
                .start()
        }

        /** 拖动开始前加载左右相邻照片，避免每次点击都解码大图 */
        fun prepareNeighbors() {
            if (index > 0) {
                prevImage.setImageBitmap(decodeThumbnail(paths[index - 1], VIEWER_MAX_PX))
                prevImage.visibility = View.VISIBLE
            } else {
                prevImage.visibility = View.GONE
            }
            if (index < paths.lastIndex) {
                nextImage.setImageBitmap(decodeThumbnail(paths[index + 1], VIEWER_MAX_PX))
                nextImage.visibility = View.VISIBLE
            } else {
                nextImage.visibility = View.GONE
            }
            prevImage.translationX = -pageWidth
            nextImage.translationX = pageWidth
            currentImage.translationX = 0f
        }

        /** 一次拖动结束，复位三层照片的位置 */
        fun resetDrag() {
            dragging = false
            currentImage.translationX = 0f
            prevImage.translationX = -pageWidth
            nextImage.translationX = pageWidth
            prevImage.visibility = View.GONE
            nextImage.visibility = View.GONE
        }

        /** 根据松手方向结算：切换到相邻照片或回到原位置 */
        fun settleDrag(ev: MotionEvent) {
            val direction = swipe.settle(ev, pageWidth)
            val targetIndex = when {
                direction < 0 && index < paths.lastIndex -> index + 1
                direction > 0 && index > 0 -> index - 1
                else -> index
            }
            val duration = HorizontalSwipeGesture.ANIM_DURATION
            if (targetIndex == index) {
                // 已到边界或位移不足：回到当前照片
                currentImage.animate().translationX(0f).setDuration(duration)
                    .withEndAction { resetDrag() }
                    .start()
                prevImage.animate().translationX(-pageWidth).setDuration(duration).start()
                nextImage.animate().translationX(pageWidth).setDuration(duration).start()
                return
            }
            // 当前照片滑出，相邻照片滑入，动画结束后替换当前图片
            val targetOffset = if (targetIndex > index) -pageWidth else pageWidth
            currentImage.animate().translationX(targetOffset).setDuration(duration)
                .withEndAction {
                    index = targetIndex
                    currentImage.setImageBitmap(decodeThumbnail(paths[index], VIEWER_MAX_PX))
                    resetDrag()
                }
                .start()
            prevImage.animate().translationX(targetOffset - pageWidth).setDuration(duration).start()
            nextImage.animate().translationX(targetOffset + pageWidth).setDuration(duration).start()
        }

        btnSave.setOnClickListener {
            hideActionBar()
            savePhotoToGallery(paths[index], root)
        }
        btnCancel.setOnClickListener { hideActionBar() }

        root.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    currentImage.animate().cancel()
                    prevImage.animate().cancel()
                    nextImage.animate().cancel()
                    downX = ev.rawX
                    downY = ev.rawY
                    usedLongPress = false
                    dragging = false
                    currentImage.translationX = 0f
                    prevImage.visibility = View.GONE
                    nextImage.visibility = View.GONE
                    swipe.onDown(ev)
                    val runnable = Runnable {
                        usedLongPress = true
                        showActionBar()
                    }
                    longPressRunnable = runnable
                    root.postDelayed(runnable, ViewConfiguration.getLongPressTimeout().toLong())
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    // 手指移动超过阈值后取消长按
                    if (longPressRunnable != null &&
                        (abs(ev.rawX - downX) > touchSlop || abs(ev.rawY - downY) > touchSlop)
                    ) {
                        longPressRunnable?.let { root.removeCallbacks(it) }
                        longPressRunnable = null
                    }
                    if (!dragging && swipe.shouldStart(ev)) {
                        hideActionBar()
                        dragging = true
                        prepareNeighbors()
                    }
                    if (dragging) {
                        val travel = swipe.onMove(ev)
                        currentImage.translationX = travel
                        prevImage.translationX = travel - pageWidth
                        nextImage.translationX = travel + pageWidth
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    longPressRunnable?.let { root.removeCallbacks(it) }
                    longPressRunnable = null
                    if (dragging) {
                        settleDrag(ev)
                    } else if (!usedLongPress) {
                        // 普通点击：有操作条时先收起，否则关闭查看器
                        if (actionBar.visibility == View.VISIBLE) hideActionBar() else dialog.dismiss()
                    }
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    longPressRunnable?.let { root.removeCallbacks(it) }
                    longPressRunnable = null
                    if (dragging) {
                        swipe.cancel()
                        resetDrag()
                    }
                    true
                }

                else -> true
            }
        }

        dialog.setContentView(root)
        dialog.show()
    }

    /** 查看器中的单张图片层 */
    private fun createViewerImage() = ImageView(this).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        setBackgroundColor(Color.BLACK)
    }

    /** 保存照片到系统相册；Android 10 以下先申请写外部存储权限 */
    private fun savePhotoToGallery(path: String, host: ViewGroup?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingSavePhotoPath = path
            pendingSavePhotoHost = host
            savePhotoPermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        doSavePhotoToGallery(path, host)
    }

    /** 通过 MediaStore 把照片写入相册（后台线程执行），完成后在 host 底部弹出提示 */
    private fun doSavePhotoToGallery(path: String, host: ViewGroup?) {
        Thread {
            val saved = try {
                val values = ContentValues().apply {
                    put(
                        MediaStore.Images.Media.DISPLAY_NAME,
                        "event_${System.currentTimeMillis()}.jpg"
                    )
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/事件记忆簿")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                }
                val uri = contentResolver.insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    values
                )
                if (uri == null) {
                    false
                } else {
                    contentResolver.openOutputStream(uri)?.use { output ->
                        File(path).inputStream().use { input -> input.copyTo(output) }
                    } ?: throw IllegalStateException("无法写入相册")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        values.clear()
                        values.put(MediaStore.Images.Media.IS_PENDING, 0)
                        contentResolver.update(uri, values, null, null)
                    }
                    true
                }
            } catch (e: Exception) {
                false
            }
            runOnUiThread {
                showBottomMessage(
                    getString(
                        if (saved) R.string.photo_save_success else R.string.photo_save_failed
                    ),
                    host
                )
            }
        }.start()
    }

    /** 照片编辑模式下点击叉号，确认删除该照片 */
    private fun showPhotoDeleteDialog(eventId: Long, path: String) {
        MaterialAlertDialogBuilder(this)
            .setMessage(R.string.calendar_photo_delete_confirm)
            .setNegativeButton(R.string.calendar_cancel, null)
            .setPositiveButton(R.string.calendar_delete) { _, _ ->
                val photos = loadPhotos().toMutableMap()
                val paths = photos[eventId]?.toMutableList() ?: return@setPositiveButton
                if (paths.remove(path)) {
                    File(path).delete()
                    if (paths.isEmpty()) {
                        photos.remove(eventId)
                        // 照片删空后自动退出编辑模式
                        if (photoEditEventId == eventId) photoEditEventId = null
                    } else {
                        photos[eventId] = paths
                    }
                    savePhotos(photos)
                    refreshDayEvents()
                }
            }
            .show()
    }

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
        dayPhotos.clear()
        dayPhotos.putAll(loadPhotos())
        photoDeleteBadges.clear()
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
            // 新事件占用最小的空闲颜色槽位，保证前 12 个事件颜色互不相同
            val used = events.map { it.colorIndex }
                .filter { it in EVENT_COLORS.indices }
                .toSet()
            var slot = 0
            while (used.contains(slot)) slot++
            events.add(
                CalendarEvent(
                    System.currentTimeMillis(),
                    text,
                    slot % EVENT_COLORS.size
                )
            )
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
            // 记录项左侧色条使用事件固定颜色
            holder.colorBar.setBackgroundColor(eventColor(item.event))
            val note = dayNotes[item.event.id].orEmpty()
            holder.tvNote.isVisible = note.isNotEmpty()
            holder.tvNote.text = note
            // 文字右侧显示当天记录的照片（最多四张）
            val photos = dayPhotos[item.event.id].orEmpty()
            holder.photoContainer.isVisible = photos.isNotEmpty()
            holder.photoContainer.removeAllViews()
            photos.take(MAX_PHOTOS_PER_RECORD).forEachIndexed { photoIndex, path ->
                holder.photoContainer.addView(
                    createPhotoThumb(
                        item.event.id,
                        path,
                        photos,
                        photoIndex,
                        photoEditEventId == item.event.id
                    )
                )
            }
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
            holder.btnAddPhoto.setOnClickListener {
                holder.swipeRow.close()
                if (dayPhotos[item.event.id].orEmpty().size >= MAX_PHOTOS_PER_RECORD) {
                    // 每条记录最多四张照片
                    showInfoBar(getString(R.string.calendar_photo_limit))
                } else {
                    pendingPhotoEventId = item.event.id
                    pickPhotosLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                }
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
        // 删除记录时一并删除其照片与本地图片文件
        val photos = loadPhotos().toMutableMap()
        photos.remove(event.id)?.forEach { path -> File(path).delete() }
        savePhotos(photos)
        refreshDayEvents()
        // 删除记录后同步移除日期周围的色点
        renderMonth()
        if (highlightedEventId == event.id) {
            highlightedDates.clear()
            highlightedDates.addAll(loadEventDates(event.id))
            renderMonth()
        }
    }

    private class EventHolder(view: View) : RecyclerView.ViewHolder(view) {
        val swipeRow: SwipeRevealLayout = view.findViewById(R.id.swipeRow)
        val colorBar: View = view.findViewById(R.id.eventColorBar)
        val textView: TextView = view.findViewById(R.id.tvEventText)
        val tvNote: TextView = view.findViewById(R.id.tvNote)
        val photoContainer: LinearLayout = view.findViewById(R.id.photoContainer)
        val btnAddPhoto: TextView = view.findViewById(R.id.btnAddPhoto)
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

    /** 导出入口：直接打包并调起系统分享面板 */
    private fun exportBackup() {
        val hasData = eventPrefs.all.keys.any {
            it == BackupManager.KEY_EVENTS || it.startsWith("record_") ||
                it.startsWith("note_") || it.startsWith("photos_")
        }
        if (!hasData) {
            showInfoBar(getString(R.string.backup_export_empty))
            return
        }
        startExport()
    }

    /** 在后台打包，完成后直接分享 */
    private fun startExport() {
        val dialog = showProgressDialog(getString(R.string.backup_exporting))
        Thread {
            val file = try {
                BackupManager.createBackup(this)
            } catch (e: Exception) {
                null
            }
            runOnUiThread {
                dialog.dismiss()
                if (file == null) {
                    showInfoBar(getString(R.string.backup_export_failed))
                } else {
                    shareBackup(file)
                }
            }
        }.start()
    }

    /** 分享缓存中的备份包，由系统面板列出微信 / QQ / 邮件等应用 */
    private fun shareBackup(file: File) {
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, getString(R.string.backup_share_chooser)))
        } catch (e: Exception) {
            showInfoBar(getString(R.string.backup_export_failed))
        }
    }

    /** 导入入口：本地文件 / 从微信或QQ导入 */
    private fun showImportDialog() {
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.backup_import_title)
            .setItems(
                arrayOf(
                    getString(R.string.backup_import_local),
                    getString(R.string.backup_import_external)
                )
            ) { _, which ->
                when (which) {
                    0 -> launchImportPicker()
                    1 -> showExternalImportGuide()
                }
            }
            .setNegativeButton(R.string.calendar_cancel, null)
            .show()
        // 选项左侧再缩进 16dp，不与标题左对齐
        dialog.window?.findViewById<View>(androidx.appcompat.R.id.select_dialog_listview)?.let {
            it.setPadding(it.paddingLeft + dp(20), it.paddingTop, it.paddingRight, it.paddingBottom)
        }
    }

    /** 本地文件：系统文件选择器（本机由自带文件管理响应） */
    private fun launchImportPicker() {
        openBackupLauncher.launch(
            arrayOf(
                "application/zip",
                "application/octet-stream",
                "application/x-zip-compressed"
            )
        )
    }

    /** 微信/QQ 从聊天中打开备份文件，由本应用接收后导入 */
    private fun showExternalImportGuide() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.backup_import_guide_title)
            .setMessage(R.string.backup_import_external_guide)
            .setPositiveButton(R.string.backup_import_guide_ok, null)
            .show()
    }

    /** 把选中的备份复制到缓存后解析，成功再询问是否合并 */
    private fun prepareImport(uri: Uri) {
        val dialog = showProgressDialog(getString(R.string.backup_reading))
        Thread {
            var copied: File? = null
            var backup: BackupManager.BackupData? = null
            try {
                val importDir = File(cacheDir, "import")
                if (!importDir.exists()) importDir.mkdirs()
                importDir.listFiles()?.forEach { it.delete() }
                val target = File(importDir, "import.zip")
                contentResolver.openInputStream(uri)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                    copied = target
                }
                if (copied != null) {
                    backup = BackupManager.readBackup(target)
                }
            } catch (e: Exception) {
                backup = null
            }
            val file = copied
            val data = backup
            runOnUiThread {
                dialog.dismiss()
                if (file == null || data == null) {
                    showInfoBar(getString(R.string.backup_import_invalid))
                } else {
                    confirmImport(file, data)
                }
            }
        }.start()
    }

    private fun confirmImport(file: File, data: BackupManager.BackupData) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.backup_import_confirm_title)
            .setMessage(
                getString(
                    R.string.backup_import_confirm_message,
                    data.events.size,
                    data.recordDays,
                    data.photoCount
                )
            )
            .setNegativeButton(R.string.calendar_cancel) { _, _ -> file.delete() }
            .setPositiveButton(R.string.backup_import_confirm) { _, _ -> applyImport(file, data) }
            .setOnCancelListener { file.delete() }
            .show()
    }

    private fun applyImport(file: File, data: BackupManager.BackupData) {
        val dialog = showProgressDialog(getString(R.string.backup_importing))
        Thread {
            val stats = try {
                BackupManager.applyBackup(this, file, data)
            } catch (e: Exception) {
                null
            }
            runOnUiThread {
                dialog.dismiss()
                file.delete()
                if (stats == null) {
                    showInfoBar(getString(R.string.backup_import_failed))
                    return@runOnUiThread
                }
                photoEditEventId = null
                expandedEventId = null
                highlightedEventId = null
                highlightedDates.clear()
                EventsWidgetProvider.refreshAll(this)
                refreshEvents()
                showInfoBar(
                    getString(
                        R.string.backup_import_success,
                        stats.addedEvents,
                        stats.mergedEvents,
                        stats.photoCount
                    )
                )
            }
        }.start()
    }

    private fun showProgressDialog(message: String): AlertDialog {
        return MaterialAlertDialogBuilder(this)
            .setMessage(message)
            .setCancelable(false)
            .show()
    }

    /** 处理从微信 / QQ 等「用其他应用打开」传入的备份文件 */
    @Suppress("DEPRECATION")
    private fun handleBackupIntent(intent: Intent?) {
        if (intent == null) return
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> intent.getParcelableExtra(Intent.EXTRA_STREAM)
            else -> null
        }
        if (uri != null) {
            // 清除已处理的意图数据，避免旋转或从最近任务恢复时重复导入
            intent.data = null
            intent.removeExtra(Intent.EXTRA_STREAM)
            prepareImport(uri)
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

    /**
     * 事件色点背景：roundness 0 为圆形，1 为水滴形（尖角朝上），中间值线性过渡。
     * 水滴由顶部尖点和一条与圆部相切的圆弧构成，整体保持在 View 边界内。
     */
    private fun dotDrawable(color: Int, roundness: Float): Drawable {
        val t = roundness.coerceIn(0f, 1f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val path = Path()
        return object : Drawable() {
            override fun draw(canvas: Canvas) {
                val w = bounds.width().toFloat()
                val h = bounds.height().toFloat()
                if (w <= 0f || h <= 0f) return
                if (t <= 0f) {
                    canvas.drawCircle(w / 2f, h / 2f, w / 2f, paint)
                    return
                }
                // 圆部半径随水滴程度略微收小，底部始终贴合 View 底边
                val r = (w / 2f) * (1f - 0.2f * t)
                val cx = w / 2f
                val cy = h - r
                if (cy <= r) {
                    canvas.drawCircle(cx, h / 2f, w / 2f, paint)
                    return
                }
                // 从顶部尖点向圆部作切线，切点上方到尖点用直线，底部用圆弧连接
                val alpha = asin((r / cy).toDouble())
                val tangentX = (r * cos(alpha)).toFloat()
                val tangentY = (r * sin(alpha)).toFloat()
                path.reset()
                path.moveTo(cx, 0f)
                path.lineTo(cx + tangentX, cy - tangentY)
                path.arcTo(
                    cx - r, cy - r, cx + r, cy + r,
                    -Math.toDegrees(alpha).toFloat(),
                    (180.0 + Math.toDegrees(2.0 * alpha)).toFloat(),
                    false
                )
                path.lineTo(cx, 0f)
                path.close()
                canvas.drawPath(path, paint)
            }

            override fun setAlpha(alpha: Int) {
                paint.alpha = alpha
            }

            override fun setColorFilter(colorFilter: ColorFilter?) {
                paint.colorFilter = colorFilter
            }

            override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        }
    }

    /** 胶囊形背景：圆角半径足够大时自动收为半圆端 */
    private fun capsuleDrawable(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 1000f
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

        /** 水平滑动手势作用区域：无 / 日历 / 抽屉 */
        private const val SWIPE_NONE = 0
        private const val SWIPE_CALENDAR = 1
        private const val SWIPE_DRAWER = 2

        /** 左侧抽屉菜单宽度（dp），与 activity_main.xml 保持一致 */
        private const val DRAWER_MENU_WIDTH_DP = 280

        /** 抽屉展开时覆盖在内容上的遮罩最大透明度 */
        private const val DRAWER_SCRIM_ALPHA = 0.6f

        /** 抽屉中提醒时间区域展开 / 收起与箭头旋转时长 */
        private const val REMINDER_DETAIL_ANIM_DURATION = 200L

        /** 日期周围事件色点圆环的半径（dp），色点外缘需保持在选中日期圆圈内 */
        private const val DOT_RING_RADIUS_DP = 16

        /** 色点形状圆度：0f 为圆形，1f 为水滴形，中间值线性过渡 */
        private const val DOT_SHAPE_ROUNDNESS = 0.85f

        /** 查看照片时的最大解码边长（px） */
        private const val VIEWER_MAX_PX = 1600

        /** 事件固定配色（12 种）：色相间隔 30°，相邻槽位在明度/饱和度上分层，避免过亮与颜色相近 */
        private val EVENT_COLORS = IntArray(12) { index ->
            val hue = index * 30f
            val isLight = index % 2 == 0
            // 浅灰调（低饱和）与中饱和两档交替，拉开相邻色相的视觉差异
            val lightness = if (isLight) 0.72f else 0.50f
            val saturation = if (isLight) 0.40f else 0.60f
            ColorUtils.HSLToColor(floatArrayOf(hue, saturation, lightness))
        }

        /** 事件记录项的长按响应时间（长于系统默认的 500ms） */
        private const val LONG_PRESS_TIMEOUT = 900L

        /** 底部提示条在容器中的标记，用于替换旧提示 */
        private const val BOTTOM_MESSAGE_TAG = "bottom_message"

        /** 每条事件记录最多可添加的照片数量 */
        private const val MAX_PHOTOS_PER_RECORD = 4

        /** 照片在应用内部存储中的目录名 */
        private const val PHOTO_DIR = "event_photos"

        private const val KEY_DISPLAY_YEAR = "display_year"
        private const val KEY_DISPLAY_MONTH = "display_month"
        private const val KEY_SELECTED_YEAR = "selected_year"
        private const val KEY_SELECTED_MONTH = "selected_month"
        private const val KEY_SELECTED_DAY = "selected_day"
    }
}

/** 全局事件标签：id 为创建时间戳，colorIndex 为固定配色槽位（0..11） */
private data class CalendarEvent(val id: Long, val text: String, val colorIndex: Int = -1)

/** 当天的事件记录：事件标签 + 当天累计次数 */
private data class DayEvent(val event: CalendarEvent, val count: Int)
