package app.luma.player

/** Linear-time separable box blur; no allocation or image filtering in the animation frame. */
object ArtworkBlur {
    fun pixels(input: IntArray,width: Int,height: Int,radius: Int): IntArray {
        require(width>0 && height>0 && width.toLong()*height==input.size.toLong() && radius in 0..24)
        var source=input.copyOf()
        if(radius==0) return source
        var target=IntArray(input.size)
        val divisor=radius*2+1
        repeat(3) {
            for(horizontal in listOf(true,false)) {
                val outer=if(horizontal) height else width
                val length=if(horizontal) width else height
                fun index(row: Int,column: Int)=if(horizontal) row*width+column else column*width+row
                for(row in 0 until outer) {
                    var a=0; var r=0; var g=0; var b=0
                    for(k in -radius..radius) {
                        val color=source[index(row,k.coerceIn(0,length-1))]
                        a+=color ushr 24; r+=(color ushr 16) and 255; g+=(color ushr 8) and 255; b+=color and 255
                    }
                    for(column in 0 until length) {
                        target[index(row,column)]=((a/divisor) shl 24) or ((r/divisor) shl 16) or ((g/divisor) shl 8) or (b/divisor)
                        val leave=source[index(row,(column-radius).coerceIn(0,length-1))]
                        val enter=source[index(row,(column+radius+1).coerceIn(0,length-1))]
                        a+=(enter ushr 24)-(leave ushr 24)
                        r+=((enter ushr 16) and 255)-((leave ushr 16) and 255)
                        g+=((enter ushr 8) and 255)-((leave ushr 8) and 255)
                        b+=(enter and 255)-(leave and 255)
                    }
                }
                val swap=source; source=target; target=swap
            }
        }
        return source
    }
}
