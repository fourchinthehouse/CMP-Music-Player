package app.luma.player

import kotlin.math.pow

data class PlaybackTuning(
    val enabled: Boolean = false,
    val speedPercent: Int = 100,
    val tempoPercent: Int = 100,
    val pitchSteps: Int = 0
) {
    init {
        require(speedPercent in MIN_PERCENT..MAX_PERCENT)
        require(tempoPercent in MIN_PERCENT..MAX_PERCENT)
        require(pitchSteps in -MAX_PITCH_STEPS..MAX_PITCH_STEPS)
    }

    data class Factors(val speed: Float = 1f,val pitch: Float = 1f)

    fun factors(independent: Boolean): Factors {
        if(!enabled) return Factors()
        val speed=speedPercent/100f
        if(!independent) return Factors(speed,speed)
        return Factors(speed*tempoPercent/100f,(speed*2.0.pow(pitchSteps/24.0)).toFloat())
    }

    companion object {
        const val MIN_PERCENT=75
        const val MAX_PERCENT=140
        const val MAX_PITCH_STEPS=12 // Half-semitone steps, ±6 semitones.
    }
}
