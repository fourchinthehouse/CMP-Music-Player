package app.luma.player

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.*

fun Context.dp(value: Int)=(value*resources.displayMetrics.density+.5f).toInt()
fun roundRect(color: Int,radius: Float)=GradientDrawable().apply { setColor(color); cornerRadius=radius }

class AmbientView(context: Context): View(context) {
    var theme=PlayerTheme(); set(value) { field=value; refreshColors(); invalidate() }
    var moving=false; set(value) { if(field!=value) { field=value; lastFrame=0; invalidate() } }
    private var colors=intArrayOf(0xff4e7670.toInt(),0xff6d6652.toInt(),0xff284d54.toInt())
    private var sourceColors: IntArray?=null
    private var gradients=emptyArray<RadialGradient>()
    private val matrix=Matrix()
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val blit=Paint(Paint.FILTER_BITMAP_FLAG)
    private val destination=Rect()
    private var buffer: Bitmap?=null
    private var bufferCanvas: Canvas?=null
    private var motionTime=0L
    private var lastFrame=0L
    private fun refreshColors() {
        colors=sourceColors?.map { ArtworkPalette.mix(theme.background,it,.36f) }?.toIntArray() ?: intArrayOf(theme.surface,theme.accent,theme.surface)
        rebuildGradients()
    }
    private fun rebuildGradients() {
        val radius=maxOf(1f,max(buffer?.width ?: 1,buffer?.height ?: 1)*.8f)
        gradients=Array(3) { i -> RadialGradient(0f,0f,radius,intArrayOf(colors[i],Color.TRANSPARENT),null,Shader.TileMode.CLAMP) }
    }
    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) {
        val scale=128f/maxOf(1,w,h)
        buffer=Bitmap.createBitmap(maxOf(1,(w*scale).toInt()),maxOf(1,(h*scale).toInt()),Bitmap.Config.ARGB_8888)
        bufferCanvas=Canvas(buffer!!); destination.set(0,0,w,h); rebuildGradients()
    }
    fun artwork(bitmap: Bitmap?) {
        sourceColors=if(bitmap==null) null else IntArray(3) { zone ->
            var r=0; var g=0; var b=0; var n=0
            for(y in 0 until 8) for(x in 0 until 8) {
                val px=((zone/3f+x/24f)*bitmap.width).toInt().coerceAtMost(bitmap.width-1)
                val c=bitmap.getPixel(px,y*bitmap.height/8)
                r+=Color.red(c); g+=Color.green(c); b+=Color.blue(c); n++
            }
            Color.rgb(r/n,g/n,b/n)
        }
        refreshColors(); invalidate()
    }
    override fun onDraw(c: Canvas) {
        val layer=buffer ?: return
        val target=bufferCanvas ?: return
        target.drawColor(theme.background)
        if(moving && theme.backgroundMotion) {
            val now=android.os.SystemClock.uptimeMillis()
            if(lastFrame>0) motionTime+=(now-lastFrame).coerceAtMost(100)
            lastFrame=now
        }
        val t=if(theme.backgroundMotion) motionTime/6500.0 else 0.0
        for(i in 0..2) {
            val phase=t+i*2.1
            val x=layer.width*(.5+.35*sin(phase)).toFloat(); val y=layer.height*(.4+.35*cos(phase*.7)).toFloat()
            matrix.setTranslate(x,y); gradients[i].setLocalMatrix(matrix); paint.shader=gradients[i]
            paint.alpha=175; target.drawRect(0f,0f,layer.width.toFloat(),layer.height.toFloat(),paint)
        }
        paint.shader=null; paint.color=theme.background; paint.alpha=75
        target.drawRect(0f,0f,layer.width.toFloat(),layer.height.toFloat(),paint); paint.alpha=255
        c.drawBitmap(layer,null,destination,blit)
        if(theme.style=="retro") {
            paint.color=theme.accent; paint.alpha=8; paint.strokeWidth=1f
            var y=0f
            while(y<height) { c.drawLine(0f,y,width.toFloat(),y,paint); y+=context.dp(4) }
            paint.alpha=255
        }
        if(moving && theme.backgroundMotion && isShown) postInvalidateOnAnimation()
    }
}

class CoverView(context: Context): View(context) {
    var animationsEnabled=false
    private var previous: Bitmap?=null
    private var previousShader: BitmapShader?=null
    private var currentShader: BitmapShader?=null
    private val imageMatrix=Matrix()
    private var blend=1f
    private var fade: ValueAnimator?=null
    var bitmap: Bitmap?=null
        set(value) {
            if(field===value) return
            val old=field
            fade?.cancel()
            previous=if(animationsEnabled && isShown) old else null
            previousShader=if(previous!=null) currentShader else null
            field=value
            currentShader=value?.let { BitmapShader(it,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP) }
            blend=if(previous!=null && value!=null) 0f else 1f
            if(blend==1f) { previous=null; previousShader=null }
            if(blend==0f) fade=ValueAnimator.ofFloat(0f,1f).apply {
                duration=when(theme.style) { "retro" -> 280; "glass" -> 480; "chrome" -> 380; else -> 420 }; interpolator=PlayerMotion.ease
                addUpdateListener { blend=it.animatedValue as Float; if(blend>=1f) { previous=null; previousShader=null }; invalidate() }
                start()
            }
            invalidate()
        }
    fun finishMotion() { fade?.cancel(); fade=null; previous=null; previousShader=null; blend=1f; invalidate() }
    override fun onDetachedFromWindow() { finishMotion(); super.onDetachedFromWindow() }
    var theme=PlayerTheme(); set(value) { field=value; invalidate() }
    private val p=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect=RectF()
    override fun onDraw(c: Canvas) {
        val size=min(width,height).toFloat(); val x=(width-size)/2; val y=(height-size)/2
        rect.set(x,y,x+size,y+size)
        val radius=context.dp(theme.coverRadius).toFloat()
        val image=bitmap
        if(image!=null) {
            fun drawImage(bitmap: Bitmap,shader: BitmapShader,alpha: Int) {
                val scale=size/min(bitmap.width,bitmap.height)
                imageMatrix.setScale(scale,scale)
                imageMatrix.postTranslate(x+(size-bitmap.width*scale)/2,y+(size-bitmap.height*scale)/2)
                shader.setLocalMatrix(imageMatrix)
                p.shader=shader; p.alpha=alpha
                c.drawRoundRect(rect,radius,radius,p)
                p.shader=null; p.alpha=255
            }
            val old=previous; val oldShader=previousShader
            if(old!=null && oldShader!=null && blend<1f) drawImage(old,oldShader,255)
            currentShader?.let { drawImage(image,it,(255*blend).toInt()) }
        } else {
            p.shader=LinearGradient(x,y,x+size,y+size,intArrayOf(theme.surface,theme.background),null,Shader.TileMode.CLAMP)
            c.drawRoundRect(rect,radius,radius,p); p.shader=null
            c.save(); c.clipRect(rect)
            p.style=Paint.Style.STROKE; p.strokeWidth=context.dp(1).toFloat(); p.color=theme.accent
            for(i in 1..8) { p.alpha=15+i*6; c.drawCircle(x+size*.5f,y+size*.5f,size*(.08f+i*.06f),p) }
            p.style=Paint.Style.FILL; p.alpha=255
            for(i in 0..3) {
                val h=size*floatArrayOf(.12f,.26f,.36f,.18f)[i]
                c.drawRoundRect(x+size*(.36f+i*.075f),y+(size-h)/2,x+size*(.39f+i*.075f),y+(size+h)/2,size*.015f,size*.015f,p)
            }
            c.restore()
        }
        if(theme.style=="glass" || theme.style=="chrome" || theme.style=="retro") {
            p.style=Paint.Style.STROKE; p.strokeWidth=context.dp(1).toFloat()
            p.color=theme.text; p.alpha=if(theme.style=="chrome") 150 else 55
            c.drawRoundRect(rect.left+1,rect.top+1,rect.right-1,rect.bottom-1,radius,radius,p)
            p.alpha=255; p.style=Paint.Style.FILL
        }
    }
}

class SpectrumView(context: Context): View(context) {
    var source: Spectrum?=null
    var running=false; set(value) { field=value; invalidate() }
    var theme=PlayerTheme(); set(value) { if(field!=value) { field=value; rebuildGradient(); invalidate() } }
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private var gradient: LinearGradient?=null
    private fun rebuildGradient() { gradient=LinearGradient(0f,0f,0f,maxOf(1f,height.toFloat()-context.dp(5)),theme.accent,theme.surface,Shader.TileMode.CLAMP) }
    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) { rebuildGradient() }
    private val levels=FloatArray(32)
    private var previousFrame=0L
    override fun onDraw(c: Canvas) {
        if(!theme.visualizer) return
        val now=android.os.SystemClock.uptimeMillis()
        val delta=if(previousFrame==0L) 16.666f else (now-previousFrame).coerceIn(1,64).toFloat()
        previousFrame=now
        val data=if(running) source?.bars else null
        val step=width/32f; val bottom=height.toFloat()-context.dp(5)
        val attack=MotionTiming.response(.96f,delta)
        val release=MotionTiming.response(.52f,delta)
        p.shader=gradient
        for(i in 0..31) {
            val target=data?.get(i) ?: 0f
            levels[i]+=(target-levels[i])*(if(target>levels[i]) attack else release)
            val h=max(context.dp(2).toFloat(),levels[i]*(height-context.dp(10)))
            c.drawRoundRect(i*step+step*.22f,bottom-h,i*step+step*.78f,bottom,step*.25f,step*.25f,p)
        }
        p.shader=null
        if(theme.style=="retro") {
            p.color=theme.background; p.strokeWidth=context.dp(1).toFloat(); p.alpha=150
            var y=bottom-context.dp(4)
            while(y>0) { c.drawLine(0f,y,width.toFloat(),y,p); y-=context.dp(4) }
            p.alpha=255
        }
        if(isShown && (running || levels.any { it>.01f })) postInvalidateOnAnimation()
    }
}

class IconView(context: Context,kind: String): View(context) {
    var kind=kind; set(value) { if(field!=value) { field=value; invalidate() } }
    var tint=Color.WHITE; set(value) { field=value; invalidate() }
    var active=false; set(value) { field=value; invalidate() }
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    init { isClickable=true; isFocusable=true }
    override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if(kind=="repeat" || kind=="shuffle") { info.isCheckable=true; info.isChecked=isSelected }
    }
    override fun onDraw(canvas: Canvas) {
        val c=canvas; c.save()
        val size=min(width,height).toFloat()*.52f
        c.translate((width-size)/2,(height-size)/2); c.scale(size/24,size/24)
        p.color=tint; p.strokeWidth=1.7f; p.strokeCap=Paint.Cap.ROUND; p.strokeJoin=Paint.Join.ROUND; p.style=Paint.Style.STROKE
        fun line(a: Float,b: Float,d: Float,e: Float)=c.drawLine(a,b,d,e,p)
        fun path(vararg xy: Float) { val path=Path(); path.moveTo(xy[0],xy[1]); for(i in 2 until xy.size step 2) path.lineTo(xy[i],xy[i+1]); c.drawPath(path,p) }
        when(kind) {
            "back" -> { path(14f,5f,7f,12f,14f,19f); line(7f,12f,21f,12f) }
            "chevron" -> path(9f,6f,15f,12f,9f,18f)
            "refresh" -> { c.drawArc(RectF(4f,4f,20f,20f),45f,280f,false,p); path(19f,3f,20f,9f,14f,8f) }
            "extra" -> { path(12f,3f,14.5f,9.5f,21f,12f,14.5f,14.5f,12f,21f,9.5f,14.5f,3f,12f,9.5f,9.5f,12f,3f) }
            "info" -> { c.drawCircle(12f,12f,9f,p); line(12f,11f,12f,17f); c.drawCircle(12f,7f,.6f,p) }
            "search" -> { canvas.drawCircle(10.5f,10.5f,5.5f,p); line(14.5f,14.5f,20f,20f) }
            "close" -> { line(6f,6f,18f,18f); line(18f,6f,6f,18f) }
            "play" -> { p.style=Paint.Style.FILL; val path=Path(); path.moveTo(8f,4f); path.lineTo(20f,12f); path.lineTo(8f,20f); path.close(); c.drawPath(path,p) }
            "pause" -> { p.style=Paint.Style.FILL; c.drawRoundRect(6f,4f,10f,20f,1f,1f,p); c.drawRoundRect(14f,4f,18f,20f,1f,1f,p) }
            "next","previous" -> {
                if(kind=="previous") { c.translate(24f,0f); c.scale(-1f,1f) }
                p.style=Paint.Style.FILL; val path=Path(); path.moveTo(5f,5f); path.lineTo(16f,12f); path.lineTo(5f,19f); path.close(); c.drawPath(path,p); c.drawRoundRect(17f,5f,19f,19f,1f,1f,p)
            }
            "library" -> { c.drawRoundRect(3f,4f,8f,20f,1f,1f,p); c.drawRoundRect(11f,4f,16f,20f,1f,1f,p); line(19f,5f,22f,19f) }
            "eq" -> { for(i in 0..2) { val x=5f+i*7; val y=floatArrayOf(8f,16f,6f)[i]; line(x,3f,x,y-2); line(x,y+2,x,21f); c.drawCircle(x,y,2f,p) } }
            "theme" -> { c.drawCircle(12f,12f,9f,p); p.style=Paint.Style.FILL; c.drawCircle(9f,8f,1.4f,p); c.drawCircle(15f,7f,1.4f,p); c.drawCircle(18f,12f,1.4f,p); c.drawCircle(7f,14f,1.4f,p) }
            "settings" -> { for(i in 0..2) { c.drawCircle(5f+i*7,12f,1.6f,p) } }
            "shuffle" -> { path(3f,6f,6f,6f,18f,18f,22f,18f); path(18f,14f,22f,18f,18f,22f); path(3f,18f,6f,18f,10f,14f); path(14f,10f,18f,6f,22f,6f); path(18f,2f,22f,6f,18f,10f) }
            "repeat" -> { path(5f,8f,5f,6f,20f,6f,17f,3f); path(20f,6f,17f,9f); path(19f,16f,19f,18f,4f,18f,7f,21f); path(4f,18f,7f,15f); if(active) { p.style=Paint.Style.FILL; c.drawCircle(12f,12f,2f,p) } }
        }
        c.restore()
    }
}
