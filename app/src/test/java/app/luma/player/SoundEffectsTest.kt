package app.luma.player

import kotlin.math.*

object SoundEffectsTest {
    fun run() {
        fun settings(mask: Int)=SoundEffectsDsp.Settings(mask and 1!=0,mask and 2!=0,mask and 4!=0)
        fun tone(f: Double,channels: Int=2,anti: Boolean=false,rate: Int=48000)=ShortArray(rate/2*channels) { i ->
            (sin(2*PI*f*(i/channels)/rate)*12000*if(anti && i%2==1) -1 else 1).roundToInt().toShort()
        }
        fun rms(a: ShortArray,channels: Int=2): Double=sqrt((a.size/4/channels until a.size/channels).sumOf { val v=a[it*channels].toDouble(); v*v }/(a.size/channels-a.size/4/channels))
        fun processed(a: ShortArray,value: SoundEffectsDsp.Settings,channels: Int=2,rate: Int=48000)=a.copyOf().also { SoundEffectsDsp().apply { settings=value }.process(it,it.size,rate,channels) }

        val random=java.util.Random(42)
        val original=ShortArray(12000) { random.nextInt(65536).minus(32768).toShort() }
        check(processed(original,settings(0)).contentEquals(original))
        for(mask in 0..7) for(rate in listOf(8000,44100,48000,96000)) for(channels in 1..2) {
            val input=ShortArray(6000) { if(it%3==0) Short.MIN_VALUE else Short.MAX_VALUE }
            val whole=processed(input,settings(mask),channels,rate)
            val dsp=SoundEffectsDsp().apply { settings=settings(mask) }
            val split=ShortArray(input.size)
            var i=0
            while(i<input.size) {
                val end=minOf(i+62,input.size)
                val part=input.copyOfRange(i,end); dsp.process(part,part.size,rate,channels)
                part.copyInto(split,i); i=end
            }
            check(whole.contentEquals(split)) { "Effects depend on buffer size: $mask/$rate/$channels" }
            if(mask and 4!=0 || (mask and 2!=0 && channels==2))
                check(whole.count { it==Short.MAX_VALUE || it==Short.MIN_VALUE }<whole.size/2) { "Output bounds: $mask/$rate/$channels" }
        }
        // CC changes treble relative to mids; it does not simply turn up the volume.
        val cc=settings(4)
        val high=rms(processed(tone(10000.0),cc))/rms(tone(10000.0))
        val low=rms(processed(tone(400.0),cc))/rms(tone(400.0))
        check(high/low>1.1)
        val subtle=cc.copy(clarityStrength=1)
        val subtleHigh=rms(processed(tone(10000.0),subtle))/rms(tone(10000.0))
        val subtleLow=rms(processed(tone(400.0),subtle))/rms(tone(400.0))
        check(subtleHigh/subtleLow in 1.0..1.01)
        val peak=shortArrayOf(111,0,0,222)
        val workspace=DspBuffer()
        val pair=workspace.read(peak,1,2)
        pair[0]=1.2; pair[1]=-.3
        workspace.write(peak,1,2,2,linked=true)
        check(peak[0]==111.toShort() && peak[3]==222.toShort())
        check(peak[1] in 32000..32200 && kotlin.math.abs(peak[2]*4+peak[1])<=2)
        val stereo=tone(1000.0,anti=true)
        val centered=tone(1000.0)
        val stage=settings(2)
        check(abs(rms(processed(centered,stage))/rms(centered)-1.0)<.002) { "Space attenuates centered audio" }
        check(low>.99) { "CC attenuates mids" }
        for(mask in 1..7) {
            val quiet=tone(1000.0).map { (it/8).toShort() }.toShortArray()
            val reference=quiet.copyOf()
            if(mask and 1!=0) EqualizerDsp().apply {
                settings=EqualizerDsp.Settings(true,0f,EqualizerDsp.PRESETS.getValue("XPLOD · CMP"))
            }.process(reference,reference.size,48000,2)
            check(rms(processed(quiet,settings(mask)))/rms(reference)>.99) { "Effects add unrelated attenuation: $mask" }
        }
        check(rms(processed(stereo,stage))/rms(stereo)>rms(processed(centered,stage))/rms(centered)*1.2)
        val stageResult=processed(stereo,stage)
        for(i in stageResult.indices step 2) check(abs(stageResult[i].toInt()+stageResult[i+1].toInt())<=1)
        check(processed(tone(1000.0,channels=1),stage,channels=1).contentEquals(tone(1000.0,channels=1)))
        val identity=tone(800.0)
        val toggled=SoundEffectsDsp()
        for(mask in listOf(7,0,5,2,1,6,0)) {
            toggled.settings=settings(mask)
            val block=identity.copyOf(); toggled.process(block,block.size,48000,2)
        }
        val settled=identity.copyOf(); toggled.process(settled,settled.size,48000,2)
        check(settled.contentEquals(identity))
        toggled.settings=settings(7); toggled.process(identity.copyOf(),identity.size,48000,2); toggled.reset()
        val silence=ShortArray(6000); toggled.process(silence,silence.size,48000,2); check(silence.all { it==0.toShort() })
        check(settings(7).badgeText()=="XPLOD · DIRAC · CC")
        check(settings(0).badgeText().isEmpty())
        println("PASS effects: eight combinations, four rates, mono/stereo, buffer continuity, full-scale bounds, CC response, stereo/mono compatibility, rapid toggles, reset and exact bypass")

        for(width in listOf(240f,280f,360f,480f)) for(q in listOf(0f,36f,58f)) for(e in listOf(0f,40f,130f,180f)) for(frame in 0..100) {
            val f=frame/100f
            val row=BadgeLayout.row(width,q,e*f,8f*f)
            check(abs((row.qualityLeft+row.width/2)-width/2)<.001f)
            check(row.effectsLeft>=row.qualityLeft+q)
        }
        println("PASS badges: centered group throughout transitions, empty/quality/effects states, narrow screens and large fonts")
    }
}
