package app.luma.player

import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.Color
import android.graphics.drawable.RippleDrawable
import android.view.*
import android.widget.*

/** Wide, scrollable overflow panel with one accessible target per action. */
class LibraryMenu(private val activity: MainActivity,private val theme: PlayerTheme) {
    private fun dp(value: Int)=activity.dp(value)
    fun show(actions: List<()->Unit>,present: (Dialog)->Unit) {
        val dialog=Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val content=LinearLayout(activity).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(16),dp(12),dp(16),dp(16)) }
        val header=LinearLayout(activity).apply { gravity=Gravity.CENTER_VERTICAL; setPadding(dp(8),0,0,dp(8)) }
        header.addView(TextView(activity).apply {
            text="CMP"; textSize=TypeScale.HEADING; setTextColor(theme.text)
            typeface=android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL)
        },LinearLayout.LayoutParams(0,-2,1f))
        header.addView(IconView(activity,"close").apply {
            tint=theme.muted; contentDescription="Закрыть меню"; setOnClickListener { dialog.dismiss() }
        },LinearLayout.LayoutParams(dp(48),dp(48)))
        content.addView(header,LinearLayout.LayoutParams(-1,-2))
        var fired=false
        fun group(items: List<Triple<String,String,Int>>) {
            val card=LinearLayout(activity).apply {
                orientation=LinearLayout.VERTICAL
                background=roundRect(theme.background,dp(if(theme.style=="retro") 8 else 16).toFloat())
            }
            items.forEachIndexed { position,(kind,title,index) ->
                if(position>0) card.addView(View(activity).apply {
                    setBackgroundColor((theme.muted and 0xffffff) or 0x26000000)
                    importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },LinearLayout.LayoutParams(-1,dp(1)).apply { marginStart=dp(58); marginEnd=dp(16) })
                val row=LinearLayout(activity).apply {
                    orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL
                    minimumHeight=dp(60); setPadding(dp(10),dp(8),dp(12),dp(8))
                    isClickable=true; isFocusable=true; contentDescription=title
                    background=RippleDrawable(ColorStateList.valueOf((theme.accent and 0xffffff) or 0x30000000),null,roundRect(Color.WHITE,dp(if(theme.style=="retro") 8 else 16).toFloat()))
                    accessibilityDelegate=object: View.AccessibilityDelegate() {
                        override fun onInitializeAccessibilityNodeInfo(host: View,info: android.view.accessibility.AccessibilityNodeInfo) {
                            super.onInitializeAccessibilityNodeInfo(host,info); info.className="android.widget.Button"
                        }
                    }
                    setOnClickListener { if(!fired) { fired=true; dialog.dismiss(); actions[index]() } }
                }
                row.addView(IconView(activity,kind).apply {
                    tint=theme.accent; isClickable=false; isFocusable=false; importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },LinearLayout.LayoutParams(dp(40),dp(40)))
                row.addView(TextView(activity).apply {
                    text=title; textSize=TypeScale.BODY; setTextColor(theme.text); includeFontPadding=false
                    importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(8); marginEnd=dp(8) })
                row.addView(IconView(activity,"chevron").apply {
                    tint=theme.muted; isClickable=false; isFocusable=false; importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    if(activity.resources.configuration.layoutDirection==View.LAYOUT_DIRECTION_RTL) scaleX=-1f
                },LinearLayout.LayoutParams(dp(24),dp(32)))
                card.addView(row,LinearLayout.LayoutParams(-1,-2))
            }
            content.addView(card,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(8) })
        }
        group(listOf(Triple("eq","Эквалайзер",0),Triple("theme","Оформление",1)))
        group(listOf(Triple("refresh","Обновить библиотеку",2),Triple("extra","ЭКСТРА",3)))
        group(listOf(Triple("info","О плеере",4)))
        val scroll=ScrollView(activity).apply { isFillViewport=false; addView(content); clipToPadding=false }
        dialog.setContentView(scroll)
        dialog.setCanceledOnTouchOutside(true)
        present(dialog)
        val visible=Rect(); activity.window.decorView.getWindowVisibleDisplayFrame(visible)
        val availableWidth=if(visible.width()>0) visible.width() else activity.resources.displayMetrics.widthPixels
        val availableHeight=if(visible.height()>0) visible.height() else activity.resources.displayMetrics.heightPixels
        val width=minOf(dp(420),maxOf(1,availableWidth-dp(32)))
        content.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
        dialog.window?.setLayout(width,minOf(content.measuredHeight,maxOf(dp(96),availableHeight-dp(48))))
    }
}
