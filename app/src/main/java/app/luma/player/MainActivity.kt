package app.luma.player

import android.app.*
import android.content.*
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.text.*
import android.view.*
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity: Activity() {
    private var service: PlaybackService?=null
    private var bound=false
    private var started=false
    @Volatile private var closing=false
    private var libraryLoaded=false
    private var permissionAtStart=false
    private var requestingPermission=false
    private var pendingExport: String?=null
    private var lastLibraryQuery=""
    private var searchExpanded=false
    private lateinit var searchAction: IconView
    private var nowPlaying=false
    private lateinit var libraryPage: LinearLayout
    private lateinit var playerPage: LinearLayout
    private lateinit var pageTitle: TextView
    private lateinit var pageHeader: LinearLayout
    private lateinit var pageAction: IconView
    private lateinit var glassDock: GlassDock
    private var libraryDrawer: LibraryDrawer?=null
    private var lastPlaying: Boolean?=null
    private var updateLibrary: (() -> Unit)?=null
    private var libraryList: ListView?=null
    private var libraryPosition: Parcelable?=null
    private var equalizerDialog: Dialog?=null
    private var restoreEqualizer=false
    private var scanCancellation: CancellationSignal?=null
    private val dialogs=LinkedHashSet<Dialog>()
    private val playbackObserver: () -> Unit = { refresh() }
    private var theme=PlayerTheme()
    private var chromeTheme=PlayerTheme()
    private var playerPalette: PlayerTheme?=null
    private var paletteBitmap: android.graphics.Bitmap?=null
    private var paletteTarget: PlayerTheme?=null
    private var paletteAnimator: android.animation.ValueAnimator?=null
    private lateinit var sceneRoot: FrameLayout
    private var librarySearch: EditText?=null
    private var libraryEmpty: TextView?=null
    private var libraryAccess: Button?=null
    private lateinit var lyricsFeature: LyricsFeature
    private var lyricsRestore: Bundle?=null
    private var lastProgressTick=0L
    private val handler=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor()
    private lateinit var ambient: AmbientView
    private lateinit var cover: CoverView
    private lateinit var spectrum: SpectrumView
    private lateinit var title: TextView
    private lateinit var artist: TextView
    private lateinit var bitrate: TextView
    private lateinit var playbackBadges: PlaybackBadges
    private val badgeMotion=BadgeMotion()
    private var trackQuality: String?=null
    private lateinit var status: TextView
    private lateinit var elapsed: TextView
    private lateinit var duration: TextView
    private lateinit var progress: TrackProgress
    private lateinit var playSlot: FrameLayout
    private lateinit var playButton: IconView
    private lateinit var shuffle: IconView
    private lateinit var repeat: IconView
    private lateinit var transportRow: LinearLayout
    private var coverSong: Song?=null
    @Volatile private var coverGeneration=0
    private var dragging=false
    private var seekTrack: Uri?=null
    private var scanning=false
    private var pendingLibrary=false
    private var library: List<Song> = emptyList()
    private val connection=object: ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val connected=(binder as? PlaybackService.LocalBinder)?.service ?: return
            service=connected
            if(!permitted()) connected.songs=emptyList()
            else if(libraryLoaded) connected.songs=library
            else if(connected.songs.isNotEmpty()) library=connected.songs
            if(started) connected.addObserver(playbackObserver)
            refresh()
            if(restoreEqualizer && started) { restoreEqualizer=false; equalizer() }
        }
        override fun onServiceDisconnected(name: ComponentName?) { service=null; refresh() }
    }
    private val ticker=object: Runnable {
        override fun run() {
            val s=service ?: return
            if(!started || !nowPlaying || s.engine.paused) return
            lyricsFeature.tick()
            val now=SystemClock.uptimeMillis()
            if(!dragging && now-lastProgressTick>=200) {
                lastProgressTick=now
                val position=s.position.coerceIn(0,s.current?.duration ?: 0)
                progress.progress=progressValue(position,s.current?.duration ?: 0); val label=time(position); if(elapsed.text.toString()!=label) elapsed.text=label
            }
            handler.postDelayed(this,50)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lyricsRestore=savedInstanceState
        lastLibraryQuery=savedInstanceState?.getString("libraryQuery").orEmpty()
        searchExpanded=savedInstanceState?.getBoolean("searchExpanded") ?: lastLibraryQuery.isNotEmpty()
        requestingPermission=savedInstanceState?.getBoolean("requestingPermission") ?: false
        libraryPosition=savedInstanceState?.getParcelable("libraryPosition")
        nowPlaying=savedInstanceState?.getBoolean("nowPlaying") ?: (intent?.action=="app.luma.player.NOW_PLAYING")
        restoreEqualizer=savedInstanceState?.getBoolean("equalizerOpen") ?: false
        pendingExport=savedInstanceState?.getString("themeExport")
        volumeControlStream=android.media.AudioManager.STREAM_MUSIC
        theme=PlayerTheme.load(this); buildScreen()
        bound=bindService(Intent(this,PlaybackService::class.java),connection,BIND_AUTO_CREATE)
        scan(false)
    }
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if(intent?.action=="app.luma.player.NOW_PLAYING") selectPage(true)
        if(intent?.action=="app.luma.player.LIBRARY") selectPage(false)
    }
    override fun onStart() {
        super.onStart(); started=true; service?.addObserver(playbackObserver)
        if(permitted()!=permissionAtStart) {
            permissionAtStart=permitted()
            if(permissionAtStart) scan(pendingLibrary)
            else {
                scanCancellation?.cancel(); scanCancellation=null; scanning=false
                library=emptyList(); libraryLoaded=false
                service?.let { it.songs=emptyList(); if(!it.engine.paused) it.pause() }
            }
        }
        val savedTheme=PlayerTheme.load(this)
        val settings=getSharedPreferences("luma",0)
        if(savedTheme!=theme || glassDock.floating!=settings.getBoolean("floatingDock",true)) applyTheme(savedTheme)
        progress.wave=settings.getBoolean("wave",false)
        lyricsFeature.applySettings()
        lyricsFeature.resume()
        if(::ambient.isInitialized) refresh()
        if(pendingLibrary && libraryLoaded && !scanning && permitted()) { pendingLibrary=false; showLibrary() }
        if(restoreEqualizer && service!=null) { restoreEqualizer=false; equalizer() }
    }
    override fun onStop() {
        paletteAnimator?.cancel(); paletteAnimator=null
        if(::playSlot.isInitialized) applyChrome(playerPalette ?: theme)
        started=false; service?.removeObserver(playbackObserver); handler.removeCallbacks(ticker)
        lyricsFeature.pause()
        glassDock.finishMotion(); cover.finishMotion(); playbackBadges.finishMotion()
        libraryDrawer?.finishMotion()
        PlayerMotion.settle(playerPage); PlayerMotion.settle(libraryPage); PlayerMotion.settle(pageTitle)
        PlayerMotion.settle(progress); PlayerMotion.settle(ambient); PlayerMotion.settle(title); PlayerMotion.settle(artist); PlayerMotion.settle(bitrate); PlayerMotion.settle(playSlot)
        PlayerMotion.refreshRate(this,false)
        ambient.moving=false; spectrum.running=false; progress.running=false; service?.engine?.spectrum?.enabled=false
        getSharedPreferences("luma",0).edit().persist(applicationContext)
        super.onStop()
    }
    override fun onSaveInstanceState(out: Bundle) {
        out.putParcelable("libraryPosition",libraryList?.onSaveInstanceState() ?: libraryPosition)
        out.putString("libraryQuery",lastLibraryQuery); out.putBoolean("searchExpanded",searchExpanded); out.putBoolean("nowPlaying",if(libraryDrawer!=null) libraryDrawer?.opened!=true else nowPlaying)
        out.putBoolean("equalizerOpen",equalizerDialog?.isShowing==true || restoreEqualizer)
        out.putString("themeExport",pendingExport)
        out.putBoolean("requestingPermission",requestingPermission)
        lyricsFeature.saveState(out)
        super.onSaveInstanceState(out)
    }
    override fun onDestroy() {
        paletteAnimator?.cancel(); paletteAnimator=null
        closing=true
        if(::lyricsFeature.isInitialized) lyricsFeature.destroy()
        coverGeneration++; service?.removeObserver(playbackObserver); scanCancellation?.cancel()
        dialogs.toList().forEach { it.dismiss() }; dialogs.clear()
        if(bound) unbindService(connection)
        handler.removeCallbacksAndMessages(null); worker.shutdown(); super.onDestroy()
    }
    private fun text(value: String, size: Float, color: Int=theme.text, bold: Boolean=false)=TextView(this).apply {
        text=value; textSize=size; setTextColor(color); gravity=Gravity.CENTER
        if(bold) typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        if(theme.style=="retro") typeface=Typeface.create("monospace",if(bold) Typeface.BOLD else Typeface.NORMAL)
        includeFontPadding=false
    }
    private fun scrollingText(value: String,size: Float,color: Int,bold: Boolean)=PingPongTextView(this).apply {
        text=value; textSize=size; setTextColor(color); includeFontPadding=false
        typeface=Typeface.create(if(theme.style=="retro") "monospace" else "sans-serif",if(bold) Typeface.BOLD else Typeface.NORMAL)
    }
    private fun vertical()=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
    private fun row()=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
    private fun lp(w: Int,h: Int)=LinearLayout.LayoutParams(w,h)
    private fun icon(kind: String,label: String,action: () -> Unit)=IconView(this,kind).apply {
        tint=theme.text; contentDescription=label; setOnClickListener { action() }
        val out=android.util.TypedValue(); getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless,out,true)
        if(out.resourceId!=0) setBackgroundResource(out.resourceId)
        PlayerMotion.press(this)
    }
    private fun buildScreen() {
        libraryDrawer=null
        paletteAnimator?.cancel(); paletteAnimator=null; playerPalette=null; paletteBitmap=null; paletteTarget=null; chromeTheme=theme
        if(::lyricsFeature.isInitialized) {
            lyricsRestore=Bundle().also { lyricsFeature.saveState(it) }
            lyricsFeature.destroy()
        }
        libraryPosition=libraryList?.onSaveInstanceState() ?: libraryPosition
        dragging=false; seekTrack=null
        getTheme().applyStyle(when(theme.style) { "glass" -> R.style.AppTheme_Prism; "retro" -> R.style.AppTheme_Tape; "chrome" -> R.style.AppTheme_Orbit; else -> R.style.AppTheme },true)
        window.statusBarColor=android.graphics.Color.TRANSPARENT
        window.navigationBarColor=android.graphics.Color.TRANSPARENT
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        val root=FrameLayout(this).apply { setBackgroundColor(theme.background) }
        sceneRoot=root
        ambient=AmbientView(this).apply { theme=this@MainActivity.theme }
        root.addView(ambient,FrameLayout.LayoutParams(-1,-1))
        val layout=vertical()
        root.addView(layout,FrameLayout.LayoutParams(-1,-1))
        root.setOnApplyWindowInsetsListener { _, insets ->
            layout.setPadding(insets.systemWindowInsetLeft,insets.systemWindowInsetTop,insets.systemWindowInsetRight,insets.systemWindowInsetBottom)
            insets
        }
        val top=row().apply { setPadding(dp(16),0,dp(8),0) }
        pageHeader=top
        val headerContent=FrameLayout(this)
        pageTitle=text("CMP",TypeScale.HEADING,bold=true).apply {
            gravity=Gravity.START or Gravity.CENTER_VERTICAL
            visibility=if(searchExpanded) View.INVISIBLE else View.VISIBLE
        }
        headerContent.addView(pageTitle,FrameLayout.LayoutParams(-1,-1))
        val search=EditText(this).apply {
            hint="Название или исполнитель"
            textSize=TypeScale.BODY
            isSingleLine=true
            imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setTextColor(theme.text)
            setHintTextColor(theme.muted)
            setPadding(dp(12),0,dp(12),0)
            background=roundRect(theme.surface,dp(14).toFloat())
            visibility=if(searchExpanded) View.VISIBLE else View.INVISIBLE
            setText(lastLibraryQuery)
            setOnEditorActionListener { _,action,_ ->
                if(action!=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) false
                else { hideSearchKeyboard(); clearFocus(); true }
            }
        }
        librarySearch=search
        headerContent.addView(search,FrameLayout.LayoutParams(-1,dp(44),Gravity.CENTER_VERTICAL))
        top.addView(headerContent,LinearLayout.LayoutParams(0,-1,1f))
        searchAction=icon(if(searchExpanded) "close" else "search",if(searchExpanded) "Закрыть поиск" else "Поиск") {
            setLibrarySearchExpanded(!searchExpanded)
        }
        top.addView(searchAction,lp(dp(48),dp(48)))
        pageAction=icon("settings","Меню библиотеки") { libraryMenu() }
        top.addView(pageAction,lp(dp(48),dp(48)))
        layout.addView(top,headerParams())
        val pages=FrameLayout(this)
        layout.addView(pages,LinearLayout.LayoutParams(-1,0,1f))
        playerPage=vertical()
        pages.addView(playerPage,FrameLayout.LayoutParams(-1,-1))
        libraryPage=createLibraryPage()
        pages.addView(libraryPage,FrameLayout.LayoutParams(-1,-1))
        val landscape=resources.configuration.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val content=AdaptivePlayerColumn(this).apply {
            setPadding(dp(if(landscape) 4 else 20),dp(if(landscape) 4 else 12),dp(if(landscape) 4 else 20),dp(if(landscape) 4 else 8))
            if(landscape) gravity=Gravity.CENTER
        }
        val fitted=FitPlayerFrame(this).apply {
            fitToContent=landscape
            // Four transport targets, play button with margins, and column padding.
            if(landscape) { minimumContentWidth=dp(288); maximumContentWidth=dp(420) }
        }
        fitted.addView(content,FrameLayout.LayoutParams(-1,-1))
        val landscapeRow=if(landscape) row().apply {
            layoutDirection=View.LAYOUT_DIRECTION_LTR
            setPadding(dp(24),dp(16),dp(24),dp(16))
            playerPage.addView(this,lp(-1,-1))
        } else null
        if(!landscape) playerPage.addView(fitted,LinearLayout.LayoutParams(-1,-1))
        trackQuality=null
        playbackBadges=PlaybackBadges(this).apply { style=theme.style }
        content.addView(playbackBadges,lp(-1,-2).apply { bottomMargin=dp(if(landscape) 14 else 10) })
        cover=CoverView(this).apply { theme=this@MainActivity.theme; contentDescription="Обложка трека" }
        val artStage=SquareArtworkFrame(this).apply { if(landscape) maximumSide=Int.MAX_VALUE }
        val lyricsPanel=ArtworkLyricsFrame(this,cover)
        lyricsFeature=LyricsFeature(this,lyricsPanel,theme,{ service?.current },{ service?.position ?: 0 },{ service?.seek(it) },{ it.showCmp() })
        lyricsFeature.restoreState(lyricsRestore); lyricsRestore=null
        artStage.addView(lyricsPanel,FrameLayout.LayoutParams(0,0,Gravity.CENTER))
        if(landscapeRow!=null) {
            landscapeRow.addView(artStage,LinearLayout.LayoutParams(0,-1,1f).apply { rightMargin=dp(12) })
            landscapeRow.addView(fitted,LinearLayout.LayoutParams(0,-1,1f).apply { leftMargin=dp(12) })
        } else {
            content.addView(artStage,LinearLayout.LayoutParams(-1,0,1f).apply { bottomMargin=dp(10) })
            content.artwork=artStage
        }
        title=scrollingText("Выберите трек",TypeScale.TITLE,theme.text,true)
        artist=scrollingText("",TypeScale.SECONDARY,theme.muted,false)
        bitrate=text("",TypeScale.CAPTION,theme.muted).apply { letterSpacing=.04f }
        content.addView(title,lp(-1,-2))
        content.addView(artist,lp(-1,-2).apply { topMargin=dp(if(landscape) 6 else 8) })
        content.addView(bitrate,lp(-1,-2).apply { topMargin=dp(6); bottomMargin=dp(if(landscape) 10 else 6) })
        progress=TrackProgress(this).apply {
            theme=this@MainActivity.theme
            wave=getSharedPreferences("luma",0).getBoolean("wave",false)
            progressTintList=ColorStateList.valueOf(theme.accent); thumbTintList=ColorStateList.valueOf(theme.accent)
            progressBackgroundTintList=ColorStateList.valueOf(theme.surface)
            contentDescription="Позиция трека"
            max=10000
            setPadding(dp(8),0,dp(8),0)
            setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(s: SeekBar?) {
                    dragging=true
                    seekTrack=service?.current?.uri
                    if(animationsAllowed()) this@MainActivity.progress.animate().scaleY(1.08f).setDuration(140).setInterpolator(PlayerMotion.ease).start()
                }
                override fun onStopTrackingTouch(s: SeekBar?) {
                    val owner=service
                    val expected=seekTrack
                    val touched=s as? TrackProgress
                    dragging=false; seekTrack=null
                    if(owner!=null && expected!=null && owner.current?.uri==expected && touched!=null && !touched.gestureCancelled) {
                        owner.seek(progressTime(touched.progress))
                    } else refresh()
                    val bar=this@MainActivity.progress
                    if(animationsAllowed()) bar.animate().scaleY(1f).setDuration(220).setInterpolator(PlayerMotion.ease).start()
                    else PlayerMotion.settle(bar)
                }
                override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) {
                    if(user && (!dragging || seekTrack==service?.current?.uri)) {
                        elapsed.text=time(progressTime(p))
                        if(!dragging) service?.seek(progressTime(p))
                    }
                }
            })
        }
        content.addView(progress,lp(-1,dp(if(landscape) 24 else 28)))
        // Preserve touch ownership when a layout pass happens during a drag.
        val progressBounds=android.graphics.Rect()
        content.touchDelegate=object: TouchDelegate(progressBounds,progress) {
                private var tracking=false
                override fun onTouchEvent(event: MotionEvent): Boolean {
                    if(event.actionMasked==MotionEvent.ACTION_DOWN) tracking=progressBounds.contains(event.x.toInt(),event.y.toInt())
                    if(!tracking) return false
                    val copy=MotionEvent.obtain(event)
                    // The default TouchDelegate centers both coordinates, which would seek to 50%.
                    copy.offsetLocation(-progress.left.toFloat(),progress.height/2f-event.y)
                    val handled=progress.dispatchTouchEvent(copy)
                    copy.recycle()
                    if(event.actionMasked==MotionEvent.ACTION_UP || event.actionMasked==MotionEvent.ACTION_CANCEL) tracking=false
                    return handled
                }
        }
        content.onContentLayout={
            progressBounds.set(progress.left,progress.top-dp(10),progress.right,progress.bottom+dp(10))
        }
        val times=row(); elapsed=text("0:00",TypeScale.CAPTION,theme.muted); duration=text("0:00",TypeScale.CAPTION,theme.muted)
        elapsed.gravity=Gravity.START; duration.gravity=Gravity.END
        times.addView(elapsed,LinearLayout.LayoutParams(0,-2,1f)); times.addView(duration,LinearLayout.LayoutParams(0,-2,1f))
        content.addView(times,lp(-1,-2).apply { bottomMargin=dp(if(landscape) 10 else 12) })
        val controls=row().apply { gravity=Gravity.CENTER }
        transportRow=controls
        shuffle=icon("shuffle","Случайный порядок") { service?.let { it.shuffle=!it.shuffle; refresh() } }
        repeat=icon("repeat","Повтор трека") { service?.let { it.repeat=!it.repeat; refresh() } }
        controls.addView(shuffle,LinearLayout.LayoutParams(0,dp(48),1f))
        controls.addView(icon("previous","Предыдущий трек") { service?.next(-1) },LinearLayout.LayoutParams(0,dp(56),1f))
        playSlot=FrameLayout(this).apply { background=android.graphics.drawable.GradientDrawable().apply {
            cornerRadius=dp(when(theme.style) { "retro" -> 12; "chrome" -> 22; else -> 40 }).toFloat()
            if(theme.style=="glass" || theme.style=="chrome") {
                colors=intArrayOf(theme.text,theme.accent)
                orientation=android.graphics.drawable.GradientDrawable.Orientation.TL_BR
                setStroke(dp(1),theme.text)
            } else setColor(theme.accent)
        } }
        playButton=icon("play","Воспроизвести") {
            if(service?.current==null && library.isEmpty()) openLibrary() else service?.toggle()
        }.apply { tint=theme.background }
        playSlot.addView(playButton,FrameLayout.LayoutParams(-1,-1))
        val playSide=dp(if(landscape) 52 else 72)
        controls.addView(playSlot,lp(playSide,playSide).apply {
            val margin=dp(if(landscape) 8 else 10)
            setMargins(margin,0,margin,0)
        })
        controls.addView(icon("next","Следующий трек") { service?.next(1) },LinearLayout.LayoutParams(0,dp(56),1f))
        controls.addView(repeat,LinearLayout.LayoutParams(0,dp(48),1f))
        content.addView(controls,lp(-1,dp(if(landscape) 56 else 80)))
        content.controls=controls
        status=text("Библиотека · Эквалайзер · Темы",TypeScale.CAPTION,theme.muted)
        status.maxLines=1; status.ellipsize=TextUtils.TruncateAt.END
        status.setOnClickListener {
            val message=service?.error ?: return@setOnClickListener
            AlertDialog.Builder(this).setTitle("Воспроизведение остановлено").setMessage(message)
                .setPositiveButton("Повторить") { _,_ -> service?.toggle() }.setNegativeButton("Закрыть",null).showCmp()
        }
        content.addView(status,lp(-1,dp(18)))
        spectrum=SpectrumView(this).apply { theme=this@MainActivity.theme; importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        val spectrumHeight=if(landscape) (resources.configuration.screenHeightDp/9).coerceIn(28,56) else 36
        content.addView(spectrum,lp(-1,dp(spectrumHeight)).apply { topMargin=dp(if(landscape) 16 else 4) })
        content.visualizer=spectrum
        val floating=getSharedPreferences("luma",0).getBoolean("floatingDock",true)
        val dockHeight=dp(((if(landscape) 56 else 72)*resources.configuration.fontScale.coerceIn(1f,1.6f)).roundToInt())
        glassDock=GlassDock(this,compact=landscape).apply {
            theme=this@MainActivity.theme
            this.floating=floating
            onNavigate={ index -> selectPage(index==1) }
        }
        layout.addView(glassDock,lp(-1,dockHeight).apply {
            if(floating) setMargins(dp(16),dp(if(landscape) 4 else 8),dp(16),dp(if(landscape) 4 else 10))
        })
        if(landscape) {
            glassDock.visibility=View.GONE
            layout.removeView(top)
            pages.removeView(libraryPage)
            val drawer=LibraryDrawer(this)
            drawer.onClosed={ hideSearchKeyboard(); librarySearch?.clearFocus() }
            drawer.gestureArea=lyricsPanel
            drawer.panel.setBackgroundColor(theme.background)
            drawer.panel.addView(top,headerParams())
            drawer.panel.addView(libraryPage,LinearLayout.LayoutParams(-1,0,1f))
            root.removeView(layout)
            drawer.addView(layout,0,FrameLayout.LayoutParams(-1,-1))
            root.addView(drawer,FrameLayout.LayoutParams(-1,-1))
            root.setOnApplyWindowInsetsListener { _,insets ->
                layout.setPadding(0,0,0,0)
                val horizontal=maxOf(insets.systemWindowInsetLeft,insets.systemWindowInsetRight)
                drawer.setPadding(horizontal,insets.systemWindowInsetTop,horizontal,insets.systemWindowInsetBottom)
                if(Build.VERSION.SDK_INT>=29) {
                    val gestures=insets.systemGestureInsets
                    drawer.systemGestureLeft=gestures.left
                    drawer.systemGestureRight=gestures.right
                    drawer.systemGestureBottom=gestures.bottom
                }
                insets
            }
            libraryDrawer=drawer
        }
        setContentView(root); root.requestApplyInsets(); selectPage(nowPlaying)
        if(started && animationsAllowed()) PlayerMotion.reveal(layout,dp(6).toFloat(),if(theme.style=="retro") 260 else 420)
    }
    private fun refresh() {
        if(!::playSlot.isInitialized || isDestroyed || closing) return
        val s=service; val song=s?.current
        lyricsFeature.track(song)
        val playing=s!=null && !s.engine.paused
        val visible=started && hasWindowFocus()
        val motion=animationsAllowed()
        PlayerMotion.refreshRate(this,visible && motion)
        cover.animationsEnabled=visible && motion
        if((!visible || !motion) && paletteAnimator?.isRunning==true) {
            paletteAnimator?.cancel(); paletteAnimator=null; applyChrome(paletteTarget ?: theme)
        }
        if(!visible || !motion) { glassDock.finishMotion(); cover.finishMotion() }
        ambient.moving=nowPlaying && visible && motion
        progress.running=nowPlaying && playing && visible && motion
        val spectrumEnabled=theme.visualizer && getSharedPreferences("luma",0).getBoolean("showSpectrum",true)
        spectrum.theme=chromeTheme.copy(visualizer=spectrumEnabled)
        spectrum.source=s?.engine?.spectrum; spectrum.running=nowPlaying && playing && visible && spectrumEnabled
        s?.engine?.spectrum?.enabled=nowPlaying && spectrumEnabled && visible
        if(lastPlaying!=null && lastPlaying!=playing && visible && nowPlaying && motion) {
            playSlot.animate().cancel(); playSlot.scaleX=.92f; playSlot.scaleY=.92f
            playSlot.animate().scaleX(1f).scaleY(1f).setDuration(300).setInterpolator(PlayerMotion.ease).start()
        }
        lastPlaying=playing
        playButton.kind=if(playing) "pause" else "play"
        playButton.contentDescription=if(playing) "Пауза" else "Воспроизвести"
        playButton.isEnabled=s!=null; playButton.alpha=if(s!=null) 1f else .45f
        progress.isEnabled=song!=null
        if(song==null) trackQuality=null
        shuffle.tint=if(s?.shuffle==true) chromeTheme.accent else chromeTheme.muted; shuffle.isSelected=s?.shuffle==true
        repeat.tint=if(s?.repeat==true) chromeTheme.accent else chromeTheme.muted; repeat.active=s?.repeat==true; repeat.isSelected=s?.repeat==true
        status.text=s?.error ?: if(song!=null) (if(playing) "СЕЙЧАС ИГРАЕТ" else "ПАУЗА") else if(scanning) "Поиск музыки…" else "${library.size} треков на устройстве"
        status.visibility=if(s?.error!=null) View.VISIBLE else View.GONE
        updateLibrary?.invoke()
        status.isClickable=s?.error!=null; status.isFocusable=s?.error!=null
        status.setTextColor(if(s?.error!=null) chromeTheme.accent else chromeTheme.muted)
        status.contentDescription=s?.error?.let { "Ошибка: $it. Нажмите для подробностей." } ?: status.text
        if(song==null && coverSong!=null) {
            coverSong=null; coverGeneration++; setCover(null); ambient.artwork(null)
            title.text="Выберите трек"; artist.text=""; bitrate.text=""
            progress.progress=0; progress.durationMs=0; elapsed.text="0:00"; duration.text="0:00"
        }
        if(song!=null) {
            title.text=song.title; artist.text=song.artist
            duration.text=time(song.duration)
            progress.durationMs=song.duration
            progress.keyProgressIncrement=maxOf(1,progressValue(5000,song.duration))
            if(!dragging || seekTrack!=song.uri) { progress.progress=progressValue(s.position,song.duration); elapsed.text=time(s.position) }
            if(coverSong!=song) {
                coverSong=song; val token=++coverGeneration
                if(visible && nowPlaying && motion) {
                    PlayerMotion.reveal(title,dp(7).toFloat(),340)
                    PlayerMotion.reveal(artist,dp(5).toFloat(),420)
                    PlayerMotion.reveal(bitrate,0f,480)
                }
                val placeholder=service?.stockCover(song)
                setCover(placeholder)
                bitrate.text=if(song.estimatedBitrate>0) "≈ ${song.estimatedBitrate} кбит/с" else "Битрейт неизвестен"
                trackQuality=null
                worker.execute {
                    if(token!=coverGeneration || closing) return@execute
                    val result=runCatching { Library.metadata(applicationContext,song) }.getOrNull()
                    handler.post {
                        if(!isDestroyed && token==coverGeneration) {
                            val image=result?.first ?: service?.stockCover(song)
                            setCover(image)
                            if((result?.second ?: 0)>0) bitrate.text="${result!!.second} кбит/с"
                            val kbps=result?.second?.takeIf { it>0 } ?: song.estimatedBitrate
                            trackQuality=AudioQuality.classify(kbps,result?.third.orEmpty())
                            updatePlaybackBadges()
                        }
                    }
                }
            }
        }
        updatePlaybackBadges()
        lyricsFeature.tick()
        handler.removeCallbacks(ticker)
        if(started && nowPlaying && playing) handler.postDelayed(ticker,50)
    }
    private fun updatePlaybackBadges() {
        val s=service
        if(s==null) { playbackBadges.labels(null,"",false); return }
        val visible=started && nowPlaying && hasWindowFocus() && s.current!=null
        val effects=s.engine.effects.settings.badgeText()
        val motion=animationsAllowed()
        val animate=badgeMotion.update(effects,visible,motion)
        if(!visible || !motion) playbackBadges.finishMotion()
        if(s.current==null) { playbackBadges.labels(null,"",false); return }
        // Keep the displayed effects while the page is hidden; navigation is not a toggle.
        if(visible) playbackBadges.labels(trackQuality,effects,animate,reserveQuality=true)
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if(::playSlot.isInitialized) refresh() }
    private fun permitted()=Library.hasAccess(this)
    private fun scan(open: Boolean) {
        pendingLibrary=pendingLibrary || open
        if(!permitted() || scanning) return
        scanning=true; val signal=CancellationSignal(); scanCancellation=signal; refresh()
        worker.execute {
            val result=runCatching { Library.scan(applicationContext,signal) }
            handler.post {
                if(closing || isDestroyed || scanCancellation!==signal) return@post
                scanCancellation=null
                scanning=false
                if(permitted()) result.onSuccess { library=it; libraryLoaded=true; service?.songs=it }
                    .onFailure { if(it !is OperationCanceledException) toast("Не удалось прочитать библиотеку") }
                refresh()
                if(pendingLibrary) { pendingLibrary=false; showLibrary() }
            }
        }
    }
    private fun openLibrary() {
        selectPage(false)
        pendingLibrary=true
        if(!permitted()) {
            if(Build.VERSION.SDK_INT>=23 && !requestingPermission) { requestingPermission=true; requestPermissions(arrayOf(Library.audioPermission),10) }
        } else scan(true)
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==10) {
            requestingPermission=false
            if(permitted()) scan(true)
            else {
                pendingLibrary=false
                AlertDialog.Builder(this).setTitle("Доступ к музыке").setMessage("Разрешите доступ к аудиофайлам в настройках Android, чтобы открыть библиотеку.")
                    .setPositiveButton("Настройки") { _,_ ->
                        runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName"))) }
                            .onFailure { toast("Не удалось открыть настройки Android") }
                    }.setNegativeButton("Позже",null).showCmp()
            }
        }
    }
    private fun selectPage(player: Boolean) {
        libraryDrawer?.let { drawer ->
            nowPlaying=true
            playerPage.visibility=View.VISIBLE; libraryPage.visibility=View.VISIBLE; pageHeader.visibility=View.VISIBLE
            pageAction.visibility=View.VISIBLE; ambient.visibility=View.VISIBLE
            drawer.show(!player)
            if(player) { hideSearchKeyboard(); librarySearch?.clearFocus() }
            refresh()
            return
        }
        val changed=nowPlaying!=player
        val animate=changed && started && hasWindowFocus() && animationsAllowed()
        nowPlaying=player
        pageHeader.visibility=if(player) View.GONE else View.VISIBLE
        if(!animate) { PlayerMotion.settle(playerPage); PlayerMotion.settle(libraryPage) }
        playerPage.visibility=if(player) View.VISIBLE else View.GONE
        libraryPage.visibility=if(player) View.GONE else View.VISIBLE
        ambient.visibility=if(player) View.VISIBLE else View.INVISIBLE
        colorTransition(playerPalette ?: theme,animate)
        glassDock.select(if(player) 1 else 0,animate)
        if(animate) {
            PlayerMotion.reveal(if(player) playerPage else libraryPage,dp(if(player) 14 else -10).toFloat(),380)
            PlayerMotion.reveal(pageTitle,dp(4).toFloat(),260)
            if(player) PlayerMotion.reveal(ambient,0f,500)
        }
        pageAction.visibility=if(player) View.INVISIBLE else View.VISIBLE
        pageAction.kind="settings"
        pageAction.contentDescription="Меню библиотеки"
        if(player) {
            hideSearchKeyboard()
            librarySearch?.clearFocus()
            libraryPage.clearFocus()
        }
        refresh()
    }
    private fun setCover(image: android.graphics.Bitmap?) {
        cover.bitmap=image; lyricsFeature.image(image)
        if(image!==paletteBitmap || playerPalette==null) {
            paletteBitmap=image
            playerPalette=ArtworkThemes.resolve(theme,image)
            colorTransition(playerPalette!!,started && hasWindowFocus())
        }
        if(theme.coverColors) ambient.artwork(image)
    }
    private fun colorTransition(target: PlayerTheme,animate: Boolean) {
        if(paletteTarget==target) return
        paletteTarget=target; paletteAnimator?.cancel(); paletteAnimator=null
        val from=chromeTheme
        if(!animate || !animationsAllowed() || from==target) { applyChrome(target); return }
        paletteAnimator=android.animation.ValueAnimator.ofFloat(0f,1f).apply {
            duration=360; interpolator=PlayerMotion.ease
            addUpdateListener {
                val f=it.animatedValue as Float
                applyChrome(target.copy(background=ArtworkPalette.mix(from.background,target.background,f),surface=ArtworkPalette.mix(from.surface,target.surface,f),
                    text=ArtworkPalette.mix(from.text,target.text,f),muted=ArtworkPalette.mix(from.muted,target.muted,f),accent=ArtworkPalette.mix(from.accent,target.accent,f)))
            }
            start()
        }
    }
    private fun applyChrome(value: PlayerTheme) {
        chromeTheme=value
        playbackBadges.style=value.style
        sceneRoot.setBackgroundColor(value.background)
        libraryDrawer?.panel?.setBackgroundColor(value.background)
        pageTitle.setTextColor(value.text); pageAction.tint=value.text; searchAction.tint=value.text
        librarySearch?.apply { setTextColor(value.text); setHintTextColor(value.muted); backgroundTintList=ColorStateList.valueOf(value.surface); highlightColor=(value.accent and 0xffffff) or 0x55000000 }
        libraryEmpty?.setTextColor(value.muted); libraryAccess?.apply { setTextColor(value.accent); backgroundTintList=ColorStateList.valueOf(value.surface) }
        (libraryList?.divider as? android.graphics.drawable.ColorDrawable)?.color=(value.muted and 0xffffff) or 0x18000000
        libraryList?.let { list -> for(i in 0 until list.childCount) (list.getChildAt(i) as? LinearLayout)?.let { item ->
            (item.getChildAt(0) as? TextView)?.setTextColor(if(item.tag==service?.current?.id) value.accent else value.text)
            (item.getChildAt(1) as? TextView)?.setTextColor(value.muted)
        } }
        ambient.theme=value; cover.theme=value; progress.theme=value
        progress.progressTintList=ColorStateList.valueOf(value.accent); progress.thumbTintList=ColorStateList.valueOf(value.accent)
        progress.progressBackgroundTintList=ColorStateList.valueOf(value.surface)
        spectrum.theme=value.copy(visualizer=theme.visualizer && getSharedPreferences("luma",0).getBoolean("showSpectrum",true))
        title.setTextColor(value.text); artist.setTextColor(value.muted); bitrate.setTextColor(value.muted)
        elapsed.setTextColor(value.muted); duration.setTextColor(value.muted)
        status.setTextColor(if(service?.error!=null) value.accent else value.muted)
        shuffle.tint=if(service?.shuffle==true) value.accent else value.muted
        repeat.tint=if(service?.repeat==true) value.accent else value.muted
        for(i in 0 until transportRow.childCount) (transportRow.getChildAt(i) as? IconView)?.let { icon ->
            if(icon!==shuffle && icon!==repeat) icon.tint=value.text
            (icon.background as? android.graphics.drawable.RippleDrawable)?.setColor(ColorStateList.valueOf((value.accent and 0xffffff) or 0x40000000))
        }
        for(icon in listOf(playButton,pageAction,searchAction)) (icon.background as? android.graphics.drawable.RippleDrawable)?.setColor(ColorStateList.valueOf((value.accent and 0xffffff) or 0x40000000))
        playButton.tint=value.background
        (playSlot.background as? android.graphics.drawable.GradientDrawable)?.apply {
            if(value.style=="glass" || value.style=="chrome") { colors=intArrayOf(value.text,value.accent); setStroke(dp(1),value.text) }
            else setColor(value.accent)
        }
        glassDock.theme=value; lyricsFeature.palette(value)
    }
    private fun displayTheme()=playerPalette ?: chromeTheme
    private fun hideSearchKeyboard() {
        val field=librarySearch ?: return
        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(field.windowToken,0)
    }
    private fun setLibrarySearchExpanded(expanded: Boolean) {
        val field=librarySearch ?: return
        searchExpanded=expanded
        pageHeader.layoutParams=headerParams()
        PlayerMotion.settle(field)
        PlayerMotion.settle(pageTitle)
        field.visibility=if(expanded) View.VISIBLE else View.INVISIBLE
        pageTitle.visibility=if(expanded) View.INVISIBLE else View.VISIBLE
        searchAction.kind=if(expanded) "close" else "search"
        searchAction.contentDescription=if(expanded) "Закрыть поиск" else "Поиск"
        if(expanded) {
            field.requestFocus()
            field.setSelection(field.length())
            field.post {
                if(searchExpanded && (!nowPlaying || libraryDrawer?.opened==true) && librarySearch===field && field.hasFocus()) {
                    (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                        .showSoftInput(field,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                }
            }
        } else {
            hideSearchKeyboard()
            field.clearFocus()
            field.text.clear()
            libraryPage.requestFocus()
        }
        if(animationsAllowed()) PlayerMotion.reveal(if(expanded) field else pageTitle,dp(3).toFloat(),220)
    }
    override fun onBackPressed() {
        when {
            searchExpanded && libraryDrawer?.opened==true -> setLibrarySearchExpanded(false)
            libraryDrawer?.opened==true -> { hideSearchKeyboard(); libraryDrawer?.show(false) }
            nowPlaying && lyricsFeature.isOpen -> lyricsFeature.close()
            nowPlaying -> selectPage(false)
            searchExpanded -> setLibrarySearchExpanded(false)
            else -> super.onBackPressed()
        }
    }
    private fun headerParams()=LinearLayout.LayoutParams(-1,dp(48)).apply {
        gravity=Gravity.CENTER_HORIZONTAL
        marginStart=dp(8); marginEnd=dp(8)
        topMargin=dp(2); bottomMargin=dp(4)
    }
    private fun libraryMenu() {
        LibraryMenu(this,displayTheme()).show(listOf(
            { equalizer() },
            { appearance() },
            { openLibrary() },
            { AlertDialog.Builder(this).setTitle("ЭКСТРА").setItems(arrayOf("Текст песни","Плавный переход","Скорость, темп и высота","Иконки")) { _,index ->
                when(index) {
                    0 -> lyricsFeature.settings()
                    1 -> crossfadeOptions()
                    2 -> playbackTuningOptions()
                    3 -> LauncherIconPicker(this,displayTheme()).show { it.showCmp() }
                }
            }.showCmp(); Unit },
            { AlertDialog.Builder(this).setTitle("CMP").setMessage("Создатель: 4rch\nВерсия ${packageManager.getPackageInfo(packageName,0).versionName}")
                .setNeutralButton("Настроить CMP") { _,_ -> startActivity(Intent(this,SetupActivity::class.java).putExtra("review",true)) }
                .setNegativeButton("О данных") { _,_ ->
                    AlertDialog.Builder(this).setTitle("Конфиденциальность").setMessage(assets.open("privacy.txt").bufferedReader(Charsets.UTF_8).use { it.readText() }).setPositiveButton("Закрыть",null).showCmp()
                }.setPositiveButton("Закрыть",null).showCmp(); Unit }
        )) { it.showCmp() }
    }
    private fun crossfadeOptions() {
        val prefs=getSharedPreferences("luma",0)
        val box=vertical().apply { setPadding(dp(20),dp(8),dp(20),dp(16)) }
        val enabled=Switch(this).apply { text="Плавный переход"; isChecked=prefs.getBoolean("crossfade.enabled",false) }
        val seconds=prefs.getInt("crossfade.seconds",5).coerceIn(1,12)
        val label=text("Длительность: $seconds с",TypeScale.BODY,displayTheme().text)
        val slider=SeekBar(this).apply { max=11; progress=seconds-1; contentDescription="Длительность перехода"; isEnabled=enabled.isChecked }
        box.addView(enabled,lp(-1,-2)); box.addView(label,lp(-1,-2).apply { topMargin=dp(16) }); box.addView(slider,lp(-1,dp(48)))
        enabled.setOnCheckedChangeListener { _,value ->
            prefs.edit().putBoolean("crossfade.enabled",value).persist(applicationContext)
            slider.isEnabled=value; service?.refreshCrossfade()
        }
        slider.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?,value: Int,user: Boolean) {
                label.text="Длительность: ${value+1} с"; slider.contentDescription="Длительность перехода: ${value+1} секунд"
                if(user) prefs.edit().putInt("crossfade.seconds",value+1).apply()
            }
            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) {
                prefs.edit().putInt("crossfade.seconds",slider.progress+1).persist(applicationContext); service?.refreshCrossfade()
            }
        })
        AlertDialog.Builder(this).setTitle("Плавный переход").setView(box).setPositiveButton("Готово",null).showCmp()
    }
    private fun playbackTuningOptions() {
        val s=service ?: return
        val colors=displayTheme()
        val independent=Build.VERSION.SDK_INT>=23
        val box=vertical().apply { setPadding(dp(20),dp(4),dp(20),dp(16)) }
        val enabled=Switch(this).apply { text="Изменять звучание"; isChecked=s.playbackTuning.enabled }
        box.addView(enabled,lp(-1,-2))
        val sliders=ArrayList<SeekBar>()
        fun factor(percent: Int)="%.2f×".format(java.util.Locale.US,percent/100f).replace('.',',')
        fun semitones(steps: Int): String {
            val number=if(steps%2==0) (steps/2).toString() else (steps/2.0).toString().replace('.',',')
            return (if(steps>0) "+" else "")+number+" пт"
        }
        fun control(title: String,description: String,min: Int,max: Int,initial: Int,format: (Int)->String,change: (Int)->Unit): SeekBar {
            val header=row()
            header.addView(text(title,TypeScale.BODY,colors.text,true).apply { gravity=Gravity.START or Gravity.CENTER_VERTICAL },LinearLayout.LayoutParams(0,-2,1f))
            val value=text(format(initial),TypeScale.BODY,colors.accent,true)
            header.addView(value,lp(-2,-2))
            box.addView(header,lp(-1,-2).apply { topMargin=dp(16) })
            box.addView(text(description,TypeScale.CAPTION,colors.muted).apply { gravity=Gravity.START },lp(-1,-2).apply { topMargin=dp(4) })
            val slider=SeekBar(this).apply {
                this.max=max-min
                progress=initial-min
                contentDescription="$title, ${format(initial)}"
                isEnabled=enabled.isChecked
            }
            slider.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?,progress: Int,user: Boolean) {
                    val setting=progress+min
                    value.text=format(setting)
                    slider.contentDescription="$title, ${format(setting)}"
                    if(user) change(setting)
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) { s.flushSettings() }
            })
            box.addView(slider,lp(-1,dp(48)))
            sliders.add(slider)
            return slider
        }
        val minimum=PlaybackTuning.MIN_PERCENT
        val maximum=PlaybackTuning.MAX_PERCENT
        val steps=PlaybackTuning.MAX_PITCH_STEPS
        val speed=control("Скорость","Меняет темп и высоту вместе",minimum,maximum,s.playbackTuning.speedPercent,::factor) {
            s.savePlaybackTuning(s.playbackTuning.copy(speedPercent=it))
        }
        val tempo=if(independent) control("Темп","Меняет длительность трека",minimum,maximum,s.playbackTuning.tempoPercent,::factor) {
            s.savePlaybackTuning(s.playbackTuning.copy(tempoPercent=it))
        } else null
        val pitch=if(independent) control("Высота","Сдвиг в полутонах",-steps,steps,s.playbackTuning.pitchSteps,::semitones) {
            s.savePlaybackTuning(s.playbackTuning.copy(pitchSteps=it))
        } else null
        enabled.setOnCheckedChangeListener { _,value ->
            s.savePlaybackTuning(s.playbackTuning.copy(enabled=value))
            sliders.forEach { it.isEnabled=value }
        }
        val reset=Button(this).apply {
            text="Сбросить значения"
            setOnClickListener {
                s.savePlaybackTuning(PlaybackTuning(enabled.isChecked))
                speed.progress=100-minimum; tempo?.progress=100-minimum; pitch?.progress=steps
                s.flushSettings()
            }
        }
        box.addView(reset,lp(-1,-2))
        AlertDialog.Builder(this).setTitle(if(independent) "Скорость, темп и высота" else "Скорость")
            .setView(ScrollView(this).apply { addView(box) }).setPositiveButton("Готово") { _,_ -> s.flushSettings() }.showCmp()
    }
    private fun showLibrary() { updateLibrary?.invoke() }
    private fun createLibraryPage(): LinearLayout {
        val box=vertical().apply { setPadding(dp(24),0,dp(24),0); isFocusableInTouchMode=true }
        val search=checkNotNull(librarySearch)
        fun filter(query: String)=library.filter { it.title.contains(query,true) || it.artist.contains(query,true) }
        var renderedLibrary=library
        var renderedQuery=lastLibraryQuery.trim()
        var filtered=filter(renderedQuery)
        var renderedTrack=service?.current?.uri
        val adapter=object: BaseAdapter() {
            override fun getCount()=filtered.size
            override fun getItem(position: Int)=filtered[position]
            override fun getItemId(position: Int)=filtered[position].id
            override fun hasStableIds()=true
            override fun getView(position: Int, recycled: View?, parent: ViewGroup?): View {
                val song=filtered[position]
                val item=recycled as? LinearLayout ?: vertical().apply {
                    setPadding(dp(4),dp(12),dp(4),dp(12))
                    minimumHeight=dp(68)
                    addView(text("",TypeScale.BODY,bold=true).apply { gravity=Gravity.START; maxLines=1; ellipsize=TextUtils.TruncateAt.END })
                    addView(text("",TypeScale.SECONDARY,theme.muted).apply { gravity=Gravity.START; maxLines=1; ellipsize=TextUtils.TruncateAt.END },lp(-1,-2).apply { topMargin=dp(5) })
                }
                item.tag=song.id
                (item.getChildAt(0) as TextView).apply { text=song.title; setTextColor(if(service?.current?.id==song.id) chromeTheme.accent else chromeTheme.text) }
                (item.getChildAt(1) as TextView).apply { text="${song.artist}  ·  ${time(song.duration)}"; setTextColor(chromeTheme.muted) }
                return item
            }
        }
        val list=ListView(this).apply { this.adapter=adapter; divider=android.graphics.drawable.ColorDrawable((theme.muted and 0xffffff) or 0x18000000); dividerHeight=dp(1); isVerticalScrollBarEnabled=false; clipToPadding=false; setPadding(0,0,0,dp(12)) }
        libraryList=list
        val empty=text("Библиотека пуста",15f,theme.muted).apply { setPadding(dp(8),dp(24),dp(8),dp(24)) }
        libraryEmpty=empty
        if(library.isNotEmpty() && filtered.isEmpty()) empty.text="Ничего не найдено"
        val frame=FrameLayout(this); frame.addView(list,FrameLayout.LayoutParams(-1,-1)); frame.addView(empty,FrameLayout.LayoutParams(-1,-2,Gravity.CENTER)); list.emptyView=empty
        box.addView(frame,LinearLayout.LayoutParams(-1,0,1f))
        search.addTextChangedListener(object: TextWatcher {
            override fun beforeTextChanged(s: CharSequence?,start: Int,count: Int,after: Int) {}
            override fun onTextChanged(s: CharSequence?,start: Int,before: Int,count: Int) {
                lastLibraryQuery=s.toString()
                libraryPosition=null
                updateLibrary?.invoke()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        val access=Button(this).apply { text="Разрешить доступ к музыке"; setTextColor(theme.accent); setOnClickListener { openLibrary() } }
        libraryAccess=access
        box.addView(access,lp(-1,dp(52)))
        updateLibrary={
            val query=lastLibraryQuery.trim()
            val currentTrack=service?.current?.uri
            val resultsChanged=renderedLibrary!==library || renderedQuery!=query
            val selectionChanged=renderedTrack!=currentTrack
            if(resultsChanged) {
                renderedLibrary=library
                renderedQuery=query
                filtered=filter(query)
            }
            renderedTrack=currentTrack
            empty.text=when {
                !permitted() -> "Разрешите доступ, чтобы показать музыку с телефона."
                scanning -> "Поиск музыки…"
                library.isEmpty() -> "Нет музыки"
                else -> "Ничего не найдено"
            }
            access.visibility=if(permitted()) View.GONE else View.VISIBLE
            if(resultsChanged || selectionChanged) adapter.notifyDataSetChanged()
            if(filtered.isNotEmpty()) libraryPosition?.let { list.onRestoreInstanceState(it); libraryPosition=null }
        }
        list.setOnItemClickListener { _,_,position,_ ->
            val s=service
            val song=filtered.getOrNull(position) ?: return@setOnItemClickListener
            if(s==null) toast("Плеер запускается. Повторите через секунду.") else { s.play(song); selectPage(true) }
        }
        box.requestFocus()
        return box
    }
    private fun tabLabel(value: String,colors: PlayerTheme)=text(value,TypeScale.BUTTON,colors.text,true).apply {
        gravity=Gravity.CENTER
        minimumHeight=dp(48)
        setPadding(dp(4),dp(6),dp(4),dp(6))
        isClickable=true
        isFocusable=true
    }
    private fun selectSoundTab(view: TextView,selected: Boolean,colors: PlayerTheme) {
        view.isSelected=selected
        view.setTextColor(if(selected) colors.accent else colors.text)
        val fill=if(selected) (colors.accent and 0xffffff) or 0x29000000 else colors.background
        val shape=roundRect(fill,dp(12).toFloat())
        view.background=android.graphics.drawable.RippleDrawable(
            ColorStateList.valueOf((colors.accent and 0xffffff) or 0x40000000),shape,null)
    }
    private fun equalizer() {
        if(equalizerDialog?.isShowing==true) return
        val s=service ?: return
        val colors=displayTheme()
        val box=vertical().apply { setPadding(dp(20),dp(8),dp(20),dp(16)) }
        val effectsPage=vertical().apply { setPadding(dp(20),dp(8),dp(20),dp(16)) }
        val prefs=getSharedPreferences("luma",0)
        fun effect(
            name: String,description: String,
            isOn: (SoundEffectsDsp.Settings)->Boolean,
            toggle: (SoundEffectsDsp.Settings)->SoundEffectsDsp.Settings,
            amount: (SoundEffectsDsp.Settings)->Int,
            adjust: (SoundEffectsDsp.Settings,Int)->SoundEffectsDsp.Settings
        ) {
            val button=EffectToggle(this,name,description,colors)
            val strength=vertical().apply { setPadding(dp(12),dp(4),dp(12),dp(4)) }
            val initial=s.engine.effects.settings
            val label=text("Интенсивность · ${amount(initial)}%",TypeScale.CAPTION,colors.muted)
            val slider=SeekBar(this).apply {
                max=99; progress=amount(initial)-1
                contentDescription="Интенсивность $name, ${amount(initial)} процентов"
            }
            strength.addView(label,lp(-1,-2))
            strength.addView(slider,lp(-1,dp(48)))
            fun showStrength(value: Boolean) {
                strength.visibility=if(value) View.VISIBLE else View.GONE
                button.select(value,animationsAllowed())
            }
            button.select(isOn(initial),false)
            strength.visibility=if(isOn(initial)) View.VISIBLE else View.GONE
            button.setOnClickListener {
                val value=toggle(s.engine.effects.settings)
                s.saveEffects(value)
                showStrength(isOn(value))
                if(isOn(value) && animationsAllowed()) PlayerMotion.reveal(strength,dp(3).toFloat(),200)
            }
            slider.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar?,progress: Int,user: Boolean) {
                    val percent=progress+1
                    label.text="Интенсивность · $percent%"
                    slider.contentDescription="Интенсивность $name, $percent процентов"
                    if(user) s.saveEffects(adjust(s.engine.effects.settings,percent))
                }
                override fun onStartTrackingTouch(bar: SeekBar?) {}
                override fun onStopTrackingTouch(bar: SeekBar?) { s.flushSettings() }
            })
            effectsPage.addView(button,lp(-1,-2).apply { topMargin=dp(6) })
            effectsPage.addView(strength,lp(-1,-2))
        }
        effect("XPLOD","Бас и яркий верх",{ it.xplod },{ it.copy(xplod=!it.xplod) },
            { it.xplodStrength },{ settings,value -> settings.copy(xplodStrength=value) })
        effect("Dirac Virtuo","Широкая стереосцена",{ it.space },{ it.copy(space=!it.space) },
            { it.spaceStrength },{ settings,value -> settings.copy(spaceStrength=value) })
        effect("Creative Crystalizer","Выразительные детали",{ it.clarity },{ it.copy(clarity=!it.clarity) },
            { it.clarityStrength },{ settings,value -> settings.copy(clarityStrength=value) })
        val enabled=Switch(this).apply { text="Эквалайзер · 16 полос"; isChecked=s.engine.eq.settings.enabled }
        box.addView(enabled,lp(-1,dp(48)))

        MenuSpacing.section(box,colors,"Пресеты")
        val picker=Spinner(this)
        val userPresets=readPresets()
        val names=mutableListOf("Свои настройки").apply { addAll(EqualizerDsp.PRESETS.keys.filter { it!="XPLOD · CMP" }); userPresets.keys().forEach { add("★ $it") } }
        picker.adapter=object: ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,names) {
            override fun getView(position: Int,recycled: View?,parent: ViewGroup): View = super.getView(position,recycled,parent).apply { (this as TextView).setTextColor(colors.text) }
            override fun getDropDownView(position: Int,recycled: View?,parent: ViewGroup): View = super.getDropDownView(position,recycled,parent).apply {
                (this as TextView).setTextColor(colors.text); setBackgroundColor(colors.surface); minimumHeight=dp(48)
            }
        }
        box.addView(picker,lp(-1,dp(48)))
        val presetActions=row()
        val reset=Button(this).apply { text="Сбросить" }
        val deletePreset=Button(this).apply { text="Удалить пресет"; isEnabled=false }
        presetActions.addView(reset,LinearLayout.LayoutParams(0,dp(48),1f)); presetActions.addView(deletePreset,LinearLayout.LayoutParams(0,dp(48),1f))
        box.addView(presetActions,lp(-1,-2))
        MenuSpacing.section(box,colors,"Уровень сигнала")
        val prelabel=text("Предусилитель: ${s.engine.eq.settings.preamp.roundToInt()} дБ",TypeScale.SECONDARY,colors.muted)
        val preamp=SeekBar(this).apply { max=24; progress=s.engine.eq.settings.preamp.roundToInt()+24; contentDescription="Предусилитель от минус 24 до 0 дБ"; progressTintList=ColorStateList.valueOf(colors.accent); thumbTintList=ColorStateList.valueOf(colors.accent) }
        box.addView(prelabel,lp(-1,-2)); box.addView(preamp,lp(-1,dp(48)))
        MenuSpacing.section(box,colors,"Частоты · 16 полос")
        val bankTabs=row()
        val banks=vertical()
        val bankRows=List(4) { row().apply { gravity=Gravity.TOP } }
        val bankLabels=listOf("25–100","160–630","1–4 к","6,3–16 к")
        val bankButtons=bankLabels.map { tabLabel(it,colors) }
        fun bank(index: Int) {
            bankRows.forEachIndexed { i,view -> view.visibility=if(i==index) View.VISIBLE else View.GONE }
            bankButtons.forEachIndexed { i,button -> selectSoundTab(button,i==index,colors) }
            prefs.edit().putInt("eq.bank",index).apply()
        }
        bankButtons.forEachIndexed { i,button ->
            button.contentDescription="Диапазон ${bankLabels[i]} герц"
            button.setOnClickListener { bank(i) }
            bankTabs.addView(button,LinearLayout.LayoutParams(0,-2,1f).apply { marginEnd=dp(3) })
        }
        bankRows.forEach { banks.addView(it,lp(-1,-2)) }
        box.addView(bankTabs,lp(-1,-2).apply { bottomMargin=dp(12) })
        val sliders=ArrayList<SeekBar>()
        val labels=ArrayList<TextView>()
        for(i in 0..15) {
            val column=vertical().apply { gravity=Gravity.CENTER_HORIZONTAL }
            val freq=EqualizerDsp.FREQUENCIES[i].toInt()
            column.addView(text(if(freq>=1000) "${freq/1000f}k" else "$freq",12f,colors.text,true).apply { minimumHeight=dp(28) },lp(-1,-2))
            val gain=text("${s.engine.eq.settings.gains[i].roundToInt()} дБ",TypeScale.CAPTION,colors.muted)
            labels.add(gain)
            val slider=BandSlider(this).apply {
                max=24; progress=s.engine.eq.settings.gains[i].roundToInt()+12
                setPadding(dp(12),dp(8),dp(12),dp(8))
                progressTintList=ColorStateList.valueOf(colors.accent); thumbTintList=ColorStateList.valueOf(colors.accent)
                contentDescription="$freq герц, от минус 12 до плюс 12 дБ"
            }
            sliders.add(slider)
            column.addView(slider,lp(-1,dp(150)))
            column.addView(gain.apply { minimumHeight=dp(26) },lp(-1,-2))
            bankRows[i/4].addView(column,LinearLayout.LayoutParams(0,-2,1f))
        }
        box.addView(banks,lp(-1,-2))
        bank(prefs.getInt("eq.bank",0).coerceIn(0,3))

        var updating=false
        val savedPreset=prefs.getString("eq.preset","")
        val initialPreset=names.indexOf(savedPreset).coerceAtLeast(0)
        var selectedPreset=names[initialPreset]
        picker.setSelection(initialPreset,false)
        deletePreset.isEnabled=selectedPreset.startsWith("★ ")
        fun selectCustom() {
            selectedPreset=names.first()
            picker.setSelection(0)
            deletePreset.isEnabled=false
        }
        fun save() {
            if(updating) return
            val settings=EqualizerDsp.Settings(enabled.isChecked,(preamp.progress-24).toFloat(),sliders.map { (it.progress-12).toFloat() })
            s.saveEq(settings,selectedPreset)
            prelabel.text="Предусилитель: ${preamp.progress-24} дБ"
            labels.forEachIndexed { i,label ->
                val gain=sliders[i].progress-12
                label.text="$gain дБ"
                sliders[i].contentDescription="${EqualizerDsp.FREQUENCIES[i].toInt()} герц: $gain децибел"
            }
        }
        val change=object: SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?,progress: Int,user: Boolean) {
                if(user) { selectCustom(); save() }
            }
            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) { s.flushSettings() }
        }
        sliders.forEach { it.setOnSeekBarChangeListener(change) }
        preamp.setOnSeekBarChangeListener(change)
        enabled.setOnCheckedChangeListener { _,_ -> save() }
        reset.setOnClickListener {
            updating=true
            sliders.forEach { it.progress=12 }
            preamp.progress=24
            updating=false
            selectCustom()
            save()
        }
        deletePreset.setOnClickListener {
            val label=selectedPreset
            if(!label.startsWith("★ ")) return@setOnClickListener
            userPresets.remove(label.substring(2))
            if(!prefs.edit().putString("presets",userPresets.toString()).persist(applicationContext)) return@setOnClickListener
            selectCustom()
            names.remove(label)
            (picker.adapter as ArrayAdapter<*>).notifyDataSetChanged()
            s.saveEq(s.engine.eq.settings,selectedPreset)
        }
        picker.onItemSelectedListener=object: AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) {}
            override fun onItemSelected(parent: AdapterView<*>?,view: View?,pos: Int,id: Long) {
                val name=names.getOrNull(pos) ?: return
                if(name==selectedPreset) return
                if(pos==0) { selectCustom(); save(); return }
                val custom=if(name.startsWith("★ ")) userPresets.optJSONObject(name.substring(2)) else null
                val gains=EqualizerDsp.PRESETS[name] ?: custom?.optJSONArray("gains")?.let { a -> List(16){a.getDouble(it).toFloat()} } ?: return
                selectedPreset=name
                deletePreset.isEnabled=custom!=null
                updating=true
                sliders.forEachIndexed { i,bar -> bar.progress=gains[i].roundToInt()+12 }
                preamp.progress=(custom?.optInt("preamp",0) ?: 0)+24
                enabled.isChecked=true
                updating=false
                save()
            }
        }
        val savePreset=Button(this).apply { text="Сохранить пресет" }
        box.addView(savePreset,lp(-1,-2))
        val pages=vertical().apply { addView(effectsPage,lp(-1,-2)); addView(box,lp(-1,-2)) }
        val scroll=ScrollView(this).apply { addView(pages) }
        val tabs=row().apply { setPadding(dp(20),0,dp(20),0) }
        val effectsTab=tabLabel("Эффекты",colors)
        val equalizerTab=tabLabel("Эквалайзер",colors)
        tabs.addView(effectsTab,LinearLayout.LayoutParams(0,-2,1f).apply { marginEnd=dp(6) })
        tabs.addView(equalizerTab,LinearLayout.LayoutParams(0,-2,1f))
        val panel=vertical().apply { addView(tabs,lp(-1,-2)); addView(scroll,lp(-1,-2)) }
        fun showEffects(value: Boolean,animate: Boolean) {
            effectsPage.visibility=if(value) View.VISIBLE else View.GONE
            box.visibility=if(value) View.GONE else View.VISIBLE
            selectSoundTab(effectsTab,value,colors)
            selectSoundTab(equalizerTab,!value,colors)
            scroll.scrollTo(0,0)
            prefs.edit().putBoolean("eq.effectsPage",value).apply()
            if(animate && animationsAllowed()) PlayerMotion.reveal(if(value) effectsPage else box,dp(4).toFloat(),220)
        }
        effectsTab.setOnClickListener { if(effectsPage.visibility!=View.VISIBLE) showEffects(true,true) }
        equalizerTab.setOnClickListener { if(box.visibility!=View.VISIBLE) showEffects(false,true) }
        showEffects(prefs.getBoolean("eq.effectsPage",true),false)
        val dialog=AlertDialog.Builder(this).setTitle("Звук").setView(panel).setPositiveButton("Готово",null).create()
        savePreset.setOnClickListener {
            val name=EditText(this).apply { hint="Название пресета"; isSingleLine=true; filters=arrayOf(InputFilter.LengthFilter(40)) }
            val editor=AlertDialog.Builder(this).setTitle("Свой пресет").setView(name).setPositiveButton("Сохранить",null).setNegativeButton("Отмена",null).create()
            editor.setOnShowListener { editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener savePreset@{
                    val key=name.text.toString().trim()
                    if(key.isBlank() || key.any { it.isISOControl() }) { name.error="Введите название без переносов"; return@savePreset }
                    if(!userPresets.has(key) && userPresets.length()>=64) { name.error="Сохранено 64 пресета. Удалите один из них."; return@savePreset }
                    val values=s.engine.eq.settings
                    userPresets.put(key,JSONObject().put("gains",JSONArray(values.gains)).put("preamp",values.preamp))
                    if(!prefs.edit().putString("presets",userPresets.toString()).persist(applicationContext)) return@savePreset
                    val label="★ $key"
                    if(!names.contains(label)) names.add(label)
                    (picker.adapter as ArrayAdapter<*>).notifyDataSetChanged()
                    selectedPreset=label; picker.setSelection(names.indexOf(label)); deletePreset.isEnabled=true
                    s.saveEq(values,label); s.flushSettings(); toast("Пресет сохранён"); editor.dismiss()
            } }
            editor.showCmp()
        }
        equalizerDialog=dialog
        dialog.showCmp()
    }
    private fun themes() {
        AlertDialog.Builder(this).setTitle("Импорт и экспорт оформления")
            .setItems(arrayOf("Импортировать тему", "Экспортировать тему")) { _,index ->
                if(index==0) {
                    runCatching { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type="*/*" },20) }.onFailure { toast("На устройстве не найден файловый менеджер") }
                } else {
                    pendingExport=if(theme.coverColors) displayTheme().copy(name="Glass Cover · снимок").json() else theme.json()
                    runCatching { startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE); type="application/json"
                        putExtra(Intent.EXTRA_TITLE,"CMP-theme.json")
                    },21) }.onFailure { pendingExport=null; toast("На устройстве не найден файловый менеджер") }
                }
            }.setNegativeButton("Закрыть",null).showCmp()
    }
    private fun appearance() {
        val prefs=getSharedPreferences("luma",0)
        val colors=displayTheme()
        val box=vertical().apply { setPadding(dp(16),dp(8),dp(16),dp(8)) }
        val dialog=AlertDialog.Builder(this).setTitle("Оформление").setView(ScrollView(this).apply { addView(box) }).setPositiveButton("Готово",null).create()
        MenuSpacing.section(box,colors,"Темы")
        if(theme !in PlayerTheme.BUILT_INS) {
            box.addView(text("Текущая тема · ${theme.name}",TypeScale.SECONDARY,colors.text),lp(-1,-2).apply { bottomMargin=dp(12) })
        }
        val descriptions=mapOf("Flux" to "Мягкие формы", "Prism" to "Холодное стекло", "Tape" to "Янтарное ретро",
            "Orbit" to "Лавандовый хром", "Glass Cover" to "Цвета из обложки")
        PlayerTheme.BUILT_INS.chunked(2).forEach { pair ->
            val row=row().apply { gravity=Gravity.TOP }
            pair.forEach { candidate ->
                val preview=ArtworkThemes.resolve(candidate,cover.bitmap)
                val selected=theme==candidate
                val shape=android.graphics.drawable.GradientDrawable().apply {
                    setColor(preview.background); cornerRadius=dp(if(candidate.style=="retro") 8 else 16).toFloat()
                    setStroke(dp(if(selected) 2 else 1),if(selected) preview.accent else (preview.muted and 0xffffff) or 0x33000000)
                }
                val card=vertical().apply {
                    gravity=Gravity.CENTER_HORIZONTAL; setPadding(dp(10),dp(12),dp(10),dp(12))
                    background=android.graphics.drawable.RippleDrawable(ColorStateList.valueOf((preview.accent and 0xffffff) or 0x30000000),shape,null)
                    isClickable=true; isFocusable=true; isSelected=selected
                    contentDescription="${candidate.name}, ${descriptions[candidate.name]}"+if(selected) ", выбран" else ""
                    setOnClickListener {
                        if(PlayerTheme.writeSelection(prefs.edit(),candidate).persist(applicationContext)) {
                            dialog.dismiss()
                            if(!selected) applyTheme(candidate)
                            appearance()
                        }
                    }
                }
                card.addView(ThemePreview(this,preview).apply { importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO },lp(dp(64),dp(80)))
                card.addView(text(candidate.name+if(selected) " ✓" else "",16f,preview.text,true).apply {
                    typeface=Typeface.create(if(candidate.style=="retro") "monospace" else "sans-serif-medium",Typeface.NORMAL)
                },lp(-1,-2).apply { topMargin=dp(8) })
                card.addView(text(descriptions[candidate.name].orEmpty(),12f,preview.muted),lp(-1,-2).apply { topMargin=dp(4) })
                row.addView(card,LinearLayout.LayoutParams(0,-1,1f).apply { setMargins(dp(4),0,dp(4),0) })
            }
            box.addView(row,lp(-1,-2).apply { bottomMargin=dp(10) })
        }
        MenuSpacing.section(box,colors,"Элементы")
        box.addView(Button(this).apply { text="Док и эффекты"; setOnClickListener { dialog.dismiss(); appearanceOptions() } },lp(-1,-2))
        box.addView(Button(this).apply { text="Импорт и экспорт оформления"; setOnClickListener { dialog.dismiss(); themes() } },lp(-1,-2))
        dialog.showCmp()
    }
    private fun appearanceOptions() {
        val prefs=getSharedPreferences("luma",0)
        val floating=prefs.getBoolean("floatingDock",true)
        val wave=prefs.getBoolean("wave",false)
        AlertDialog.Builder(this).setTitle("Элементы и эффекты").setItems(arrayOf(
            "Нижний док · ${if(floating) "плавающий" else "обычный"}",
            "Прогресс · ${if(wave) "волна" else "линия"}","Движение и визуализатор","Импорт и экспорт оформления","Панель уведомлений"
        )) { _,which -> when(which) {
            0 -> AlertDialog.Builder(this).setTitle("Нижний док").setSingleChoiceItems(arrayOf("Плавающий","Обычный"),if(floating) 0 else 1) { d,i ->
                prefs.edit().putBoolean("floatingDock",i==0).persist(applicationContext); d.dismiss(); applyTheme(theme)
            }.setNegativeButton("Отмена",null).showCmp()
            1 -> AlertDialog.Builder(this).setTitle("Прогресс трека").setSingleChoiceItems(arrayOf("Обычная линия","Анимированная волна"),if(wave) 1 else 0) { d,i ->
                prefs.edit().putBoolean("wave",i==1).persist(applicationContext); progress.wave=i==1; d.dismiss()
            }.setNegativeButton("Отмена",null).showCmp()
            2 -> {
                val values=booleanArrayOf(!prefs.getBoolean("reduceMotion",false),prefs.getBoolean("showSpectrum",true))
                AlertDialog.Builder(this).setTitle("Эффекты").setMultiChoiceItems(arrayOf("Анимации интерфейса","Визуализатор"),values) { _,which,checked ->
                    if(which==0) prefs.edit().putBoolean("reduceMotion",!checked).persist(applicationContext) else prefs.edit().putBoolean("showSpectrum",checked).persist(applicationContext)
                    refresh()
                }.setPositiveButton("Готово",null).showCmp()
            }
            3 -> themes()
            4 -> notificationOptions()

        } }.setNegativeButton("Закрыть",null).showCmp()
    }
    private fun notificationOptions() {
        val prefs=getSharedPreferences("luma",0)
        val keys=arrayOf("notificationArtwork","notificationTheme","notificationExtra")
        val checked=BooleanArray(keys.size) { prefs.getBoolean(keys[it],true) }
        AlertDialog.Builder(this).setTitle("Панель уведомлений")
            .setMultiChoiceItems(arrayOf("Обложка","Акцент темы","Кнопки повтора и перемешивания"),checked) { _,i,value ->
                prefs.edit().putBoolean(keys[i],value).persist(applicationContext); service?.refreshAppearance()
            }.setPositiveButton("Готово",null).showCmp()
    }
    override fun onActivityResult(requestCode: Int,resultCode: Int,data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(lyricsFeature.activityResult(requestCode,resultCode,data)) return
        if(requestCode==21) {
            val raw=pendingExport; pendingExport=null
            if(resultCode==RESULT_OK && data?.data!=null && raw!=null) {
                val uri=data.data!!
                worker.execute {
                    val result=runCatching { contentResolver.openOutputStream(uri,"w")?.use { it.write(raw.toByteArray(Charsets.UTF_8)) } ?: error("Не удалось открыть файл для записи") }
                    handler.post { if(!isDestroyed) toast(if(result.isSuccess) "Тема сохранена" else "Не удалось сохранить тему: ${result.exceptionOrNull()?.message}") }
                }
            }
            return
        }
        if(requestCode!=20 || resultCode!=RESULT_OK) return
        val uri=data?.data ?: return
        worker.execute {
            val result=runCatching {
                val raw=contentResolver.openInputStream(uri)?.use { stream ->
                    val out=java.io.ByteArrayOutputStream(); val buffer=ByteArray(1024)
                    while(true) {
                        val n=stream.read(buffer)
                        if(n<0) break
                        require(n>0) { "Файл темы не читается" }
                        require(out.size()+n<=16384) { "Тема больше 16 КБ" }
                        out.write(buffer,0,n)
                    }
                    Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                        .decode(java.nio.ByteBuffer.wrap(out.toByteArray())).toString()
                } ?: error("Не удалось открыть файл")
                PlayerTheme.parse(raw) to raw
            }
            handler.post {
                if(isDestroyed) return@post
                result.onSuccess { (parsed,raw) ->
                    val edit=getSharedPreferences("luma",0).edit()
                    if(PlayerTheme.writeSelection(edit,parsed).putString("theme",raw).persist(applicationContext)) {
                        applyTheme(parsed)
                        toast("Тема «${parsed.name}» применена")
                    }
                }
                    .onFailure { AlertDialog.Builder(this).setTitle("Не удалось импортировать тему").setMessage(it.message).setPositiveButton("Понятно",null).showCmp() }
            }
        }
    }
    private fun applyTheme(value: PlayerTheme) { service?.refreshAppearance(); theme=value; coverGeneration++; coverSong=null; buildScreen() }
    private fun AlertDialog.Builder.showCmp(): AlertDialog = create().also { it.showCmp() }
    private fun Dialog.showCmp() {
        val colors=displayTheme()
        if(isFinishing || isDestroyed || closing) return
        dialogs.add(this)
        setOnDismissListener {
            dialogs.remove(this)
            if(equalizerDialog===this) equalizerDialog=null
        }
        show()
        window?.let { PlayerMotion.refreshRate(this@MainActivity,animationsAllowed(),it) }
        window?.setBackgroundDrawable(roundRect(colors.surface,dp(if(colors.style=="retro") 8 else 24).toFloat()))
        window?.decorView?.let { decor ->
            tintDialog(decor)
            MenuSpacing.apply(decor,colors)
            if(animationsAllowed()) {
                decor.scaleX=.97f; decor.scaleY=.97f
                decor.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(PlayerMotion.ease).start()
            }
            decor.post { if(isShowing && !closing) { tintDialog(decor); MenuSpacing.apply(decor,colors) } }
        }
        if(this is AlertDialog) listView?.let { list ->
            list.divider=android.graphics.drawable.ColorDrawable((colors.muted and 0xffffff) or 0x30000000)
            list.dividerHeight=dp(1)
            list.setOnScrollListener(object: AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view: AbsListView?,state: Int) {}
            override fun onScroll(view: AbsListView?,first: Int,visible: Int,total: Int) {
                if(view!=null) for(i in 0 until view.childCount) { tintDialog(view.getChildAt(i)); MenuSpacing.apply(view.getChildAt(i),colors) }
            }
            })
        }
    }
    private fun tintDialog(view: View) {
        val colors=displayTheme()
        if(view is TextView) {
            when(view) {
                is CompoundButton -> view.textSize=TypeScale.BODY
                is Button -> view.textSize=TypeScale.BUTTON
                is EditText -> view.textSize=TypeScale.BODY
                is CheckedTextView -> view.textSize=TypeScale.BODY
            }
            val framework=view.id>0 && runCatching { resources.getResourcePackageName(view.id)=="android" }.getOrDefault(false)
            if(framework && view !is Button && view !is EditText) {
                val entry=runCatching { resources.getResourceEntryName(view.id) }.getOrDefault("")
                view.textSize=if(entry=="alertTitle" || entry=="title") TypeScale.HEADING else TypeScale.BODY
            }
            if(framework || view is Button || view is EditText || view is CompoundButton) {
                if(view is Button && view !is CompoundButton) view.setTextColor(ColorStateList(arrayOf(intArrayOf(android.R.attr.state_enabled),intArrayOf()),intArrayOf(colors.accent,colors.muted)))
                else view.setTextColor(colors.text)
            }
            if(view is EditText) { view.setHintTextColor(colors.muted); view.backgroundTintList=ColorStateList.valueOf(colors.accent) }
        }
        if(view is Switch) {
            // Switch.setThumbTintList/setTrackTintList are API 23; Drawable tint works on API 21.
            view.thumbDrawable?.mutate()?.setTintList(ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf()),intArrayOf(colors.accent,colors.muted)))
            view.trackDrawable?.mutate()?.setTintList(ColorStateList.valueOf(colors.background))
        }
        if(view is SeekBar) {
            view.progressTintList=ColorStateList.valueOf(colors.accent); view.thumbTintList=ColorStateList.valueOf(colors.accent)
            view.progressBackgroundTintList=ColorStateList.valueOf(colors.background)
        }
        if(view is CheckedTextView) view.checkMarkTintList=ColorStateList.valueOf(colors.accent)
        if(view is ViewGroup) for(i in 0 until view.childCount) tintDialog(view.getChildAt(i))
    }
    private fun toast(message: String)=Toast.makeText(this,message,Toast.LENGTH_LONG).show()
    private fun progressValue(ms: Long,duration: Long)=if(duration>0) (ms.coerceIn(0,duration).toDouble()*10000/duration).toInt() else 0
    private fun progressTime(value: Int)=(service?.current?.duration ?: 0)*value.coerceIn(0,10000)/10000
    private fun animationsAllowed()=PlayerMotion.allowed(this)
    private fun readPresets(): JSONObject = runCatching {
        val raw=getSharedPreferences("luma",0).getString("presets","{}") ?: "{}"
        require(raw.length<=131072)
        val source=JSONObject(raw); val result=JSONObject()
        source.keys().asSequence().take(64).forEach { key ->
            runCatching {
                require(key.isNotBlank() && key.length<=40 && key.none { it.isISOControl() })
                val preset=source.getJSONObject(key); val a=preset.getJSONArray("gains")
                val settings=EqualizerDsp.Settings(true,preset.getDouble("preamp").toFloat(),List(16){ a.getDouble(it).toFloat() })
                require(a.length()==16)
                result.put(key,JSONObject().put("preamp",settings.preamp).put("gains",JSONArray(settings.gains)))
            }
        }
        result
    }.getOrDefault(JSONObject())
    private fun time(ms: Long)=DisplayTime.format(ms)
}
