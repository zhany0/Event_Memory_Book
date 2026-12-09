package com.example.jishibu

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout

/**
 * 记录项左滑展开菜单的容器（behind motion）：
 * 子 View 中 id 为 swipeMenu 的是背后菜单，id 为 swipeContent 的是可滑动的内容层。
 * 手势判定使用 [HorizontalSwipeGesture]，与日历翻月、左侧抽屉保持一致；
 * 左右滑动均以内容层实际位置为基准，从任意展开程度开始拖动都跟手。
 */
class SwipeRevealLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    /** 菜单展开 / 收起状态变化回调 */
    var onSwipeStateChanged: ((SwipeRevealLayout, Boolean) -> Unit)? = null

    /** 内容层是否已展开 */
    var isOpen = false
        private set

    private val swipe = HorizontalSwipeGesture(context)
    private var startTranslation = 0f
    private var menuWidth = 0

    private val contentView: View?
        get() = findViewById(R.id.swipeContent)

    private val menuView: View?
        get() = findViewById(R.id.swipeMenu)

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!isEnabled) return false
        val content = contentView ?: return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                menuWidth = resolveMenuWidth()
                // 取消进行中的开合动画，并记录内容层当前位置作为拖动基准
                content.animate().cancel()
                startTranslation = content.translationX
                swipe.onDown(ev)
            }

            MotionEvent.ACTION_MOVE -> {
                // 横向意图明显时才接管手势，避免影响列表纵向滚动
                if (swipe.shouldStart(ev)) {
                    // 阻止 RecyclerView 在滑动过程中抢走手势
                    parent?.requestDisallowInterceptTouchEvent(true)
                    content.isPressed = false
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val content = contentView ?: return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (swipe.isDragging) {
                    // 以按下时的实际位置为基准，展开或收起都跟手
                    content.translationX = (startTranslation + swipe.onMove(event))
                        .coerceIn(-menuWidth.toFloat(), 0f)
                }
            }

            MotionEvent.ACTION_UP -> {
                if (swipe.isDragging) {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    settleOpenState(swipe.settle(event, menuWidth.toFloat()))
                    return true
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                if (swipe.isDragging) {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    swipe.cancel()
                    if (isOpen) open() else close()
                    return true
                }
            }
        }
        return swipe.isDragging || super.onTouchEvent(event)
    }

    /** 按松手结算方向展开 / 收起；方向为 0 时回到拖动前的状态 */
    private fun settleOpenState(direction: Int) {
        when {
            direction < 0 -> open()
            direction > 0 -> close()
            isOpen -> open()
            else -> close()
        }
    }

    /** 立即复位（列表复用条目时调用） */
    fun reset() {
        animate()?.cancel()
        val content = contentView ?: return
        content.animate().cancel()
        content.translationX = 0f
        swipe.cancel()
        isOpen = false
    }

    /** 平滑展开菜单 */
    fun open() {
        val content = contentView ?: return
        menuWidth = resolveMenuWidth()
        isOpen = true
        content.animate()
            .translationX(-menuWidth.toFloat())
            .setDuration(HorizontalSwipeGesture.ANIM_DURATION)
            .start()
        onSwipeStateChanged?.invoke(this, true)
    }

    /** 平滑收起菜单 */
    fun close() {
        val content = contentView ?: return
        isOpen = false
        content.animate()
            .translationX(0f)
            .setDuration(HorizontalSwipeGesture.ANIM_DURATION)
            .start()
        onSwipeStateChanged?.invoke(this, false)
    }

    private fun resolveMenuWidth(): Int =
        menuView?.width?.takeIf { it > 0 }
            ?: (DEFAULT_MENU_WIDTH_DP * resources.displayMetrics.density).toInt()

    companion object {
        private const val DEFAULT_MENU_WIDTH_DP = 216
    }
}
