package app.luma.player

import android.content.Context
import android.graphics.*
import android.widget.SeekBar
import android.view.accessibility.AccessibilityNodeInfo
import android.os.Bundle
import android.view.MotionEvent
import kotlin.math.*

/** Native SeekBar interaction and accessibility, with an optional animated wave renderer. */
class TrackProgress(context: Context): SeekBar(context) {
    var wave=false; set(value) { field=value; invalidate() }
    var running=false; set(value) { field=value; invalidate() }
    var theme=PlayerTheme()
    var durationMs=0L
    var gestureCancelled=false; private set
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val path=Path()
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if(event.actionMasked==MotionEvent.ACTION_DOWN) gestureCancelled=false
        if(event.actionMasked==MotionEvent.ACTION_CANCEL) gestureCancelled=true
        return super.onTouchEvent(event)
    }
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.rangeInfo=AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_FLOAT,0f,100f,progress*100f/max.coerceAtLeast(1))
        info.contentDescription="Позиция трека: ${DisplayTime.format((durationMs.toDouble()*progress/max.coerceAtLeast(1)).toLong())} из ${DisplayTime.format(durationMs)}"
    }
    override fun performAccessibilityAction(action: Int,arguments: Bundle?): Boolean {
        if(android.os.Build.VERSION.SDK_INT>=24 && action==AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id) {
            if(arguments?.containsKey(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)!=true) return false
            val value=arguments?.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE) ?: return false
            if(!value.isFinite()) return false
            val adjusted=Bundle(arguments).apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,value.coerceIn(0f,100f)*max/100f) }
            return super.performAccessibilityAction(action,adjusted)
        }
        return super.performAccessibilityAction(action,arguments)
    }
    override fun onDraw(c: Canvas) {
        if(!wave) { super.onDraw(c); return }
        c.save()
        if(layoutDirection==LAYOUT_DIRECTION_RTL) c.scale(-1f,1f,width/2f,height/2f)
        val start=paddingLeft.toFloat()
        val end=width-paddingRight.toFloat()
        val center=height/2f
        val played=start+(end-start)*progress/max.coerceAtLeast(1)
        paint.style=Paint.Style.STROKE; paint.strokeWidth=context.dp(2).toFloat(); paint.strokeCap=Paint.Cap.ROUND
        paint.color=theme.surface
        c.drawLine(played,center,end,center,paint)
        paint.color=theme.accent; path.reset()
        val phase=if(running) android.os.SystemClock.uptimeMillis()%2400/2400f*2*PI else 0.0
        var x=start
        while(x<=played) {
            val envelope=minOf(1f,(x-start)/context.dp(10),(played-x)/context.dp(10)).coerceAtLeast(0f)
            val y=center+sin((x-start)/context.dp(24)*2*PI-phase).toFloat()*context.dp(3)*envelope
            if(x==start) path.moveTo(x,y) else path.lineTo(x,y)
            x+=2f
        }
        c.drawPath(path,paint)
        paint.style=Paint.Style.FILL; c.drawCircle(played,center,context.dp(4).toFloat(),paint)
        c.restore()
        if(running && isShown) postInvalidateOnAnimation()
    }
}
