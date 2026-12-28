package app.luma.player

import android.content.Context
import android.content.SharedPreferences
import android.widget.Toast

/** Explicit user choices are small, infrequent writes; report disk failures instead of hiding them. */
fun SharedPreferences.Editor.persist(context: Context): Boolean {
    val saved=commit()
    if(!saved) Toast.makeText(context,"Не удалось сохранить настройки. Проверьте свободное место на телефоне.",Toast.LENGTH_LONG).show()
    return saved
}
