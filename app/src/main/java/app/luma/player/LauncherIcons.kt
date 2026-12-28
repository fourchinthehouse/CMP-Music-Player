package app.luma.player

import android.annotation.TargetApi
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

internal enum class LauncherIcon(val title: String, val alias: String, val drawable: Int) {
    CLASSIC("Классика", "EntryActivity", R.mipmap.cmp_classic),
    SYSTEM("Системная", "IconSystem", R.mipmap.cmp_system),
    GRAPHITE("Графит", "IconGraphite", R.mipmap.cmp_graphite),
    PRISM("Prism", "IconPrism", R.mipmap.cmp_prism),
    TAPE("Tape", "IconTape", R.mipmap.cmp_tape),
    ORBIT("Orbit", "IconOrbit", R.mipmap.cmp_orbit),
    PULSE("Пульс", "IconPulse", R.mipmap.cmp_pulse),
    CITRUS("Citrus", "IconCitrus", R.mipmap.cmp_citrus),
    PIXEL("Пиксель", "IconPixel", R.mipmap.cmp_pixel),
    EMBER("Ember", "IconEmber", R.mipmap.cmp_ember);

    fun component(context: Context) = ComponentName(context.packageName, "app.luma.player.$alias")
}

/** Read the actual launcher state. Android already persists it across restarts and updates. */
internal class LauncherIcons(private val context: Context) {
    private val packages = context.packageManager

    fun active(): List<LauncherIcon> {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(context.packageName)
        val components = packages.queryIntentActivities(launcher, 0).map { it.activityInfo.name }.toSet()
        return LauncherIcon.entries.filter { it.component(context).className in components }
    }

    fun select(icon: LauncherIcon): List<LauncherIcon> = synchronized(changeLock) {
        val previous = active()
        val enable = if (icon in previous) null else icon.component(context) to
            if (icon == LauncherIcon.CLASSIC) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            else PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        val disable = previous.filterNot { it == icon }.map {
            it.component(context) to PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        if (Build.VERSION.SDK_INT >= 33) {
            val changes = listOfNotNull(enable) + disable
            if (changes.isNotEmpty()) applyTogether(changes)
        } else {
            // Confirm the new entry resolves before retiring any existing launch targets.
            enable?.let { (component, state) ->
                packages.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
                val available = active()
                if (icon !in available) return@synchronized available
            }
            disable.forEach { (component, state) ->
                packages.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
            }
        }
        active()
    }

    @TargetApi(33)
    private fun applyTogether(changes: List<Pair<ComponentName, Int>>) {
        val flags = PackageManager.DONT_KILL_APP or PackageManager.SYNCHRONOUS
        packages.setComponentEnabledSettings(changes.map { (component, state) ->
            PackageManager.ComponentEnabledSetting(component, state, flags)
        })
    }

    private companion object {
        val changeLock = Any()
    }
}
