package app.luma.player

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.View
import android.view.ViewOutlineProvider
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.HapticFeedbackConstants
import android.os.SystemClock
import android.widget.FrameLayout

class ArtworkLyricsFrame(context: Context,val cover: CoverView): FrameLayout(context) {
    private val blurred=object: View(context) {
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val matrix=Matrix()
        private var image: Bitmap?=null
        private var shader: BitmapShader?=null
        private var shaderSource: Bitmap?=null
        fun image(value: Bitmap?) { image=value; shaderSource=value; shader=value?.let { BitmapShader(it,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP) }; invalidate() }
        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(Color.BLACK)
            val bitmap=image ?: cover.bitmap
            if(bitmap!=null && shaderSource!==bitmap) { shaderSource=bitmap; shader=BitmapShader(bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP) }
            if(bitmap!=null) {
                val scale=maxOf(width.toFloat()/bitmap.width,height.toFloat()/bitmap.height)
                matrix.setScale(scale,scale); matrix.postTranslate((width-bitmap.width*scale)/2,(height-bitmap.height*scale)/2)
                shader?.setLocalMatrix(matrix); paint.shader=shader; paint.alpha=255; canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),paint); paint.shader=null
            }
            paint.color=Color.BLACK; paint.alpha=dim*255/100
            canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),paint); paint.alpha=255
        }
    }
    val foreground=FrameLayout(context)
    var dim=65; set(value) { field=value; blurred.invalidate() }
    var radius=18; set(value) { field=value; invalidateOutline() }
    var opened=false; private set
    var onHold: (() -> Unit)?=null
    private var holding=false
    private var held=false
    private var downX=0f
    private var downY=0f
    private var downTime=0L
    private val slop=ViewConfiguration.get(context).scaledTouchSlop
    private val hold=Runnable { performHold() }
    private var animator: ValueAnimator?=null
    private var amount=0f
    init {
        clipToOutline=true
        contentDescription="Обложка. Удерживайте, чтобы вернуть обложку вместо текста."
        setOnLongClickListener { if(opened) { onHold?.invoke(); true } else false }
        outlineProvider=object: ViewOutlineProvider() { override fun getOutline(view: View,outline: Outline) { outline.setRoundRect(0,0,view.width,view.height,context.dp(radius).toFloat()) } }
        addView(cover,LayoutParams(-1,-1)); addView(blurred,LayoutParams(-1,-1)); addView(foreground,LayoutParams(-1,-1))
        foreground.visibility=GONE; blurred.visibility=GONE
    }
    fun image(value: Bitmap?)=blurred.image(value)
    fun open(value: Boolean,options: LyricsOptions) {
        opened=value; removeCallbacks(hold); holding=false; animator?.cancel()
        cover.visibility=VISIBLE
        foreground.visibility=VISIBLE; blurred.visibility=VISIBLE
        if(!value) { foreground.isEnabled=false; foreground.importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
        else { foreground.isEnabled=true; foreground.importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_AUTO }
        val end=if(value) 1f else 0f
        if(!options.motion || !PlayerMotion.allowed(context) || !isShown) { applyAmount(end); settle(); return }
        animator=ValueAnimator.ofFloat(amount,end).apply {
            duration=options.duration.toLong(); interpolator=PlayerMotion.ease
            addUpdateListener { applyAmount(it.animatedValue as Float) }
            addListener(object: AnimatorListenerAdapter() { override fun onAnimationEnd(animation: Animator) { if(amount==end) settle() } })
            start()
        }
    }
    private fun applyAmount(value: Float) {
        amount=value; blurred.alpha=value; foreground.alpha=value
        foreground.translationY=context.dp(8)*(1-value)
    }
    private fun settle() {
        foreground.visibility=if(opened) VISIBLE else GONE
        blurred.visibility=if(opened) VISIBLE else GONE
        cover.visibility=if(opened) INVISIBLE else VISIBLE
    }
    fun finishMotion() { removeCallbacks(hold); holding=false; animator?.cancel(); animator=null; applyAmount(if(opened) 1f else 0f); settle() }
    private fun performHold() {
        if(!holding || !opened) return
        holding=false; held=true
        val cancel=MotionEvent.obtain(downTime,SystemClock.uptimeMillis(),MotionEvent.ACTION_CANCEL,downX,downY,0)
        super.dispatchTouchEvent(cancel); cancel.recycle()
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onHold?.invoke()
    }
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if(event.actionMasked==MotionEvent.ACTION_DOWN) {
            removeCallbacks(hold); held=false; holding=opened
            downX=event.x; downY=event.y; downTime=event.downTime
            if(holding) postDelayed(hold,ViewConfiguration.getLongPressTimeout().toLong())
        } else if(held) {
            if(event.actionMasked==MotionEvent.ACTION_UP || event.actionMasked==MotionEvent.ACTION_CANCEL) held=false
            return true
        } else when(event.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> { removeCallbacks(hold); holding=false }
            MotionEvent.ACTION_MOVE -> if(kotlin.math.abs(event.x-downX)>slop || kotlin.math.abs(event.y-downY)>slop) { removeCallbacks(hold); holding=false }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> { removeCallbacks(hold); holding=false }
        }
        return super.dispatchTouchEvent(event)
    }
    override fun onDetachedFromWindow() { removeCallbacks(hold); holding=false; held=false; animator?.cancel(); animator=null; super.onDetachedFromWindow() }
}
