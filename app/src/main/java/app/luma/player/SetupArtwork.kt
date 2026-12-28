package app.luma.player

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.*

/** Lightweight native artwork; no downloaded assets, loop or background worker. */
class SetupArtwork(context: Context,var theme: PlayerTheme): View(context) {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val side=min(width,height)*.79f; val x=width/2f; val y=height/2f
        paint.shader=RadialGradient(x,y,side*.65f,intArrayOf((theme.accent and 0xffffff) or 0x24000000,theme.background),null,Shader.TileMode.CLAMP)
        c.drawCircle(x,y,side*.65f,paint); paint.shader=null
        paint.shader=LinearGradient(x-side/2,y-side/2,x+side/2,y+side/2,intArrayOf(theme.surface,theme.background),null,Shader.TileMode.CLAMP)
        c.drawCircle(x,y,side*.45f,paint); paint.shader=null
        paint.style=Paint.Style.STROKE; paint.strokeWidth=resources.displayMetrics.density
        for(i in 0..5) { paint.color=(theme.muted and 0xffffff) or 0x26000000; c.drawCircle(x,y,side*(.24f+i*.034f),paint) }
        paint.style=Paint.Style.FILL; paint.color=theme.accent
        c.drawCircle(x,y,side*.14f,paint)
        paint.color=theme.background; c.drawCircle(x,y,side*.025f,paint)
        paint.style=Paint.Style.STROKE; paint.strokeWidth=resources.displayMetrics.density*2
        paint.strokeCap=Paint.Cap.ROUND; paint.color=theme.text
        c.drawArc(RectF(x-side*.45f,y-side*.45f,x+side*.45f,y+side*.45f),218f,48f,false,paint)
        paint.style=Paint.Style.FILL
    }
}
