package com.example.jishibu

import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import kotlin.math.abs

/**
 * 项目内水平滑动手势的统一实现（记录项左滑、日历翻月、左侧抽屉共用）：
 * 1. 横向位移超过 touchSlop 且横向占优时接管手势；
 * 2. 拖动过程以按下位置为基准 1:1 跟手，从任意中间位置开始都跟手；
 * 3. 松手后速度超过最小甩动速度时按方向切换，速度不足时按相对位移是否超过总行程的 40% 判定；
 * 4. 左右方向完全对称。
 */
class HorizontalSwipeGesture(context: Context) {

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFlingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val velocityTracker = VelocityTracker.obtain()

    private var downX = 0f
    private var downY = 0f

    /** 是否已进入拖动状态 */
    var isDragging = false
        private set

    /** 相对按下位置的横向位移 */
    var travel = 0f
        private set

    /** 记录按下位置，准备跟踪本次手势 */
    fun onDown(event: MotionEvent) {
        downX = event.rawX
        downY = event.rawY
        travel = 0f
        isDragging = false
        velocityTracker.clear()
        velocityTracker.addMovement(event)
    }

    /**
     * 判断是否应接管手势。
     * @param direction 允许的拖动方向：0 双向、1 仅正向、-1 仅负向
     */
    fun shouldStart(event: MotionEvent, direction: Int = 0): Boolean {
        if (isDragging) return true
        velocityTracker.addMovement(event)
        val dx = event.rawX - downX
        val dy = event.rawY - downY
        if (abs(dx) <= touchSlop || abs(dx) <= abs(dy)) return false
        if (direction > 0 && dx < 0) return false
        if (direction < 0 && dx > 0) return false
        isDragging = true
        travel = dx
        return true
    }

    /** 更新拖动位移，返回相对按下位置的横向位移 */
    fun onMove(event: MotionEvent): Float {
        velocityTracker.addMovement(event)
        travel = event.rawX - downX
        return travel
    }

    /**
     * 松手结算。
     * @param range 状态切换所需的总行程（菜单宽度 / 日历页宽等）
     * @return -1 向负方向切换、1 向正方向切换、0 保持拖动前的状态
     */
    fun settle(event: MotionEvent, range: Float): Int {
        velocityTracker.addMovement(event)
        velocityTracker.computeCurrentVelocity(1000)
        val velocity = velocityTracker.xVelocity
        val direction = when {
            velocity < -minFlingVelocity -> -1
            velocity > minFlingVelocity -> 1
            range > 0f && travel != 0f && abs(travel) >= range * SWITCH_RATIO ->
                if (travel < 0) -1 else 1
            else -> 0
        }
        cancel()
        return direction
    }

    /** 放弃本次手势 */
    fun cancel() {
        isDragging = false
        travel = 0f
        velocityTracker.clear()
    }

    companion object {
        /** 展开 / 收起动画时长 */
        const val ANIM_DURATION = 150L

        /** 位移超过总行程的该比例即切换状态（左右一致） */
        private const val SWITCH_RATIO = 0.4f
    }
}
