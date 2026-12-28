package app.luma.player

import kotlin.random.Random

/** A shuffled pass visits each remaining song once; back/forward preserves listening history. */
class ShuffleOrder(private val random: Random=Random.Default) {
    data class Checkpoint internal constructor(
        val current: Long?,val past: List<Long>,val future: List<Long>,val remaining: List<Long>
    )
    private var ids=emptyList<Long>()
    private val past=ArrayList<Long>()
    private val future=ArrayList<Long>()
    private val remaining=ArrayList<Long>()
    var current: Long?=null; private set
    fun update(songs: List<Long>) {
        val next=songs.distinct()
        if(ids==next) return
        ids=next; remaining.clear()
        val available=ids.toHashSet()
        past.removeAll { it !in available }; future.removeAll { it !in available }
    }
    fun select(id: Long?) { current=id; past.clear(); future.clear(); remaining.clear() }
    fun checkpoint()=Checkpoint(current,past.toList(),future.toList(),remaining.toList())
    fun restore(saved: Checkpoint) {
        val available=ids.toHashSet()
        current=saved.current?.takeIf { it in available }
        past.clear(); past.addAll(saved.past.filter { it in available })
        future.clear(); future.addAll(saved.future.filter { it in available })
        remaining.clear(); remaining.addAll(saved.remaining.filter { it in available })
    }
    private fun remember(list: ArrayList<Long>,id: Long?) {
        if(id!=null && id in ids) { list.add(id); if(list.size>200) list.removeAt(0) }
    }
    fun move(direction: Int): Long? {
        if(ids.isEmpty()) return null
        val from=current
        val target=if(direction<0) {
            if(past.isNotEmpty()) past.removeAt(past.lastIndex)
            else ids[PlaybackMath.nextIndex(ids.indexOf(from),-1,ids.size)!!]
        } else if(future.isNotEmpty()) future.removeAt(future.lastIndex)
        else {
            if(remaining.isEmpty()) remaining.addAll(ids.filter { it!=from }.shuffled(random))
            if(remaining.isEmpty()) ids.first() else remaining.removeAt(remaining.lastIndex)
        }
        if(target!=from) { if(direction<0) remember(future,from) else remember(past,from) }
        current=target
        return target
    }
}
