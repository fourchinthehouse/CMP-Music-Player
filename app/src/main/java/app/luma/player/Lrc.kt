package app.luma.player

data class LyricCue(val timeMs: Long,val text: String)
data class LyricsDocument(val cues: List<LyricCue>,val plain: String) {
    val synced get()=cues.isNotEmpty()
    fun indexAt(position: Long): Int {
        var low=0; var high=cues.size
        while(low<high) { val middle=(low+high)/2; if(cues[middle].timeMs<=position) low=middle+1 else high=middle }
        return low-1
    }
}

object Lrc {
    private val stamp=Regex("\\[(\\d{1,4}):(\\d{2})(?:[.:](\\d{1,3}))?]")
    private val word=Regex("<\\d{1,4}:\\d{2}(?:[.:]\\d{1,3})?>")
    private val metadata=Regex("\\[[a-zA-Z]+:.*]")
    fun parse(raw: String): LyricsDocument {
        require(raw.length<=524288) { "Слишком большой текст" }
        val lines=raw.removePrefix("\uFEFF").replace("\r\n","\n").replace('\r','\n').lines()
        require(lines.size<=5000) { "Слишком много строк" }
        val offset=Regex("\\[offset:([+-]?\\d+)]",RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.toLongOrNull()?.coerceIn(-600000,600000) ?: 0
        val cues=ArrayList<LyricCue>()
        var expandedLength=0
        for(line in lines) {
            val matches=stamp.findAll(line).take(5001).toList()
            if(matches.isEmpty()) continue
            require(matches.size<=5000) { "Слишком много меток времени" }
            val text=word.replace(line.substring(matches.last().range.last+1),"").trim().take(1000)
            for(match in matches) {
                val minutes=match.groupValues[1].toLong()
                val seconds=match.groupValues[2].toInt()
                if(seconds>59) continue
                require(cues.size<5000) { "Слишком много меток времени" }
                expandedLength+=text.length+1
                require(expandedLength<=524288) { "Слишком большой текст после разворачивания меток" }
                val fraction=match.groupValues[3].padEnd(3,'0').take(3).toIntOrNull() ?: 0
                cues.add(LyricCue((minutes*60000+seconds*1000+fraction-offset).coerceAtLeast(0),text))
            }
        }
        val merged=cues.groupBy { it.timeMs }.toSortedMap().map { (time,values) -> LyricCue(time,values.map { it.text }.distinct().filter { it.isNotEmpty() }.joinToString("\n")) }
        val plain=if(merged.isNotEmpty()) merged.joinToString("\n") { it.text } else lines.filterNot { it.trim().matches(metadata) }.joinToString("\n").trim()
        return LyricsDocument(merged,plain)
    }
}
