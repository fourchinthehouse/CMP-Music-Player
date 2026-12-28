package app.luma.player

import kotlin.math.pow

object MotionTiming {
    /** Same response over elapsed time at 60, 90, 120, 144 Hz and variable rates. */
    fun response(at60Hz: Float,elapsedMs: Float): Float =
        (1.0-(1.0-at60Hz.coerceIn(0f,1f)).pow(elapsedMs.coerceAtLeast(0f)/ (1000.0/60))).toFloat()
}
