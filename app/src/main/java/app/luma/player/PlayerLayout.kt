package app.luma.player

object PlayerSpacing {
    fun visualizerExtra(surplus: Int,maximum: Int)=minOf(maximum.coerceAtLeast(0),(surplus.coerceAtLeast(0).toLong()*2/5).toInt())
    /** Top / artwork-to-details / before transport / before visualizer / bottom. Sum is exact. */
    fun distribute(surplus: Int): IntArray {
        val available=surplus.coerceAtLeast(0).toLong()
        // Metadata, timeline and transport stay one compact group on every aspect ratio.
        val cumulative=intArrayOf(0,3,8,8,15,20)
        return IntArray(5) { i -> ((available*cumulative[i+1]/20)-(available*cumulative[i]/20)).toInt() }
    }
}

object PlayerLayout {
    fun fitScale(width: Int,height: Int,desiredWidth: Float,desiredHeight: Float): Float =
        minOf(fitScale(width,desiredWidth),fitScale(height,desiredHeight))
    fun fitScale(viewport: Int,desiredHeight: Float): Float =
        if(desiredHeight<=0f) 1f else (viewport.coerceAtLeast(0)/desiredHeight).coerceIn(.01f,1f)
    /** Keep all controls visible when space permits; narrow or large-font windows can scroll. */
    fun coverSide(width: Int, viewport: Int, fixedHeight: Int, minimum: Int, maximum: Int): Int =
        minOf(width.coerceAtLeast(0), (viewport-fixedHeight).coerceAtLeast(minimum), maximum)
}

object DisplayTime {
    fun format(ms: Long): String {
        val seconds=ms.coerceAtLeast(0)/1000
        return if(seconds>=3600) String.format(java.util.Locale.ROOT,"%d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60)
        else String.format(java.util.Locale.ROOT,"%d:%02d",seconds/60,seconds%60)
    }
}
