package app.luma.player

import android.graphics.*

object NotificationArtwork {
    fun fallback(theme: PlayerTheme): Bitmap = Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888).also { bitmap ->
        val canvas=Canvas(bitmap); val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawColor(theme.background)
        paint.shader=LinearGradient(0f,0f,256f,256f,intArrayOf(theme.surface,theme.accent),null,Shader.TileMode.CLAMP)
        canvas.drawRoundRect(24f,24f,232f,232f,theme.coverRadius.toFloat(),theme.coverRadius.toFloat(),paint)
        paint.shader=null; paint.color=theme.background
        canvas.drawCircle(128f,128f,62f,paint)
        paint.color=theme.accent; canvas.drawCircle(128f,128f,12f,paint)
    }
}
