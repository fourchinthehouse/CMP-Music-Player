package app.luma.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache

/** One random choice per song and style; shared by the screen and media notification. */
object StockArtwork {
    private var currentSong=""
    private val choices=HashMap<String,Int>()
    private val cycles=HashMap<String,StockCycle>()
    private val cache=object: LruCache<String,Bitmap>(3*1024*1024) {
        override fun sizeOf(key: String,value: Bitmap)=value.byteCount
    }
    @Synchronized fun forSong(context: Context,song: Song,theme: PlayerTheme): Bitmap? {
        if(currentSong!=song.uri.toString()) { currentSong=song.uri.toString(); choices.clear() }
        val group=when(theme.style) { "glass" -> "prism"; "retro" -> "tape"; "chrome" -> "orbit"; else -> "flux" }
        val index=choices.getOrPut(group) { cycles.getOrPut(group) { StockCycle(9) }.next() }
        val path="stock/$group/$index.jpg"
        cache.get(path)?.let { return it }
        return runCatching { context.assets.open(path).use { BitmapFactory.decodeStream(it) } }.getOrNull()?.also { cache.put(path,it) }
    }
}
