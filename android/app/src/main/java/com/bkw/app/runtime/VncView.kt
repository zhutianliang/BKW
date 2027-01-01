package com.bkw.app.runtime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * 触控板式交互：
 * - 单指滑动：移动鼠标
 * - 轻点：左键单击；快速连点两下：双击（打开应用）
 * - 长按后不松手拖动：按住左键拖拽（移动窗口 / 拖放）
 * - 双指上下滑：滚轮滚动
 * 画面按等比放大撑满视图（cover），不留黑边。
 */
class VncView(context: Context) : View(context) {

    private enum class Mode { IDLE, MOVE, DRAG, SCROLL }

    private var client: VncClient? = null

    /** 收到外部鼠标事件（移动/点击/滚轮）时回调，用于检测“接了鼠标”。 */
    var onMouseEvent: (() -> Unit)? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()

    private var scale = 0f
    private var fbW = 0
    private var fbH = 0

    private var mode = Mode.IDLE
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var lastScrollY = 0f
    private var lastTapTime = 0L

    private val density = resources.displayMetrics.density
    private val tapSlop = 10f * density

    /** 长按的抖动容忍：手指按在屏幕上几乎不可能完全不动，阈值太小会导致长按永远被取消。 */
    private val longPressSlop = 40f * density
    private val scrollStep = 26f * density
    private val handler = Handler(Looper.getMainLooper())

    private val longPress = Runnable {
        val c = client ?: return@Runnable
        if (mode == Mode.MOVE) {
            mode = Mode.DRAG
            c.leftDown()
        }
    }

    init {
        setBackgroundColor(Color.BLACK)
        isClickable = true
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // 无外接键盘时焦点也留在这里，硬件按键事件才能送达
        requestFocus()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        if (active === this) active = null
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        return handleHardwareKey(event) || super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        return handleHardwareKey(event) || super.onKeyUp(keyCode, event)
    }

    /** 外接键盘（OTG / 电脑模拟 UHID / adb 注入）的按键直接发给 guest 桌面。 */
    fun handleHardwareKey(event: KeyEvent): Boolean {
        val c = client ?: return false
        val keysym = XKeyMap.keysym(event.keyCode) ?: return false
        when (event.action) {
            KeyEvent.ACTION_DOWN -> c.sendKey(keysym, true)
            KeyEvent.ACTION_UP -> c.sendKey(keysym, false)
            else -> return false
        }
        return true
    }

    fun bind(c: VncClient) {
        client = c
        active = this
    }

    companion object {
        /** 当前正在显示的桌面视图；MainActivity 用它把外接键盘事件转发给 guest。 */
        @Volatile
        var active: VncView? = null
            private set
    }

    fun refresh() {
        postInvalidateOnAnimation()
    }

    /** 等比放大填满视图（cover），多余的边裁掉，保证撑满手机屏幕。 */
    private fun updateTransform(): Boolean {
        val w = client?.frameWidth ?: 0
        val h = client?.frameHeight ?: 0
        if (w <= 0 || h <= 0 || width == 0 || height == 0) return false
        fbW = w
        fbH = h
        scale = max(width.toFloat() / w, height.toFloat() / h)
        val left = (width - w * scale) / 2f
        val top = (height - h * scale) / 2f
        dst.set(left, top, left + w * scale, top + h * scale)
        return scale > 0f
    }

    override fun onDraw(canvas: Canvas) {
        val bmp = client?.bitmap ?: return
        if (!updateTransform()) return
        canvas.drawColor(Color.BLACK)
        canvas.drawBitmap(bmp, null, dst, paint)
    }

    private fun averageY(event: MotionEvent): Float {
        var sum = 0f
        for (i in 0 until event.pointerCount) sum += event.getY(i)
        return sum / event.pointerCount
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val c = client ?: return false
        if (!updateTransform()) return false

        // 外部鼠标：走独立分支，按下/抬起直接映射 VNC 的鼠标按钮
        if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            onMouseEvent?.invoke()
            return handleMouseTouch(event, c)
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                downX = event.x
                downY = event.y
                downTime = System.currentTimeMillis()
                mode = Mode.MOVE
                handler.postDelayed(longPress, 420)
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    handler.removeCallbacks(longPress)
                    if (mode == Mode.DRAG) c.leftUp()
                    mode = Mode.SCROLL
                    lastScrollY = averageY(event)
                }
            }

            MotionEvent.ACTION_MOVE -> {
                when (mode) {
                    Mode.SCROLL -> {
                        val y = averageY(event)
                        val dy = y - lastScrollY
                        if (abs(dy) > scrollStep) {
                            c.scroll(up = dy < 0)
                            lastScrollY = y
                        }
                    }
                    Mode.DRAG -> {
                        val dx = (event.x - lastX) / scale
                        val dy = (event.y - lastY) / scale
                        c.moveCursorBy(dx, dy)
                        lastX = event.x
                        lastY = event.y
                    }
                    Mode.MOVE -> {
                        val dx = (event.x - lastX) / scale
                        val dy = (event.y - lastY) / scale
                        c.moveCursorBy(dx, dy)
                        lastX = event.x
                        lastY = event.y
                        // 只有明显滑出去才判定为"移动光标"，轻微抖动仍按长按处理
                        if (hypot((event.x - downX).toDouble(), (event.y - downY).toDouble()) > longPressSlop) {
                            handler.removeCallbacks(longPress)
                        }
                    }
                    Mode.IDLE -> Unit
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                // 双指抬起后保持滚动模式，避免剩下的手指把光标甩飞
                if (event.pointerCount <= 2) mode = Mode.SCROLL
            }

            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longPress)
                val duration = System.currentTimeMillis() - downTime
                val moved = hypot((event.x - downX).toDouble(), (event.y - downY).toDouble()) > tapSlop
                when {
                    mode == Mode.DRAG -> c.leftUp()
                    mode == Mode.MOVE && !moved && duration < 500 -> {
                        val now = System.currentTimeMillis()
                        val doubleTap = now - lastTapTime < 320
                        lastTapTime = if (doubleTap) 0 else now
                        c.leftClick()
                        if (doubleTap) c.leftClick()
                    }
                }
                mode = Mode.IDLE
            }

            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPress)
                if (mode == Mode.DRAG) c.leftUp()
                mode = Mode.IDLE
            }

            else -> return false
        }
        return true
    }

    /** 外接鼠标：隐藏 Android 系统自带的指针图标，只显示 guest 桌面画面里的光标。 */
    override fun onResolvePointerIcon(event: MotionEvent, pointerIndex: Int): PointerIcon? {
        return PointerIcon.getSystemIcon(context, PointerIcon.TYPE_NULL)
    }

    /** 外部鼠标的悬停移动 / 滚轮。 */
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val c = client ?: return super.onGenericMotionEvent(event)
        if (!event.isFromSource(InputDevice.SOURCE_MOUSE)) return super.onGenericMotionEvent(event)
        onMouseEvent?.invoke()
        if (!updateTransform()) return super.onGenericMotionEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_MOVE -> {
                moveMouseTo(event.x, event.y, c)
                return true
            }
            MotionEvent.ACTION_SCROLL -> {
                val v = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
                if (v > 0f) c.scroll(up = true) else if (v < 0f) c.scroll(up = false)
                return true
            }
        }
        return super.onGenericMotionEvent(event)
    }

    /** 外部鼠标按键：把光标定位到鼠标位置，再按左/中/右键。 */
    private fun handleMouseTouch(event: MotionEvent, c: VncClient): Boolean {
        moveMouseTo(event.x, event.y, c)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val mask = when {
                    event.buttonState and MotionEvent.BUTTON_SECONDARY != 0 -> 4
                    event.buttonState and MotionEvent.BUTTON_TERTIARY != 0 -> 2
                    else -> 1
                }
                c.buttonDown(mask)
            }
            MotionEvent.ACTION_UP -> c.buttonUp()
            MotionEvent.ACTION_MOVE -> Unit // 位置已经在 moveMouseTo 里更新
        }
        return true
    }

    private fun moveMouseTo(vx: Float, vy: Float, c: VncClient) {
        if (scale <= 0f || fbW <= 0 || fbH <= 0) return
        val fx = ((vx - dst.left) / scale).toInt()
        val fy = ((vy - dst.top) / scale).toInt()
        c.moveCursorTo(fx, fy)
    }
}
