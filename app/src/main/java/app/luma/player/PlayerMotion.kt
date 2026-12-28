package app.luma.player

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator

object PlayerMotion {
    private val revealing=java.util.WeakHashMap<View,Boolean>()
    val ease=PathInterpolator(.22f,.0f,.12f,1f)
    fun allowed(context: Context): Boolean =
        !context.getSharedPreferences("luma",0).getBoolean("reduceMotion",false) &&
        !(context.getSystemService(Context.POWER_SERVICE) as PowerManager).isPowerSaveMode &&
        runCatching { Settings.Global.getFloat(context.contentResolver,Settings.Global.ANIMATOR_DURATION_SCALE,1f)>0 }.getOrDefault(true)

    fun press(view: View) {
        view.setOnTouchListener { _,event ->
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> if(allowed(view.context)) view.animate().scaleX(.94f).scaleY(.94f).setDuration(100).setInterpolator(ease).start()
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                    if(allowed(view.context)) view.animate().scaleX(1f).scaleY(1f).setDuration(280).setInterpolator(ease).start()
                    else settle(view)
                }
            }
            false
        }
    }
    fun reveal(view: View,distance: Float=0f,duration: Long=360) {
        val continuing=revealing[view]==true
        view.animate().cancel()
        if(!continuing) { view.alpha=0f; view.translationY=distance }
        revealing[view]=true
        view.animate().alpha(1f).translationY(0f).setDuration(duration).setInterpolator(ease).withEndAction { revealing.remove(view) }.start()
    }
    fun settle(view: View) { revealing.remove(view); view.animate().cancel(); view.alpha=1f; view.translationX=0f; view.translationY=0f; view.scaleX=1f; view.scaleY=1f }

    /** Request the highest advertised rate at the current resolution; the OS has the final say. */
    fun refreshRate(activity: Activity,enabled: Boolean,window: android.view.Window=activity.window) {
        val display=activity.windowManager.defaultDisplay
        val attributes=window.attributes
        val previousRate=attributes.preferredRefreshRate
        val previousMode=if(Build.VERSION.SDK_INT>=23) attributes.preferredDisplayModeId else 0
        if(Build.VERSION.SDK_INT>=23) {
            val current=display.mode
            val best=display.supportedModes.filter { it.physicalWidth==current.physicalWidth && it.physicalHeight==current.physicalHeight }.maxByOrNull { it.refreshRate }
            val mode=if(enabled) best else null
            attributes.preferredDisplayModeId=if(Build.VERSION.SDK_INT<34) mode?.modeId ?: 0 else 0
            attributes.preferredRefreshRate=mode?.refreshRate ?: 0f
        } else attributes.preferredRefreshRate=if(enabled) display.supportedRefreshRates.maxOrNull() ?: 0f else 0f
        if(previousRate!=attributes.preferredRefreshRate || (Build.VERSION.SDK_INT>=23 && previousMode!=attributes.preferredDisplayModeId)) window.attributes=attributes
    }
}
