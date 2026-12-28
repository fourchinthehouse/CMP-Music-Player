package app.luma.player

import kotlin.math.abs

object LyricsMatcher {
    private fun similarity(a: String,b: String): Double {
        if(a==b || (a.isNotBlank() && a.replace(" ","")==b.replace(" ",""))) return 1.0
        if(a.isBlank() || b.isBlank()) return 0.0
        val x=a.split(' ').toSet(); val y=b.split(' ').toSet()
        val tokens=2.0*x.intersect(y).size/(x.size+y.size)
        val pairsA=a.windowed(2).toSet(); val pairsB=b.windowed(2).toSet()
        val pairs=if(pairsA.isEmpty() || pairsB.isEmpty()) 0.0 else 2.0*pairsA.intersect(pairsB).size/(pairsA.size+pairsB.size)
        return maxOf(tokens,pairs)
    }
    private fun compare(a: String,b: String): Double {
        val first=LyricsNames.normalized(a); val second=LyricsNames.normalized(b)
        return maxOf(similarity(first,second),similarity(LyricsNames.normalized(LyricsNames.transliterate(a)),LyricsNames.normalized(LyricsNames.transliterate(b))))
    }
    private fun artistScore(a: String,b: String): Double {
        var score=compare(a,b)
        val expected=LyricsNames.artists(a); val actual=LyricsNames.artists(b)
        for((i,x) in expected.withIndex()) for((j,y) in actual.withIndex()) {
            if(compare(x,y)>=.98) score=maxOf(score,if(i==0 && j==0) .99 else .94)
        }
        return score
    }
    fun score(track: String,performer: String,durationMs: Long,candidate: LyricsMatch): Double? {
        val expected=LyricsNames.cleanTitle(track); val found=LyricsNames.cleanTitle(candidate.title)
        val titleScore=compare(expected,found)
        val artistScore=if(performer.isBlank()) 1.0 else artistScore(performer,candidate.artist)
        val duration=durationMs/1000.0
        val difference=abs(candidate.duration-duration)
        val strict=maxOf(3.0,minOf(7.0,duration*.02))
        val tolerance=if(titleScore>=.98 && artistScore>=.98 && performer.isNotBlank()) maxOf(strict,minOf(12.0,duration*.05)) else strict
        if(titleScore<.82 || artistScore<.72 || difference>tolerance || LyricsNames.versions(expected)!=LyricsNames.versions(found)) return null
        if(performer.isBlank() && (titleScore<.95 || difference>2)) return null
        val remixA=LyricsNames.remixDetail(expected); val remixB=LyricsNames.remixDetail(found)
        if(remixA!=null && remixB!=null && compare(remixA,remixB)<.82) return null
        val timing=if(difference<=strict) (1-difference/strict)*15 else -(difference-strict)
        return titleScore*50+artistScore*25+timing+if(candidate.result.document.synced) 12 else 0
    }
    fun best(track: String,performer: String,durationMs: Long,choices: List<LyricsMatch>): LyricsMatch? =
        choices.mapNotNull { candidate -> score(track,performer,durationMs,candidate)?.let { candidate to it } }.maxByOrNull { it.second }?.first
}
