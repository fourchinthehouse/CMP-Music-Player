package app.luma.player

/** Paused playback sleeps until a command arrives, without polling timers. */
class PlaybackGate {
    private val monitor=Object()
    fun awaitWhile(condition: () -> Boolean) { synchronized(monitor) { while(condition()) monitor.wait() } }
    fun wake() { synchronized(monitor) { monitor.notifyAll() } }
}
