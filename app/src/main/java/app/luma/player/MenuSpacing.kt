package app.luma.player

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.*

/** Shared spacing for dialogs; every pass assigns absolute values, including recycled rows. */
object MenuSpacing {
    private val styled=java.util.WeakHashMap<View,PlayerTheme>()
    private fun dp(view: View,value: Int)=(view.resources.displayMetrics.density*value+.5f).toInt()
    private fun tint(color: Int,alpha: Int)=(color and 0xffffff) or (alpha shl 24)
    fun section(parent: LinearLayout,theme: PlayerTheme,title: String) {
        if(parent.childCount>0) parent.addView(View(parent.context).apply { setBackgroundColor(tint(theme.muted,50)); importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO },
            LinearLayout.LayoutParams(-1,dp(parent,1)).apply { topMargin=dp(parent,16); bottomMargin=dp(parent,12) })
        parent.addView(TextView(parent.context).apply {
            text=title; textSize=15f; setTextColor(theme.accent)
            typeface=android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL)
            setPadding(0,dp(this,8),0,dp(this,12))
        },LinearLayout.LayoutParams(-1,-2))
    }
    fun apply(view: View,theme: PlayerTheme) {
        // ListView reports scroll events during layout too. Never request layout again for an unchanged row.
        if(styled[view]===theme) {
            if(view is ViewGroup) for(i in 0 until view.childCount) apply(view.getChildAt(i),theme)
            return
        }
        styled[view]=theme
        when(view) {
            is CompoundButton -> {
                view.minimumHeight=dp(view,52); view.compoundDrawablePadding=dp(view,12)
                view.setPadding(dp(view,4),dp(view,12),dp(view,4),dp(view,12))
                view.layoutParams?.let { if(it.height>=0) { it.height=-2; view.layoutParams=it } }
            }
            is Button -> {
                view.isAllCaps=false; view.minimumHeight=dp(view,48)
                val framework=view.id>0 && runCatching { view.resources.getResourcePackageName(view.id)=="android" }.getOrDefault(false)
                if(!framework) {
                    view.setPadding(dp(view,16),dp(view,12),dp(view,16),dp(view,12))
                    view.gravity=android.view.Gravity.CENTER
                    val shape=GradientDrawable().apply {
                        cornerRadius=dp(view,if(theme.style=="retro") 8 else 14).toFloat()
                        setColor(tint(theme.accent,18)); setStroke(dp(view,1),tint(theme.muted,45))
                    }
                    view.background=RippleDrawable(ColorStateList.valueOf(tint(theme.accent,40)),shape,null)
                    view.layoutParams?.let {
                        it.height=-2
                        if(it is ViewGroup.MarginLayoutParams) { it.topMargin=dp(view,4); it.bottomMargin=dp(view,4) }
                        if(it is LinearLayout.LayoutParams && (view.parent as? LinearLayout)?.orientation==LinearLayout.HORIZONTAL) {
                            it.leftMargin=dp(view,4); it.rightMargin=dp(view,4)
                        }
                        view.layoutParams=it
                    }
                }
            }
            is CheckedTextView -> {
                view.minimumHeight=dp(view,56)
                view.setPadding(dp(view,24),dp(view,14),dp(view,24),dp(view,14))
                view.layoutParams?.let { if(it.height!=-2) { it.height=-2; view.layoutParams=it } }
            }
            is EditText -> {
                view.minimumHeight=dp(view,48)
                view.setPadding(maxOf(view.paddingLeft,dp(view,12)),dp(view,12),maxOf(view.paddingRight,dp(view,12)),dp(view,12))
            }
            is TextView -> if(view.parent is ListView) {
                view.minimumHeight=dp(view,56)
                view.setPadding(dp(view,24),dp(view,14),dp(view,24),dp(view,14))
                view.layoutParams?.let { if(it.height!=-2) { it.height=-2; view.layoutParams=it } }
            }
        }
        if(view is ViewGroup) for(i in 0 until view.childCount) apply(view.getChildAt(i),theme)
    }
}
