package app.luma.player

data class LyricsRequest(val endpoint: String,val parameters: Map<String,String>)

/** Bounded fallback queries. Every response is checked against the same recording identity. */
object LyricsLookup {
    fun requests(identity: LyricsIdentity,durationMs: Long): List<LyricsRequest> {
        val title=identity.title.take(240); val artist=identity.artist.take(240)
        if(title.isBlank()) return emptyList()
        val primary=LyricsNames.artists(artist).firstOrNull() ?: artist
        val requests=ArrayList<LyricsRequest>()
        if(artist.isNotBlank() && durationMs in 1000L..3600000L) requests+=LyricsRequest("get",mapOf("track_name" to title,"artist_name" to artist,"duration" to (durationMs/1000.0).toString()))
        requests+=LyricsRequest("search",mapOf("track_name" to title,"artist_name" to artist))
        if(primary!=artist) requests+=LyricsRequest("search",mapOf("track_name" to title,"artist_name" to primary))
        else if(primary.contains(' ')) requests+=LyricsRequest("search",mapOf("track_name" to title,"artist_name" to primary.replace(" ","")))
        if(primary.isNotBlank()) requests+=LyricsRequest("search",mapOf("q" to "$primary $title"))
        requests+=LyricsRequest("search",mapOf("track_name" to title))
        val latin=LyricsNames.transliterate("$primary $title").trim()
        if(LyricsNames.normalized(latin)!=LyricsNames.normalized("$primary $title")) requests+=LyricsRequest("search",mapOf("q" to latin))
        val folded=LyricsNames.normalized("$primary $title")
        if(!folded.equals("$primary $title".trim(),ignoreCase=true)) requests+=LyricsRequest("search",mapOf("q" to folded))
        return requests.map { it.copy(parameters=it.parameters.filterValues { value -> value.isNotBlank() }) }.distinct().take(6)
    }
    fun find(identity: LyricsIdentity,durationMs: Long,transport: (LyricsRequest)->List<LyricsMatch>): LyricsResult? {
        var best: LyricsMatch?=null
        var bestScore=Double.NEGATIVE_INFINITY
        val seen=HashSet<String>()
        for(request in requests(identity,durationMs)) {
            val records=try { transport(request) } catch(error: Exception) { if(best!=null) return best.result else throw error }
            for(candidate in records) {
                val key="${candidate.title}|${candidate.artist}|${candidate.duration}|${candidate.result.raw.hashCode()}"
                if(!seen.add(key)) continue
                val score=LyricsMatcher.score(identity.title,identity.artist,durationMs,candidate) ?: continue
                if(score>bestScore) { best=candidate; bestScore=score }
            }
            if(best?.result?.document?.synced==true && bestScore>=95) return best.result
        }
        return best?.result
    }
}
