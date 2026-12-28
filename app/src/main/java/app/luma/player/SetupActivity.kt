package app.luma.player

import android.app.*
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.*
import android.view.*
import android.widget.*
import java.util.concurrent.Executors

class SetupActivity: Activity() {
    private val prefs by lazy { getSharedPreferences("luma",0) }
    private val draft by lazy { getSharedPreferences("cmp_setup",0) }
    private val worker=Executors.newSingleThreadExecutor()
    private val handler=Handler(Looper.getMainLooper())
    private var signal: CancellationSignal?=null
    private var step=0; private var review=false; private var pendingPermission=false
    private lateinit var selected: PlayerTheme
    private var floating=true; private var wave=false; private var auto=false
    private var count: Int?=null; private var scanning=false; private var scanFailed=false
    private var active=false; private var completing=false
    private var status: TextView?=null
    private var currentScroll: ScrollView?=null; private var renderedStep=-1; private var lastPermission=false
    private var restoredScrollY=0
    private fun dp(value: Int)=(resources.displayMetrics.density*value+.5f).toInt()
    private fun label(value: String,size: Float=16f,color: Int=selected.text)=TextView(this).apply {
        text=value; textSize=size; setTextColor(color); includeFontPadding=false
        typeface=Typeface.create("sans-serif",Typeface.NORMAL)
    }
    private fun vertical()=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
    private fun params(w: Int=-1,h: Int=-2)=LinearLayout.LayoutParams(w,h)
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        review=intent.getBooleanExtra("review",false)
        if((review && state==null) || draft.getBoolean("review",false)!=review) draft.edit().clear().apply()
        val draftTheme=draft.getString("theme",null)
        selected=when {
            draftTheme==null -> PlayerTheme.load(this)
            draft.getBoolean("artworkColors",false) -> PlayerTheme.GLASS_COVER
            else -> PlayerTheme.BUILT_INS.firstOrNull { it.name==draft.getString("builtinTheme",null) }
                ?: runCatching { PlayerTheme.parse(draftTheme) }.getOrElse { PlayerTheme.load(this) }
        }
        step=SetupPolicy.step(draft.getInt("step",0))
        floating=draft.getBoolean("floating",prefs.getBoolean("floatingDock",true))
        wave=draft.getBoolean("wave",prefs.getBoolean("wave",false))
        auto=draft.getBoolean("auto",if(review) prefs.getBoolean("lyrics.auto",false) else false)
        pendingPermission=state?.getBoolean("permissionPending",false) ?: false
        restoredScrollY=state?.getInt("scrollY") ?: 0
        lastPermission=permitted(); saveDraft(); render(false)
    }
    private fun saveDraft() {
        PlayerTheme.writeSelection(draft.edit(),selected).putBoolean("active",true).putBoolean("review",review).putInt("step",step)
            .putBoolean("floating",floating).putBoolean("wave",wave).putBoolean("auto",auto)
            .apply()
    }
    private fun permitted()=Library.hasAccess(this)
    private fun scan() {
        if(!permitted() || scanning) return
        scanning=true; scanFailed=false; updateStatus()
        val cancel=CancellationSignal(); signal=cancel
        worker.execute {
            val result=runCatching { Library.count(applicationContext,cancel) }
            handler.post {
                if(isDestroyed || signal!==cancel) return@post
                signal=null
                scanning=false
                if(permitted()) result.onSuccess { count=it }.onFailure { scanFailed=true }
                updateStatus()
            }
        }
    }
    private fun updateStatus() {
        status?.text=when {
            !permitted() -> "Можно продолжить без доступа и добавить музыку позже."
            scanning -> "Ищем музыку на телефоне…"
            scanFailed -> "Не удалось прочитать музыку. Поиск можно повторить в библиотеке."
            count==0 -> "Пока нет треков. Добавь файлы в папку Music — CMP найдёт их в библиотеке."
            count!=null -> "Найдено треков: $count"
            else -> "Музыка готова к поиску."
        }
    }
    private fun render(animate: Boolean=true) {
        val scrollY=when(renderedStep) { -1 -> restoredScrollY; step -> currentScroll?.scrollY ?: 0; else -> 0 }
        renderedStep=step
        status=null
        window.statusBarColor=selected.background; window.navigationBarColor=selected.background
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        val root=vertical().apply { setBackgroundColor(selected.background) }
        root.setOnApplyWindowInsetsListener { view,insets ->
            view.setPadding(insets.systemWindowInsetLeft,insets.systemWindowInsetTop,insets.systemWindowInsetRight,insets.systemWindowInsetBottom)
            insets
        }
        val top=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL; setPadding(dp(20),dp(8),dp(20),dp(8)) }
        val back=IconView(this,"back").apply {
            tint=selected.text; contentDescription="Назад"; visibility=if(step>0) View.VISIBLE else View.INVISIBLE
            setOnClickListener { back() }
        }
        top.addView(back,params(dp(84),dp(48)))
        top.addView(label("CMP",16f).apply { gravity=Gravity.CENTER; typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL) },LinearLayout.LayoutParams(0,-2,1f))
        top.addView(Button(this).apply {
            text=if(review) "Закрыть" else "Позже"
            textSize=13f; isAllCaps=false; setTextColor(selected.muted); setBackgroundColor(android.graphics.Color.TRANSPARENT)
            setOnClickListener { if(review) discardReview() else complete() }
        },params(dp(84),dp(48)))
        root.addView(top,params())
        val scroll=ScrollView(this).apply { isFillViewport=true; clipToPadding=false; isVerticalScrollBarEnabled=false }
        currentScroll=scroll
        val body=vertical().apply { setPadding(dp(28),dp(12),dp(28),dp(24)) }
        scroll.addView(body,android.widget.FrameLayout.LayoutParams(-1,-2))
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        fun title(value: String,description: String) {
            body.addView(label(value,32f).apply { typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL) },params())
            body.addView(label(description,16f,selected.muted).apply { setLineSpacing(dp(3).toFloat(),1f) },params().apply { topMargin=dp(12); bottomMargin=dp(24) })
        }
        fun button(value: String,action: ()->Unit) {
            body.addView(Button(this).apply { text=value; setOnClickListener { action() } },params().apply { topMargin=dp(8) })
        }
        when(step) {
            0 -> {
                body.gravity=Gravity.CENTER_VERTICAL
                val hero=(resources.displayMetrics.heightPixels/resources.displayMetrics.density*.22f).toInt().coerceIn(96,180)
                body.addView(SetupArtwork(this,selected).apply { importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO },params(-1,dp(hero)))
                title(if(review) "Настройка CMP" else "Привет.", "Соберём библиотеку и настроим оформление плеера.")
                body.addView(label("Создано 4rch",TypeScale.CAPTION,selected.muted),params())
            }
            1 -> {
                title("Твоя музыка", "Разреши CMP находить аудиофайлы на телефоне.")
                body.addView(IconView(this,"library").apply { tint=selected.accent; isClickable=false; isFocusable=false; importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO },params(dp(80),dp(80)))
                status=label("",16f,selected.muted); body.addView(status,params().apply { topMargin=dp(16); bottomMargin=dp(16) }); updateStatus()
                button(if(permitted()) "Обновить поиск" else "Разрешить доступ") {
                    if(permitted()) scan() else if(Build.VERSION.SDK_INT>=23 && !pendingPermission) {
                        pendingPermission=true; requestPermissions(arrayOf(Library.audioPermission),41)
                    }
                }
                if(!permitted() && draft.getBoolean("asked",false)) button("Открыть разрешения") {
                    runCatching { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:$packageName"))) }
                        .onFailure { Toast.makeText(this,"Не удалось открыть настройки Android",Toast.LENGTH_SHORT).show() }
                }
            }
            2 -> {
                title("Твоя тема", "Glass Cover подстраивает цвета под обложку трека.")
                val preview=vertical().apply { setPadding(dp(16),dp(16),dp(16),dp(16)); background=roundRect(selected.surface,dp(20).toFloat()); gravity=Gravity.CENTER_HORIZONTAL }
                val previewTop=LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
                previewTop.addView(ThemePreview(this,selected).apply { importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO },params(dp(72),dp(92)))
                val summary=vertical()
                summary.addView(label(selected.name,20f),params())
                val timeline=TrackProgress(this).apply { theme=selected; this.wave=this@SetupActivity.wave; max=100; progress=58; isEnabled=false; importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO }
                summary.addView(timeline,params(-1,dp(32)).apply { topMargin=dp(8) })
                previewTop.addView(summary,LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(16) })
                preview.addView(previewTop,params())
                val dock=GlassDock(this).apply { theme=selected; this.floating=this@SetupActivity.floating; onNavigate={ select(it,false) }; select(0,false) }
                preview.addView(dock,params(-1,dp(64)).apply { topMargin=dp(12) })
                body.addView(preview,params().apply { bottomMargin=dp(12) })
                val grid=vertical()
                PlayerTheme.BUILT_INS.chunked(2).forEach { pair ->
                    val row=LinearLayout(this)
                    pair.forEach { choice ->
                        row.addView(Button(this).apply {
                            text=choice.name+if(choice==selected) " ✓" else ""
                            contentDescription=choice.name+if(choice==selected) ", выбрана" else ""
                            setOnClickListener { selected=choice; saveDraft(); render(false) }
                        },LinearLayout.LayoutParams(0,-2,1f))
                    }; grid.addView(row,params())
                }; body.addView(grid,params())
                body.addView(Switch(this).apply { text="Плавающий док"; isChecked=floating; setTextColor(selected.text); setOnCheckedChangeListener { _,v -> floating=v; dock.floating=v; saveDraft() } },params())
                body.addView(Switch(this).apply { text="Волна прогрессбара"; isChecked=wave; setTextColor(selected.text); setOnCheckedChangeListener { _,v -> wave=v; timeline.wave=v; saveDraft() } },params())
            }
            3 -> {
                title("Слова под музыку", "Текст песни можно показывать поверх обложки — с подсветкой текущей строки.")
                val sample=vertical().apply { setPadding(dp(20),dp(24),dp(20),dp(24)); background=roundRect(selected.surface,dp(20).toFloat()) }
                sample.addView(label("Пусть звучит любимый трек",20f,selected.accent).apply { gravity=Gravity.CENTER },params())
                sample.addView(label("А строки следуют за музыкой",16f,selected.muted).apply { gravity=Gravity.CENTER },params().apply { topMargin=dp(16) })
                body.addView(sample,params().apply { bottomMargin=dp(20) })
                body.addView(Switch(this).apply {
                    text="Автоматически искать текст"; isChecked=auto; setTextColor(selected.text)
                    setOnCheckedChangeListener { _,v -> auto=v; saveDraft() }
                },params())
                body.addView(label("Для поиска передаются название, исполнитель и длительность трека. Тексты LRC и TXT можно импортировать с телефона.",TypeScale.SECONDARY,selected.muted),params().apply { topMargin=dp(16) })
            }
            4 -> {
                body.addView(SetupArtwork(this,selected).apply { importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO },params(-1,dp(170)))
                title("Всё готово", "Осталось выбрать, что послушать.")
                body.addView(label("${selected.name}  ·  ${if(floating) "Плавающий док" else "Обычный док"}",16f),params())
                body.addView(label(if(wave) "Прогрессбар с волной" else "Обычный прогрессбар",14f,selected.muted),params().apply { topMargin=dp(8) })
                body.addView(label(if(auto) "Автопоиск текста включён" else "Автопоиск текста выключен",14f,selected.muted),params().apply { topMargin=dp(8) })
                status=label("",15f,selected.muted); body.addView(status,params().apply { topMargin=dp(20) }); updateStatus()
            }
        }
        val bottom=vertical().apply { setPadding(dp(24),dp(8),dp(24),dp(20)) }
        val dots=LinearLayout(this).apply { gravity=Gravity.CENTER; contentDescription="Шаг ${step+1} из 5" }
        repeat(5) { i -> dots.addView(View(this).apply { background=roundRect(if(i==step) selected.accent else selected.surface,dp(3).toFloat()); importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO },params(dp(if(i==step) 24 else 6),dp(6)).apply { setMargins(dp(3),0,dp(3),0) }) }
        bottom.addView(dots,params(-1,dp(20)))
        val next=Button(this).apply {
            text=when(step) { 0 -> "Начать"; 4 -> if(review) "Сохранить" else "Открыть библиотеку"; else -> "Продолжить" }
            setOnClickListener { if(step==4) complete() else { step++; saveDraft(); render() } }
        }
        bottom.addView(next,params())
        root.addView(bottom,params())
        setContentView(root)
        root.requestApplyInsets()
        MenuSpacing.apply(root,selected)
        fun colors(view: View) {
            if(view is Button && view !is CompoundButton) view.setTextColor(selected.accent)
            if(view is Switch) {
                view.thumbDrawable?.mutate()?.setTintList(ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked),intArrayOf()),intArrayOf(selected.accent,selected.muted)))
                view.trackDrawable?.mutate()?.setTintList(ColorStateList.valueOf(selected.surface))
            }
            if(view is ViewGroup) for(i in 0 until view.childCount) colors(view.getChildAt(i))
        }
        colors(root)
        (top.getChildAt(2) as Button).apply { setBackgroundColor(android.graphics.Color.TRANSPARENT); setTextColor(selected.muted) }
        scroll.post { scroll.scrollTo(0,scrollY) }
        next.background=roundRect(selected.accent,dp(if(selected.style=="retro") 8 else 16).toFloat()); next.setTextColor(selected.background)
        if(animate && active && PlayerMotion.allowed(this)) PlayerMotion.reveal(body,dp(10).toFloat(),300)
        PlayerMotion.refreshRate(this,active && PlayerMotion.allowed(this))
    }
    private fun complete() {
        if(completing) return
        completing=true
        val edit=PlayerTheme.writeSelection(prefs.edit(),selected).putBoolean("floatingDock",floating).putBoolean("wave",wave)
            .putBoolean("lyrics.auto",auto).putBoolean("setup.done",true)
        if(!edit.persist(this)) { completing=false; return }
        draft.edit().clear().apply()
        startActivity(Intent(this,MainActivity::class.java).setAction("app.luma.player.LIBRARY").addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
    private fun discardReview() {
        completing=true
        draft.edit().clear().apply()
        finish()
    }
    private fun back() {
        if(step>0) { step--; saveDraft(); render() }
        else if(review) discardReview() else finish()
    }
    override fun onBackPressed()=back()
    override fun onStart() { super.onStart(); active=true; PlayerMotion.refreshRate(this,PlayerMotion.allowed(this)); if(::selected.isInitialized && permitted() && count==null) scan() }
    override fun onStop() { active=false; PlayerMotion.refreshRate(this,false); if(!completing) saveDraft(); super.onStop() }
    override fun onResume() {
        super.onResume()
        if(::selected.isInitialized) {
            val allowed=permitted()
            if(lastPermission!=allowed) {
                lastPermission=allowed
                if(!allowed) { signal?.cancel(); signal=null; scanning=false; count=null }
                render(false)
            }
            updateStatus(); if(allowed && count==null) scan()
        }
    }
    override fun onSaveInstanceState(out: Bundle) {
        out.putBoolean("permissionPending",pendingPermission)
        out.putInt("scrollY",currentScroll?.scrollY ?: 0)
        super.onSaveInstanceState(out)
    }
    override fun onRequestPermissionsResult(code: Int,permissions: Array<out String>,results: IntArray) {
        super.onRequestPermissionsResult(code,permissions,results)
        if(code==41) { pendingPermission=false; lastPermission=permitted(); draft.edit().putBoolean("asked",true).apply(); if(permitted()) scan(); render(false) }
    }
    override fun onDestroy() { signal?.cancel(); handler.removeCallbacksAndMessages(null); worker.shutdown(); super.onDestroy() }
}
