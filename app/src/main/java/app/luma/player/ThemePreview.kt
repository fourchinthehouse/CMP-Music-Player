package app.luma.player

import android.content.Context
import android.graphics.*
import android.view.View
import android.widget.FrameLayout

class ThemePreview(context: Context,private val theme: PlayerTheme): View(context) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(canvas: Canvas) {
        val w=width.toFloat(); val h=height.toFloat()
        paint.color=theme.surface
        val frameRadius=context.dp(if(theme.style=="retro") 2 else 8).toFloat()
        canvas.drawRoundRect(0f,0f,w,h,frameRadius,frameRadius,paint)
        paint.shader=LinearGradient(0f,0f,w,h*.65f,intArrayOf(theme.accent,theme.surface,theme.background),null,Shader.TileMode.CLAMP)
        val radius=context.dp(theme.coverRadius).toFloat()*.25f
        canvas.drawRoundRect(w*.13f,h*.08f,w*.87f,h*.64f,radius,radius,paint)
        paint.shader=null
        if(theme.style=="retro") {
            paint.color=theme.background; paint.alpha=170
            canvas.drawCircle(w*.36f,h*.36f,w*.09f,paint); canvas.drawCircle(w*.64f,h*.36f,w*.09f,paint)
            paint.alpha=255
        } else if(theme.style=="glass" || theme.style=="chrome") {
            paint.style=Paint.Style.STROKE; paint.strokeWidth=resources.displayMetrics.density*.7f; paint.color=theme.text; paint.alpha=if(theme.style=="chrome") 160 else 75
            canvas.drawRoundRect(w*.13f,h*.08f,w*.87f,h*.64f,radius,radius,paint)
            paint.style=Paint.Style.FILL; paint.alpha=255
        }
        paint.shader=null; paint.color=theme.text
        canvas.drawRoundRect(w*.24f,h*.70f,w*.76f,h*.73f,2f,2f,paint)
        paint.color=theme.muted
        canvas.drawRoundRect(w*.34f,h*.77f,w*.66f,h*.79f,2f,2f,paint)
        paint.color=theme.accent
        val controlRadius=w*when(theme.style) { "retro" -> .025f; "chrome" -> .04f; else -> .065f }
        canvas.drawRoundRect(w*.435f,h*.90f-w*.065f,w*.565f,h*.90f+w*.065f,controlRadius,controlRadius,paint)
    }
}

/** Keep the complete player reachable even in short landscape/multi-window viewports. */
class FitPlayerFrame(context: Context): FrameLayout(context) {
    var fitToContent=false
    var minimumContentWidth=0
    var maximumContentWidth=Int.MAX_VALUE
    private var factor=1f
    override fun onMeasure(widthMeasureSpec: Int,heightMeasureSpec: Int) {
        val viewportWidth=MeasureSpec.getSize(widthMeasureSpec)
        val w=minOf(viewportWidth,maximumContentWidth)
        val h=MeasureSpec.getSize(heightMeasureSpec)
        val desired=if(fitToContent) {
            var minimum=0
            for(i in 0 until childCount) {
                val child=getChildAt(i)
                child.measure(MeasureSpec.makeMeasureSpec(maxOf(w,minimumContentWidth),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED))
                minimum=maxOf(minimum,child.measuredHeight)
            }
            minimum.toFloat()
        } else context.dp(360)+context.dp(100)*(resources.configuration.fontScale.coerceAtLeast(1f)-1f)
        factor=PlayerLayout.fitScale(w,h,minimumContentWidth.toFloat(),desired)
        for(i in 0 until childCount) getChildAt(i).measure(
            MeasureSpec.makeMeasureSpec((w/factor).toInt(),MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec((h/factor).toInt(),MeasureSpec.EXACTLY))
        setMeasuredDimension(viewportWidth,h)
    }
    override fun onLayout(changed: Boolean,l: Int,t: Int,r: Int,b: Int) {
        for(i in 0 until childCount) getChildAt(i).apply {
            pivotX=0f; pivotY=0f; scaleX=factor; scaleY=factor
            val x=((r-l-measuredWidth*factor)/2f).toInt()
            layout(x,0,x+measuredWidth,measuredHeight)
        }
    }
}

/** Measure the square before layout; changing LayoutParams in onSizeChanged loses the first pass. */
class SquareArtworkFrame(context: Context): FrameLayout(context) {
    var maximumSide=context.dp(440)
    override fun onMeasure(widthMeasureSpec: Int,heightMeasureSpec: Int) {
        val w=MeasureSpec.getSize(widthMeasureSpec); val h=MeasureSpec.getSize(heightMeasureSpec)
        val side=minOf(w,h,maximumSide)
        for(i in 0 until childCount) getChildAt(i).measure(
            MeasureSpec.makeMeasureSpec(side,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(side,MeasureSpec.EXACTLY))
        setMeasuredDimension(w,h)
    }
    override fun onLayout(changed: Boolean,l: Int,t: Int,r: Int,b: Int) {
        for(i in 0 until childCount) getChildAt(i).apply {
            val x=(r-l-measuredWidth)/2; val y=(b-t-measuredHeight)/2
            layout(x,y,x+measuredWidth,y+measuredHeight)
        }
    }
}
