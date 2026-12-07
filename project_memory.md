# 项目记忆：记事簿

## 背景

- 这是一个 Android 原生应用项目，使用 Kotlin 开发，构建脚本采用 Gradle Kotlin DSL（`build.gradle.kts`）。
- 工程由 Android Studio 空模板生成。
- 项目根目录：`d:\Android\Project\记事簿`。
- 项目名称（`settings.gradle.kts` 的 `rootProject.name`）与应用名称（`app_name`）均为「记事簿」。
- 包名 / namespace / applicationId 均为 `com.example.jishibu`（对应应用名「事件记忆簿」，`app_name` 字符串）。
- 应用图标：黑色记事本线稿（原根目录 `notepad_47704.png`），已移入 `res/drawable-nodpi/ic_app_icon.png` 作为自适应图标前景（白色背景，图形缩至 62% 置于安全区）；传统图标为 `mipmap-*` 下的 `ic_launcher.png`（白底圆角）与 `ic_launcher_round.png`（白底圆形），图形占 70% / 64%；原模板的绿色机器人矢量图标资源已删除。
- 技术栈：传统 View 体系 + XML 布局（未使用 Jetpack Compose）；依赖 AndroidX Core KTX、AppCompat、Activity KTX、ConstraintLayout、RecyclerView `1.4.0`、Material Components（Material 3）。
- 构建配置：AGP `9.5.3`，版本目录 `gradle/libs.versions.toml`；compileSdk / targetSdk 为 `37`，minSdk 为 `24`；Java / Kotlin 兼容性为 Java 11。

## 功能实现

### 日历界面
- 入口为 `MainActivity` + `activity_main.xml`，仿安卓原生日历月视图：头部（月份标题、上月/下月箭头、今天按钮）+ 星期标题行 + 7 列 `GridLayout` 日期网格。
- `MainActivity.renderMonth()` 按月动态生成日期格（行数按实际周数计算）；`setupWeekdayRow()` 生成「日一二三四五六」；`changeMonth()` / `selectDate()` 处理翻月与选中。
- 交互：箭头切换月份；点击日期选中（今天且选中时为主色实心圆，选中其他日期时为浅主色圆，今天未被选中时仅数字变主色、不填充背景）；日期数字固定在 40dp 容器内以保证正圆；点击相邻月份日期会自动切换到该月；「今天」按钮回到当前月并选中今天。
- 点击月份标题（带下拉箭头）弹出年月快速选择底部面板：左侧年份列表（`RecyclerView`，1900–2100，选中项浅主色圆角高亮并自动定位当前年），右侧 12 个月网格；点击月份跳转对应年月并关闭面板。年份列表必须用 `RecyclerView` 等嵌套滚动子 View，否则在列表上下滑动会被 `BottomSheetBehavior` 抢走手势直接关闭面板。实现见 `showMonthYearPicker()` / `YearAdapter` / `buildMonthGrid()`，布局为 `dialog_month_year_picker.xml`。
- 事件采用「全局标签 + 每日记录」模型：顶部标签行展示全局事件（不随选中日期变化），标签为圆角矩形（高 42dp）、文字单行，超出可横向滑动；标签按创建时间倒序。无事件时隐藏横向滚动区，加号变为带外边距的整行圆角矩形。
- 点击标签会就地展开为固定长度（216dp）的操作条（比标签更大），四个按钮完全铺满圆角矩形（`clipToOutline` 裁切）：绿色「+1」把该事件添加到当前选中日期、蓝色「高亮」切换该事件的高亮模式、黄色「重命名」修改全局标签名、红色「删除」删除全局标签。展开/收起用 `ValueAnimator` 将宽高从标签尺寸渐变到操作条尺寸，同时渐显/渐隐按钮（200ms），不重建视图；标签保持原位置。切换事件时旧操作条平滑收缩回标签尺寸、立即还原为旧事件标签（`createChipView()`，标签 `tag` 存事件 id 以防重复），新操作条平滑展开；操作条超出可视范围时只做最小幅度滚动（`ensureActionVisible()`），不强行滚到最前。点击操作条以外的非标签区域会收起。点击蓝色「高亮」后操作条会自动收起。
- 每个事件每天只允许添加一次：已有记录时不再累加，而是在屏幕中央偏上（约 45% 屏高）显示自绘信息条「今天已经做过这件事了」（`showInfoBar()`，淡入淡出、不可点击、不影响其他操作）。点击 `+1` 后操作条会自动收起。
- 删除仅保留操作条上的红色「删除」（全局删除，确认弹窗无标题、正文使用标题字号 22sp，`showDeleteEventDialog()`）。列表项长按与左滑相互独立：长按在 `setupLongPress()` 中单独实现，通过 `OnTouchListener` + `postDelayed` 将响应时间延长为 900ms（`LONG_PRESS_TIMEOUT`，替代系统默认 500ms），触发时清除按住状态（`isPressed = false`）并用 `EventHolder.suppressClick` 屏蔽随后松手产生的点击。
- 无事件时加号按钮铺满整行并使用 `bg_add_full.xml`（24dp 大圆角胶囊），有事件时为 48dp 圆形按钮。
- +1 添加记录时，下方列表对应行带淡入 + 上移动画出现（`pendingAnimatedEventId` 标记，在 `EventAdapter.onBindViewHolder` 中执行）。
- 添加与重命名禁止重名（弹窗内 `EditText.error` 提示，不关闭弹窗）；名称为空同样拦截。重命名时用事件 id 排除自身。
- 下方 `rvEvents` 展示当前选中日期的记录（每个事件最多一条，不再显示 ×N），按标签创建时间倒序（最新创建的标签在最上方）；无记录时显示「当天暂无事件记录」。列表项纵向内边距 16dp、最小高度 56dp，每条记录底部有 1dp 单线分隔（`?attr/colorOutlineVariant`）。
- 记录项支持左滑菜单（behind motion）：`item_event.xml` 根布局为自定义 `SwipeRevealLayout`（`SwipeRevealLayout.kt`，继承 `FrameLayout`），背后是 144dp 宽菜单（`swipeMenu`：灰色「备注」+ 红色「删除」），前台 `swipeContent` 左滑露出菜单；前台背景 `bg_event_content.xml` 不透明（遮住菜单）并带水波纹。
- 左滑由 `SwipeRevealLayout.onInterceptTouchEvent()` 在横向位移超过 touchSlop 且横向占优时接管手势（子 View 收到 CANCEL，避免误触发点击），并调用 `requestDisallowInterceptTouchEvent(true)` 防止 `RecyclerView` 中途抢走手势；`onTouchEvent()` 中跟随手指平移内容层（以按下时的实际 `translationX` 为基准，从任意展开程度都跟手），松手用 `VelocityTracker` 判定：速度超过 `scaledMinimumFlingVelocity` 时按方向直接展开/收起，否则按相对起始位置的位移是否超过菜单宽度 40% 决定，左右完全对称。`isOpen` / `open()` / `close()` / `reset()` 管理状态；点击记录项以外区域（`dispatchTouchEvent` 按行范围判断）、列表滚动、点击记录项本身或菜单按钮都会收起菜单。
- 备注：存储键 `note_yyyy-MM-dd`，JSON 为 `{事件id: 备注}`（`loadNotes()` / `saveNotes()`）；有备注时列表项在事件名下方单行灰色显示（`tvNote`）。左滑菜单「备注」打开编辑弹窗（`showRemarkDialog()`），留空即删除备注。左滑菜单「删除」不使用弹窗确认：第一次按下后整条记录被红色 `tvConfirmDelete`「确认删除」按钮覆盖（铺满整行，`showDeleteConfirm()`），再次按下才真正删除当天记录并同步删除备注（`deleteRecord()`）；点击其他位置调用 `cancelDeleteConfirm()` 取消确认状态，确认期间禁用该行左滑。
- 事件高亮模式：点击记录列表中的事件行，或点击操作条上的蓝色「高亮」按钮，日历中所有做过该事件（`record_*` 记录包含该事件 id）的日期显示灰色圆圈（`colorSurfaceVariant`，选中日期的数字仍用主色），列表中该事件行同时显示灰色圆角背景（`bg_event_content_highlight.xml`：不透明底色 + 内缩灰色圆角块，避免露出背后左滑菜单）；再次点击该事件、点击不含该事件的日期、点击列表下方空白区域或删除该事件都会退出高亮。列表空白区域的点击通过 `rvEvents` 的 `setOnTouchListener` 实现（`findChildViewUnder()` 判断按下位置是否为空，空白按下时接管手势，避免影响列表项点击与滚动）。实现见 `toggleEventHighlight()` / `clearEventHighlight()` / `loadEventDates()` / `dateKeyOf()`，日期样式在 `renderMonth()` 中优先判断 `isHighlighted`，列表背景在 `EventAdapter.onBindViewHolder` 中设置。
- 事件持久化：`SharedPreferences`（名称 `calendar_events`）。`events` 键存全局标签 JSON 数组 `[{"id":创建时间戳,"text":...}]`；`record_yyyy-MM-dd` 键存当天记录 `{事件id: 次数}`。实现见 `refreshEvents()` / `renderEventChips()` / `createEventActions()` / `collapseEventActions()` / `updateAddButtonAppearance()` / `refreshDayEvents()` / `addRecordForSelectedDay()`，数据类为 `CalendarEvent`、`DayEvent`。
- 屏幕旋转通过 `onSaveInstanceState` 保存当前展示月份与选中日期。
- 日期计算基于 `java.util.Calendar`（minSdk 24 未启用 java.time 脱糖）。
- 颜色统一从 Material 主题属性读取（`MaterialColors.getColor` + `com.google.android.material.R.attr.*`），自动适配深色模式。
- 相关资源：`res/drawable/ic_chevron_left.xml`、`ic_chevron_right.xml`、`ic_arrow_drop_down.xml`、`ic_add.xml`、`bg_circle_accent.xml`（圆形主色背景）、`bg_add_full.xml`（整行胶囊加号背景）、`bg_chip.xml`（事件标签背景）、`bg_action_capsule.xml`（操作条背景）、`bg_action_button.xml`（操作按钮底色）、`bg_event_content.xml`（记录项内容层背景）、`bg_event_content_highlight.xml`（高亮记录项背景）；`colors.xml` 中 `event_action_add/highlight/rename/delete` 为绿/蓝/黄/红；`strings.xml` 中 `calendar_*`、`event_action_*` 字符串与 `calendar_weekdays` 数组；`res/layout/item_year.xml`（年份项）、`item_event.xml`（当天事件项）、`item_chip.xml`（事件标签）、`item_event_action.xml`（+1/高亮/重命名/删除操作条）。

### 桌面组件
- 桌面组件由 `EventsWidgetProvider` 提供，配置为 `res/xml/events_widget_info.xml`：`minWidth`/`minResizeWidth` 150dp、`minHeight`/`minResizeHeight` 110dp（对应 3 列 × 2 行；OriginOS 按 minWidth 换算列数带余量，180dp 会被算成 4 列，故用 150dp），并声明 `targetCellWidth=3` / `targetCellHeight=2` 供 Android 12+ 原生桌面使用，`resizeMode="horizontal|vertical"`，`updatePeriodMillis=1800000`（半小时刷新一次以更新「已记录」状态），适配 iQOO Neo7 SE 等 OriginOS 桌面。
- 组件布局为 `widget_events.xml`：`FrameLayout` 根布局；上方 `ListView`（`widgetList`）占满并留出底部 44dp，支持上下滑动查看全部事件；底部固定一行「＋ 添加事件」（`widgetAddEvent`），点击经 PendingIntent 打开 `MainActivity` 并携带 `EXTRA_SHOW_ADD_EVENT`，由 `onCreate` / `onNewIntent` 调用 `showAddEventDialog()`。
- 列表数据由 `EventsWidgetService`（`RemoteViewsService`，清单中声明 `BIND_REMOTEVIEWS` 权限）与 `EventsWidgetFactory` 提供：读取 `calendar_events` 的 `events` 键中全部全局事件，按创建时间倒序（与应用一致）；每行布局 `widget_event_item.xml` 高 44dp，事件名与右侧「+1」按钮宽度权重为 2:1。
- 每行「+1」通过 ListView 的 `setPendingIntentTemplate` + 每项 `setOnClickFillInIntent`（Android 12+ 模板需 `FLAG_MUTABLE`）广播 `ACTION_ADD_TODAY` 带事件 id；`EventsWidgetProvider` 把该事件记录到今天（`record_yyyy-MM-dd`，沿用每天每个事件只记一次的规则），今天已记录时按钮变为灰色「已记录」且不可点击。
- `EventsWidgetProvider.refreshAll()` 在 `saveEvents()` / `saveRecords()` 后调用以刷新桌面组件；`MainActivity.onResume()` 也会 `refreshEvents()`，以同步组件里 +1 产生的记录；无事件时通过 `setEmptyView` 显示「暂无事件，点击下方添加」。
- 组件配色单独放在 `values/colors_widget.xml` 与 `values-night/colors_widget.xml`（不使用主题属性，避免桌面进程解析问题）；相关 drawable：`bg_widget.xml`（卡片背景）、`bg_widget_add_event.xml`（底部添加按钮）、`bg_widget_add_one.xml`（+1 按钮）、`bg_widget_add_one_done.xml`（已记录按钮）。

## 构建

- 命令行构建需先设置 `JAVA_HOME` 为 Android Studio 自带 JDK（`D:\Android\Android Studio\jbr`），再执行 `.\gradlew.bat :app:assembleDebug`。

