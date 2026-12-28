package app.luma.player

import android.app.Activity
import android.content.Intent
import android.os.Bundle

class LauncherActivity: Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val prefs=getSharedPreferences("luma",0)
        val draft=getSharedPreferences("cmp_setup",0)
        val existing=prefs.all.keys.any { !it.startsWith("setup.") }
        val needed=SetupPolicy.needed(prefs.getBoolean("setup.done",false),existing,
            draft.getBoolean("active",false) && !draft.getBoolean("review",false))
        if(!needed && !prefs.getBoolean("setup.done",false)) prefs.edit().putBoolean("setup.done",true).apply()
        startActivity(Intent(this,if(needed) SetupActivity::class.java else MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
}
