package app.luma.player

import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.text.TextUtils
import android.view.View
import android.widget.TextView

/** A single readable line: hold, travel at 22 dp/s, hold, return. */
class PingPongTextView(context: Context): TextView(context) {
    private var epoch=0L
    private var previous=""
    private var motion=false
    init { setSingleLine(true) }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        motion=PlayerMotion.allowed(context)
    }

    override fun onTextChanged(text: CharSequence?,start: Int,lengthBefore: Int,lengthAfter: Int) {
        super.onTextChanged(text,start,lengthBefore,lengthAfter)
        if(previous!=text.toString()) { previous=text.toString(); epoch=0; invalidate() }
    }
    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) {
        super.onSizeChanged(w,h,oldw,oldh); epoch=0
    }
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        motion=hasWindowFocus && PlayerMotion.allowed(context)
        epoch=0
        invalidate()
    }
    override fun onVisibilityChanged(changedView: View,visibility: Int) {
        super.onVisibilityChanged(changedView,visibility); epoch=0; invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        val available=(width-paddingLeft-paddingRight).coerceAtLeast(0).toFloat()
        val value=if(motion) text.toString() else TextUtils.ellipsize(text,paint,available,TextUtils.TruncateAt.END).toString()
        val textWidth=paint.measureText(value)
        val distance=(textWidth-available).coerceAtLeast(0f)
        val now=SystemClock.uptimeMillis()
        if(epoch==0L) epoch=now
        val travel=distance/(22f*resources.displayMetrics.density)*1000.0
        val phase=(now-epoch)%(3000.0+2*travel)
        val offset=when {
            distance==0f || phase<2000 -> 0f
            phase<2000+travel -> ((phase-2000)/travel*distance).toFloat()
            phase<3000+travel -> distance
            else -> (distance*(1-(phase-3000-travel)/travel)).toFloat()
        }
        paint.color=currentTextColor
        val metrics=paint.fontMetrics
        val baseline=paddingTop+(height-paddingTop-paddingBottom-metrics.bottom-metrics.top)/2f
        val x=paddingLeft+if(distance>0) -offset else (available-textWidth)/2
        val saved=canvas.save()
        canvas.clipRect(paddingLeft,paddingTop,width-paddingRight,height-paddingBottom)
        canvas.drawText(value,x,baseline,paint)
        canvas.restoreToCount(saved)
        if(motion && distance>0 && isShown && hasWindowFocus()) {
            val hold=when {
                phase<2000 -> 2000-phase
                phase>=2000+travel && phase<3000+travel -> 3000+travel-phase
                else -> 0.0
            }
            if(hold>0) postInvalidateDelayed(kotlin.math.ceil(hold).toLong()) else postInvalidateOnAnimation()
        }
    }
}
