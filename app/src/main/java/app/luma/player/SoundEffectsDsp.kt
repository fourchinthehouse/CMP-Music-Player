package app.luma.player

import kotlin.math.*

/** CMP implementations: tonal contour, high-frequency detail and frequency-aware stereo width. */
class SoundEffectsDsp {
    data class Settings(
        val xplod: Boolean=false,val space: Boolean=false,val clarity: Boolean=false,
        val xplodStrength: Int=100,val spaceStrength: Int=100,val clarityStrength: Int=100
    ) {
        init { require(xplodStrength in 1..100 && spaceStrength in 1..100 && clarityStrength in 1..100) }
        fun badgeText()=listOfNotNull(if(xplod) "XPLOD" else null,if(space) "DIRAC" else null,if(clarity) "CC" else null).joinToString(" · ")
    }
    @Volatile var settings=Settings()
    private val contour=EqualizerDsp()
    private val workspace=DspBuffer()
    private var rate=0
    private var channels=0
    private var applied: Settings?=null
    private var detail=0.0
    private var width=0.0
    private var targetDetail=0.0
    private var targetWidth=0.0
    private var ramp=0
    private var detailAlpha=0.0
    private var sideAlpha=0.0
    private var lowL=0.0
    private var lowR=0.0
    private var lowSide=0.0

    fun reset() {
        workspace.reset()
        contour.reset(); rate=0; channels=0; applied=null
        detail=0.0; width=0.0; ramp=0; lowL=0.0; lowR=0.0; lowSide=0.0
    }

    fun process(samples: ShortArray,count: Int,sampleRate: Int,channelCount: Int) {
        val data=workspace.read(samples,0,count)
        process(data,count,sampleRate,channelCount)
        workspace.write(samples,0,count,channelCount,linked=true,sampleRate=sampleRate)
    }

    internal fun process(samples: DoubleArray,count: Int,sampleRate: Int,channelCount: Int) {
        require(count in 0..samples.size && channelCount in 1..2 && count%channelCount==0 && sampleRate>0)
        if(count==0) return
        val value=settings
        val initialize=rate!=sampleRate || channels!=channelCount
        if(initialize) {
            rate=sampleRate; channels=channelCount; applied=null; lowL=0.0; lowR=0.0; lowSide=0.0
            detailAlpha=1-exp(-2*PI*minOf(3500.0,rate*.25)/rate)
            sideAlpha=1-exp(-2*PI*minOf(180.0,rate*.1)/rate)
        }
        if(applied!=value) {
            if(applied?.xplod!=value.xplod || applied?.xplodStrength!=value.xplodStrength) {
                val gains=EqualizerDsp.PRESETS.getValue("XPLOD · CMP").map { it*value.xplodStrength/100f }
                contour.settings=EqualizerDsp.Settings(value.xplod,0f,gains)
            }
            targetDetail=if(value.clarity) .18*value.clarityStrength/100 else 0.0
            targetWidth=if(value.space && channels==2) .28*value.spaceStrength/100 else 0.0
            ramp=maxOf(1,rate/25) // 40 ms, per frame rather than per decoder buffer.
            if(initialize) { detail=targetDetail; width=targetWidth; ramp=0 }
            applied=value
        }
        // This processor owns XPLOD; it does not change the user's manual equalizer curve.
        contour.process(samples,count,sampleRate,channelCount)
        if(detail==0.0 && width==0.0 && targetDetail==0.0 && targetWidth==0.0) {
            lowL=0.0; lowR=0.0; lowSide=0.0
            return
        }
        var i=0
        while(i<count) {
            if(ramp>0) {
                detail+=(targetDetail-detail)/ramp; width+=(targetWidth-width)/ramp; ramp--
                if(ramp==0) { detail=targetDetail; width=targetWidth }
            }
            val left=samples[i]
            val right=if(channels==2) samples[i+1] else left
            lowL+=detailAlpha*(left-lowL); lowR+=detailAlpha*(right-lowR)
            val side=(left-right)*.5
            lowSide+=sideAlpha*(side-lowSide)
            val spread=(side-lowSide)*width
            val outL=left+(left-lowL)*detail+spread
            val outR=right+(right-lowR)*detail-spread
            samples[i]=outL
            if(channels==2) samples[i+1]=outR
            i+=channels
        }
    }
}
