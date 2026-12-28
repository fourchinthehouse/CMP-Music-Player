package app.luma.player

object FadeEnvelopeTest {
    fun run() {
        for(rate in listOf(8000,44100,48000,96000)) for(channels in 1..2) {
            val length=rate*channels
            val out=FadeEnvelope().apply { to(0f,1000) }
            val a=ShortArray(length){12000}; check(out.process(a,a.size,rate,channels))
            check(a.last()==0.toShort()); check(a.first()>11990)
            for(i in channels until a.size) check(a[i]<=a[i-channels])
            val inside=FadeEnvelope().apply { to(0f,0) }
            inside.process(ShortArray(channels),channels,rate,channels); inside.to(1f,1000)
            val b=ShortArray(length){12000}; inside.process(b,b.size,rate,channels)
            for(i in a.indices) check(kotlin.math.abs(a[i]+b[i]-12000)<=1)
            val split=FadeEnvelope().apply { to(0f,1000) }
            val c=ShortArray(length)
            var offset=0
            while(offset<length) {
                val part=ShortArray(minOf(62,length-offset)){12000}
                split.process(part,part.size,rate,channels); part.copyInto(c,offset); offset+=part.size
            }
            check(a.contentEquals(c))
        }
        val original=ShortArray(200){(it*67).toShort()}; val copy=original.copyOf()
        FadeEnvelope().process(copy,copy.size,48000,2); check(copy.contentEquals(original))
        val offset=shortArrayOf(111,222,12000,12000,333,444)
        FadeEnvelope().apply { to(0f,0) }.process(offset,2,48000,2,2)
        check(offset.contentEquals(shortArrayOf(111,222,0,0,333,444)))
        val changingRate=FadeEnvelope().apply { to(0f,1000) }
        val firstHalf=ShortArray(24000){12000}
        check(!changingRate.process(firstHalf,firstHalf.size,48000,1))
        val secondHalf=ShortArray(36000){12000}
        check(changingRate.process(secondHalf,secondHalf.size,72000,1))
        check(firstHalf.last()==6000.toShort() && secondHalf.first() in 5998..6000)
        val settings=PlaybackTuning(true,125,80,12)
        check(settings.factors(true).speed==1f)
        check(kotlin.math.abs(settings.factors(true).pitch-1.25f*kotlin.math.sqrt(2f))<.00001f)
        check(settings.factors(false)==PlaybackTuning.Factors(1.25f,1.25f))
        check(settings.copy(enabled=false).factors(true)==PlaybackTuning.Factors())
        check(PlaybackTuning(true,100,125,0).factors(true).pitch==1f)
        check(PlaybackTuning(true,100,100,-12).factors(true).speed==1f)
        println("PASS crossfade: complementary smooth envelopes, endpoints, monotonic gain, mono/stereo, four rates, streaming equivalence and unity bypass")
    }
}
