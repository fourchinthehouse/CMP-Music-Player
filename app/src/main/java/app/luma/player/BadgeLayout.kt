package app.luma.player

/** The visible badges form one centered row, including every intermediate animation frame. */
object BadgeLayout {
    data class Row(val qualityLeft: Float,val effectsLeft: Float,val width: Float)
    fun row(viewWidth: Float,qualityWidth: Float,effectsWidth: Float,gap: Float): Row {
        val q=qualityWidth.coerceAtLeast(0f); val e=effectsWidth.coerceAtLeast(0f)
        val actualGap=if(q>0f && e>0f) gap.coerceAtLeast(0f) else 0f
        val total=q+actualGap+e; val left=(viewWidth-total)/2f
        return Row(left,left+q+actualGap,total)
    }
}
