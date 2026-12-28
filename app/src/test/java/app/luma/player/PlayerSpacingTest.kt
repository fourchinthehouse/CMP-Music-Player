package app.luma.player

object PlayerSpacingTest {
    fun run() {
        for(height in listOf(120,180,220,260,320,480)) for(content in listOf(210f,260f,340f,460f)) {
            val scale=PlayerLayout.fitScale(height,content)
            check(scale>0f && scale<=1f && content*scale<=height+.01f)
            if(content<=height) check(scale==1f)
        }
        check(PlayerLayout.fitScale(200,0f)==1f)
        // Landscape must fit both dimensions; height alone can crush transport targets.
        for(width in listOf(120,180,240,268,360,600)) for(height in listOf(120,200,320,600)) {
            val scale=PlayerLayout.fitScale(width,height,268f,300f)
            check(268f*scale<=width+.01f && 300f*scale<=height+.01f)
            if(width>=268 && height>=300) check(scale==1f)
        }
        for(extra in 0..2000) {
            val gaps=PlayerSpacing.distribute(extra)
            check(gaps.size==5 && gaps.all { it>=0 } && gaps.sum()==extra)
            check(gaps[0]<=gaps[1]+1 && gaps[4]<=gaps[3]+1)
            check(gaps[2]==0) // Never stretch the gap from timeline to transport.
            val boost=PlayerSpacing.visualizerExtra(extra,40)
            check(boost in 0..40 && boost<=extra)
            check(PlayerSpacing.distribute(extra-boost).sum()+boost==extra)
        }
        for(ratio in listOf(16,18,20)) for(fixed in listOf(244,300,360)) {
            val width=320; val pageHeight=360*ratio/9-138
            val stage=(pageHeight-fixed).coerceAtLeast(0)
            val square=minOf(width,stage)
            val boost=PlayerSpacing.visualizerExtra(stage-square,40)
            val gaps=PlayerSpacing.distribute(stage-square-boost)
            check(square+fixed+boost+gaps.sum()==pageHeight)
            check(square<=width && square<=stage)
        }
        check(PlayerSpacing.distribute(-10).all { it==0 })
        check(PlayerSpacing.distribute(Int.MAX_VALUE).sum()==Int.MAX_VALUE)
        println("PASS layout: exact spacing budget, 16:9/18:9/20:9, larger text, narrow height and integer bounds")
    }
}
