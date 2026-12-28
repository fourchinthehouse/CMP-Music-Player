package app.luma.player

import android.content.Context
import android.graphics.Canvas
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.SeekBar
import kotlin.math.roundToInt

/** A true vertical hit region; rotating an oversized horizontal child clips its touch area. */
class BandSlider(context: Context) : SeekBar(context) {
    private var listener: OnSeekBarChangeListener? = null
    private var userChange = false
    private var tracking = false
    private var verticalDrag = false
    private var downX = 0f
    private var downY = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    override fun setOnSeekBarChangeListener(value: OnSeekBarChangeListener?) {
        listener = value
        super.setOnSeekBarChangeListener(object : OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, user: Boolean) {
                onSizeChanged(width,height,0,0); invalidate(); listener?.onProgressChanged(this@BandSlider, progress, user || userChange)
            }
            override fun onStartTrackingTouch(bar: SeekBar?) { listener?.onStartTrackingTouch(this@BandSlider) }
            override fun onStopTrackingTouch(bar: SeekBar?) { listener?.onStopTrackingTouch(this@BandSlider) }
        })
    }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(heightMeasureSpec, widthMeasureSpec)
        setMeasuredDimension(measuredHeight, measuredWidth)
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(h, w, oldh, oldw) }
    override fun onDraw(canvas: Canvas) {
        canvas.save(); canvas.rotate(-90f); canvas.translate(-height.toFloat(), 0f)
        super.onDraw(canvas); canvas.restore()
    }
    private fun setByUser(value: Int) { userChange = true; progress = value.coerceIn(0, max); userChange = false; onSizeChanged(width,height,0,0) }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tracking = true; verticalDrag=false; downX=event.x; downY=event.y; isPressed = true
                parent?.requestDisallowInterceptTouchEvent(true)
                listener?.onStartTrackingTouch(this)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                tracking = false; isPressed = false; parent?.requestDisallowInterceptTouchEvent(false)
                listener?.onStopTrackingTouch(this); return true
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> if (!tracking) return false
            else -> return true
        }
        if(event.actionMasked==MotionEvent.ACTION_MOVE && !verticalDrag) {
            val dx=kotlin.math.abs(event.x-downX); val dy=kotlin.math.abs(event.y-downY)
            if(dy>slop && dy>dx) { verticalDrag=true; parent?.requestDisallowInterceptTouchEvent(true) }
            else return true
        }
        val padding = paddingLeft + thumbOffset
        val span = (height - padding * 2).coerceAtLeast(1)
        setByUser(((height - padding - event.y) * max / span).roundToInt())
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            tracking = false; isPressed = false; parent?.requestDisallowInterceptTouchEvent(false)
            listener?.onStopTrackingTouch(this); performClick()
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP -> { setByUser(progress+1); true }
        KeyEvent.KEYCODE_DPAD_DOWN -> { setByUser(progress-1); true }
        else -> super.onKeyDown(keyCode,event)
    }
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,-12f,12f,(progress-12).toFloat())
    }
    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if(!isEnabled) return false
        if(action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) { setByUser(progress+1); return true }
        if(action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) { setByUser(progress-1); return true }
        if(android.os.Build.VERSION.SDK_INT>=24 && action==AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id) {
            if(arguments?.containsKey(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)!=true) return false
            val value=arguments?.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE) ?: return false
            if(!value.isFinite()) return false
            setByUser(value.roundToInt()+12); return true
        }
        return super.performAccessibilityAction(action,arguments)
    }
}
