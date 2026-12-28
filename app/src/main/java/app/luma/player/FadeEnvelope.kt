package app.luma.player

import kotlin.math.roundToInt

/** A frame-based smoothstep envelope: continuous slopes, independent of buffer boundaries. */
class FadeEnvelope {
    private data class Command(val target: Float,val ms: Int,val serial: Long)
    @Volatile private var command=Command(1f,0,0)
    private var applied=-1L
    private var value=1f
    private var from=1f
    private var frames=0L
    private var elapsed=0L
    private var envelopeRate=0
    @Synchronized fun to(target: Float,milliseconds: Int) {
        require(target.isFinite() && target in 0f..1f && milliseconds in 0..12000)
        command=Command(target,milliseconds,command.serial+1)
    }
    fun process(samples: ShortArray,count: Int,rate: Int,channels: Int,offset: Int=0): Boolean {
        require(rate>0 && channels in 1..2 && offset>=0 && count>=0 && offset<=samples.size-count && count%channels==0 && offset%channels==0)
        val c=command
        if(applied!=c.serial) {
            applied=c.serial; from=value; frames=c.ms.toLong()*rate/1000; elapsed=0
            envelopeRate=rate
            if(frames==0L) value=c.target
        } else if(rate!=envelopeRate && elapsed<frames) {
            val adjustedFrames=c.ms.toLong()*rate/1000
            elapsed=elapsed*adjustedFrames/frames
            frames=adjustedFrames
            envelopeRate=rate
        }
        if(value==1f && c.target==1f) return false
        for(i in offset until offset+count step channels) {
            if(elapsed<frames) {
                elapsed++; val x=elapsed.toFloat()/frames
                value=from+(c.target-from)*x*x*(3-2*x)
            } else value=c.target
            for(ch in 0 until channels) samples[i+ch]=(samples[i+ch]*value).roundToInt().coerceIn(-32768,32767).toShort()
        }
        return value==0f && c.target==0f
    }
}
