package app.luma.player

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputFilter
import android.view.Gravity
import android.widget.*
import kotlin.math.roundToInt

/** All controls write live; a slider's disk barrier runs at release rather than every frame. */
class LyricsSettings(private val feature: LyricsFeature) {
    private val activity=feature.activity
    private val prefs=feature.prefs
    private val theme=feature.theme
    private lateinit var preview: TextView
    private lateinit var secondary: TextView
    private fun key(name: String)=LyricsOptions.key(theme,name)
    private fun rowLabel(value: String)=TextView(activity).apply { text=value; textSize=14f; setTextColor(theme.text); includeFontPadding=false }
    private fun update() {
        feature.applySettings()
        if(::preview.isInitialized) {
            val value=feature.options
            listOf(preview,secondary).forEach { it.gravity=when(value.alignment) { 1 -> Gravity.CENTER; 2 -> Gravity.END; else -> Gravity.START } }
            preview.textSize=value.font.toFloat(); preview.setTextColor(value.active)
            secondary.textSize=maxOf(14f,value.font*.85f); secondary.setTextColor(value.inactive)
            val font=when(value.family) { 1 -> "sans-serif-medium"; 2 -> "serif"; 3 -> "monospace"; else -> if(theme.style=="retro") "monospace" else "sans-serif-medium" }
            preview.typeface=Typeface.create(font,Typeface.NORMAL); secondary.typeface=preview.typeface
        }
    }
    fun show() {
        val box=LinearLayout(activity).apply { orientation=LinearLayout.VERTICAL; setPadding(activity.dp(20),0,activity.dp(20),activity.dp(12)) }
        fun section(name: String) { MenuSpacing.section(box,theme,name) }
        fun toggle(name: String,title: String,checked: Boolean) {
            box.addView(Switch(activity).apply {
                text=title; textSize=15f; isChecked=checked; minimumHeight=activity.dp(48)
                setOnCheckedChangeListener { _,value -> prefs.edit().putBoolean(key(name),value).persist(activity); update() }
            },LinearLayout.LayoutParams(-1,-2))
        }
        fun button(title: String,action: ()->Unit) { box.addView(Button(activity).apply { text=title; textSize=14f; setOnClickListener { action() } },LinearLayout.LayoutParams(-1,activity.dp(48))) }
        fun slider(name: String,title: String,min: Int,max: Int,value: Int,unit: String="") {
            val label=rowLabel("$title: $value$unit"); box.addView(label,LinearLayout.LayoutParams(-1,-2).apply { topMargin=activity.dp(12) })
            box.addView(SeekBar(activity).apply {
                this.max=max-min; progress=value-min; contentDescription="$title: $value$unit"
                progressTintList=android.content.res.ColorStateList.valueOf(theme.accent); thumbTintList=android.content.res.ColorStateList.valueOf(theme.accent)
                setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                    override fun onStartTrackingTouch(bar: SeekBar?) {}
                    override fun onStopTrackingTouch(bar: SeekBar?) { prefs.edit().persist(activity) }
                    override fun onProgressChanged(bar: SeekBar?,progress: Int,user: Boolean) {
                        if(user) { val actual=progress+min; label.text="$title: $actual$unit"; bar?.contentDescription="$title: $actual$unit"; prefs.edit().putInt(key(name),actual).apply(); update() }
                    }
                })
            },LinearLayout.LayoutParams(-1,activity.dp(48)))
        }
        fun choices(name: String,title: String,values: Array<String>,selected: ()->Int) {
            button(title) {
                feature.showDialog(AlertDialog.Builder(activity).setTitle(title).setSingleChoiceItems(values,selected()) { dialog,index ->
                    prefs.edit().putInt(key(name),index).persist(activity); update(); dialog.dismiss()
                }.setNegativeButton("Отмена",null).create())
            }
        }
        val value=feature.options
        section("Основное")
        toggle("enabled","Текст на обложке",value.enabled)
        toggle("auto","Автоподбор текста",value.automatic)
        section("Текст этого трека")
        button("Подобрать автоматически") { feature.retry() }
        button("Импорт LRC / TXT") { feature.importFile() }
        button("Поиск другой версии") { feature.manualSearch() }
        button("Синхронизация трека") { feature.offsetDialog() }
        section("Оформление · ${theme.name}")
        val sample=LinearLayout(activity).apply { orientation=LinearLayout.VERTICAL; setPadding(activity.dp(14),activity.dp(14),activity.dp(14),activity.dp(14)); background=roundRect(0xff202126.toInt(),activity.dp(12).toFloat()) }
        preview=rowLabel("Текущая строка"); secondary=rowLabel("Следующая строка")
        sample.addView(preview,LinearLayout.LayoutParams(-1,-2)); sample.addView(secondary,LinearLayout.LayoutParams(-1,-2).apply { topMargin=activity.dp(8) }); box.addView(sample,LinearLayout.LayoutParams(-1,-2))
        slider("font","Размер текста",14,28,value.font)
        choices("alignment","Выравнивание",arrayOf("Слева","По центру","Справа")) { feature.options.alignment }
        choices("family","Шрифт",arrayOf("Шрифт темы","Обычный","С засечками","Моноширинный")) { feature.options.family }
        button("Цвет текущей строки") { color("active","Текущая строка") }
        button("Цвет остальных строк") { color("inactive","Остальные строки") }
        slider("spacing","Расстояние между строками",4,24,value.spacing)
        slider("blur","Размытие обложки",0,24,value.blur)
        slider("dim","Затемнение обложки",0,85,value.dim,"%")
        toggle("motion","Анимации текста",value.motion)
        slider("duration","Длительность перехода",150,900,value.duration," мс")
        section("Поведение")
        toggle("follow","Следовать за текущей строкой",value.follow)
        toggle("tapSeek","Перемотка нажатием строки",value.tapSeek)
        button("Сбросить оформление этой темы") {
            feature.showDialog(AlertDialog.Builder(activity).setTitle("Вернуть оформление по умолчанию?").setMessage("Тексты и поправки времени останутся сохранены.").setPositiveButton("Сбросить") { _,_ ->
                LyricsOptions.resetAppearance(prefs,theme); prefs.edit().persist(activity); update()
                dialog?.dismiss(); show()
            }.setNegativeButton("Отмена",null).create())
        }
        button("Удалить текст этого трека") { feature.removeCurrent() }
        update()
        dialog=AlertDialog.Builder(activity).setTitle("Текст песни").setView(ScrollView(activity).apply { addView(box) }).setPositiveButton("Готово") { _,_ -> prefs.edit().persist(activity) }.create()
        feature.showDialog(dialog!!)
    }
    private var dialog: AlertDialog?=null
    private fun color(name: String,title: String) {
        val colors=listOf("Белый" to Color.WHITE,"Слоновая кость" to 0xffffedce.toInt(),"Мятный" to 0xffbff2d2.toInt(),"Голубой" to 0xffa8e2ff.toInt(),"Лавандовый" to 0xffdacbff.toInt(),"Розовый" to 0xffffc1d8.toInt(),"Тёмный" to 0xff171a20.toInt())
        feature.showDialog(AlertDialog.Builder(activity).setTitle(title).setItems((listOf("Цвет темы")+colors.map { it.first }+"Свой HEX…").toTypedArray()) { _,index ->
            when {
                index==0 -> { prefs.edit().remove(key(name)).persist(activity); update() }
                index<=colors.size -> { prefs.edit().putInt(key(name),colors[index-1].second).persist(activity); update() }
                else -> {
                    val current=if(name=="active") feature.options.active else feature.options.inactive
                    val input=EditText(activity).apply { isSingleLine=true; setText("#%06X".format(current and 0xffffff)); filters=arrayOf(InputFilter.LengthFilter(7)); hint="#RRGGBB" }
                    val editor=AlertDialog.Builder(activity).setTitle("Свой цвет").setView(input).setPositiveButton("Применить",null).setNegativeButton("Отмена",null).create()
                    editor.setOnShowListener { editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val raw=input.text.toString().trim()
                        if(!Regex("#[0-9a-fA-F]{6}").matches(raw)) input.error="Нужен цвет #RRGGBB"
                        else { prefs.edit().putInt(key(name),Color.parseColor(raw)).persist(activity); update(); editor.dismiss() }
                    } }
                    feature.showDialog(editor)
                }
            }
        }.setNegativeButton("Отмена",null).create())
    }
}
