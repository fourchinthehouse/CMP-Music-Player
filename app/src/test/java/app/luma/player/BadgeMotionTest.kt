package app.luma.player

object BadgeMotionTest {
    fun run() {
        val motion=BadgeMotion()
        val all="XPLOD · DIRAC · CC"
        check(!motion.update(all,false,true)) // Restore saved state.
        repeat(10) {
            check(!motion.update(all,true,true)) // New song, metadata, pause, repeated refresh.
            check(!motion.update(all,false,true)) // Library or loss of focus.
            check(!motion.update(all,true,true)) // Return to player.
        }
        check(!motion.update("CC",false,true)) // Change inside the library's equalizer.
        check(!motion.update("CC",false,true))
        check(motion.update("CC",true,true))
        check(!motion.update("CC",true,true)) // Consume exactly once.
        check(!motion.update(all,false,true))
        check(!motion.update("CC",false,true)) // Toggle back before showing the player.
        check(!motion.update("CC",true,true))
        check(!motion.update("",false,true))
        check(motion.update("",true,true)) // Disabling is animated too.
        check(!motion.update("",true,true))
        check(!motion.update(all,false,true))
        check(!motion.update(all,true,false)) // Reduced motion consumes the change silently.
        check(!motion.update(all,true,true))
        check(!BadgeMotion().update(all,true,true)) // Recreation never replays the entrance.
        println("PASS badge motion: no replay on tracks/navigation/restore, real toggles once, cancellation and reduced motion")
    }
}
