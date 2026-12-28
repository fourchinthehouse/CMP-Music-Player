package app.luma.player

/** Android exposes an unsigned 32-bit frame counter. Keep wraparound out of the UI. */
class PlaybackClock {
    private var previous = 0L
    private var wraps = 0L
    private var baseUs = 0L
    private var rate = 48000
    fun reset(baseUs: Long, rate: Int) {
        require(rate > 0)
        this.baseUs = baseUs.coerceAtLeast(0); this.rate = rate; previous = 0; wraps = 0
    }
    fun frames(head: Int): Long {
        val unsigned = head.toLong() and 0xffffffffL
        if (unsigned < previous && previous - unsigned > 0x80000000L) wraps += 0x100000000L
        previous = unsigned
        return wraps + unsigned
    }
    fun positionMs(head: Int): Long = baseUs / 1000 + frames(head) * 1000 / rate
}

object PlaybackMath {
    /** A completed track restarts; a pause or an error retains its position. */
    fun resumePosition(position: Long,duration: Long,failed: Boolean): Long =
        if(!failed && duration>0 && position>=duration) 0 else position.coerceIn(0,maxOf(0,duration-1))
    fun skipFrames(packetUs: Long, targetUs: Long, rate: Int, available: Int): Int {
        require(rate>0 && available>=0)
        if(packetUs>=targetUs || available==0) return 0
        val bufferUs=(available.toLong()*1_000_000+rate-1)/rate
        val earliest=if(targetUs<Long.MIN_VALUE+bufferUs) Long.MIN_VALUE else targetUs-bufferUs
        if(packetUs<=earliest && targetUs>=Long.MIN_VALUE+bufferUs) return available
        return (((targetUs-packetUs)*rate+999_999)/1_000_000).coerceAtMost(available.toLong()).toInt()
    }
    fun nextIndex(current: Int, direction: Int, count: Int): Int? {
        if (count <= 0) return null
        if (current !in 0 until count) return if (direction < 0) count - 1 else 0
        return (((current.toLong() + direction) % count + count) % count).toInt()
    }
    fun hasNextAfterEnd(current: Int,count: Int)=count>1 || (count==1 && current!=0)
}
