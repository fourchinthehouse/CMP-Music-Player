package app.luma.player

import android.content.Context
import android.view.*
import android.widget.FrameLayout
import kotlin.math.abs

/** Edge gesture owns only horizontal movement starting at the left edge. */
class LibraryDrawer(context: Context): FrameLayout(context) {
    var gestureArea: View?=null
    var onClosed: (() -> Unit)?=null
    var systemGestureLeft=0
    var systemGestureRight=0
    var systemGestureBottom=0
    private val gestureBounds=android.graphics.Rect()
    private val shade=View(context).apply { setBackgroundColor(0x88000000.toInt()); visibility=GONE; setOnClickListener { show(false) } }
    val panel=android.widget.LinearLayout(context).apply { orientation=android.widget.LinearLayout.VERTICAL; visibility=GONE; elevation=context.dp(16).toFloat(); isClickable=true }
    var opened=false; private set
    private var x=0f; private var y=0f; private var edge=false
    private val slop=ViewConfiguration.get(context).scaledTouchSlop
    init { addView(shade,LayoutParams(-1,-1)); addView(panel,LayoutParams(0,-1,Gravity.LEFT)) }
    override fun onMeasure(w: Int,h: Int) {
        panel.layoutParams.width=minOf(context.dp(420),(MeasureSpec.getSize(w)*.72f).toInt())
        super.onMeasure(w,h)
    }
    fun show(value: Boolean) {
        if(opened==value) return
        opened=value
        panel.animate().withEndAction(null).cancel(); shade.animate().cancel()
        getChildAt(0).importantForAccessibility=if(value) IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else IMPORTANT_FOR_ACCESSIBILITY_AUTO
        panel.importantForAccessibility=if(value) IMPORTANT_FOR_ACCESSIBILITY_AUTO else IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        if(!value) onClosed?.invoke()
        if(value && panel.visibility!=VISIBLE) { panel.visibility=VISIBLE; shade.visibility=VISIBLE; panel.translationX=-panel.width.toFloat(); shade.alpha=0f }
        if(PlayerMotion.allowed(context)) {
            panel.animate().translationX(if(value) 0f else -panel.width.toFloat()).setDuration(280).setInterpolator(PlayerMotion.ease).withEndAction { if(!opened) { panel.visibility=GONE; shade.visibility=GONE } }.start()
            shade.animate().alpha(if(value) 1f else 0f).setDuration(280).start()
        } else { panel.translationX=0f; shade.alpha=1f; panel.visibility=if(value) VISIBLE else GONE; shade.visibility=panel.visibility }
    }
    fun finishMotion() {
        edge=false
        panel.animate().withEndAction(null).cancel(); shade.animate().cancel()
        panel.translationX=0f; shade.alpha=1f
        panel.visibility=if(opened) VISIBLE else GONE
        shade.visibility=panel.visibility
    }
    override fun onDetachedFromWindow() { finishMotion(); super.onDetachedFromWindow() }
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x=e.x; y=e.y
                val safe=context.dp(36)
                val area=gestureArea
                val inArtwork=if(area!=null && area.isShown) {
                    area.getDrawingRect(gestureBounds)
                    offsetDescendantRectToMyCoords(area,gestureBounds)
                    gestureBounds.contains(x.toInt(),y.toInt())
                } else false
                edge=x>=maxOf(paddingLeft+safe,systemGestureLeft+context.dp(12)) &&
                    x<=width-maxOf(paddingRight+safe,systemGestureRight+context.dp(12)) &&
                    y>=paddingTop+context.dp(16) && y<=height-maxOf(paddingBottom+safe,systemGestureBottom+context.dp(12)) &&
                    (if(opened) x<=panel.right else inArtwork)
            }
            MotionEvent.ACTION_POINTER_DOWN -> edge=false
            MotionEvent.ACTION_MOVE -> if(edge) {
                if(abs(e.y-y)>slop && abs(e.y-y)>abs(e.x-x)) edge=false
                else if((if(opened) x-e.x else e.x-x)>slop*2 && abs(e.x-x)>abs(e.y-y)*1.5f) { edge=false; show(!opened); return true }
            }
        }
        return false
    }
    override fun onTouchEvent(e: MotionEvent)=true
}
