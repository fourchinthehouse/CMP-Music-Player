package app.luma.player

import android.graphics.Bitmap

object ArtworkThemes {
    fun resolve(base: PlayerTheme,bitmap: Bitmap?): PlayerTheme {
        if(!base.coverColors) return base
        val colors=runCatching {
            bitmap?.let { image -> ArtworkPalette.extract(IntArray(324) { i -> image.getPixel(i%18*image.width/18,i/18*image.height/18) },base.style) }
        }.getOrNull() ?: return base
        return base.copy(background=colors.background,surface=colors.surface,text=colors.text,muted=colors.muted,accent=colors.accent)
    }
}
