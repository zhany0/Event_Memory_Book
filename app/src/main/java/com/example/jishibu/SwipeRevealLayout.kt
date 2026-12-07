package com.example.jishibu

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * 记录项左滑展开菜单的容器（behind motion）：
 * 子 View 中 id 为 swipeMenu 的是背后菜单，id 为 swipeContent 的是可滑动的内容层。
 * 左右滑动均以内容层实际位置为基准，从任意展开程度开始拖动都跟手；
 * 松手时按移动距离或滑动速度决定展开 / 收起，左右手感对称。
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

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFlingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val velocityTracker = VelocityTracker.obtain()
    private var downX = 0f
    private var downY = 0f
    private var startTranslation = 0f
    private var dragging = false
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
                downX = ev.rawX
                downY = ev.rawY
                dragging = false
                menuWidth = resolveMenuWidth()
                // 取消进行中的开合动画，并记录内容层当前位置作为拖动基准
                content.animate().cancel()
                startTranslation = content.translationX
                velocityTracker.clear()
                velocityTracker.addMovement(ev)
            }

            MotionEvent.ACTION_MOVE -> {
                velocityTracker.addMovement(ev)
                if (!dragging) {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    // 横向意图明显时才接管手势，避免影响列表纵向滚动
                    if (abs(dx) > touchSlop && abs(dx) > abs(dy)) {
                        dragging = true
                        // 阻止 RecyclerView 在滑动过程中抢走手势
                        parent?.requestDisallowInterceptTouchEvent(true)
                        content.isPressed = false
                        return true
                    }
                }
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val content = contentView ?: return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    velocityTracker.addMovement(event)
                    // 以按下时的实际位置为基准，展开或收起都跟手
                    content.translationX = (startTranslation + event.rawX - downX)
                        .coerceIn(-menuWidth.toFloat(), 0f)
                }
            }

            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    dragging = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    velocityTracker.addMovement(event)
                    velocityTracker.computeCurrentVelocity(1000)
                    settle(velocityTracker.xVelocity)
                    velocityTracker.clear()
                    return true
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    dragging = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    velocityTracker.clear()
                    if (isOpen) open() else close()
                    return true
                }
            }
        }
        return dragging || super.onTouchEvent(event)
    }

    /** 松手后根据位移与速度决定展开或收起 */
    private fun settle(velocity: Float) {
        val content = contentView ?: return
        val travel = content.translationX - startTranslation
        val shouldOpen = when {
            // 快速左划直接展开，快速右划直接收起（左右对称，不必拖满阈值）
            velocity < -minFlingVelocity -> true
            velocity > minFlingVelocity -> false
            // 位移不足时回到拖动前的状态
            abs(travel) < menuWidth * SWITCH_RATIO -> isOpen
            // 向左拖动展开，向右拖动收起
            else -> travel < 0
        }
        if (shouldOpen) open() else close()
    }

    /** 立即复位（列表复用条目时调用） */
    fun reset() {
        animate()?.cancel()
        val content = contentView ?: return
        content.animate().cancel()
        content.translationX = 0f
        isOpen = false
        dragging = false
        velocityTracker.clear()
    }

    /** 平滑展开菜单 */
    fun open() {
        val content = contentView ?: return
        menuWidth = resolveMenuWidth()
        isOpen = true
        content.animate()
            .translationX(-menuWidth.toFloat())
            .setDuration(ANIM_DURATION)
            .start()
        onSwipeStateChanged?.invoke(this, true)
    }

    /** 平滑收起菜单 */
    fun close() {
        val content = contentView ?: return
        isOpen = false
        content.animate().translationX(0f).setDuration(ANIM_DURATION).start()
        onSwipeStateChanged?.invoke(this, false)
    }

    private fun resolveMenuWidth(): Int =
        menuView?.width?.takeIf { it > 0 }
            ?: (DEFAULT_MENU_WIDTH_DP * resources.displayMetrics.density).toInt()

    companion object {
        private const val ANIM_DURATION = 150L
        private const val DEFAULT_MENU_WIDTH_DP = 144
        /** 拖动超过菜单宽度的该比例即切换展开状态（左右一致） */
        private const val SWITCH_RATIO = 0.4f
    }
}
