package app.luma.player

import android.app.*
import android.content.*
import android.graphics.Bitmap
import android.os.*
import android.text.TextUtils
import android.view.*
import android.widget.*
import org.json.JSONObject
import java.util.concurrent.Executors

class LyricsFeature(
    val activity: Activity,val panel: ArtworkLyricsFrame,val theme: PlayerTheme,
    private val current: ()->Song?,private val playbackPosition: ()->Long,private val seek: (Long)->Unit,
    val showDialog: (Dialog)->Unit
) {
    val prefs=activity.getSharedPreferences("luma",0)
    var options=LyricsOptions.read(prefs,theme); private set
    private var paletteTheme: PlayerTheme?=null
    fun palette(value: PlayerTheme) {
        paletteTheme=value
        options=options.copy(
            active=prefs.getInt(LyricsOptions.key(value,"active"),value.accent),
            inactive=prefs.getInt(LyricsOptions.key(value,"inactive"),value.text)
        )
        lyrics.configure(options,theme.style)
        busy.indeterminateTintList=android.content.res.ColorStateList.valueOf(value.accent)
        for(i in 0 until actions.childCount) (actions.getChildAt(i) as? Button)?.apply {
            setTextColor(value.accent); backgroundTintList=android.content.res.ColorStateList.valueOf(value.surface)
        }
    }
    val repository=LyricsRepository(activity)
    private val handler=Handler(Looper.getMainLooper())
    private val io=Executors.newSingleThreadExecutor()
    private val network=Executors.newSingleThreadExecutor()
    @Volatile private var epoch=0
    @Volatile private var blurEpoch=0
    @Volatile private var closed=false
    private var song: Song?=null
    private var loadedKey=""
    private var result: LyricsResult?=null
    private var original: Bitmap?=null
    private var preparedSource: Bitmap?=null
    private var preparedRadius=-1
    private var preparedImage: Bitmap?=null
    private var pendingImport: Song?=null
    private var delay=0L
    private var restoreOpen=false
    private val lyrics=LyricsView(activity)
    private val follow=TextView(activity)
    private val state=LinearLayout(activity)
    private val message=TextView(activity)
    private val busy=ProgressBar(activity)
    private val actions=LinearLayout(activity)
    private val prepareBlur=Runnable { buildBlur() }
    init {
        panel.radius=theme.coverRadius
        lyrics.setPadding(activity.dp(14),activity.dp(14),activity.dp(14),activity.dp(14))
        lyrics.configure(options,theme.style)
        lyrics.onSeek={ if(panel.opened) seek((it+delay).coerceAtLeast(0)) }
        lyrics.onBlankTap={}
        panel.onHold={ if(panel.opened) close() }
        lyrics.onBrowse={ follow.visibility=if(it && result?.document?.synced==true) View.VISIBLE else View.GONE }
        panel.foreground.addView(lyrics,android.widget.FrameLayout.LayoutParams(-1,-1))
        follow.apply { text="К текущей строке"; textSize=12f; setTextColor(-1); gravity=Gravity.CENTER; isClickable=true; isFocusable=true; background=roundRect(0xaa000000.toInt(),activity.dp(18).toFloat()); setPadding(activity.dp(12),0,activity.dp(12),0); visibility=View.GONE; setOnClickListener { lyrics.resumeFollowing() } }
        panel.foreground.addView(follow,FrameLayout.LayoutParams(-2,activity.dp(32),Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        state.orientation=LinearLayout.VERTICAL; state.gravity=Gravity.CENTER; state.setPadding(activity.dp(12),0,activity.dp(12),0)
        busy.indeterminateTintList=android.content.res.ColorStateList.valueOf(theme.accent)
        state.addView(busy,LinearLayout.LayoutParams(activity.dp(24),activity.dp(24)).apply { gravity=Gravity.CENTER_HORIZONTAL; bottomMargin=activity.dp(8) })
        message.apply { textSize=14f; setTextColor(-1); gravity=Gravity.CENTER; maxLines=3 }
        state.addView(message,LinearLayout.LayoutParams(-1,-2))
        actions.gravity=Gravity.CENTER
        actions.addView(Button(activity).apply { text="Уточнить"; textSize=14f; setOnClickListener { manualSearch() } },LinearLayout.LayoutParams(0,activity.dp(48),1f))
        actions.addView(Button(activity).apply { text="Импорт"; textSize=14f; setOnClickListener { importFile() } },LinearLayout.LayoutParams(0,activity.dp(48),1f))
        state.addView(actions,LinearLayout.LayoutParams(-1,activity.dp(48)))
        panel.foreground.addView(state,FrameLayout.LayoutParams(-1,-2,Gravity.CENTER))
        panel.cover.apply { isClickable=true; isFocusable=true; contentDescription="Обложка. Открыть текст песни"; setOnClickListener { toggle() } }
        applySettings()
    }
    val isOpen get()=panel.opened
    fun settings()=LyricsSettings(this).show()
    fun toggle() { if(panel.opened) close() else open() }
    fun open() {
        if(!options.enabled) { toast("Текст песни отключён в ЭКСТРА"); return }
        val selected=current()
        if(selected==null) { toast("Сначала выберите трек"); return }
        track(selected)
        panel.open(true,options); lyrics.resumeMotion(); handler.removeCallbacks(prepareBlur); buildBlur()
    }
    fun close() { restoreOpen=false; lyrics.finishMotion(); panel.open(false,options) }
    fun track(selected: Song?) {
        if(song==selected && !restoreOpen && (selected==null || loadedKey.isNotEmpty())) return
        song=selected
        if(selected==null) { loadedKey=""; result=null; epoch++; repository.cancel(); if(panel.opened) close(); return }
        val key=repository.key(selected)
        if(key!=loadedKey) {
            loadedKey=key; delay=prefs.getLong("lyrics.delay.$key",0)
            result=null; val token=++epoch; repository.cancel()
            render(null,if(options.automatic) "Ищем текст…" else "Выберите или импортируйте текст",options.automatic)
            if(options.enabled) io.execute {
                val found=repository.cached(selected) ?: runCatching { repository.local(selected) }.getOrNull()
                handler.post {
                    if(closed || token!=epoch) return@post
                    if(found!=null) render(found)
                    if(options.automatic && (found==null || (!found.document.synced && !found.userSelected))) fetch(selected,token)
                    else if(found==null) render(null,"Выберите или импортируйте текст")
                }
            }
        }
        if(restoreOpen && options.enabled) { restoreOpen=false; open() }
    }
    fun tick() { if(panel.opened && panel.isShown) lyrics.position(playbackPosition()-delay) }
    fun image(value: Bitmap?) {
        if(original===value) return
        original=value; preparedSource=null; preparedImage=null; blurEpoch++
        panel.image(value)
        if(panel.opened) { handler.removeCallbacks(prepareBlur); handler.post(prepareBlur) }
    }
    private fun buildBlur() {
        val bitmap=panel.cover.bitmap ?: return
        val strength=options.blur
        if(preparedSource===bitmap && preparedRadius==strength && preparedImage!=null) { panel.image(preparedImage); return }
        val token=++blurEpoch
        val radius=(strength+1)/2
        if(radius==0) { panel.image(bitmap); return }
        io.execute {
            val blurred=runCatching {
                val size=256
                val scaled=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888)
                val canvas=android.graphics.Canvas(scaled)
                val scale=size.toFloat()/minOf(bitmap.width,bitmap.height)
                val matrix=android.graphics.Matrix().apply { setScale(scale,scale); postTranslate((size-bitmap.width*scale)/2,(size-bitmap.height*scale)/2) }
                canvas.drawBitmap(bitmap,matrix,android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                val pixels=IntArray(size*size); scaled.getPixels(pixels,0,size,0,0,size,size)
                val filtered=ArtworkBlur.pixels(pixels,size,size,radius)
                scaled.setPixels(filtered,0,size,0,0,size,size); scaled
            }.getOrNull()
            handler.post { if(!closed && token==blurEpoch && blurred!=null) {
                preparedSource=bitmap; preparedRadius=strength; preparedImage=blurred; panel.image(blurred)
            } }
        }
    }
    private fun fetch(selected: Song,token: Int) {
        val fallback=result
        val request=repository.requestToken()
        network.execute {
            if(closed || token!=epoch) return@execute
            val outcome=runCatching { repository.online(selected,request) }
            if(closed || token!=epoch) return@execute
            outcome.getOrNull()?.let { runCatching { repository.saveAutomatic(selected,it,request) } }
            handler.post {
                if(closed || token!=epoch) return@post
                outcome.fold({ render(it ?: fallback,if(it==null && fallback==null) "Не найден подходящий текст" else "") },{
                    render(fallback,if(fallback==null) "Нет связи с сервисом" else "")
                })
            }
        }
    }
    private fun render(value: LyricsResult?,caption: String="",loading: Boolean=false) {
        result=value
        val document=runCatching { value?.document }.getOrNull() ?: LyricsDocument(emptyList(),"")
        lyrics.setDocument(document); lyrics.position(playbackPosition()-delay)
        val empty=document.plain.isBlank()
        lyrics.visibility=if(empty) View.GONE else View.VISIBLE
        state.visibility=if(empty) View.VISIBLE else View.GONE
        busy.visibility=if(loading) View.VISIBLE else View.GONE
        actions.visibility=if(!loading && empty) View.VISIBLE else View.GONE
        message.text=caption.ifBlank { "Не найден подходящий текст" }
        follow.visibility=View.GONE
    }
    fun retry() {
        val selected=current() ?: return toast("Сначала выберите трек")
        val token=++epoch; repository.cancel()
        if(result==null) render(null,"Ищем текст…",true)
        fetch(selected,token)
    }
    fun applySettings() {
        val previous=options
        options=LyricsOptions.read(prefs,paletteTheme ?: theme)
        panel.dim=options.dim; lyrics.configure(options,theme.style)
        if(!options.enabled && panel.opened) close()
        if(panel.opened && (previous.blur!=options.blur)) { blurEpoch++; handler.removeCallbacks(prepareBlur); handler.postDelayed(prepareBlur,140) }
        if(previous.automatic!=options.automatic || previous.enabled!=options.enabled) {
            epoch++; repository.cancel(); loadedKey=""; track(current())
        }
    }
    fun offsetDialog() {
        val selected=current() ?: return toast("Сначала выберите трек")
        val key="lyrics.delay.${repository.key(selected)}"
        val box=LinearLayout(activity).apply { orientation=LinearLayout.VERTICAL; setPadding(activity.dp(20),0,activity.dp(20),0) }
        val value=TextView(activity).apply { textSize=16f; gravity=Gravity.CENTER; setTextColor(theme.text) }
        box.addView(value,LinearLayout.LayoutParams(-1,activity.dp(48)))
        var localDelay=prefs.getLong(key,0)
        fun update() {
            value.text=if(localDelay==0L) "Без сдвига" else "${if(localDelay>0) "Позже" else "Раньше"}: ${kotlin.math.abs(localDelay)/1000f} с"
            prefs.edit().putLong(key,localDelay).persist(activity)
            if(current()?.uri==selected.uri) { delay=localDelay; tick() }
        }
        val buttons=LinearLayout(activity)
        buttons.addView(Button(activity).apply { text="Раньше"; setOnClickListener { localDelay=(localDelay-250).coerceAtLeast(-10000); update() } },LinearLayout.LayoutParams(0,activity.dp(48),1f))
        buttons.addView(Button(activity).apply { text="Позже"; setOnClickListener { localDelay=(localDelay+250).coerceAtMost(10000); update() } },LinearLayout.LayoutParams(0,activity.dp(48),1f)); box.addView(buttons)
        update(); showDialog(AlertDialog.Builder(activity).setTitle("Синхронизация этого трека").setView(box).setNeutralButton("Сбросить") { _,_ -> localDelay=0; update() }.setPositiveButton("Готово",null).create())
    }
    fun importFile() {
        pendingImport=current() ?: return toast("Сначала выберите трек")
        runCatching { activity.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type="*/*"; addCategory(Intent.CATEGORY_OPENABLE) },40) }.onFailure { pendingImport=null; toast("Нет файлового менеджера") }
    }
    fun activityResult(code: Int,resultCode: Int,data: Intent?): Boolean {
        if(code!=40) return false
        val selected=pendingImport; pendingImport=null
        if(resultCode!=Activity.RESULT_OK || selected==null) return true
        val uri=data?.data ?: return true
        val affectsCurrent=current()?.uri==selected.uri
        val token=if(affectsCurrent) { repository.cancel(); ++epoch } else epoch
        io.execute {
            val outcome=runCatching {
                val raw=activity.contentResolver.openInputStream(uri)?.use { LyricsRepository.readBounded(it) } ?: error("Нет файла")
                val value=LyricsResult(raw,"Импортированный текст"); require(value.document.plain.isNotBlank()) { "В файле нет текста" }; repository.save(selected,value); value
            }
            handler.post {
                if(closed) return@post
                outcome.onSuccess {
                    if(affectsCurrent && token==epoch && current()?.uri==selected.uri) render(it)
                }.onFailure {
                    if(affectsCurrent && token==epoch && current()?.uri==selected.uri) render(result)
                    toast(it.message ?: "Не удалось импортировать текст")
                }
            }
        }
        return true
    }
    fun manualSearch() {
        val selected=current() ?: return toast("Сначала выберите трек")
        val box=LinearLayout(activity).apply { orientation=LinearLayout.VERTICAL; setPadding(activity.dp(20),0,activity.dp(20),0) }
        val names=repository.namesFor(selected)
        val title=EditText(activity).apply { filters=arrayOf(android.text.InputFilter.LengthFilter(240)); setText(names.title); hint="Название"; isSingleLine=true }; box.addView(title)
        val artist=EditText(activity).apply { filters=arrayOf(android.text.InputFilter.LengthFilter(240)); setText(names.artist); hint="Исполнитель"; isSingleLine=true }; box.addView(artist)
        showDialog(AlertDialog.Builder(activity).setTitle("Поиск текста").setView(box).setPositiveButton("Найти") { _,_ ->
            val name=title.text.toString().trim(); val performer=artist.text.toString().trim()
            if(name.isBlank()) return@setPositiveButton
            val token=++epoch; repository.cancel()
            val request=repository.requestToken()
            if(result==null) render(null,"Ищем текст…",true)
            network.execute {
                if(closed || token!=epoch) return@execute
                val outcome=runCatching { repository.search(name,performer,request) }
                handler.post {
                    if(closed || token!=epoch) return@post
                    if(result==null) render(null,"Выберите или импортируйте текст")
                    outcome.onSuccess { matches ->
                        if(matches.isEmpty()) { toast("Подходящих записей нет"); return@onSuccess }
                        showDialog(AlertDialog.Builder(activity).setTitle("Версии записи").setItems(matches.map { "${it.title} · ${DisplayTime.format(it.duration*1000L)}\n${it.artist}${if(it.result.document.synced) " · по строкам" else ""}" }.toTypedArray()) { _,index ->
                            if(current()?.uri==selected.uri) {
                                val chosen=matches[index].result.copy(source="Выбранный текст"); epoch++; render(chosen); io.execute { runCatching { repository.save(selected,chosen); repository.saveAlias(selected,matches[index].title,matches[index].artist) }.onFailure { handler.post { if(!closed) toast("Не удалось сохранить выбор текста") } } }
                            } else toast("Трек изменился. Повторите поиск.")
                        }.setNegativeButton("Отмена",null).create())
                    }.onFailure { toast("Не удалось выполнить поиск") }
                }
            }
        }.setNegativeButton("Отмена",null).create())
    }
    fun removeCurrent() {
        val selected=current() ?: return toast("Сначала выберите трек")
        showDialog(AlertDialog.Builder(activity).setTitle("Удалить сохранённый текст?").setMessage("Исходный LRC/TXT-файл останется на телефоне.").setPositiveButton("Удалить") { _,_ ->
            if(current()?.uri==selected.uri) { epoch++; repository.cancel(); result=null; render(null,"Текст удалён. Можно найти или импортировать другой.") }
            io.execute {
                runCatching { repository.remove(selected) }.onFailure {
                    handler.post { if(!closed) toast("Не удалось удалить сохранённый текст") }
                }
            }
        }.setNegativeButton("Отмена",null).create())
    }
    fun saveState(out: Bundle) {
        out.putBoolean("lyrics.open",panel.opened || restoreOpen)
        pendingImport?.let { out.putString("lyrics.import",JSONObject().put("id",it.id).put("uri",it.uri.toString()).put("title",it.title).put("artist",it.artist).put("duration",it.duration).put("size",it.size).put("albumId",it.albumId).toString()) }
    }
    fun restoreState(state: Bundle?) {
        restoreOpen=state?.getBoolean("lyrics.open") ?: false
        state?.getString("lyrics.import")?.let { raw -> runCatching { val j=JSONObject(raw); pendingImport=Song(j.getLong("id"),android.net.Uri.parse(j.getString("uri")),j.getString("title"),j.getString("artist"),j.getLong("duration"),j.getLong("size"),j.optLong("albumId")) } }
    }
    fun pause() { panel.finishMotion(); lyrics.finishMotion() }
    fun resume() { lyrics.resumeMotion(); tick() }
    fun destroy() { closed=true; epoch++; blurEpoch++; repository.cancel(); handler.removeCallbacksAndMessages(null); lyrics.finishMotion(); io.shutdown(); network.shutdown() }
    private fun toast(value: String)=Toast.makeText(activity,value,Toast.LENGTH_LONG).show()
}
