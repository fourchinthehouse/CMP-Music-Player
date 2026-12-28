package app.luma.player

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView

/** A checkable material card, with no change in geometry when toggled. */
class EffectToggle(context: Context,name: String,description: String,private val theme: PlayerTheme): LinearLayout(context) {
    private val shape=GradientDrawable()
    private val title=TextView(context)
    private val mark=TextView(context)
    private var animator: ValueAnimator?=null
    private var fraction=0f
    private var checked=false
    init {
        orientation=HORIZONTAL; gravity=Gravity.CENTER_VERTICAL
        isClickable=true; isFocusable=true; minimumHeight=context.dp(64)
        setPadding(context.dp(14),context.dp(12),context.dp(14),context.dp(12))
        shape.cornerRadius=context.dp(if(theme.style=="retro") 8 else 16).toFloat()
        background=RippleDrawable(ColorStateList.valueOf((theme.accent and 0xffffff) or 0x33000000),shape,null)
        val copy=LinearLayout(context).apply { orientation=VERTICAL; importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
        title.text=name; title.textSize=15f; title.setTextColor(theme.text)
        title.typeface=android.graphics.Typeface.create(if(theme.style=="retro") "monospace" else "sans-serif-medium",android.graphics.Typeface.NORMAL)
        copy.addView(title,LayoutParams(-1,-2))
        copy.addView(TextView(context).apply { text=description; textSize=12f; setTextColor(theme.muted); setPadding(0,context.dp(4),0,0) },LayoutParams(-1,-2))
        addView(copy,LayoutParams(0,-2,1f))
        mark.text="✓"; mark.textSize=18f; mark.gravity=Gravity.CENTER; mark.setTextColor(theme.accent); mark.importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(mark,LayoutParams(context.dp(28),context.dp(28)))
        contentDescription="$name. $description"; render()
    }
    fun select(value: Boolean,animate: Boolean) {
        if(checked==value && animator==null) { render(); return }
        checked=value; isSelected=value; animator?.cancel(); animator=null
        val target=if(value) 1f else 0f
        if(!animate || !isAttachedToWindow || !PlayerMotion.allowed(context)) { fraction=target; render(); return }
        animator=ValueAnimator.ofFloat(fraction,target).apply {
            duration=220; interpolator=PlayerMotion.ease
            addUpdateListener { fraction=it.animatedValue as Float; render() }; start()
        }
    }
    private fun render() {
        shape.setColor(ArtworkPalette.mix((theme.accent and 0xffffff) or 0x0c000000,(theme.accent and 0xffffff) or 0x30000000,fraction))
        shape.setStroke(context.dp(1),ArtworkPalette.mix((theme.muted and 0xffffff) or 0x55000000,theme.accent,fraction))
        title.setTextColor(ArtworkPalette.mix(theme.text,theme.accent,fraction))
        mark.alpha=fraction; mark.scaleX=.75f+.25f*fraction; mark.scaleY=mark.scaleX
    }
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info); info.className="android.widget.ToggleButton"; info.isCheckable=true; info.isChecked=checked
    }
    override fun onDetachedFromWindow() { animator?.cancel(); animator=null; fraction=if(checked) 1f else 0f; render(); super.onDetachedFromWindow() }
}
