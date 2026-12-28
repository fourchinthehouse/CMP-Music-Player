package app.luma.player

import android.content.SharedPreferences

data class LyricsOptions(
    val enabled: Boolean=true,val automatic: Boolean=false,val font: Int=18,val alignment: Int=1,
    val family: Int=0,val active: Int,val inactive: Int,val blur: Int=10,val dim: Int=58,
    val duration: Int=420,val motion: Boolean=true,val follow: Boolean=true,val tapSeek: Boolean=true,val spacing: Int=12
) {
    companion object {
        private val appearance=listOf("font","alignment","family","active","inactive","blur","dim","duration","motion","spacing")
        fun key(theme: PlayerTheme,name: String)=if(name in appearance) "lyrics.appearance.${theme.style}.${theme.name}.$name" else "lyrics.$name"
        fun read(prefs: SharedPreferences,theme: PlayerTheme)=LyricsOptions(
            prefs.getBoolean("lyrics.enabled",true),prefs.getBoolean("lyrics.auto",false),
            prefs.getInt(key(theme,"font"),18).coerceIn(14,28),prefs.getInt(key(theme,"alignment"),1).coerceIn(0,2),
            prefs.getInt(key(theme,"family"),0).coerceIn(0,3),
            if(prefs.contains(key(theme,"active"))) prefs.getInt(key(theme,"active"),theme.accent) else theme.accent,
            if(prefs.contains(key(theme,"inactive"))) prefs.getInt(key(theme,"inactive"),theme.text) else theme.text,
            prefs.getInt(key(theme,"blur"),10).coerceIn(0,24),prefs.getInt(key(theme,"dim"),58).coerceIn(0,85),
            prefs.getInt(key(theme,"duration"),420).coerceIn(150,900),prefs.getBoolean(key(theme,"motion"),true),
            prefs.getBoolean("lyrics.follow",true),prefs.getBoolean("lyrics.tapSeek",true),prefs.getInt(key(theme,"spacing"),12).coerceIn(4,24))
        fun resetAppearance(prefs: SharedPreferences,theme: PlayerTheme) { val edit=prefs.edit(); appearance.forEach { edit.remove(key(theme,it)) }; edit.apply() }
    }
}
