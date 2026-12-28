package app.luma.player

object DockTest {
    fun run() {
        val navigation=DockNavigation()
        check(!navigation.commit(0)); check(!navigation.commit(-1)); check(!navigation.commit(2)); check(navigation.selected==0)
        repeat(100) { check(navigation.commit(1)); check(!navigation.commit(1)); check(navigation.commit(0)) }
        check(navigation.visual(false)==0 && navigation.visual(true)==1)
        for(rtl in listOf(false,true)) {
            check(DockNavigation.indexAt(0f,640,rtl)==if(rtl) 1 else 0)
            check(DockNavigation.indexAt(319f,640,rtl)==if(rtl) 1 else 0)
            check(DockNavigation.indexAt(320f,640,rtl)==if(rtl) 0 else 1)
            check(DockNavigation.indexAt(639f,640,rtl)==if(rtl) 0 else 1)
        }
        for(x in listOf(-1f,640f,Float.NaN,Float.POSITIVE_INFINITY)) check(DockNavigation.indexAt(x,640,false)==null)
        check(DockNavigation.indexAt(0f,0,false)==null)
        println("PASS dock: repeat taps, invalid targets, rapid reversals, RTL, hit boundaries")
    }
}
