# 项目记忆：记事簿

## 背景

- 这是一个 Android 原生应用项目，使用 Kotlin 开发，构建脚本采用 Gradle Kotlin DSL（`build.gradle.kts`）。
- 工程由 Android Studio 空模板生成。
- 项目根目录：`d:\Android\Project\记事簿`。
- 项目名称（`settings.gradle.kts` 的 `rootProject.name`）与应用名称（`app_name`）均为「记事簿」。
- 包名 / namespace / applicationId 均为 `com.example.jishibu`（对应应用名「事件记忆簿」，`app_name` 字符串）。
- 应用图标为 `res/drawable-nodpi/ic_app_icon.png` 作为自适应图标前景（白色背景，图形缩至 62% 置于安全区）。
- 技术栈：传统 View 体系 + XML 布局（未使用 Jetpack Compose）；依赖 AndroidX Core KTX、AppCompat、Activity KTX、ConstraintLayout、RecyclerView `1.4.0`、Material Components（Material 3）。
- 构建配置：AGP `9.5.3`，版本目录 `gradle/libs.versions.toml`；compileSdk / targetSdk 为 `37`，minSdk 为 `24`；Java / Kotlin 兼容性为 Java 11。

## 功能实现

### 日历界面
- 入口为 `MainActivity` + `activity_main.xml`，仿安卓原生日历月视图：头部（月份标题、上月/下月箭头、今天按钮）+ 星期标题行 + 7 列 `GridLayout` 日期网格。
- `MainActivity.renderMonth()` 按月动态生成日期格（固定 6 行 42 格，避免切换月份时高度跳动），内部拆为 `renderMonthInto(target, year, month)`，主网格 `gridDays` 与左右滑动预览页 `gridDaysPrev` / `gridDaysNext` 共用；`setupWeekdayRow()` 生成「日一二三四五六」；`changeMonth()` / `selectDate()` 处理翻月与选中。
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
- 记录项支持左滑菜单（behind motion）：`item_event.xml` 根布局为自定义 `SwipeRevealLayout`（`SwipeRevealLayout.kt`，继承 `FrameLayout`），背后是 216dp 宽菜单（`swipeMenu`：蓝灰「备注」+ 蓝色「添加照片」+ 红色「删除」，三个按钮均分），前台 `swipeContent` 左滑露出菜单；前台背景 `bg_event_content.xml` 不透明（遮住菜单）并带水波纹。记录项不使用胶囊样式。
- 左滑、日历翻月与左侧抽屉共用同一套手势实现 `HorizontalSwipeGesture.kt`：横向位移超过 touchSlop 且横向占优时接管（子 View 收到 CANCEL，避免误触发点击），拖动时以按下时的实际位移为基准 1:1 跟手（从任意中间位置开始都跟手），松手时速度超过 `scaledMinimumFlingVelocity` 按方向切换，否则按相对位移是否超过总行程 40% 判定，左右完全对称，动画时长统一 150ms。`SwipeRevealLayout` 只负责内容层平移与菜单宽度，手势判定交给该工具类；并调用 `requestDisallowInterceptTouchEvent(true)` 防止 `RecyclerView` 中途抢走手势。`isOpen` / `open()` / `close()` / `reset()` 管理状态；点击记录项以外区域（`dispatchTouchEvent` 按行范围判断）、列表滚动、点击记录项本身或菜单按钮都会收起菜单。
- 备注：存储键 `note_yyyy-MM-dd`，JSON 为 `{事件id: 备注}`（`loadNotes()` / `saveNotes()`）；有备注时列表项在事件名下方单行灰色显示（`tvNote`）。左滑菜单「备注」打开编辑弹窗（`showRemarkDialog()`），留空即删除备注。左滑菜单「删除」不使用弹窗确认：第一次按下后整条记录被红色 `tvConfirmDelete`「确认删除」按钮覆盖（铺满整行，`showDeleteConfirm()`），再次按下才真正删除当天记录并同步删除备注（`deleteRecord()`）；点击其他位置调用 `cancelDeleteConfirm()` 取消确认状态，确认期间禁用该行左滑。
- 照片：左滑菜单「添加照片」通过 `ActivityResultContracts.PickMultipleVisualMedia` 打开系统相册并支持多选（最多一次 4 张），选中后把图片复制到内部存储 `filesDir/event_photos/`，路径记录在 `photos_yyyy-MM-dd`（JSON `{事件id: [路径...]}`）；同一事件记录最多 4 张（`MAX_PHOTOS_PER_RECORD`），选超或已满时 `showInfoBar()` 提示「最多添加四张照片」。照片以 40dp 圆角缩略图显示在记录文字右侧的 `photoContainer` 中：点击 `showPhotoViewer(paths, index)` 全屏放大查看（左右滑动按同一 `HorizontalSwipeGesture` 规则切换该记录的其他照片，150ms 翻页动画，边界回弹；未长按时点击任意处关闭，不触发记录高亮）；在查看器中长按照片，底部弹出「保存图片 / 取消」操作条，保存通过 `MediaStore` 写入相册 `Pictures/事件记忆簿`（Android 10 以下先申请 `WRITE_EXTERNAL_STORAGE`，清单已声明 `maxSdkVersion=28`），成功/失败在屏幕底部弹出胶囊提示条（`showBottomMessage()`，底部 64dp、淡入上移出现，1.5s 后淡出；优先显示在查看器对话框内，查看器关闭后回落到 Activity 内容根布局）。长按照片进入照片编辑模式（`enterPhotoEditMode()`），该条记录所有照片右上角显示红色圆圈叉号（删除标记为 16dp 红色圆形 FrameLayout + 内部「×」文字，圆圈中心位于缩略图右上角圆角附近，叉号字形在圈内上移 2dp 以视觉居中；照片容器、`photoContainer` 及所在记录行均需 `clipChildren=false`，记录行还需 `clipToPadding=false`，否则区域会被行内边距裁掉）。叉号大半在照片外，点击在 `dispatchTouchEvent()` 中按叉号屏幕坐标判断：点中叉号弹出「确认删除该照片？」，点其他任意位置退出编辑模式；照片删空时自动退出编辑模式；系统返回键 / 返回手势也会优先退出照片编辑模式（`OnBackPressedCallback`，抽屉展开时先关抽屉）。照片间距 12dp、`photoContainer` 右侧留 12dp，避免右侧照片贴边。`decodeThumbnail()` 采样解码并用 `android.media.ExifInterface` 按方向转正；删除整条记录时同步删除所有照片记录与本地文件。实现见 `loadPhotos()` / `savePhotos()` / `addPhotosToRecord()` / `createPhotoThumb()` / `exitPhotoEditMode()`。
- 事件高亮模式：点击记录列表中的事件行，或点击操作条上的蓝色「高亮」按钮，日历中所有做过该事件（`record_*` 记录包含该事件 id）的日期显示灰色圆圈（`colorSurfaceVariant`，选中日期的数字仍用主色），列表中该事件行同时显示灰色圆角背景（`bg_event_content_highlight.xml`：不透明底色 + 内缩灰色圆角块，避免露出背后左滑菜单）；再次点击该事件、点击不含该事件的日期、点击列表下方空白区域或删除该事件都会退出高亮。列表空白区域的点击通过 `rvEvents` 的 `setOnTouchListener` 实现（`findChildViewUnder()` 判断按下位置是否为空，空白按下时接管手势，避免影响列表项点击与滚动）。实现见 `toggleEventHighlight()` / `clearEventHighlight()` / `loadEventDates()` / `dateKeyOf()`，日期样式在 `renderMonth()` 中优先判断 `isHighlighted`，列表背景在 `EventAdapter.onBindViewHolder` 中设置。
- 事件持久化：`SharedPreferences`（名称 `calendar_events`）。`events` 键存全局标签 JSON 数组 `[{"id":创建时间戳,"text":...,"color":颜色槽位}]`；`record_yyyy-MM-dd` 键存当天记录 `{事件id: 次数}`。实现见 `refreshEvents()` / `renderEventChips()` / `createEventActions()` / `collapseEventActions()` / `updateAddButtonAppearance()` / `refreshDayEvents()` / `addRecordForSelectedDay()`，数据类为 `CalendarEvent`（含 `colorIndex`）、`DayEvent`。
- 事件颜色：每个事件有固定的 `colorIndex`（0–11），从 12 色固定调色板 `EVENT_COLORS` 取色；调色板由 `ColorUtils.HSLToColor` 生成，色相按 30° 均匀分布，偶数槽位为低饱和浅灰调（L 0.72 / S 0.40）、奇数槽位为中饱和中调（L 0.50 / S 0.60）两档交替，既不过亮也不接近黑色，相邻色相因明度与饱和度分层而明显区分。新建事件时占用最小的空闲槽位，旧数据（缺少 `color` 字段）在 `loadEvents()` 中按创建时间顺序补齐槽位，保证颜色稳定。标签背景为事件色胶囊，文字按与黑色的对比度自动取黑/白（`textColorOn()`）；记录项左侧 4dp 色条使用事件色。
- 日期事件圆点：`renderMonth()` 中读取所有 `record_*` 记录（`loadRecordedEventIdsByDate()`），在每个有记录的日期周围绘制事件色点（`addEventDot()`），仅显示按创建时间排序的前 12 个事件。12 个位置为日期周围的圆环（半径 16dp、点径 6dp）：0 号在正上方（12 点方向），顺时针每 30° 一个，位置由 `colorIndex` 决定，因此同一事件在所有日期上的色点位置一致；色点形状由 `dotDrawable(color, roundness)` 绘制，圆度参数 0 为圆形、1 为水滴形（中间值线性过渡），当前 `DOT_SHAPE_ROUNDNESS = 1f`；水滴尖头默认朝上，通过 `rotation = angleDeg - 90°` 旋转，使尖头始终指向日期圆心；色点外缘距中心 19dp，保持在选中日期 20dp 半径圆圈内，不会显示到圆圈外侧；日期格与 `gridDays` 设置 `clipChildren=false` 以便色点越出格子边界绘制。
- 事件/记录变化后（新增记录、删除记录、事件增删改、`onResume` 同步组件记录）会调用 `renderMonth()` 重绘日期色点。
- 界面颜色统一从 Material 主题属性读取（`MaterialColors.getColor` + `com.google.android.material.R.attr.*`），自动适配深色模式；事件标签/记录色条/日期圆点使用固定调色板，不随主题变化。
- 屏幕旋转通过 `onSaveInstanceState` 保存当前展示月份与选中日期。
- 日期计算基于 `java.util.Calendar`（minSdk 24 未启用 java.time 脱糖）。
- 颜色统一从 Material 主题属性读取（`MaterialColors.getColor` + `com.google.android.material.R.attr.*`），自动适配深色模式；事件标签/记录色条/日期事件圆点使用固定 12 色 `EVENT_COLORS`，不随主题变化。
- 相关资源：`res/drawable/ic_chevron_left.xml`、`ic_chevron_right.xml`、`ic_arrow_drop_down.xml`、`ic_add.xml`、`ic_close.xml`（抽屉退出按钮）、`bg_circle_accent.xml`（圆形主色背景）、`bg_add_full.xml`（整行胶囊加号背景）、`bg_chip.xml`（事件标签背景）、`bg_action_capsule.xml`（操作条背景）、`bg_action_button.xml`（操作按钮底色）、`bg_event_content.xml`（记录项内容层背景）、`bg_event_content_highlight.xml`（高亮记录项背景）；`colors.xml` 中 `event_action_add/highlight/rename/delete` 为绿/蓝/黄/红，`event_action_remark` 为蓝灰（记录项左滑菜单「备注」）；`strings.xml` 中 `calendar_*`、`event_action_*`、`menu_*`、`photo_viewer_save`、`photo_save_success/failed` 字符串与 `calendar_weekdays` 数组；`res/layout/item_year.xml`（年份项）、`item_event.xml`（当天事件项）、`item_chip.xml`（事件标签）、`item_event_action.xml`（+1/高亮/重命名/删除操作条）。

### 桌面组件
- 桌面组件由 `EventsWidgetProvider` 提供，配置为 `res/xml/events_widget_info.xml`：`minWidth`/`minResizeWidth` 150dp、`minHeight`/`minResizeHeight` 110dp（对应 3 列 × 2 行；OriginOS 按 minWidth 换算列数带余量，180dp 会被算成 4 列，故用 150dp），并声明 `targetCellWidth=3` / `targetCellHeight=2` 供 Android 12+ 原生桌面使用，`resizeMode="horizontal|vertical"`，`updatePeriodMillis=1800000`（半小时刷新一次以更新「已记录」状态），适配 iQOO Neo7 SE 等 OriginOS 桌面。
- 组件布局为 `widget_events.xml`：`FrameLayout` 根布局；上方 `ListView`（`widgetList`）占满并留出底部 44dp，支持上下滑动查看全部事件；底部固定一行「＋ 添加事件」（`widgetAddEvent`），点击经 PendingIntent 打开 `MainActivity` 并携带 `EXTRA_SHOW_ADD_EVENT`，由 `onCreate` / `onNewIntent` 调用 `showAddEventDialog()`。
- 列表数据由 `EventsWidgetService`（`RemoteViewsService`，清单中声明 `BIND_REMOTEVIEWS` 权限）与 `EventsWidgetFactory` 提供：读取 `calendar_events` 的 `events` 键中全部全局事件，按创建时间倒序（与应用一致）；每行布局 `widget_event_item.xml` 高 44dp，事件名与右侧「+1」按钮宽度权重为 2:1。
- 每行「+1」通过 ListView 的 `setPendingIntentTemplate` + 每项 `setOnClickFillInIntent`（Android 12+ 模板需 `FLAG_MUTABLE`）广播 `ACTION_ADD_TODAY` 带事件 id；`EventsWidgetProvider` 把该事件记录到今天（`record_yyyy-MM-dd`，沿用每天每个事件只记一次的规则），今天已记录时按钮变为灰色「已记录」且不可点击。
- `EventsWidgetProvider.refreshAll()` 在 `saveEvents()` / `saveRecords()` 后调用以刷新桌面组件；`MainActivity.onResume()` 也会 `refreshEvents()`，以同步组件里 +1 产生的记录；无事件时通过 `setEmptyView` 显示「暂无事件，点击下方添加」。
- 组件配色单独放在 `values/colors_widget.xml` 与 `values-night/colors_widget.xml`（不使用主题属性，避免桌面进程解析问题）；相关 drawable：`bg_widget.xml`（卡片背景）、`bg_widget_add_event.xml`（底部添加按钮）、`bg_widget_add_one.xml`（+1 按钮）、`bg_widget_add_one_done.xml`（已记录按钮）。

### 数据备份与迁移
- 无服务器方案：根布局为 `FrameLayout`（`drawerRoot`），左侧抽屉（`drawerMenu`，280dp）盖在主内容（`main`）之上，从左侧滑出并带黑色遮罩（`drawerScrim`，透明度随滑出进度变化，最大 0.6）；抽屉关闭时在非日历区域右滑，菜单按手指位移 1:1 跟手滑出，展开后左滑收起，松手判定（速度优先，否则超过 40% 菜单宽度）与记录项左滑完全一致，动画 150ms；左上角三横按钮（`btnMenu`，`ic_menu.xml`）也可打开抽屉，抽屉左上角另有叉号按钮（`btnCloseDrawer`，`ic_close.xml`）关闭菜单，抽屉展开时点击菜单外区域或按系统返回键 / 返回手势也会关闭并吞掉该次点击（`OnBackPressedCallback`，抽屉关闭时交还系统默认返回）；在日历日期网格（含星期行）上左右滑动切换上/下月：拖动时前月、当前月、后月三页按手指位移 1:1 跟手，松手同样按统一规则（速度优先，否则位移超过 40% 页宽）用 150ms 动画翻页或回弹（`handleHorizontalSwipeGesture()` / `startCalendarPagerDrag()` / `finishCalendarSwipe()` / `finishDrawerSwipe()`，标签横向滑动区与已展开的左滑菜单除外）；相关图标 `ic_export.xml` / `ic_import.xml`。
- 导出：点击抽屉项后直接打包并调起系统分享面板（`ACTION_SEND` + `FileProvider`，微信 / QQ / 邮件 / 蓝牙等），不再显示「分享 / 保存」选项弹窗。
- 打包由 `BackupManager.createBackup()` 在后台线程完成，产物为 `cacheDir/export/jishibu_backup_yyyyMMdd_HHmmss.zip`；zip 内 `meta.json` 记录 `format=jishibu-backup`、`version=1`、导出时间、应用版本与条数，`data.json` 存 `events` / `records` / `notes` / `photos`，照片放在 `photos/` 下并只保存 zip 内相对路径（导入时重映射到新设备 `filesDir/event_photos/`，解决旧设备绝对路径失效）。
- 照片压缩：最长边 1600px、JPEG 质量 85，按 EXIF 方向转正；解码失败时原样打包避免丢失。
- 导入：`showImportDialog()` 两选项——「本地文件」打开系统文件选择器（本机由自带文件管理响应）；「从微信或QQ导入文件」弹出引导说明「在聊天中点备份文件 → 右上角「...」→「用其他应用打开」→ 事件记忆簿」，由本应用接收后导入；`BackupManager.readBackup()` 校验 `format` 与 `version` 后弹出合并确认。合并规则：按事件名称匹配，同名复用本机 id、不同名新增；同名事件合并日期（同一天取较大次数，应用内每天每事件最多一次）；备注与照片两边都有时优先保留本机，本机为空才取备份；照片仍限每条 4 张；颜色沿用本机，新增或冲突时取空闲槽位。
- 微信/QQ 文件位于应用私有目录，Android 11+ 第三方无法直接读取；因此在 `AndroidManifest.xml` 为 `MainActivity` 注册 `ACTION_VIEW` / `ACTION_SEND`（`application/zip`、`application/octet-stream`）意图，`handleBackupIntent()` 在 `onCreate` / `onNewIntent` 接收「用其他应用打开」传入的 URI 并直接导入。
- `FileProvider` authority 为 `${applicationId}.fileprovider`，`res/xml/file_paths.xml` 只暴露 `cache/export/`；导入临时文件放在 `cache/import/`，确认后 `applyBackup()` 写回 `SharedPreferences` 与照片目录，随后 `refreshEvents()` 与 `EventsWidgetProvider.refreshAll()` 刷新界面和桌面组件。
- 系统自动备份规则：`backup_rules.xml`（Android 12 以下）与 `data_extraction_rules.xml`（Android 12+）在云备份中排除 `event_photos/`，避免超过 25MB 上限导致整份备份失败；设备间迁移不设限制，可连同照片搬运。

### 设置与每日提醒
- 左侧抽屉改为「设置」栏 + 「数据备份」栏两段结构：抽屉顶部标题为应用名，设置栏在数据备份栏上方，两栏各有一个 13sp 小标题。
- 设置栏只有「通知提醒」一项：整行（含铃铛图标、文字、`MaterialSwitch` 开关、右侧下拉箭头）高 56dp；点击整行或箭头用 `AutoTransition` 展开 / 收起下方「通知时间」「通知设置」两行（各 56dp、左内边距 64dp 与文字对齐），箭头同步旋转 180°，动画 200ms。下拉展开区域的底色为 6% 黑色叠层（`#0F000000`），略深于上方设置项，深浅模式都适用。
- 「通知时间」行显示当前时间（`%1$02d:%2$02d`），点击弹出上下滑动滚轮的时分选择对话框（`TimeWheelPickerDialog.kt` + `dialog_time_wheel_picker.xml`）：小时 00–23、分钟 00–59 各自循环滚动，默认 20:00，修改后若开关已开启立即重新调度。
- 下拉区域第二行「通知设置」（无右侧箭头）跳转系统应用通知页：`Settings.ACTION_APP_NOTIFICATION_SETTINGS` + `EXTRA_APP_PACKAGE`（Android 8 以下或失败退回应用详情页），可调锁屏、悬浮、声音等。
- 滚轮实现：两个 `RecyclerView` 各用 `LinearSnapHelper` 中间吸附，适配器长度 = 列数 × 1000 循环段、数字取 `position % 列数`，从中间段起始；RecyclerView 上下 padding = 2 个项高（项高 44dp、可见 5 行、总高 220dp），首尾数字也能居中；滚动时按与中心距离衰减 alpha（最低 0.2），中间选中行底下有 `colorSurfaceVariant` 圆角底。
- 设置持久化在独立 `SharedPreferences("reminder_settings")`：`enabled`、`hour`、`minute`；不随备份导出（设备相关）。实现见 `ReminderScheduler.kt`。
- 每日提醒用 `AlarmManager` 单次闹钟按天调度：`scheduleNext()` 取当天设定时刻，已过则顺延一天。已授予精确闹钟权限时用 `setAlarmClock`（不受 Doze / 省电策略限制，状态栏会显示闹钟图标），否则退回 `setAndAllowWhileIdle`（可能被系统推迟）。`ReminderReceiver` 到点发通知后再次 `reschedule()` 安排次日，并监听 `BOOT_COMPLETED`、`MY_PACKAGE_REPLACED`、`SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` 恢复调度；`MainActivity.onResume()` 也会 `reschedule()`，修正被系统清理的闹钟或升级为闹钟型提醒。
- Android 12+ 打开提醒开关时若没有精确闹钟权限，弹窗引导跳转系统「闹钟和提醒」设置页（`ACTION_REQUEST_SCHEDULE_EXACT_ALARM`，失败退回应用详情页），否则非精确提醒会被系统推迟。
- 通知渠道 `daily_reminder_v2`（名称「每日记事提醒」）：`IMPORTANCE_HIGH` 使悬浮通知与声音默认开启，`lockscreenVisibility = VISIBILITY_PUBLIC` 让锁屏通知与详情默认显示，`enableVibration(true)` 默认开启震动；旧渠道 `daily_reminder` 在创建新渠道时删除（渠道重要性创建后不可改，只能换 ID）。通知本身另设 `DEFAULT_SOUND | DEFAULT_VIBRATE` 与 `PRIORITY_HIGH`、`VISIBILITY_PUBLIC` 兼容 Android 8 以下。通知小图标 `ic_notification.xml`（纯白 alpha 图形），点击通知打开 `MainActivity`。Android 13+ 打开开关时通过 `POST_NOTIFICATIONS` 运行时权限申请，拒绝则开关退回关闭并提示「通知权限未开启，无法发送提醒」。
- 清单新增权限 `POST_NOTIFICATIONS`、`SCHEDULE_EXACT_ALARM`、`RECEIVE_BOOT_COMPLETED`，并注册 `ReminderReceiver`（`exported=false`，仅接收系统广播与闹钟）。

## 构建

- 命令行构建需先设置 `JAVA_HOME` 为 Android Studio 自带 JDK（`D:\Android\Android Studio\jbr`），再执行 `.\gradlew.bat :app:assembleDebug`。

