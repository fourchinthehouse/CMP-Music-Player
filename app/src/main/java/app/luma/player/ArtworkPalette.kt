package app.luma.player

import kotlin.math.*

/** Deterministic colour extraction and contrast-safe dark tones, independent of Android APIs. */
object ArtworkPalette {
    data class Colors(val background: Int,val surface: Int,val text: Int,val muted: Int,val accent: Int)
    fun extract(pixels: IntArray,style: String): Colors? {
        val votes=DoubleArray(36); val red=DoubleArray(36); val green=DoubleArray(36); val blue=DoubleArray(36)
        var visible=0
        for(c in pixels) {
            if((c ushr 24)<128) continue
            visible++
            val hsl=toHsl(c)
            if(hsl[1]<.18 || hsl[2]<.08 || hsl[2]>.91) continue
            val bin=(hsl[0]/10).toInt().coerceIn(0,35)
            val weight=hsl[1]*hsl[1]*(1-abs(hsl[2]-.5))
            votes[bin]+=weight; red[bin]+=((c shr 16) and 255)*weight
            green[bin]+=((c shr 8) and 255)*weight; blue[bin]+=(c and 255)*weight
        }
        if(visible==0) return null
        val winner=votes.indices.maxByOrNull { votes[it] } ?: 0
        val colorful=votes[winner]>0
        val seed=if(colorful) rgb((red[winner]/votes[winner]).toInt(),(green[winner]/votes[winner]).toInt(),(blue[winner]/votes[winner]).toInt()) else rgb(128,128,128)
        val hue=toHsl(seed)[0]
        val saturation=if(colorful) toHsl(seed)[1].coerceIn(.35,.70) else 0.0
        val backgroundLight=when(style) { "retro" -> .075; "chrome" -> .065; else -> .06 }
        val surfaceLight=when(style) { "glass" -> .145; "chrome" -> .14; else -> .125 }
        return Colors(tone(hue,saturation*.45,backgroundLight),tone(hue,saturation*.40,surfaceLight),
            tone(hue,saturation*.12,.96),tone(hue,saturation*.18,.74),tone(hue,saturation,if(style=="retro") .75 else .80))
    }
    private fun rgb(r: Int,g: Int,b: Int)=0xff000000.toInt() or (r.coerceIn(0,255) shl 16) or (g.coerceIn(0,255) shl 8) or b.coerceIn(0,255)
    private fun toHsl(c: Int): DoubleArray {
        val r=((c shr 16) and 255)/255.0; val g=((c shr 8) and 255)/255.0; val b=(c and 255)/255.0
        val max=maxOf(r,g,b); val min=minOf(r,g,b); val delta=max-min; val light=(max+min)/2
        if(delta<1e-8) return doubleArrayOf(0.0,0.0,light)
        val hue=when(max) { r -> ((g-b)/delta)%6; g -> (b-r)/delta+2; else -> (r-g)/delta+4 }*60
        return doubleArrayOf((hue+360)%360,delta/(1-abs(2*light-1)),light)
    }
    private fun tone(h: Double,s: Double,l: Double): Int {
        val c=(1-abs(2*l-1))*s; val x=c*(1-abs((h/60)%2-1)); val m=l-c/2
        val (r,g,b)=when((h/60).toInt()) { 0 -> Triple(c,x,0.0); 1 -> Triple(x,c,0.0); 2 -> Triple(0.0,c,x); 3 -> Triple(0.0,x,c); 4 -> Triple(x,0.0,c); else -> Triple(c,0.0,x) }
        return rgb(((r+m)*255).roundToInt(),((g+m)*255).roundToInt(),((b+m)*255).roundToInt())
    }
    fun mix(a: Int,b: Int,fraction: Float): Int {
        val f=fraction.coerceIn(0f,1f)
        fun channel(shift: Int)=(((a ushr shift) and 255)*(1-f)+((b ushr shift) and 255)*f).roundToInt()
        return (channel(24) shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }
    fun contrast(a: Int,b: Int): Double {
        fun luminance(c: Int): Double {
            fun channel(shift: Int): Double { val v=((c ushr shift) and 255)/255.0; return if(v<=.04045) v/12.92 else ((v+.055)/1.055).pow(2.4) }
            return .2126*channel(16)+.7152*channel(8)+.0722*channel(0)
        }
        val x=luminance(a); val y=luminance(b)
        return (max(x,y)+.05)/(min(x,y)+.05)
    }
}
