package app.luma.player

import android.app.*
import android.content.*
import android.graphics.Bitmap
import android.media.*
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

class PlaybackService : Service() {
    inner class LocalBinder : Binder() { val service get() = this@PlaybackService }
    private val binder = LocalBinder()
    private val handler = Handler(Looper.getMainLooper())
    private val artworkWorker = Executors.newSingleThreadExecutor()
    private val observers = LinkedHashSet<() -> Unit>()
    private val prefs by lazy { getSharedPreferences("luma", 0) }
    lateinit var engine: DecodeEngine; private set
    private var outgoing: DecodeEngine?=null
    private var outgoingSong: Song?=null
    private var outgoingOrder: ShuffleOrder.Checkpoint?=null
    private var failedOverlapSource: Uri?=null
    private var overlapMs=0
    var playbackTuning=PlaybackTuning(); private set
    private var lastTuningWarning=-5000L
    private var outgoingDuration=0L
    private lateinit var session: MediaSession
    private lateinit var manager: AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private var focused = false
    private var foreground = false
    @Volatile private var destroyed = false
    private var resumeOnFocus = false
    private var savedPosition = 0L
    private var lastSave = 0L
    @Volatile private var artworkGeneration = 0
    private var artwork: Bitmap? = null
    private var notificationSource: Bitmap?=null
    private var notificationScaled: Bitmap?=null
    private var fallbackTheme: PlayerTheme?=null
    private var fallbackArtwork: Bitmap?=null
    private var notificationColorSource: Bitmap?=null
    private var notificationColorBase: PlayerTheme?=null
    private var notificationColors: PlayerTheme?=null
    private val notificationUpdates=NotificationUpdates()
    private var lastSessionSync=0L
    private val appearanceRefresh=Runnable { if(!destroyed) { updateMetadata(); changed() } }
    private val preferenceListener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { _,key ->
        if(key in setOf("theme","builtinTheme","artworkColors","notificationArtwork","notificationTheme","notificationExtra")) refreshAppearance()
    }
    fun refreshAppearance() { handler.removeCallbacks(appearanceRefresh); handler.postDelayed(appearanceRefresh,80) }
    private val shuffleOrder = ShuffleOrder()
    var current: Song? = null; private set
    var error: String? = null; private set
    val position: Long get() = if (engine.loaded) engine.position else savedPosition
    var songs: List<Song> = emptyList()
        set(value) {
            field=value.toList(); shuffleOrder.update(value.map { it.id })
            val updated=value.firstOrNull { it.id==current?.id && it.uri==current?.uri }
            if(updated!=null && updated!=current) {
                current=updated
                if(::session.isInitialized) { loadArtwork(updated); changed() }
            }
        }
    var shuffle = false
        set(value) {
            if(field==value) return
            field=value
            outgoingOrder=null
            shuffleOrder.select(current?.id)
            prefs.edit().putBoolean("shuffle",value).persist(applicationContext)
            if(::session.isInitialized) changed()
        }
    var repeat = false
        set(value) {
            if(field==value) return
            field=value
            prefs.edit().putBoolean("repeat",value).persist(applicationContext)
            if(::session.isInitialized) changed()
        }

    private val focus = AudioManager.OnAudioFocusChangeListener { change ->
        handler.post {
            if (destroyed) return@post
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS -> pause()
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    focused = false
                    resumeOnFocus = resumeOnFocus || !engine.paused
                    engine.pause(); outgoing?.pause(); persist(); changed()
                }
                AudioManager.AUDIOFOCUS_GAIN -> {
                    focused = true
                    if (resumeOnFocus) { resumeOnFocus = false; if (engine.loaded) engine.resume(); outgoing?.resume(); changed() }
                }
            }
        }
    }
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { pause() }
    }
    private val tick = object : Runnable {
        override fun run() {
            if (destroyed) return
            if (engine.loaded && !engine.paused) {
                if(prefs.getBoolean("crossfade.enabled",false) && !repeat && outgoing==null && songs.size>1 && current?.uri!=failedOverlapSource) {
                    val duration=current?.duration ?: 0
                    val lead=minOf((prefs.getInt("crossfade.seconds",5).coerceIn(1,12)*1000*engine.playbackSpeed).toLong(),duration/2)
                    if(duration>0 && engine.position>0 && duration-engine.position<=lead) { next(1); return }
                }
                // The system extrapolates MediaSession position from its timestamp and speed.
                if(SystemClock.elapsedRealtime()-lastSessionSync>=15000) updateSession()
                if (SystemClock.elapsedRealtime() - lastSave > 5000) persist()
                handler.postDelayed(this, if(prefs.getBoolean("crossfade.enabled",false)) 100 else 5000)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        manager = getSystemService(AUDIO_SERVICE) as AudioManager
        playbackTuning=runCatching { PlaybackTuning(
            prefs.getBoolean("tuning.enabled",false),
            prefs.getInt("tuning.speed",100).coerceIn(PlaybackTuning.MIN_PERCENT,PlaybackTuning.MAX_PERCENT),
            prefs.getInt("tuning.tempo",100).coerceIn(PlaybackTuning.MIN_PERCENT,PlaybackTuning.MAX_PERCENT),
            prefs.getInt("tuning.pitch",0).coerceIn(-PlaybackTuning.MAX_PITCH_STEPS,PlaybackTuning.MAX_PITCH_STEPS)
        ) }.getOrDefault(PlaybackTuning())
        engine = newEngine()
        runCatching {
            val gains = JSONArray(prefs.getString("eq.gains", "[]"))
            if (gains.length() == 16) engine.eq.settings = EqualizerDsp.Settings(prefs.getBoolean("eq.enabled", false),
                prefs.getFloat("eq.preamp", 0f), List(16) { gains.getDouble(it).toFloat().coerceIn(-12f, 12f) })
        }
        if(!prefs.getBoolean("eq.unityDefault",false)) {
            val previous=engine.eq.settings
            val preset=prefs.getString("eq.preset","")
            // Older versions assigned -6 dB to both built-ins and manual curves.
            // Named user presets retain their explicitly saved preamplifier.
            val legacyDefault=previous.preamp==-6f && preset?.startsWith("★ ")!=true
            if(legacyDefault) engine.eq.settings=previous.copy(preamp=0f)
            val edit=prefs.edit().putBoolean("eq.unityDefault",true)
            if(legacyDefault) edit.putFloat("eq.preamp",0f)
            edit.persist(applicationContext)
        }
        engine.effects.settings=runCatching {
            SoundEffectsDsp.Settings(
                prefs.getBoolean("fx.xplod",false),prefs.getBoolean("fx.space",false),prefs.getBoolean("fx.clarity",false),
                prefs.getInt("fx.xplodStrength",100).coerceIn(1,100),
                prefs.getInt("fx.spaceStrength",100).coerceIn(1,100),
                prefs.getInt("fx.clarityStrength",100).coerceIn(1,100)
            )
        }.getOrDefault(SoundEffectsDsp.Settings())
        if(!prefs.getBoolean("fx.migrated",false)) {
            // The former preset becomes an independent effect exactly once, without stacking it.
            val previous=engine.eq.settings
            if(prefs.getString("eq.preset","")=="XPLOD · CMP" && previous.gains==EqualizerDsp.PRESETS.getValue("XPLOD · CMP")) {
                engine.eq.settings=previous.copy(gains=List(16){0f})
                engine.effects.settings=engine.effects.settings.copy(xplod=previous.enabled)
                prefs.edit().putString("eq.gains",JSONArray(engine.eq.settings.gains).toString()).putString("eq.preset","Ровный")
                    .putBoolean("fx.xplod",previous.enabled).putBoolean("fx.migrated",true).persist(applicationContext)
            } else prefs.edit().putBoolean("fx.migrated",true).persist(applicationContext)
        }
        shuffle = prefs.getBoolean("shuffle", false); repeat = prefs.getBoolean("repeat", false)
        restore()
        session = MediaSession(this, "CMP").apply {
            setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { if (engine.paused) toggle() }
                override fun onPause() { pause() }
                override fun onSkipToNext() { next(1) }
                override fun onSkipToPrevious() { next(-1) }
                override fun onSeekTo(pos: Long) { seek(pos) }
                override fun onStop() { stopPlayback() }
                override fun onCustomAction(action: String,extras: Bundle?) {
                    when(action) { "shuffle" -> shuffle=!shuffle; "repeat" -> repeat=!repeat }
                }
            })
            isActive = current != null
        }
        if (Build.VERSION.SDK_INT >= 26) {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(
                NotificationChannel("playback", "Воспроизведение", NotificationManager.IMPORTANCE_LOW))
            focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(focus, handler).build()
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), RECEIVER_NOT_EXPORTED)
        else registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
        session.setSessionActivity(openPlayer())
        updateMetadata(); updateSession()
        current?.let { loadArtwork(it) }
    }
    private fun newEngine(): DecodeEngine {
        lateinit var owner: DecodeEngine
        owner=DecodeEngine(this,{
            if(owner===engine) {
                savedPosition=0
                val song=current
                when {
                    repeat && song!=null -> play(song)
                    PlaybackMath.hasNextAfterEnd(songs.indexOfFirst { it.uri==song?.uri },songs.size) -> next(1)
                    else -> pause()
                }
            }
            else if(owner===outgoing) clearOutgoing()
        },{ message ->
            if(owner===engine) {
                if(!recoverOverlap(owner)) {
                    clearOutgoing()
                    savedPosition=owner.position
                    error=message
                    abandonFocus()
                    persist()
                    changed()
                }
            } else if(owner===outgoing) clearOutgoing()
        },{
            if(owner===engine) {
                val duration=outgoing?.let {
                    val remaining=((outgoingDuration-it.position)/it.playbackSpeed).toInt().coerceIn(100,12000)
                    val incoming=((current?.duration ?: 0L)/2/owner.playbackSpeed).toInt().coerceIn(100,12000)
                    minOf(overlapMs,remaining,incoming)
                } ?: 80
                owner.fade.to(1f,duration); outgoing?.fade?.to(0f,duration)
            }
        },{ if(owner===outgoing) clearOutgoing() },{ accepted ->
            if(owner===engine) {
                updateSession()
                val now=SystemClock.elapsedRealtime()
                if(!accepted && now-lastTuningWarning>=4000) {
                    lastTuningWarning=now
                    android.widget.Toast.makeText(this,"Аудиовыход не поддерживает эти параметры",android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        })
        owner.tuning=playbackTuning
        return owner
    }
    private fun clearOutgoing() {
        val old=outgoing ?: return
        outgoing=null
        outgoingSong=null
        outgoingOrder=null
        old.close()
        engine.tuning=playbackTuning
    }
    private fun recoverOverlap(failed: DecodeEngine): Boolean {
        val previous=outgoing?.takeIf { it.loaded } ?: return false
        val song=outgoingSong ?: return false
        val order=outgoingOrder
        outgoing=null
        outgoingSong=null
        outgoingOrder=null
        engine=previous
        current=song
        savedPosition=previous.position
        failedOverlapSource=song.uri
        if(shuffle && order!=null) shuffleOrder.restore(order)
        previous.fade.to(1f,80)
        failed.close()
        loadArtwork(song)
        persist()
        changed()
        android.widget.Toast.makeText(this,"Переход прерван. Текущий трек продолжается",android.widget.Toast.LENGTH_SHORT).show()
        return true
    }
    fun savePlaybackTuning(value: PlaybackTuning) {
        if(value==playbackTuning) return
        val toggled=value.enabled!=playbackTuning.enabled
        playbackTuning=value
        engine.tuning=value
        outgoing?.tuning=value
        val edit=prefs.edit().putBoolean("tuning.enabled",value.enabled).putInt("tuning.speed",value.speedPercent)
            .putInt("tuning.tempo",value.tempoPercent).putInt("tuning.pitch",value.pitchSteps)
        if(toggled) edit.persist(applicationContext) else edit.apply()
    }
    fun refreshCrossfade() {
        if(!prefs.getBoolean("crossfade.enabled",false)) { clearOutgoing(); engine.fade.to(1f,80) }
        changed()
    }
    override fun onBind(intent: Intent?) = binder
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "shuffle" -> shuffle=!shuffle; "repeat" -> repeat=!repeat; "toggle" -> toggle(); "next" -> next(1); "previous" -> next(-1); "stop" -> stopPlayback()
        }
        return START_NOT_STICKY
    }
    fun addObserver(observer: () -> Unit) { observers.add(observer) }
    fun removeObserver(observer: () -> Unit) { observers.remove(observer) }

    fun play(song: Song, startMs: Long = 0, preserveHistory: Boolean = false, previousOrder: ShuffleOrder.Checkpoint?=null) {
        resumeOnFocus = false
        if (!ensureForeground()) { previousOrder?.let(shuffleOrder::restore); return }
        if (!requestFocus()) {
            previousOrder?.let(shuffleOrder::restore)
            engine.pause(); outgoing?.pause(); changed(); return
        }
        val seconds=prefs.getInt("crossfade.seconds",5).coerceIn(1,12)
        val overlap=prefs.getBoolean("crossfade.enabled",false) && engine.loaded && !engine.paused && current?.uri!=song.uri && startMs==0L
        val order=if(overlap && shuffle) previousOrder ?: shuffleOrder.checkpoint() else null
        if (!preserveHistory) shuffleOrder.select(song.id)
        clearOutgoing()
        if(overlap) {
            val old=engine
            val next=newEngine(); next.eq.settings=old.eq.settings; next.effects.settings=old.effects.settings
            outgoingSong=current
            outgoingOrder=order
            outgoingDuration=current!!.duration
            overlapMs=seconds*1000
            outgoing=old; old.spectrum.enabled=false; engine=next; next.fade.to(0f,0)
        } else engine.fade.to(1f,0)
        failedOverlapSource=null
        current = song; savedPosition = startMs.coerceIn(0, maxOf(0, song.duration - 1)); error = null
        engine.play(song, savedPosition)
        loadArtwork(song)
        persist(); changed()
    }
    private fun loadArtwork(song: Song) {
        artwork = null; updateMetadata()
        val token = ++artworkGeneration
        artworkWorker.execute {
            if(token!=artworkGeneration || destroyed) return@execute
            val bitmap = runCatching {
                Library.metadata(applicationContext, song).first?.let { original ->
                    val scale=minOf(1f,512f/maxOf(original.width,original.height))
                    Bitmap.createScaledBitmap(original,maxOf(1,(original.width*scale).toInt()),maxOf(1,(original.height*scale).toInt()),true)
                }
            }.getOrNull()
            handler.post {
                if (!destroyed && token == artworkGeneration) { artwork = bitmap; updateMetadata(); if (foreground) notifyPlayback() }
            }
        }
    }
    private fun ensureForeground(): Boolean {
        if(!Library.hasAccess(this)) {
            engine.pause()
            clearOutgoing()
            abandonFocus()
            error="Разрешите CMP доступ к музыке в библиотеке."
            changed()
            return false
        }
        if (foreground) return true
        return try {
            val intent = Intent(this, PlaybackService::class.java)
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
            startForeground(1, notification()); foreground = true
            session.isActive=true
            notificationUpdates.posted(notificationPresentation()); true
        } catch (e: RuntimeException) {
            if(foreground) { stopForeground(true); foreground=false; notificationUpdates.clear() }
            stopSelf()
            engine.pause(); outgoing?.pause(); error = "Не удалось запустить фоновое воспроизведение. Откройте CMP и повторите."
            observers.toList().forEach { it() }; false
        }
    }
    private fun requestFocus(): Boolean {
        focused = runCatching {
            if (Build.VERSION.SDK_INT >= 26) manager.requestAudioFocus(focusRequest!!) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            else manager.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }.getOrDefault(false)
        if (!focused) error = "Звук занят другим приложением. Повторите после завершения звонка или воспроизведения."
        return focused
    }
    private fun abandonFocus() {
        resumeOnFocus = false; focused = false
        if (Build.VERSION.SDK_INT >= 26) focusRequest?.let { manager.abandonAudioFocusRequest(it) }
        else manager.abandonAudioFocus(focus)
    }
    fun toggle() {
        resumeOnFocus = false
        val song = current
        if (song == null) { songs.firstOrNull()?.let { play(it) }; return }
        if (!engine.paused) { pause(); return }
        if (!engine.loaded) { play(song, PlaybackMath.resumePosition(savedPosition,song.duration,error!=null)); return }
        if (ensureForeground() && requestFocus()) { engine.resume(); outgoing?.resume(); error = null }
        changed()
    }
    fun pause() {
        resumeOnFocus = false; engine.pause(); outgoing?.pause(); abandonFocus(); persist(); changed()
    }
    fun seek(ms: Long) {
        val song = current ?: return
        clearOutgoing(); engine.fade.to(1f,80)
        val target = ms.coerceIn(0, maxOf(0, song.duration - 1))
        savedPosition = target; if (engine.loaded) engine.seek(target)
        persist(); changed()
    }
    fun next(direction: Int) {
        if (songs.isEmpty()) { pause(); return }
        if (direction < 0 && position > 3000 && current != null) { seek(0); return }
        val index = songs.indexOfFirst { it.id == current?.id }
        val previousOrder=if(shuffle && songs.size>1) shuffleOrder.checkpoint() else null
        val target = if (shuffle && songs.size > 1) {
            if(shuffleOrder.current!=current?.id) shuffleOrder.select(current?.id)
            val id=shuffleOrder.move(direction)
            songs.firstOrNull { it.id==id } ?: songs[PlaybackMath.nextIndex(index,direction,songs.size)!!]
        } else songs[PlaybackMath.nextIndex(index, direction, songs.size)!!]
        play(target, preserveHistory = true, previousOrder=previousOrder)
    }
    fun saveEq(settings: EqualizerDsp.Settings,preset: String="") {
        engine.eq.settings = settings
        outgoing?.eq?.settings=settings
        prefs.edit().putString("eq.preset",preset).putBoolean("eq.enabled", settings.enabled).putFloat("eq.preamp", settings.preamp)
            .putString("eq.gains", JSONArray(settings.gains).toString()).apply()
    }
    fun saveEffects(value: SoundEffectsDsp.Settings) {
        val before=engine.effects.settings
        if(before==value) return
        engine.effects.settings=value
        outgoing?.effects?.settings=value
        val edit=prefs.edit().putBoolean("fx.xplod",value.xplod).putBoolean("fx.space",value.space).putBoolean("fx.clarity",value.clarity)
            .putInt("fx.xplodStrength",value.xplodStrength).putInt("fx.spaceStrength",value.spaceStrength).putInt("fx.clarityStrength",value.clarityStrength)
        if(before.badgeText()!=value.badgeText()) { edit.persist(applicationContext); changed() } else edit.apply()
    }
    fun flushSettings() { prefs.edit().persist(applicationContext) }
    private fun persist() {
        val song = current ?: return
        savedPosition = position.coerceIn(0, song.duration)
        val value = JSONObject().put("id", song.id).put("uri", song.uri.toString()).put("title", song.title)
            .put("artist", song.artist).put("albumId",song.albumId).put("duration", song.duration).put("size", song.size).put("position", savedPosition).put("modified",song.modified)
        prefs.edit().putString("lastSong", value.toString()).apply(); lastSave = SystemClock.elapsedRealtime()
    }
    private fun restore() { runCatching {
        val j = JSONObject(prefs.getString("lastSong", null) ?: return)
        val uri = Uri.parse(j.getString("uri"))
        require(uri.scheme == "content" && uri.authority == "media" && j.getLong("duration") > 0)
        current = Song(j.getLong("id"), uri, j.getString("title"), j.getString("artist"), j.getLong("duration"), j.getLong("size"),j.optLong("albumId",0),j.optLong("modified",0))
        savedPosition = j.optLong("position", 0).coerceIn(0, current!!.duration)
    } }
    private fun changed() {
        if (destroyed) return
        updateSession(); if (foreground) notifyPlayback()
        handler.removeCallbacks(tick)
        if (engine.loaded && !engine.paused) handler.postDelayed(tick, if(prefs.getBoolean("crossfade.enabled",false)) 100 else 1000)
        observers.toList().forEach { it() }
    }
    private fun updateMetadata() {
        val song = current ?: return
        val cover=notificationCover()
        session.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, song.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, song.artist).putLong(MediaMetadata.METADATA_KEY_DURATION, song.duration)
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART,cover)
            .putBitmap(MediaMetadata.METADATA_KEY_ART,cover).build())
    }
    private fun updateSession() {
        lastSessionSync=SystemClock.elapsedRealtime()
        val state = when { error != null -> PlaybackState.STATE_ERROR; current == null -> PlaybackState.STATE_NONE; engine.paused -> PlaybackState.STATE_PAUSED; else -> PlaybackState.STATE_PLAYING }
        val b = PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP)
            .setState(state, position, if (engine.paused) 0f else engine.playbackSpeed)
        if(prefs.getBoolean("notificationExtra",true)) {
            b.addCustomAction("shuffle",if(shuffle) "Выключить перемешивание" else "Включить перемешивание",if(shuffle) R.drawable.ic_shuffle_on else R.drawable.ic_shuffle)
            b.addCustomAction("repeat",if(repeat) "Выключить повтор" else "Включить повтор",if(repeat) R.drawable.ic_repeat_on else R.drawable.ic_repeat)
        }
        if (error != null) b.setErrorMessage(error)
        session.setPlaybackState(b.build())
    }
    private fun notificationPresentation(): NotificationPresentation {
        val extra=prefs.getBoolean("notificationExtra",true)
        val themed=prefs.getBoolean("notificationTheme",true)
        return NotificationPresentation(current?.uri?.toString().orEmpty(),current?.title ?: "CMP",error ?: current?.artist.orEmpty(),
            engine.paused,notificationCover(),notificationTheme().accent,themed,
            extra,extra && shuffle,extra && repeat)
    }
    // Playback notifications have a MediaSession token and are exempt from POST_NOTIFICATIONS.
    @android.annotation.SuppressLint("NotificationPermission")
    private fun notifyPlayback() {
        val value=notificationPresentation()
        if(!notificationUpdates.needsPost(value)) return
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(1,notification())
        notificationUpdates.posted(value)
    }
    private fun pendingFlags()=PendingIntent.FLAG_UPDATE_CURRENT or if(Build.VERSION.SDK_INT>=23) PendingIntent.FLAG_IMMUTABLE else 0
    private fun openPlayer()=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java)
        .setAction("app.luma.player.NOW_PLAYING").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),pendingFlags())
    fun stockCover(song: Song): Bitmap? = if(current?.uri==song.uri) StockArtwork.forSong(this,song,PlayerTheme.load(this)) else null
    private fun notificationCover(): Bitmap? {
        if(!prefs.getBoolean("notificationArtwork",true)) return null
        val source=artwork ?: current?.let { stockCover(it) } ?: run {
            val theme=PlayerTheme.load(this)
            if(fallbackTheme!=theme) { fallbackTheme=theme; fallbackArtwork=NotificationArtwork.fallback(theme) }
            fallbackArtwork
        } ?: return null
        if(notificationSource!==source) {
            notificationSource=source
            val maximum=if(Build.VERSION.SDK_INT<31) 256f else 512f
            val scale=minOf(1f,maximum/maxOf(source.width,source.height))
            notificationScaled=Bitmap.createScaledBitmap(source,maxOf(1,(source.width*scale).toInt()),maxOf(1,(source.height*scale).toInt()),true)
        }
        return notificationScaled
    }
    private fun notificationTheme(): PlayerTheme {
        if(!prefs.getBoolean("notificationTheme",true)) return PlayerTheme(background=0xff1b1b1d.toInt(),surface=0xff303034.toInt(),text=0xfff5f5f5.toInt(),muted=0xffb6b6bd.toInt(),accent=0xffeeeeef.toInt())
        val base=PlayerTheme.load(this)
        if(!base.coverColors) return base
        val source=artwork ?: current?.let { stockCover(it) }
        if(notificationColorBase!=base || notificationColorSource!==source || notificationColors==null) {
            notificationColorBase=base; notificationColorSource=source; notificationColors=ArtworkThemes.resolve(base,source)
        }
        return notificationColors!!
    }
    private fun notification(): Notification {
        fun action(name: String,id: Int)=PendingIntent.getService(this,id,Intent(this,PlaybackService::class.java).setAction(name),pendingFlags())
        val theme=notificationTheme()
        val builder=if(Build.VERSION.SDK_INT>=26) Notification.Builder(this,"playback") else Notification.Builder(this)
        builder.setSmallIcon(R.drawable.ic_notification).setContentTitle(current?.title ?: "CMP")
            .setContentText(error ?: current?.artist ?: "").setLargeIcon(notificationCover())
            .setContentIntent(openPlayer()).setDeleteIntent(action("stop",4)).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT).setColor(theme.accent)
            .setOngoing(!engine.paused).setShowWhen(false).setOnlyAlertOnce(true)
            .addAction(R.drawable.ic_media_previous,"Предыдущий трек",action("previous",1))
            .addAction(if(engine.paused) R.drawable.ic_media_play else R.drawable.ic_media_pause,if(engine.paused) "Воспроизвести" else "Пауза",action("toggle",2))
            .addAction(R.drawable.ic_media_next,"Следующий трек",action("next",3))
        if(prefs.getBoolean("notificationExtra",true)) {
            builder.addAction(if(shuffle) R.drawable.ic_shuffle_on else R.drawable.ic_shuffle,if(shuffle) "Перемешивание включено" else "Перемешивание выключено",action("shuffle",5))
            builder.addAction(if(repeat) R.drawable.ic_repeat_on else R.drawable.ic_repeat,if(repeat) "Повтор включён" else "Повтор выключен",action("repeat",6))
        }
        builder.setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0,1,2))
        if(Build.VERSION.SDK_INT>=26) builder.setColorized(prefs.getBoolean("notificationTheme",true))
        return builder.build()
    }
    private fun stopPlayback(resetPosition: Boolean=true) {
        val resumePosition=position
        persist(); clearOutgoing(); engine.stop(); savedPosition = if(resetPosition) 0 else resumePosition; persist(); abandonFocus()
        error=null
        failedOverlapSource=null
        stopForeground(true); foreground = false; notificationUpdates.clear(); session.isActive = false; stopSelf(); changed()
    }
    override fun onTaskRemoved(rootIntent: Intent?) { if (engine.paused) stopPlayback(resetPosition=false) }
    override fun onDestroy() {
        persist(); destroyed = true; observers.clear(); handler.removeCallbacksAndMessages(null)
        prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        unregisterReceiver(noisy); clearOutgoing(); engine.close(); artworkWorker.shutdownNow(); abandonFocus(); session.release(); super.onDestroy()
    }
}
