package app.luma.player

class DockNavigation {
    var selected=0; private set
    fun commit(index: Int): Boolean {
        if(index !in 0..1 || index==selected) return false
        selected=index; return true
    }
    fun visual(rtl: Boolean)=if(rtl) 1-selected else selected
    companion object {
        fun indexAt(x: Float,width: Int,rtl: Boolean): Int? {
            if(width<=0 || !x.isFinite() || x<0 || x>=width) return null
            val visual=if(x<width/2f) 0 else 1
            return if(rtl) 1-visual else visual
        }
    }
}
