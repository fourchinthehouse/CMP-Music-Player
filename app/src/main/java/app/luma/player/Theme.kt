package app.luma.player

import android.content.Context
import android.graphics.Color
import android.content.SharedPreferences
import org.json.JSONObject
import org.json.JSONTokener

data class PlayerTheme(
    val name: String = "Flux", val background: Int = Color.rgb(17,22,20),
    val surface: Int = Color.rgb(35,44,38), val text: Int = Color.rgb(240,245,237),
    val muted: Int = Color.rgb(158,175,171), val accent: Int = Color.rgb(196,222,172),
    val coverRadius: Int = 24, val backgroundMotion: Boolean = true, val visualizer: Boolean = true,
    val style: String = "tonal", val coverColors: Boolean = false
) {
    fun json(): String = JSONObject().put("version",1).put("name",name)
        .put("background",hex(background)).put("surface",hex(surface)).put("text",hex(text))
        .put("muted",hex(muted)).put("accent",hex(accent)).put("coverRadius",coverRadius)
        .put("backgroundMotion",backgroundMotion).put("visualizer",visualizer).put("style",style).toString()
    private fun hex(value: Int)="#%06X".format(value and 0xffffff)
    companion object {
        private val fixedThemes = listOf(
            PlayerTheme(name="Flux"),
            PlayerTheme("Prism",Color.rgb(12,22,33),Color.rgb(35,56,72),Color.rgb(239,244,255),Color.rgb(170,184,211),Color.rgb(148,220,239),20,true,true,"glass"),
            PlayerTheme("Tape",Color.rgb(21,22,20),Color.rgb(43,45,39),Color.rgb(244,234,205),Color.rgb(168,164,143),Color.rgb(234,179,83),6,true,true,"retro"),
            PlayerTheme("Orbit",Color.rgb(22,20,29),Color.rgb(55,51,69),Color.rgb(246,232,255),Color.rgb(185,161,208),Color.rgb(201,184,245),12,true,true,"chrome")
        )
        val GLASS_COVER=fixedThemes[1].copy(name="Glass Cover",coverColors=true)
        val BUILT_INS=fixedThemes+GLASS_COVER

        fun writeSelection(editor: SharedPreferences.Editor,theme: PlayerTheme): SharedPreferences.Editor {
            editor.putString("theme",theme.json()).remove("artworkColors").remove("colorPaletteName")
            val builtIn=BUILT_INS.firstOrNull { it==theme }
            if(builtIn==null) editor.remove("builtinTheme") else editor.putString("builtinTheme",builtIn.name)
            return editor
        }
        fun parse(raw: String): PlayerTheme {
            require(raw.toByteArray(Charsets.UTF_8).size <= 16384) { "Тема слишком большая (максимум 16 КБ)" }
            val tokener=JSONTokener(raw.removePrefix("\uFEFF"))
            val j=tokener.nextValue() as? JSONObject ?: error("Тема должна быть JSON-объектом")
            require(tokener.nextClean()=='\u0000') { "Лишние данные после JSON темы" }
            val version=j.opt("version")
            require(version is Number && version.toDouble()==1.0) { "Неизвестная версия темы" }
            val d = PlayerTheme()
            fun c(k: String, fallback: Int): Int {
                if (!j.has(k)) return fallback
                val v = j.get(k) as? String ?: error("$k: нужен цвет #RRGGBB")
                require(Regex("#[0-9a-fA-F]{6}").matches(v)) { "$k: нужен цвет #RRGGBB" }
                return Color.parseColor(v)
            }
            val name = (j.opt("name") as? String ?: error("Нужно название темы")).trim()
            require(name.isNotEmpty() && name.length <= 48 && name.none { it.isISOControl() }) { "Название темы: от 1 до 48 символов без переносов" }
            val radiusValue=if(j.has("coverRadius")) j.get("coverRadius") else 24
            require(radiusValue is Number && radiusValue.toDouble().isFinite() && radiusValue.toDouble() in 0.0..48.0 && radiusValue.toDouble()%1.0==0.0) { "coverRadius: целое число от 0 до 48" }
            val radius=radiusValue.toInt()
            val style=if(j.has("style")) j.get("style") as? String ?: error("style должен быть строкой") else "tonal"
            require(style in listOf("tonal","glass","retro","chrome")) { "Неизвестный style" }
            fun flag(key: String): Boolean = if(!j.has(key)) true else j.get(key) as? Boolean ?: error("$key: нужно true или false")
            return PlayerTheme(name,c("background",d.background),c("surface",d.surface),c("text",d.text),
                c("muted",d.muted),c("accent",d.accent),radius,flag("backgroundMotion"),flag("visualizer"),style)
        }
        fun load(context: Context): PlayerTheme = runCatching {
            val prefs=context.getSharedPreferences("luma",0)
            if(prefs.getBoolean("artworkColors",false)) return GLASS_COVER
            val name=prefs.getString("builtinTheme",null)
            BUILT_INS.firstOrNull { it.name==name }?.let { return it }
            parse(prefs.getString("theme",null) ?: return BUILT_INS.first())
        }.getOrElse { BUILT_INS.first() }
    }
}
