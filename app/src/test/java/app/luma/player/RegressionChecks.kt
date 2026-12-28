package app.luma.player

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

object RegressionChecks {
    private fun fails(block: () -> Unit) { check(runCatching(block).isFailure) }
    private fun signal(rate: Int=48000,channels: Int=1,frequency: Double=1000.0)=ShortArray(rate*channels) { i ->
        (sin(2*PI*frequency*(i/channels)/rate)*12000).roundToInt().toShort()
    }
    fun run() {
        val checks=linkedMapOf<String,()->Unit>(
            "flat EQ preserves level and peak limiter recovers to exact unity" to {
                val a=signal(); val before=a.copyOf()
                EqualizerDsp().apply { settings=EqualizerDsp.Settings(enabled=true) }.process(a,a.size,48000,1)
                check(a.contentEquals(before))
                val buffer=DspBuffer(); val output=ShortArray(6000)
                val work=buffer.read(output,0,output.size)
                work[0]=4.0
                for(i in 1 until work.size) work[i]=.1
                buffer.write(output,0,output.size,1,linked=true)
                check(output[0] in 32000..32200)
                check(output.last()==3277.toShort())
                buffer.reset()
                val stereo=shortArrayOf(1000,-2000)
                buffer.read(stereo,0,2); buffer.write(stereo,0,2,2,linked=true)
                check(stereo.contentEquals(shortArrayOf(1000,-2000)))
            },
            "completed tracks restart while paused and failed positions survive" to {
                check(PlaybackMath.resumePosition(10000,10000,false)==0L)
                check(PlaybackMath.resumePosition(10001,10000,false)==0L)
                check(PlaybackMath.resumePosition(5000,10000,false)==5000L)
                check(PlaybackMath.resumePosition(10000,10000,true)==9999L)
                check(PlaybackMath.resumePosition(-10,10000,false)==0L)
                check(PlaybackMath.resumePosition(0,0,false)==0L)
            },
            "motion response is independent of display refresh rate" to {
                for(speed in listOf(.25f,.78f)) {
                    val endpoints=listOf(60,90,120,144,240).map { hz ->
                        var level=0.0
                        var remaining=100f
                        while(remaining>0f) {
                            val elapsed=minOf(remaining,1000f/hz)
                            level+=(1-level)*MotionTiming.response(speed,elapsed)
                            remaining-=elapsed
                        }
                        level
                    }
                    check(endpoints.max()-endpoints.min()<0.00001)
                    check(MotionTiming.response(speed,0f)==0f)
                    check(MotionTiming.response(speed,16f) in 0f..1f)
                }
            },
            "stock covers exhaust a bag before repeating" to {
                val cycle=StockCycle(9,java.util.Random(42))
                var previous=-1
                repeat(100) {
                    val bag=List(9) { cycle.next() }
                    check(bag.toSet()==(0..8).toSet())
                    check(bag.first()!=previous)
                    previous=bag.last()
                }
            },
            "single stock cover and invalid stock counts" to {
                val cycle=StockCycle(1)
                repeat(20) { check(cycle.next()==0) }
                fails { StockCycle(0) }
            },
            "unsigned playback head" to {
                val clock=PlaybackClock(); clock.reset(2000000,48000)
                check(clock.positionMs(48000)==3000L)
                check(clock.frames(Int.MAX_VALUE)==2147483647L)
                check(clock.frames(Int.MIN_VALUE)==2147483648L)
            },
            "32-bit playback wrap" to {
                val clock=PlaybackClock(); clock.reset(0,44100)
                check(clock.frames(-1)==4294967295L); check(clock.frames(0)==4294967296L)
                check(clock.frames(120)==4294967416L)
                clock.reset(5000000,48000); check(clock.positionMs(0)==5000L)
            },
            "seek trims before exact target" to {
                check(PlaybackMath.skipFrames(0,500000,48000,48000)==24000)
                check(PlaybackMath.skipFrames(0,500001,48000,48000)==24001)
                check(PlaybackMath.skipFrames(500000,100000,48000,48000)==0)
                check(PlaybackMath.skipFrames(0,500000,48000,1024)==1024)
                check(PlaybackMath.skipFrames(Long.MIN_VALUE,Long.MAX_VALUE,384000,1024)==1024)
                check(PlaybackMath.skipFrames(Long.MIN_VALUE,Long.MIN_VALUE+1,44100,1024)==1)
            },
            "queue boundaries" to {
                check(PlaybackMath.nextIndex(-1,1,3)==0); check(PlaybackMath.nextIndex(-1,-1,3)==2)
                check(PlaybackMath.nextIndex(2,1,3)==0); check(PlaybackMath.nextIndex(0,-1,3)==2)
                check(PlaybackMath.nextIndex(0,1,0)==null); check(PlaybackMath.nextIndex(0,-1,1)==0)
                check(PlaybackMath.nextIndex(Int.MAX_VALUE-1,Int.MAX_VALUE,Int.MAX_VALUE)==Int.MAX_VALUE-1)
            },
            "automatic advance never repeats a lone current track" to {
                check(!PlaybackMath.hasNextAfterEnd(0,1))
                check(!PlaybackMath.hasNextAfterEnd(-1,0))
                check(PlaybackMath.hasNextAfterEnd(-1,1))
                check(PlaybackMath.hasNextAfterEnd(1,2))
            },
            "PCM16 offsets preserve buffer state" to {
                val b=ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN)
                b.putShort(2,Short.MIN_VALUE); b.putShort(4,Short.MAX_VALUE); b.putShort(6,0)
                val out=ShortArray(4){42}; Pcm16.read(b,2,6,2,out)
                check(out.contentEquals(shortArrayOf(Short.MIN_VALUE,Short.MAX_VALUE,0,42)))
                check(b.position()==0)
            },
            "unsigned PCM8" to {
                val out=ShortArray(3)
                Pcm16.read(ByteBuffer.wrap(byteArrayOf(0,128.toByte(),255.toByte())),0,3,3,out)
                check(out.contentEquals(shortArrayOf(-32768,0,32512)))
            },
            "signed PCM24" to {
                val out=ShortArray(3)
                Pcm16.read(ByteBuffer.wrap(byteArrayOf(0,0,128.toByte(),255.toByte(),255.toByte(),127,0,0,0)),0,9,21,out)
                check(out.contentEquals(shortArrayOf(-32768,32767,0)))
            },
            "signed PCM32" to {
                val b=ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
                b.putInt(0,Int.MIN_VALUE); b.putInt(4,Int.MAX_VALUE); b.putInt(8,0)
                val out=ShortArray(3); Pcm16.read(b,0,12,22,out)
                check(out.contentEquals(shortArrayOf(-32768,32767,0)))
            },
            "float PCM malformed values" to {
                val values=floatArrayOf(Float.NaN,Float.POSITIVE_INFINITY,Float.NEGATIVE_INFINITY,2f,-2f,.5f,-.5f)
                val b=ByteBuffer.allocate(values.size*4).order(ByteOrder.LITTLE_ENDIAN)
                values.forEachIndexed { i,f -> b.putFloat(i*4,f) }
                val out=ShortArray(values.size); Pcm16.read(b,0,b.capacity(),4,out)
                check(out.contentEquals(shortArrayOf(0,32767,-32768,32767,-32768,16384,-16384)))
            },
            "reject invalid PCM buffers" to {
                fails { Pcm16.read(ByteBuffer.allocate(2),0,3,2,ShortArray(2)) }
                fails { Pcm16.read(ByteBuffer.allocate(4),0,4,2,ShortArray(1)) }
                fails { Pcm16.bytesPerSample(99) }
            },
            "reject malformed EQ settings" to {
                fails { EqualizerDsp.Settings(gains=listOf(1f)) }
                fails { EqualizerDsp.Settings(preamp=Float.NaN) }
                fails { EqualizerDsp.Settings(gains=List(16){Float.POSITIVE_INFINITY}) }
                fails { EqualizerDsp.Settings(gains=List(16){13f}) }
            },
            "immutable EQ snapshot" to {
                val gains=MutableList(16){0f}; val eq=EqualizerDsp()
                eq.settings=EqualizerDsp.Settings(true,0f,gains); gains[0]=12f
                check(eq.settings.gains[0]==0f)
            },
            "preamp ramps without a step" to {
                val eq=EqualizerDsp(); eq.settings=EqualizerDsp.Settings(true,0f)
                val initial=ShortArray(1024){1000}; eq.process(initial,initial.size,48000,1)
                eq.settings=EqualizerDsp.Settings(true,-24f)
                val next=ShortArray(1024){1000}; eq.process(next,next.size,48000,1)
                check(abs(next.first()-initial.last())<=3)
                check(next.take(480).zipWithNext().all { abs(it.second-it.first)<=3 })
                check(abs(next.last()-63)<=1)
            },
            "bypass crossfade reaches exact samples" to {
                val eq=EqualizerDsp(); eq.settings=EqualizerDsp.Settings(true,-24f)
                eq.process(ShortArray(1024){1000},1024,48000,1)
                eq.settings=eq.settings.copy(enabled=false)
                val out=ShortArray(1024){1000}; eq.process(out,out.size,48000,1)
                check(out.first()<70 && out.last()==1000.toShort())
                val bypass=signal(); val copy=bypass.copyOf(); eq.process(bypass,bypass.size,48000,1)
                check(bypass.contentEquals(copy))
            },
            "coefficient changes preserve continuity" to {
                val eq=EqualizerDsp(); eq.settings=EqualizerDsp.Settings(true,0f)
                val before=ShortArray(4096){1000}; eq.process(before,before.size,48000,1)
                eq.settings=EqualizerDsp.Settings(true,0f,List(16){if(it==8) 12f else 0f})
                val after=ShortArray(4096){1000}; eq.process(after,after.size,48000,1)
                check(abs(after.first()-before.last())<50)
            },
            "chunk boundaries preserve stereo DSP" to {
                val original=signal(channels=2); val whole=original.copyOf(); val split=original.copyOf()
                val settings=EqualizerDsp.Settings(true,-3f,EqualizerDsp.PRESETS.getValue("Рок"))
                val a=EqualizerDsp().apply { this.settings=settings }; val b=EqualizerDsp().apply { this.settings=settings }
                a.process(whole,whole.size,48000,2)
                var p=0
                while(p<split.size) {
                    val size=minOf(254,split.size-p); val chunk=split.copyOfRange(p,p+size)
                    b.process(chunk,size,48000,2); chunk.copyInto(split,p); p+=size
                }
                check(whole.contentEquals(split))
            },
            "bands above Nyquist are bypassed" to {
                val data=signal(rate=8000,frequency=300.0); val before=data.copyOf()
                val eq=EqualizerDsp().apply { settings=EqualizerDsp.Settings(true,0f,List(16){if(it==15) 12f else 0f}) }
                eq.process(data,data.size,8000,1)
                check(data.indices.all { abs(data[it]-before[it])<=1 })
            },
            "overlapping bands get combined headroom" to {
                val eq=EqualizerDsp().apply { settings=EqualizerDsp.Settings(true,0f,List(16){12f}) }
                val data=signal(frequency=100.0); eq.process(data,data.size,48000,1)
                check(eq.headroomDb>12.5f && eq.headroomDb.isFinite())
                check(data.none { it==Short.MIN_VALUE || it==Short.MAX_VALUE })
            },
            "right-only spectrum" to {
                val data=signal(channels=2)
                for(i in data.indices step 2) { data[i+1]=data[i]; data[i]=0 }
                val fft=Spectrum(); fft.feed(data,data.size,2,48000)
                check(fft.bars.max()>.3f)
            },
            "antiphase spectrum" to {
                val data=signal(channels=2)
                for(i in data.indices step 2) data[i+1]=(-data[i]).toShort()
                val fft=Spectrum(); fft.feed(data,data.size,2,48000)
                check(fft.bars.max()>.3f)
            },
            "FFT offsets and chunking" to {
                val data=signal(channels=2); val a=Spectrum(); val b=Spectrum()
                a.feed(data,data.size,2,48000)
                var p=0
                while(p<data.size) { val n=minOf(510,data.size-p); b.feed(data,p,n,2,48000); p+=n }
                check(a.bars.contentEquals(b.bars))
            },
            "FFT disabled and reset" to {
                val fft=Spectrum(); val data=signal()
                fft.feed(data,data.size,1,48000); fft.enabled=false
                check(fft.bars.all { it==0f }); fft.feed(data,data.size,1,48000); check(fft.bars.all { it==0f })
                fft.enabled=true; fft.feed(ShortArray(1024),1024,1,48000); check(fft.bars.all { it==0f })
            },
            "FFT sample-rate changes remain finite" to {
                val fft=Spectrum()
                for(rate in listOf(8000,22050,44100,48000,96000)) {
                    val data=signal(rate=rate); fft.feed(data,data.size,1,rate)
                    check(fft.bars.all { it.isFinite() && it in 0f..1f })
                }
            },
            "spectrum follows audible frames rather than queued audio" to {
                val fft=Spectrum(alignToPlayback=true)
                val data=signal().copyOf(1024)
                fft.feed(data,0,data.size,1,48000,48000)
                check(fft.bars.all { it==0f })
                fft.advance(48511); check(fft.bars.all { it==0f })
                fft.advance(48512); check(fft.bars.max()>.3f)
                fft.enabled=false; fft.enabled=true; fft.advance(50000)
                check(fft.bars.all { it==0f })
            },
            "cover fitting respects viewport and narrow windows" to {
                check(PlayerLayout.coverSide(304,650,420,112,440)==230)
                check(PlayerLayout.coverSide(304,650,440,112,440)==210)
                check(PlayerLayout.coverSide(304,200,420,112,440)==112)
                check(PlayerLayout.coverSide(80,200,420,112,440)==80)
                check(PlayerLayout.coverSide(1200,1400,420,112,440)==440)
            },
            "long audio time formatting" to {
                check(DisplayTime.format(-1000)=="0:00")
                check(DisplayTime.format(3599000)=="59:59")
                check(DisplayTime.format(3600000)=="1:00:00")
                check(DisplayTime.format(3723000)=="1:02:03")
            },
            "shuffle visits every remaining song once" to {
                val order=ShuffleOrder(kotlin.random.Random(42))
                order.update(listOf(1,2,3,4)); order.select(1)
                val pass=List(3){order.move(1)}
                check(pass.toSet()==setOf(2L,3L,4L))
                val last=order.current; check(order.move(1)!=last)
            },
            "shuffle back then forward restores history" to {
                val order=ShuffleOrder(kotlin.random.Random(42))
                order.update(listOf(1,2,3,4)); order.select(1)
                val second=order.move(1); val third=order.move(1)
                check(order.move(-1)==second); check(order.move(1)==third)
            },
            "shuffle tolerates library changes" to {
                val order=ShuffleOrder(kotlin.random.Random(42))
                order.update(listOf(1,2,3)); order.select(1); order.move(1)
                order.update(listOf(7,7)); check(order.move(1)==7L)
                order.update(emptyList()); check(order.move(1)==null)
            },
            "failed transition restores shuffle history" to {
                val queue=ShuffleOrder(kotlin.random.Random(10))
                queue.update((1L..8L).toList()); queue.select(1L)
                val current=queue.move(1)
                val checkpoint=queue.checkpoint()
                val next=queue.move(1)
                queue.restore(checkpoint)
                check(queue.current==current && queue.move(1)==next)
                check(queue.move(-1)==current)
                queue.update((1L..8L).filter { it!=next })
                queue.restore(checkpoint)
                check(queue.move(1)!=next)
            },
            "library refresh preserves shuffle pass" to {
                val order=ShuffleOrder(kotlin.random.Random(42))
                order.update(listOf(1,2,3,4)); order.select(1)
                val a=order.move(1); order.update(listOf(1,2,3,4))
                val b=order.move(1); val c=order.move(1)
                check(setOf(a,b,c)==setOf(2L,3L,4L))
            },
            "pause gate resumes without polling or lost commands" to {
                val gate=PlaybackGate(); val paused=java.util.concurrent.atomic.AtomicBoolean(true)
                val entered=java.util.concurrent.CountDownLatch(1)
                val thread=Thread { entered.countDown(); gate.awaitWhile { paused.get() } }
                thread.isDaemon=true; thread.start()
                check(entered.await(1,java.util.concurrent.TimeUnit.SECONDS))
                paused.set(false); gate.wake(); thread.join(1000)
                check(!thread.isAlive)
                // A resume command that precedes waiting must not be lost.
                gate.wake(); gate.awaitWhile { paused.get() }
            },
            "high sample rates keep headroom finite" to {
                for(rate in listOf(96000,192000,384000)) {
                    val eq=EqualizerDsp().apply { settings=EqualizerDsp.Settings(true,-6f,List(16){12f}) }
                    val data=ShortArray(rate/10){1000}; eq.process(data,data.size,rate,1)
                    check(eq.headroomDb.isFinite() && eq.headroomDb in 12f..60f) { "$rate Hz: ${eq.headroomDb} dB" }
                }
            }
        )
        checks.forEach { (name,test) ->
            try { test(); println("PASS: $name") } catch(t: Throwable) { throw AssertionError(name,t) }
        }
        println("PASS: ${checks.size} regression groups, plus 5 original audio checks")
    }
}
