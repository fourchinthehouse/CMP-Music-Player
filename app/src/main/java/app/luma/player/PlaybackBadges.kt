package app.luma.player

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.View

/** Finite, interruption-safe animation; it never changes the player column's layout. */
class PlaybackBadges(context: Context): View(context) {
    private val ink=TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize=11f*resources.displayMetrics.scaledDensity; typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL) }
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private var animator: ValueAnimator?=null
    private var quality: String?=null
    private var effects=""
    private var reserveQuality=false
    private var effectText=""
    private var oldEffect=""
    private var oldOpacity=0f
    private var qw=0f
    private var ew=0f
    private var qa=0f
    private var ea=0f
    private var targetQw=0f
    private var targetEw=0f
    private var targetQa=0f
    private var targetEa=0f
    var style="tonal"
        set(value) { if(field==value) return; field=value; ink.typeface=Typeface.create(if(value=="retro") "monospace" else "sans-serif-medium",Typeface.NORMAL); updateTargets(); finishMotion() }

    fun labels(quality: String?,effects: String,animate: Boolean,reserveQuality: Boolean=false) {
        if(this.quality==quality && this.effects==effects && this.reserveQuality==reserveQuality) return
        val effectsChanged=this.effects!=effects
        this.quality=quality; this.effects=effects
        this.reserveQuality=reserveQuality
        if(effectsChanged) {
            oldEffect=if(effects.isNotEmpty() && effectText!=effects && ea>0f) effectText else ""
            oldOpacity=if(oldEffect.isNotEmpty()) ea else 0f
            if(effects.isNotEmpty()) effectText=effects
        }
        contentDescription=listOfNotNull(quality?.let { "Класс качества $it" },effects.takeIf { it.isNotEmpty() }?.let { "Эффекты: $it" }).joinToString(". ")
        importantForAccessibility=if(contentDescription.isNullOrEmpty()) IMPORTANT_FOR_ACCESSIBILITY_NO else IMPORTANT_FOR_ACCESSIBILITY_YES
        updateTargets()
        if(!effectsChanged) {
            // Metadata can arrive while a real effects transition is running. Do not restart it.
            if(animator?.isRunning!=true) finishMotion() else invalidate()
            return
        }
        animator?.cancel(); animator=null
        if(!animate || !isAttachedToWindow || width==0 || !PlayerMotion.allowed(context)) { finishMotion(); return }
        val fromQw=qw; val fromEw=ew; val fromQa=qa; val fromEa=ea; val fromOld=oldOpacity
        animator=ValueAnimator.ofFloat(0f,1f).apply {
            duration=320; interpolator=PlayerMotion.ease
            addUpdateListener {
                val f=it.animatedValue as Float
                qw=fromQw+(targetQw-fromQw)*f; ew=fromEw+(targetEw-fromEw)*f
                qa=fromQa+(targetQa-fromQa)*f; ea=fromEa+(targetEa-fromEa)*f
                oldOpacity=fromOld*(1-f); invalidate()
            }; start()
        }
    }
    private fun updateTargets() {
        targetQa=if(quality==null) 0f else 1f; targetEa=if(effects.isEmpty()) 0f else 1f
        targetQw=if(quality==null && !reserveQuality) 0f else maxOf(context.dp(36).toFloat(),maxOf(ink.measureText("HQ"),ink.measureText("MQ"),ink.measureText("LQ"))+context.dp(16))
        val available=(width-targetQw-if(targetQw>0f) context.dp(8) else 0).coerceAtLeast(0f)
        targetEw=if(effects.isEmpty()) 0f else minOf(available,ink.measureText(effects)+context.dp(16))
    }
    fun finishMotion() {
        animator?.cancel(); animator=null
        qw=targetQw; ew=targetEw; qa=targetQa; ea=targetEa; oldOpacity=0f; invalidate()
    }
    override fun onMeasure(widthMeasureSpec: Int,heightMeasureSpec: Int) {
        val h=maxOf(context.dp(28),(ink.fontMetrics.descent-ink.fontMetrics.ascent+context.dp(8)).toInt())
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec),resolveSize(h,heightMeasureSpec))
    }
    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) { updateTargets(); finishMotion() }
    override fun onDraw(canvas: Canvas) {
        val gap=context.dp(8)*minOf(if(reserveQuality) 1f else qa,ea)
        val row=BadgeLayout.row(width.toFloat(),qw,ew,gap)
        fun badge(left: Float,w: Float,alpha: Float,value: String,previous: String="",previousAlpha: Float=0f) {
            if(w<1f || alpha<=.001f) return
            val top=.5f*resources.displayMetrics.density; val bottom=height-top
            paint.style=Paint.Style.FILL; paint.color=0x18000000; paint.alpha=(24*alpha).toInt()
            canvas.drawRoundRect(left,top,left+w,bottom,context.dp(8).toFloat(),context.dp(8).toFloat(),paint)
            paint.style=Paint.Style.STROKE; paint.strokeWidth=resources.displayMetrics.density; paint.color=0xd9ffffff.toInt(); paint.alpha=(217*alpha).toInt()
            canvas.drawRoundRect(left,top,left+w,bottom,context.dp(8).toFloat(),context.dp(8).toFloat(),paint)
            val checkpoint=canvas.save(); canvas.clipRect(left+context.dp(4),0f,left+w-context.dp(4),height.toFloat())
            fun label(text: String,a: Float) {
                if(a<=.001f) return
                val fitting=TextUtils.ellipsize(text,ink,(w-context.dp(16)).coerceAtLeast(0f),TextUtils.TruncateAt.END).toString()
                ink.color=0xd9ffffff.toInt(); ink.alpha=(217*a.coerceIn(0f,1f)).toInt()
                canvas.drawText(fitting,left+(w-ink.measureText(fitting))/2f,height/2f-(ink.fontMetrics.ascent+ink.fontMetrics.descent)/2f,ink)
            }
            label(value,alpha*(1-previousAlpha)); if(previous.isNotEmpty()) label(previous,previousAlpha)
            canvas.restoreToCount(checkpoint)
        }
        // Keep the outline while metadata loads; only the quality letters disappear.
        badge(row.qualityLeft,qw,if(reserveQuality) 1f else qa,quality.orEmpty())
        badge(row.effectsLeft,ew,ea,effectText,oldEffect,oldOpacity)
    }
    override fun onDetachedFromWindow() { finishMotion(); super.onDetachedFromWindow() }
}
