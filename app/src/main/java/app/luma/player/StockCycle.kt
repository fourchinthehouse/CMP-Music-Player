package app.luma.player

/** Shuffle bags avoid repeats until all covers have been shown, including across bag boundaries. */
class StockCycle(private val size: Int,private val random: java.util.Random=java.util.Random()) {
    init { require(size>0) }
    private val bag=ArrayList<Int>()
    private var last=-1
    fun next(): Int {
        if(bag.isEmpty()) {
            bag.addAll(0 until size); java.util.Collections.shuffle(bag,random)
            if(size>1 && bag.last()==last) java.util.Collections.swap(bag,0,bag.lastIndex)
        }
        return bag.removeAt(bag.lastIndex).also { last=it }
    }
}
