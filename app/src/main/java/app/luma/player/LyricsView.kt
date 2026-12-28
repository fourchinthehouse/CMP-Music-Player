package app.luma.player

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

class LyricsView(context: Context): View(context) {
    var onSeek: ((Long)->Unit)?=null
    var onBlankTap: (() -> Unit)?=null
    private var options=LyricsOptions(active=Color.WHITE,inactive=Color.LTGRAY)
    private var style="tonal"
    var onBrowse: ((Boolean)->Unit)?=null
    private var document=LyricsDocument(emptyList(),"")
    private var layouts=emptyList<StaticLayout>()
    private var tops=FloatArray(0)
    private var cueTimes=emptyList<Long>()
    private var total=0f
    private var offset=0f
    private var active=-1
    private var shift: ValueAnimator?=null
    private var downY=0f
    private var lastY=0f
    private var moved=false
    private var browsing=false
    private var lastPosition=0L
    private val follow=Runnable { browsing=false; onBrowse?.invoke(false); center(true) }
    init { isClickable=true; isFocusable=true; contentDescription="Текст песни. Нажмите строку, чтобы перейти к ней." }
    fun configure(value: LyricsOptions,themeStyle: String) {
        val geometry=value.font!=options.font || value.family!=options.family || value.spacing!=options.spacing || value.alignment!=options.alignment || style!=themeStyle
        options=value; style=themeStyle
        if(geometry) { rebuild(); if(!browsing) center(false) }
        invalidate()
    }
    private fun centerY()=paddingTop+(height-paddingTop-paddingBottom)*.5f
    fun finishMotion() { shift?.cancel(); shift=null; removeCallbacks(follow); if(!browsing && options.follow) center(false) }
    fun resumeMotion() { if(browsing && options.follow && document.synced) postDelayed(follow,5000) }
    fun setDocument(value: LyricsDocument) { shift?.cancel(); removeCallbacks(follow); document=value; contentDescription=if(value.synced) "Текст песни. До начала вокала." else value.plain.take(12000); active=-1; browsing=false; offset=0f; rebuild(); center(false); position(lastPosition); invalidate() }
    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) { rebuild(); center(false) }
    @Suppress("DEPRECATION") private fun rebuild() {
        if(width<=0) return
        val lines=if(document.synced) document.cues.map { it.text.ifBlank { "•••" } } else document.plain.lines()
        cueTimes=document.cues.map { it.timeMs }
        val paint=TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize=options.font*resources.displayMetrics.scaledDensity
            val family=when(options.family) { 1 -> "sans-serif-medium"; 2 -> "serif"; 3 -> "monospace"; else -> if(this@LyricsView.style=="retro") "monospace" else "sans-serif-medium" }
            typeface=android.graphics.Typeface.create(family,android.graphics.Typeface.NORMAL)
        }
        layouts=lines.map { line ->
            val rtl=!java.text.Bidi(line,java.text.Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT).baseIsLeftToRight()
            val alignment=when(options.alignment) { 1 -> Layout.Alignment.ALIGN_CENTER; 2 -> if(rtl) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_OPPOSITE; else -> if(rtl) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL }
            StaticLayout(line,paint,maxOf(1,width-paddingLeft-paddingRight),alignment,1.15f,0f,false)
        }
        tops=FloatArray(layouts.size); total=0f
        layouts.forEachIndexed { i,layout ->
            tops[i]=total; total+=layout.height
            if(i<layouts.lastIndex) total+=context.dp(options.spacing)
        }
        if(!document.synced) {
            val range=scrollRange()
            offset=if(browsing) offset.coerceIn(range.first,range.second) else range.first
        }
    }
    private fun scrollRange(): Pair<Float,Float> {
        if(layouts.isEmpty()) return 0f to 0f
        if(document.synced) {
            val first=layouts.first().height/2f-centerY()
            val last=tops.last()+layouts.last().height/2f-centerY()
            return first to maxOf(first,last)
        }
        val available=(height-paddingTop-paddingBottom).coerceAtLeast(0)
        if(total<=available) {
            val centered=-paddingTop-(available-total)/2f
            return centered to centered
        }
        return -paddingTop.toFloat() to maxOf(-paddingTop.toFloat(),total-height+paddingBottom)
    }
    fun position(ms: Long) {
        lastPosition=ms
        val index=document.indexAt(ms)
        if(index!=active) {
            active=index
            contentDescription=if(index>=0) "Текст песни. Строка ${index+1} из ${document.cues.size}. ${document.cues[index].text}" else "Текст песни. До начала вокала."
            if(!browsing && options.follow) center(true); invalidate()
        }
    }
    fun resumeFollowing() { removeCallbacks(follow); follow.run() }
    private fun center(animated: Boolean) {
        if(!document.synced || layouts.isEmpty()) return
        val index=active.coerceAtLeast(0).coerceAtMost(layouts.lastIndex)
        val target=tops[index]+layouts[index].height/2f-centerY()
        shift?.cancel()
        if(animated && options.motion && isShown && PlayerMotion.allowed(context)) {
            shift=ValueAnimator.ofFloat(offset,target).apply {
                duration=options.duration.toLong(); interpolator=PlayerMotion.ease
                addUpdateListener { offset=it.animatedValue as Float; invalidate() }; start()
            }
        } else { offset=target; invalidate() }
    }
    override fun onDraw(canvas: Canvas) {
        val clipping=canvas.save(); canvas.clipRect(paddingLeft,paddingTop,width-paddingRight,height-paddingBottom)
        val first=tops.binarySearch(offset+paddingTop)
        for(i in (if(first>=0) first else (-first-2).coerceAtLeast(0)) until layouts.size) {
            val layout=layouts[i]; val y=tops[i]-offset
            if(y>height-paddingBottom) break
            if(y+layout.height<paddingTop) continue
            val distance=abs(y+layout.height/2f-centerY())/maxOf(1f,height*.65f)
            val focus=if(document.synced) (1f-distance).coerceIn(0f,1f) else 1f
            layout.paint.color=if(document.synced && i==active) options.active else options.inactive
            layout.paint.alpha=if(!document.synced || i==active) 255 else (90+focus*120).toInt()
            val saved=canvas.save(); canvas.translate(paddingLeft.toFloat(),y)
            val scale=if(document.synced) .92f+.08f*focus else 1f
            canvas.scale(scale,scale,when(options.alignment) { 1 -> (width-paddingLeft-paddingRight)/2f; 2 -> (width-paddingLeft-paddingRight).toFloat(); else -> 0f },layout.height/2f); layout.draw(canvas); canvas.restoreToCount(saved)
        }
        canvas.restoreToCount(clipping)
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { shift?.cancel(); removeCallbacks(follow); downY=event.y; lastY=event.y; moved=false; parent?.requestDisallowInterceptTouchEvent(true); return true }
            MotionEvent.ACTION_MOVE -> {
                if(abs(event.y-downY)>context.dp(5)) moved=true
                if(moved) { browsing=true; onBrowse?.invoke(true); val range=scrollRange(); offset=(offset+lastY-event.y).coerceIn(range.first,range.second); invalidate() }
                lastY=event.y; return true
            }
            MotionEvent.ACTION_UP -> {
                if(!moved) {
                    performClick()
                    val line=if(document.synced && options.tapSeek && event.y>=paddingTop && event.y<=height-paddingBottom && event.x>=paddingLeft && event.x<=width-paddingRight) layouts.indices.firstOrNull { event.y+offset in tops[it]..(tops[it]+layouts[it].height+context.dp(options.spacing)) } else null
                    if(line!=null) { onSeek?.invoke(cueTimes[line]); resumeFollowing() } else onBlankTap?.invoke()
                } else if(document.synced && options.follow) postDelayed(follow,5000)
                return true
            }
            MotionEvent.ACTION_CANCEL -> { if(document.synced && browsing && options.follow) postDelayed(follow,5000); return true }
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
    override fun onDetachedFromWindow() { shift?.cancel(); removeCallbacks(follow); super.onDetachedFromWindow() }
}
