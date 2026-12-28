package app.luma.player

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.*
import kotlin.math.*

/** Single owner of navigation targets, gestures and finite, interruptible animation. */
class GlassDock(context: Context,compact: Boolean=false): FrameLayout(context) {
    var theme=PlayerTheme()
        set(value) { field=value; updateTabs(); rebuildFill(); invalidate() }
    var floating=true
        set(value) { field=value; invalidate() }
    var onNavigate: ((Int)->Unit)?=null
    private val navigation=DockNavigation()
    private var position=0f; private var travel=0f
    private var animator: ValueAnimator?=null
    private val tabs=ArrayList<LinearLayout>()
    private val icons=ArrayList<IconView>()
    private val labels=ArrayList<TextView>()
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG); private val rect=RectF()
    private var downX=0f; private var downY=0f; private var dragging=false; private var cancelled=false
    private var suppressGesture=false
    private var lensFill: LinearGradient?=null
    private val slop=ViewConfiguration.get(context).scaledTouchSlop
    private val rtl get()=layoutDirection==LAYOUT_DIRECTION_RTL
    private fun d(value: Int)=context.dp(value).toFloat()
    init {
        setWillNotDraw(false); clipChildren=false
        val row=LinearLayout(context).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        addView(row,LayoutParams(-1,-1))
        listOf("Библиотека","Сейчас играет").forEachIndexed { index,label ->
            val item=LinearLayout(context).apply {
                orientation=if(compact) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL; gravity=Gravity.CENTER
                setPadding(context.dp(8),context.dp(8),context.dp(8),context.dp(8))
                isClickable=true; isFocusable=true; contentDescription=label
                setOnClickListener { request(index) }
                setOnTouchListener { v,event ->
                    if(PlayerMotion.allowed(context)) when(event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> v.animate().scaleX(.96f).scaleY(.96f).setDuration(100).start()
                        MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> release(v)
                    }
                    false
                }
                accessibilityDelegate=object: View.AccessibilityDelegate() {
                    override fun onInitializeAccessibilityNodeInfo(host: View,info: AccessibilityNodeInfo) {
                        super.onInitializeAccessibilityNodeInfo(host,info)
                        info.className="android.widget.Button"; info.isSelected=navigation.selected==index
                        info.collectionItemInfo=AccessibilityNodeInfo.CollectionItemInfo.obtain(0,1,index,1,false,navigation.selected==index)
                    }
                }
            }
            val icon=IconView(context,if(index==0) "library" else "play").apply { importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO; isClickable=false; isFocusable=false }
            val text=TextView(context).apply {
                this.text=label; textSize=12f; gravity=Gravity.CENTER; includeFontPadding=false; maxLines=2
                importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO; typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
            }
            item.addView(icon,LinearLayout.LayoutParams(context.dp(26),context.dp(26)))
            item.addView(text,LinearLayout.LayoutParams(if(compact) -2 else -1,-2).apply {
                if(compact) marginStart=context.dp(8) else topMargin=context.dp(4)
            })
            tabs.add(item); icons.add(icon); labels.add(text)
            row.addView(item,LinearLayout.LayoutParams(0,-1,1f))
        }
        updateTabs()
    }
    private fun request(index: Int) {
        if(index==navigation.selected) return
        onNavigate?.invoke(index) ?: select(index,true)
    }
    private fun release(view: View) {
        view.animate().cancel()
        if(PlayerMotion.allowed(context)) view.animate().scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(PlayerMotion.ease).start()
        else { view.scaleX=1f; view.scaleY=1f }
    }
    private fun updateTabs() {
        tabs.forEachIndexed { index,tab ->
            val active=navigation.selected==index; tab.isSelected=active
            icons[index].tint=if(active) theme.accent else theme.muted
            labels[index].setTextColor(if(active) theme.text else theme.muted)
        }
    }
    fun select(index: Int,animated: Boolean) {
        if(index !in 0..1) return
        navigation.commit(index); updateTabs(); animateTo(navigation.visual(rtl).toFloat(),animated)
    }
    private fun animateTo(target: Float,animated: Boolean) {
        animator?.cancel(); animator=null
        if(!animated || !PlayerMotion.allowed(context) || abs(position-target)<.001f) {
            position=target; travel=0f; invalidate(); return
        }
        val from=position
        animator=ValueAnimator.ofFloat(0f,1f).apply {
            duration=when(theme.style) { "retro" -> 220L; "glass" -> 380L; else -> 300L }
            interpolator=PlayerMotion.ease
            addUpdateListener { val t=it.animatedValue as Float; position=from+(target-from)*t; travel=sin(PI*t).toFloat()*abs(target-from); invalidate() }
            start()
        }
    }
    fun finishMotion() {
        dragging=false; animator?.cancel(); animator=null; position=navigation.visual(rtl).toFloat(); travel=0f
        tabs.forEach { it.animate().cancel(); it.scaleX=1f; it.scaleY=1f }; invalidate()
    }
    override fun onRtlPropertiesChanged(layoutDirection: Int) { super.onRtlPropertiesChanged(layoutDirection); if(childCount>0) finishMotion() }
    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) {
        super.onSizeChanged(w,h,oldw,oldh); finishMotion()
        rebuildFill()
    }
    private fun rebuildFill() { if(height>0) lensFill=LinearGradient(0f,d(6),0f,max(d(7),height-d(6)),intArrayOf(alpha(theme.accent,70),alpha(theme.accent,22)),null,Shader.TileMode.CLAMP) }
    override fun onDetachedFromWindow() { finishMotion(); super.onDetachedFromWindow() }
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.collectionInfo=AccessibilityNodeInfo.CollectionInfo.obtain(1,2,false,AccessibilityNodeInfo.CollectionInfo.SELECTION_MODE_SINGLE)
    }
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if(event.actionMasked==MotionEvent.ACTION_DOWN) { suppressGesture=false; downX=event.x; downY=event.y }
        val vertical=event.actionMasked==MotionEvent.ACTION_MOVE && !dragging && abs(event.y-downY)>slop && abs(event.y-downY)>abs(event.x-downX)*1.3f
        if(event.actionMasked==MotionEvent.ACTION_POINTER_DOWN || vertical) {
            val cancel=MotionEvent.obtain(event); cancel.action=MotionEvent.ACTION_CANCEL
            super.dispatchTouchEvent(cancel); cancel.recycle(); finishMotion(); suppressGesture=true
        }
        if(suppressGesture) return true
        return super.dispatchTouchEvent(event)
    }
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX=event.x; downY=event.y; dragging=false; cancelled=false }
            MotionEvent.ACTION_POINTER_DOWN -> cancelled=true
            MotionEvent.ACTION_MOVE -> {
                if(abs(event.y-downY)>slop && abs(event.y-downY)>abs(event.x-downX)) cancelled=true
                if(!cancelled && abs(event.x-downX)>slop && abs(event.x-downX)>abs(event.y-downY)*1.3f) {
                    dragging=true; animator?.cancel(); animator=null; parent?.requestDisallowInterceptTouchEvent(true)
                    tabs.forEach { release(it) }; return true
                }
            }
        }
        return dragging
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if(!dragging) return super.onTouchEvent(event)
        when(event.actionMasked) {
            MotionEvent.ACTION_MOVE -> if(PlayerMotion.allowed(context) && width>0) { position=(event.x/(width/2f)-.5f).coerceIn(0f,1f); travel=.15f; invalidate() }
            MotionEvent.ACTION_POINTER_DOWN,MotionEvent.ACTION_CANCEL -> { dragging=false; animateTo(navigation.visual(rtl).toFloat(),true); parent?.requestDisallowInterceptTouchEvent(false) }
            MotionEvent.ACTION_UP -> {
                dragging=false; parent?.requestDisallowInterceptTouchEvent(false)
                val index=if(event.y in 0f..height.toFloat()) DockNavigation.indexAt(event.x,width,rtl) else null
                if(index!=null && index!=navigation.selected) request(index) else animateTo(navigation.visual(rtl).toFloat(),true)
            }
        }
        return true
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if(width<=0 || height<=0) return
        val edge=if(floating) d(1) else 0f
        val radius=if(!floating) 0f else if(theme.style=="retro") d(14) else d(28)
        rect.set(edge,edge,width-edge,height-edge)
        paint.style=Paint.Style.FILL; paint.color=theme.surface
        canvas.drawRoundRect(rect,radius,radius,paint)
        paint.style=Paint.Style.STROKE; paint.strokeWidth=d(1); paint.color=alpha(theme.muted,55)
        if(floating) canvas.drawRoundRect(rect,radius,radius,paint) else canvas.drawLine(0f,.5f,width.toFloat(),.5f,paint)
        val inset=d(6); val half=width/2f; val extra=d(5)*travel
        rect.set((inset+position*half-extra).coerceAtLeast(inset),inset,(half*(position+1)-inset+extra).coerceAtMost(width-inset),height-inset)
        val lensRadius=if(theme.style=="retro") d(10) else min(d(22),rect.height()/2)
        paint.style=Paint.Style.FILL
        paint.shader=if(theme.style=="glass" || theme.style=="chrome") lensFill else null
        paint.color=alpha(theme.accent,if(theme.style=="retro") 32 else 38)
        canvas.drawRoundRect(rect,lensRadius,lensRadius,paint)
        paint.shader=null; paint.style=Paint.Style.STROKE; paint.strokeWidth=d(1); paint.color=alpha(theme.accent,if(theme.style=="glass") 135 else 85)
        canvas.drawRoundRect(rect,lensRadius,lensRadius,paint); paint.style=Paint.Style.FILL
    }
    private fun alpha(color: Int,value: Int)=(color and 0xffffff) or (value shl 24)
}
