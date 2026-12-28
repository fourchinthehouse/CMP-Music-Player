package app.luma.player

object SetupTest {
    fun run() {
        check(SetupPolicy.needed(false,false,false))
        check(!SetupPolicy.needed(false,true,false))
        check(SetupPolicy.needed(false,true,true))
        for(existing in listOf(true,false)) for(unfinished in listOf(true,false)) check(!SetupPolicy.needed(true,existing,unfinished))
        check(SetupPolicy.step(-10)==0 && SetupPolicy.step(50)==4)
        println("PASS setup: clean install, upgrade, unfinished setup, completion and invalid saved step")
    }
}
