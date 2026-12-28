package app.luma.player

import android.content.Context
import android.media.*
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** One decoder thread owns every audio object. Nonblocking writes also work on API 21. */
class DecodeEngine(
    private val context: Context, private val ended: () -> Unit, private val error: (String) -> Unit,
    private val ready: () -> Unit = {}, private val faded: () -> Unit = {},
    private val tuningApplied: (Boolean) -> Unit = {}
) {
    val fade = FadeEnvelope()
    val eq = EqualizerDsp()
    val effects = SoundEffectsDsp()
    val spectrum = Spectrum(alignToPlayback=true)
    @Volatile var tuning=PlaybackTuning()
    @Volatile var playbackSpeed=1f; private set
    @Volatile var paused = true; private set
    @Volatile var position = 0L; private set
    @Volatile var loaded = false; private set
    private val generation = AtomicInteger()
    private val pendingSeek = AtomicLong(-1)
    private val gate = PlaybackGate()
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var closed = false

    @Synchronized fun play(song: Song, positionMs: Long = 0, startPaused: Boolean = false) {
        if (closed) return
        val token = generation.incrementAndGet()
        val start = positionMs.coerceIn(0, maxOf(0, song.duration - 1))
        pendingSeek.set(-1); paused = startPaused; position = start; loaded = true; playbackSpeed=1f
        gate.wake()
        executor.execute { if (token == generation.get()) decode(song, token, start) }
    }
    @Synchronized fun seek(ms: Long) {
        if (!loaded || closed) return
        pendingSeek.set(ms.coerceAtLeast(0)); position = ms.coerceAtLeast(0); gate.wake()
    }
    fun pause() { paused = true }
    fun resume() { if (loaded) paused = false; gate.wake() }
    @Synchronized fun stop() { generation.incrementAndGet(); paused = true; loaded = false; pendingSeek.set(-1); spectrum.requestClear(); gate.wake() }
    fun close() { closed = true; stop(); main.removeCallbacksAndMessages(null); executor.shutdown() }

    private fun decode(song: Song, token: Int, startMs: Long) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var audio: AudioTrack? = null
        val wake = (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CMP:playback")
        wake.setReferenceCounted(false)
        val clock = PlaybackClock()
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            extractor.setDataSource(context, song.uri, null)
            val index = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IllegalArgumentException("В файле нет аудиодорожки")
            extractor.selectTrack(index)
            val inputFormat = extractor.getTrackFormat(index)
            val raw = inputFormat.getString(MediaFormat.KEY_MIME) == "audio/raw"
            fun newDecoder(): MediaCodec? {
                if (raw) return null
                val decoder = MediaCodec.createDecoderByType(inputFormat.getString(MediaFormat.KEY_MIME)!!)
                try { decoder.configure(inputFormat, null, null, 0); decoder.start() }
                catch (e: Exception) { decoder.release(); throw e }
                return decoder
            }

            var rate = 0; var channels = 0; var encoding = 2
            var basePending = true; var framesWritten = 0L
            var targetUs = TimeUnit.MILLISECONDS.toMicros(startMs)
            var inputEnd = false; var outputEnd = false
            var decodedAudio=false
            var pcm = ShortArray(0)
            val dspBuffer=DspBuffer()
            var writeBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.LITTLE_ENDIAN)
            val rawSize = if (inputFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) inputFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 262144
            val rawBuffer = if (raw) ByteBuffer.allocateDirect(rawSize.coerceIn(262144, 2097152)) else null
            val info = MediaCodec.BufferInfo()
            var notifiedReady=false
            var notifiedFade=false
            var fadeEndFrame=-1L
            var lastProgress = SystemClock.elapsedRealtime(); var lastHead = 0L
            var lastCodecActivity = SystemClock.elapsedRealtime()
            var attemptedTuning=PlaybackTuning()
            var appliedTuning=PlaybackTuning.Factors()
            var lastTuningAttempt=0L

            fun applyTuning(sink: AudioTrack) {
                val requested=tuning
                if(requested==attemptedTuning) return
                val now=SystemClock.elapsedRealtime()
                if(requested.enabled && now-lastTuningAttempt<60) return
                attemptedTuning=requested
                lastTuningAttempt=now
                val independent=android.os.Build.VERSION.SDK_INT>=23
                val factors=requested.factors(independent)
                if(factors==appliedTuning) return
                val accepted=runCatching {
                    if(android.os.Build.VERSION.SDK_INT>=23) {
                        sink.playbackParams=PlaybackParams().setSpeed(factors.speed).setPitch(factors.pitch)
                            .setAudioFallbackMode(PlaybackParams.AUDIO_FALLBACK_MODE_FAIL)
                    } else {
                        check(sink.setPlaybackRate(kotlin.math.round(rate*factors.speed).toInt())==AudioTrack.SUCCESS)
                    }
                }.isSuccess
                if(accepted) synchronized(this@DecodeEngine) {
                    if(token==generation.get()) { appliedTuning=factors; playbackSpeed=factors.speed }
                }
                main.post { if(!closed && token==generation.get() && tuning==requested) tuningApplied(accepted) }
            }

            fun configureOutput(format: MediaFormat) {
                val newRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                val newChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                require(newRate in 4000..384000) { "Неподдерживаемая частота дискретизации" }
                require(newChannels in 1..2) { "Поддерживаются моно и стерео. Многоканальный файл пока недоступен." }
                encoding = if (format.containsKey("pcm-encoding")) format.getInteger("pcm-encoding") else 2
                Pcm16.bytesPerSample(encoding)
                if (audio != null && newRate == rate && newChannels == channels) return
                audio?.let { runCatching { it.pause() }; it.release() }; audio = null
                rate = newRate; channels = newChannels
                val mask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
                val minimum = AudioTrack.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT)
                require(minimum > 0) { "Аудиовыход недоступен" }
                val frameBytes = channels * 2
                // The streaming buffer must accommodate the highest combined tempo (1.96x).
                val size = ((maxOf(minimum*2, rate * frameBytes / 10) + frameBytes - 1) / frameBytes) * frameBytes
                audio = AudioTrack(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
                    AudioFormat.Builder().setSampleRate(rate).setChannelMask(mask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build(),
                    size, AudioTrack.MODE_STREAM, AudioManager.AUDIO_SESSION_ID_GENERATE)
                check(audio!!.state == AudioTrack.STATE_INITIALIZED) { "Не удалось открыть аудиовыход" }
                attemptedTuning=PlaybackTuning(); appliedTuning=PlaybackTuning.Factors(); lastTuningAttempt=0
                synchronized(this@DecodeEngine) { if(token==generation.get()) playbackSpeed=1f }
                basePending = true; framesWritten = 0; lastHead = 0; fadeEndFrame=-1; notifiedFade=false
                eq.reset(); effects.reset(); dspBuffer.reset(); spectrum.clear()
            }
            fun updateClock() {
                if (!basePending && pendingSeek.get() < 0 && token == generation.get()) {
                    val head = audio!!.playbackHeadPosition
                    val nowFrames = clock.frames(head)
                    spectrum.advance(nowFrames)
                    if (nowFrames != lastHead) { lastProgress = SystemClock.elapsedRealtime(); lastHead = nowFrames }
                    synchronized(this@DecodeEngine) {
                        if(token==generation.get() && pendingSeek.get()<0) position = clock.positionMs(head).coerceIn(0, song.duration)
                    }
                }
            }
            fun render(buffer: ByteBuffer, offset: Int, size: Int, ptsUs: Long) {
                val sink = audio ?: throw IllegalStateException("Декодер не сообщил формат звука")
                val bytes = Pcm16.bytesPerSample(encoding)
                require(size % (bytes * channels) == 0) { "Повреждённый PCM-буфер" }
                val count = size / bytes
                if(count==0) return
                decodedAudio=true
                if (pcm.size < count) pcm = ShortArray(count)
                Pcm16.read(buffer, offset, size, encoding, pcm)
                val skip = PlaybackMath.skipFrames(ptsUs, targetUs, rate, count / channels) * channels
                if (skip == count) return
                val remaining = count - skip
                if (skip > 0) System.arraycopy(pcm, skip, pcm, 0, remaining)
                if (basePending) {
                    val skippedUs=skip.toLong()/channels*1000000/rate
                    clock.reset(ptsUs.coerceAtMost(Long.MAX_VALUE-skippedUs)+skippedUs,rate)
                    basePending = false; lastProgress = SystemClock.elapsedRealtime()
                }
                if (writeBuffer.capacity() < remaining * 2) writeBuffer = ByteBuffer.allocateDirect(remaining * 2).order(ByteOrder.LITTLE_ENDIAN)
                (writeBuffer as Buffer).clear()
                (writeBuffer as Buffer).limit(remaining * 2)
                var preparedUntil=0
                var fadeComplete=false
                while (writeBuffer.hasRemaining() && token == generation.get() && pendingSeek.get() < 0) {
                    if (paused) {
                        if (sink.playState == AudioTrack.PLAYSTATE_PLAYING) { updateClock(); sink.pause() }
                        if (wake.isHeld) wake.release()
                        gate.awaitWhile { paused && token==generation.get() && pendingSeek.get()<0 && !closed }; continue
                    }
                    if (!wake.isHeld) wake.acquire(600000)
                    if (sink.playState != AudioTrack.PLAYSTATE_PLAYING) { sink.play(); lastProgress = SystemClock.elapsedRealtime() }
                    applyTuning(sink)
                    val before = writeBuffer.position()
                    if(before>=preparedUntil) {
                        val grain=minOf(writeBuffer.remaining(),256*channels*2)
                        val sampleOffset=before/2
                        val sampleCount=grain/2
                        val processed=dspBuffer.read(pcm,sampleOffset,sampleCount)
                        eq.process(processed,sampleCount,rate,channels)
                        effects.process(processed,sampleCount,rate,channels)
                        dspBuffer.write(pcm,sampleOffset,sampleCount,channels,linked=true,sampleRate=rate)
                        val fadeRate=kotlin.math.round(rate*appliedTuning.speed).toInt().coerceAtLeast(1)
                        fadeComplete=fade.process(pcm,sampleCount,fadeRate,channels,sampleOffset)
                        if(!fadeComplete) { notifiedFade=false; fadeEndFrame=-1L }
                        writeBuffer.asShortBuffer().put(pcm,before/2,grain/2)
                        preparedUntil=before+grain
                    }
                    val written = sink.write(writeBuffer, preparedUntil-before, AudioTrack.WRITE_NON_BLOCKING)
                    check(written >= 0) { "Аудиоустройство отключилось (код $written). Попробуйте запустить трек снова." }
                    check(written%(channels*2)==0) { "Аудиовыход вернул неполный PCM-кадр" }
                    if (written > 0) {
                        if(!notifiedReady) { notifiedReady=true; main.post { if(!closed && token==generation.get()) ready() } }
                        spectrum.feed(pcm, before / 2, written / 2, channels, rate,framesWritten)
                    }
                    framesWritten += written / (channels * 2)
                    if(fadeComplete && fadeEndFrame<0 && writeBuffer.position()>=preparedUntil) fadeEndFrame=framesWritten
                    updateClock()
                    // Close the outgoing decoder only after its faded tail has actually played.
                    if(fadeEndFrame>=0 && !notifiedFade && clock.frames(sink.playbackHeadPosition)>=fadeEndFrame) {
                        notifiedFade=true; main.post { if(!closed && token==generation.get()) faded() }
                    }
                    check(SystemClock.elapsedRealtime() - lastProgress < 10000) { "Аудиоустройство перестало принимать звук" }
                    if (written == 0) Thread.sleep(5)
                }
            }

            if (targetUs > 0) extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            codec = newDecoder()
            if (raw) configureOutput(inputFormat)
            eq.reset(); effects.reset(); spectrum.clear()
            while (token == generation.get()) {
                val seek = synchronized(this@DecodeEngine) {
                    if(token==generation.get()) pendingSeek.getAndSet(-1) else -2L
                }
                if(seek == -2L) break
                if (seek >= 0) {
                    targetUs = TimeUnit.MILLISECONDS.toMicros(seek)
                    audio?.let { it.pause(); it.flush() }
                    extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    // Reconfigure to retain CSD even when seeking before the first output format.
                    codec?.let { runCatching { it.stop() }; it.release() }; codec = null; codec = newDecoder()
                    basePending = true; framesWritten = 0; inputEnd = false; outputEnd = false
                    lastHead = 0; fadeEndFrame=-1; notifiedFade=false; lastProgress = SystemClock.elapsedRealtime(); eq.reset(); effects.reset(); dspBuffer.reset(); spectrum.clear()
                }
                if (paused) {
                    lastCodecActivity = SystemClock.elapsedRealtime()
                    audio?.let { if (it.playState == AudioTrack.PLAYSTATE_PLAYING) { updateClock(); it.pause() } }
                    if (wake.isHeld) wake.release()
                    gate.awaitWhile { paused && token==generation.get() && pendingSeek.get()<0 && !closed }
                    lastCodecActivity = SystemClock.elapsedRealtime(); continue
                }
                if (!wake.isHeld) wake.acquire(600000)
                audio?.let {
                    if (it.playState != AudioTrack.PLAYSTATE_PLAYING) { it.play(); lastProgress = SystemClock.elapsedRealtime() }
                    applyTuning(it)
                }
                if (outputEnd) {
                    val sink = audio
                    updateClock()
                    if (sink==null || clock.frames(sink.playbackHeadPosition)>=framesWritten) {
                        val finished=synchronized(this@DecodeEngine) {
                            when {
                                token!=generation.get() -> true
                                pendingSeek.get()>=0 -> false
                                else -> {
                                    check(decodedAudio || targetUs>0) { "В файле нет звука, который может воспроизвести устройство" }
                                    loaded=false; paused=true; position=song.duration
                                    main.post { if(!closed && token==generation.get()) ended() }
                                    true
                                }
                            }
                        }
                        if(finished) break
                        continue
                    }
                    check(SystemClock.elapsedRealtime() - lastProgress < 10000) { "Аудиоустройство не завершило воспроизведение" }
                    Thread.sleep(10); continue
                }
                if (raw) {
                    (rawBuffer!! as Buffer).clear()
                    val size = extractor.readSampleData(rawBuffer, 0)
                    if (size < 0) outputEnd = true
                    else { render(rawBuffer, 0, size, extractor.sampleTime); extractor.advance() }
                    continue
                }
                val decoder = codec!!
                check(SystemClock.elapsedRealtime()-lastCodecActivity<15000) { "Декодер не отвечает. Возможно, файл повреждён." }
                if (!inputEnd) {
                    val id = decoder.dequeueInputBuffer(5000)
                    if (id >= 0) {
                        lastCodecActivity = SystemClock.elapsedRealtime()
                        val buffer = decoder.getInputBuffer(id)!!; (buffer as Buffer).clear()
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) { decoder.queueInputBuffer(id, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputEnd = true }
                        else { decoder.queueInputBuffer(id, 0, size, extractor.sampleTime, 0); extractor.advance() }
                    }
                }
                when (val id = decoder.dequeueOutputBuffer(info, 5000)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { configureOutput(decoder.outputFormat); lastCodecActivity = SystemClock.elapsedRealtime() }
                    else -> if (id >= 0) {
                        try {
                            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0)
                                render(decoder.getOutputBuffer(id)!!, info.offset, info.size, info.presentationTimeUs)
                            outputEnd = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        } finally { decoder.releaseOutputBuffer(id, false); lastCodecActivity = SystemClock.elapsedRealtime() }
                    }
                }
            }
        } catch (e: Exception) {
            synchronized(this@DecodeEngine) {
                if (token == generation.get()) {
                    loaded = false; paused = true
                    val message=when(e) {
                        is SecurityException -> "Нет доступа к аудиофайлу. Разрешите доступ к музыке и обновите библиотеку."
                        is java.io.FileNotFoundException -> "Файл удалён или накопитель недоступен. Обновите библиотеку."
                        is java.io.IOException -> "Не удалось прочитать файл. Возможно, он повреждён или формат не поддерживается устройством."
                        is MediaCodec.CodecException -> "Декодер устройства не смог воспроизвести этот файл. Попробуйте другой трек."
                        else -> e.message ?: "Не удалось воспроизвести файл"
                    }.take(512)
                    main.post { if (!closed && token == generation.get()) error(message) }
                }
            }
        } finally {
            audio?.let { runCatching { it.pause() }; runCatching { it.flush() }; runCatching { it.release() } }
            codec?.let { runCatching { it.stop() }; runCatching { it.release() } }
            runCatching { extractor.release() }
            if (wake.isHeld) wake.release()
        }
    }
}
