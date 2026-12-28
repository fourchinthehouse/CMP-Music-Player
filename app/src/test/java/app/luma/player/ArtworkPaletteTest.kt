package app.luma.player

object ArtworkPaletteTest {
    fun run() {
        val styles=listOf("tonal","glass","retro","chrome")
        for(style in styles) {
            check(ArtworkPalette.extract(intArrayOf(),style)==null)
            check(ArtworkPalette.extract(intArrayOf(0x00ff0000),style)==null)
            val red=ArtworkPalette.extract(IntArray(324) { if(it<12) 0xffff0000.toInt() else if(it<250) -1 else 0xff000000.toInt() },style)!!
            check(((red.accent shr 16) and 255)>((red.accent shr 8) and 255)+20)
            for(gray in listOf(0xff000000.toInt(),-1,0xff808080.toInt())) {
                val palette=ArtworkPalette.extract(IntArray(324) { gray },style)!!
                check((palette.accent and 255)==((palette.accent shr 8) and 255))
                check((palette.accent and 255)==((palette.accent shr 16) and 255))
            }
            val random=java.util.Random(1)
            repeat(500) {
                val palette=ArtworkPalette.extract(intArrayOf(0xff000000.toInt() or random.nextInt(0x1000000)),style)!!
                for(bg in listOf(palette.background,palette.surface)) {
                    check(ArtworkPalette.contrast(palette.text,bg)>=4.5)
                    check(ArtworkPalette.contrast(palette.muted,bg)>=4.5)
                    check(ArtworkPalette.contrast(palette.accent,bg)>=4.5)
                }
            }
        }
        check(ArtworkPalette.mix(0xff000000.toInt(),-1,0f)==0xff000000.toInt())
        check(ArtworkPalette.mix(0xff000000.toInt(),-1,1f)==-1)
        check(ArtworkPalette.mix(0xff000000.toInt(),-1,.5f)==0xff808080.toInt())
        println("PASS palette: red extraction, monochrome and transparent covers, 2000 contrast cases across four styles, transition endpoints")
    }
}
