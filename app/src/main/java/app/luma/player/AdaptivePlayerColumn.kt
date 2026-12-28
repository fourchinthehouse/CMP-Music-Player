package app.luma.player

import android.content.Context
import android.view.View
import android.view.Gravity
import android.widget.LinearLayout

/** Keep the artwork square; share its unused height across meaningful section boundaries. */
class AdaptivePlayerColumn(context: Context): LinearLayout(context) {
    var artwork: View?=null
    var controls: View?=null
    var visualizer: View?=null
    var onContentLayout: (()->Unit)?=null
    private var gaps=IntArray(5)
    init { orientation=VERTICAL; gravity=Gravity.CENTER_HORIZONTAL }
    override fun onMeasure(widthMeasureSpec: Int,heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec,heightMeasureSpec)
        val art=artwork
        if(art==null || art.visibility==GONE) { gaps=IntArray(5); return }
        val side=minOf(art.measuredWidth,art.measuredHeight,context.dp(440)).coerceAtLeast(0)
        val surplus=(art.measuredHeight-side).coerceAtLeast(0)
        val spectrum=visualizer
        val boost=if(spectrum!=null && spectrum.visibility!=GONE) PlayerSpacing.visualizerExtra(surplus,context.dp(40)) else 0
        if(boost>0 && spectrum!=null) spectrum.measure(MeasureSpec.makeMeasureSpec(spectrum.measuredWidth,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(spectrum.measuredHeight+boost,MeasureSpec.EXACTLY))
        gaps=PlayerSpacing.distribute(surplus-boost)
        if(gaps.any { it>0 }) art.measure(MeasureSpec.makeMeasureSpec(art.measuredWidth,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(side,MeasureSpec.EXACTLY))
    }
    override fun onLayout(changed: Boolean,l: Int,t: Int,r: Int,b: Int) {
        if(gaps.all { it==0 }) super.onLayout(changed,l,t,r,b)
        else {
            var y=paddingTop+gaps[0]
            for(i in 0 until childCount) {
                val child=getChildAt(i)
                if(child.visibility==GONE) continue
                if(child===controls) y+=gaps[2]
                if(child===visualizer) y+=gaps[3]
                val p=child.layoutParams as LayoutParams
                y+=p.topMargin
                val x=paddingLeft+p.leftMargin+(width-paddingLeft-paddingRight-p.leftMargin-p.rightMargin-child.measuredWidth)/2
                child.layout(x,y,x+child.measuredWidth,y+child.measuredHeight)
                y+=child.measuredHeight+p.bottomMargin
                if(child===artwork) y+=gaps[1]
            }
        }
        onContentLayout?.invoke()
    }
}
