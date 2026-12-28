package app.luma.player

object LyricsTest {
    @JvmStatic fun main(args: Array<String>) {
        AudioDspTest.main(args)
        DockTest.run()
        NotificationTest.run()
        SetupTest.run()
        PlayerSpacingTest.run()
        AudioQualityTest.run()
        ArtworkPaletteTest.run()
        XplodPresetTest.run()
        SoundEffectsTest.run()
        BadgeMotionTest.run()
        FadeEnvelopeTest.run()
        fun candidate(title: String="Test Song",artist: String="Test Artist",seconds: Int=180,synced: Boolean=true)=LyricsMatch(title,artist,seconds,LyricsResult(if(synced) "[00:01]Original test line" else "Original test line","Test"))
        val checks=linkedMapOf<String,()->Unit>(
            "search handles joined artist names and normalized live markers" to {
                check(LyricsLookup.requests(LyricsIdentity("Весна","Русский Размер"),268000).any { it.parameters["artist_name"]=="РусскийРазмер" })
                check("live" in LyricsNames.versions("ЛАЙВ"))
                check(LyricsLookup.requests(LyricsIdentity("Весна","Русский Размер"),268000).size<=6)
            },
            "search removes social and SEO tags while preserving song numbers" to {
                check(LyricsNames.cleanTitle("Весна [vk.comretro_remixes].mp3")=="Весна")
                check(LyricsNames.cleanTitle("Ты не бойся ночи (новая музыка 2026)")=="Ты не бойся ночи")
                check(LyricsNames.cleanTitle("Test Song - Official Video")=="Test Song")
                check(LyricsNames.cleanTitle("Test Song 320kbps")=="Test Song")
                check(LyricsNames.cleanTitle("505")=="505"); check(LyricsNames.cleanTitle("21 Guns")=="21 Guns")
            },
            "search recovers artist from file title and Unicode dash" to {
                check(LyricsNames.identity("01 - Artist — Test Song.mp3","Неизвестный исполнитель")==LyricsIdentity("Test Song","Artist"))
                check(LyricsNames.identity("Artist ft.Guest - Test Song","Artist & Guest").title=="Test Song")
            },
            "filename hints help missing tags without replacing reliable tags" to {
                check(LyricsNames.preferred("Test Song","unknown","Artist - Test Song.mp3").artist=="Artist")
                check(LyricsNames.preferred("Track 07","unknown","Artist - Test Song.flac").title=="Test Song")
                check(LyricsNames.preferred("Real Song","Real Artist","Other Artist - Other Song.mp3")==LyricsIdentity("Real Song","Real Artist"))
            },
            "artist separators do not split ordinary names" to {
                check(LyricsNames.artists("Artist ft.Guest & Another")==listOf("Artist","Guest","Another"))
                check(LyricsNames.artists("Xavier Feather")==listOf("Xavier Feather"))
            },
            "matching accepts spacing and Cyrillic transliteration" to {
                check(LyricsMatcher.best("TestSong","TestArtist",180000,listOf(candidate()))!=null)
                check(LyricsMatcher.best("Ночной","Test Artist",180000,listOf(candidate("Nochnoy")))!=null)
                check(LyricsMatcher.best("Новая песня","Исполнитель",180000,listOf(candidate("Novaya pesnya","Ispolnitel")))!=null)
            },
            "matching tolerates reordered collaborative credits" to {
                check(LyricsMatcher.best("Test Song","Lead feat. Guest",180000,listOf(candidate(artist="Guest, Lead")))!=null)
            },
            "song version is never stripped with visual noise" to {
                check("live" in LyricsNames.versions(LyricsNames.cleanTitle("Test Song (Official Live Video)")))
                check(LyricsMatcher.best("Test Song (Remix)","Test Artist",180000,listOf(candidate()))==null)
            },
            "different named remixes cannot pass a long common title" to {
                check(LyricsMatcher.best("A Very Long Shared Song Name (Alpha Remix)","Test Artist",180000,listOf(candidate("A Very Long Shared Song Name (Beta Remix)")))==null)
            },
            "duration ranking accepts a small exact recording trim" to {
                check(LyricsMatcher.best("Test Song","Test Artist",240000,listOf(candidate(seconds=250)))!=null)
                check(LyricsMatcher.best("Test Song","Test Artist",240000,listOf(candidate(seconds=280)))==null)
            },
            "fallback lookup reaches broad query and selects synced text" to {
                var calls=0
                val result=LyricsLookup.find(LyricsIdentity("Test Song","Test Artist"),180000) { request -> calls++; if(request.parameters.containsKey("q")) listOf(candidate()) else emptyList() }
                check(result?.document?.synced==true); check(calls in 2..6)
            },
            "wrong early results do not stop later correct results" to {
                val expected=candidate()
                val result=LyricsLookup.find(LyricsIdentity("Test Song","Test Artist"),180000) { request -> if(request.endpoint=="get") listOf(candidate(artist="Other Singer")) else listOf(expected) }
                check(result===expected.result)
            },
            "exact synced lookup stops after one request" to {
                var calls=0
                check(LyricsLookup.find(LyricsIdentity("Test Song","Test Artist"),180000) { calls++; listOf(candidate()) }?.document?.synced==true)
                check(calls==1)
            },
            "later timeout preserves an already matched plain text" to {
                var calls=0
                val plain=candidate(synced=false)
                val result=LyricsLookup.find(LyricsIdentity("Test Song","Test Artist"),180000) { calls++; if(calls==1) listOf(plain) else throw java.net.SocketTimeoutException() }
                check(result===plain.result)
            },
            "unknown artist requests are bounded and never duplicated" to {
                val requests=LyricsLookup.requests(LyricsIdentity("Новая песня",""),180000)
                check(requests.size<=6); check(requests.distinct().size==requests.size)
                check(requests.all { it.endpoint!="get" && it.parameters.values.none { value -> value.isBlank() } })
                check(requests.any { it.parameters["q"]=="novaya pesnya" })
            },
            "zero blur preserves samples without sharing storage" to {
                val image=intArrayOf(0xff112233.toInt(),0xffaabbcc.toInt())
                val result=ArtworkBlur.pixels(image,2,1,0)
                check(image.contentEquals(result)); result[0]=0; check(image[0]!=0)
            },
            "blur preserves solid colors even at small image boundaries" to {
                for(radius in listOf(1,14,24)) {
                    val image=IntArray(6) { 0xffc8a060.toInt() }
                    check(ArtworkBlur.pixels(image,2,3,radius).all { it==image[0] })
                }
            },
            "blur spreads light while preserving opaque alpha" to {
                val image=IntArray(81) { 0xff000000.toInt() }; image[40]=-1
                val result=ArtworkBlur.pixels(image,9,9,1)
                check(result.all { it ushr 24==255 }); check((result[40] and 255) in 1..254); check((result[39] and 255)>0)
                check((image[39] and 255)==0)
            },
            "blur validates malformed dimensions and radius" to {
                check(runCatching { ArtworkBlur.pixels(IntArray(4),3,2,1) }.isFailure)
                check(runCatching { ArtworkBlur.pixels(IntArray(4),2,2,25) }.isFailure)
            },
            "automatic matching prefers synced near-duration edition" to {
                val plain=candidate(synced=false); val synced=candidate(seconds=182)
                check(LyricsMatcher.best("Test Song","Test Artist",180000,listOf(plain,synced))===synced)
            },
            "matching rejects another artist and another song" to {
                check(LyricsMatcher.best("Test Song","Test Artist",180000,listOf(candidate(artist="Other Singer"),candidate(title="Different Name")))==null)
            },
            "matching rejects live remix and wrong duration" to {
                check(LyricsMatcher.best("Test Song","Test Artist",180000,listOf(candidate(title="Test Song Live"),candidate(title="Test Song Remix"),candidate(seconds=215)))==null)
            },
            "plain exact result beats unrelated timed lyrics" to {
                val plain=candidate(synced=false)
                check(LyricsMatcher.best("Test Song","Test Artist",180000,listOf(candidate(artist="Other Singer"),plain))===plain)
            },
            "matching tolerates punctuation accents and artist features" to {
                check(LyricsMatcher.best("Tést Song!","Test Artist feat. Guest",180000,listOf(candidate()))!=null)
            },
            "unknown artist demands exact title and tight duration" to {
                check(LyricsMatcher.best("Test Song","",180000,listOf(candidate(seconds=182)))!=null)
                check(LyricsMatcher.best("Test Song","",180000,listOf(candidate(seconds=184)))==null)
            },
            "fraction precision and no premature highlighting" to {
                val doc=Lrc.parse("[00:01.1]one\n[00:02.12]two\n[00:03.123]three")
                check(doc.cues.map { it.timeMs }==listOf(1100L,2120L,3123L))
                check(doc.indexAt(1099)==-1); check(doc.indexAt(1100)==0); check(doc.indexAt(9000)==2)
            },
            "repeated chorus tags and stable sorting" to {
                val doc=Lrc.parse("[00:12.00][00:02.00]chorus\n[00:05.00]verse")
                check(doc.cues.map { it.timeMs }==listOf(2000L,5000L,12000L))
                check(doc.cues[0].text==doc.cues[2].text)
            },
            "duplicate timestamps preserve translations" to {
                val doc=Lrc.parse("[00:01]first\n[00:01]перевод\n[00:01]first")
                check(doc.cues.single().text=="first\nперевод")
            },
            "positive LRC offset moves cues earlier" to {
                val doc=Lrc.parse("[offset:+500]\n[00:01.00]one\n[00:00.10]early")
                check(doc.cues.map { it.timeMs }==listOf(0L,500L))
                check(Lrc.parse("[offset:-500]\n[00:01]later").cues.single().timeMs==1500L)
            },
            "plain lyrics never acquire invented timestamps" to {
                val doc=Lrc.parse("[ar:Test]\r\nСтрока один\r\nСтрока два")
                check(!doc.synced); check(doc.plain=="Строка один\nСтрока два"); check(doc.indexAt(9000)==-1)
            },
            "BOM, empty gaps, enhanced tags and malformed seconds" to {
                val doc=Lrc.parse("\uFEFF[00:01]a\r[00:03]\r[00:99]invalid\r[00:04]<00:04.00>b <00:04.50>c")
                check(doc.cues.size==3); check(doc.cues[1].text.isEmpty()); check(doc.cues[2].text=="b c")
            },
            "bounded parser rejects oversized inputs" to {
                check(runCatching { Lrc.parse("a".repeat(524289)) }.isFailure)
                check(runCatching { Lrc.parse("\n".repeat(5001)) }.isFailure)
            },
            "repeated timestamps cannot inflate lyrics memory" to {
                check(runCatching { Lrc.parse("[00:01]".repeat(5001)+"chorus") }.isFailure)
                check(runCatching { Lrc.parse("[00:01]".repeat(600)+"a".repeat(1000)) }.isFailure)
            },
            "binary seeking works in both directions" to {
                val doc=Lrc.parse("[00:01]a\n[00:02]b\n[00:03]c")
                for((position,index) in listOf(3001L to 2,1500L to 0,2000L to 1,0L to -1)) check(doc.indexAt(position)==index)
            },
            "embedded ID3 USLT and truncated files" to {
                val text="[00:01]Embedded test"
                val payload=byteArrayOf(3,101,110,103,0)+text.toByteArray()
                val length=payload.size
                val frame="USLT".toByteArray()+byteArrayOf(0,0,0,length.toByte(),0,0)+payload
                val bytes="ID3".toByteArray()+byteArrayOf(3,0,0,0,0,0,frame.size.toByte())+frame
                check(EmbeddedLyrics.read(bytes.inputStream())==text)
                check(EmbeddedLyrics.read(bytes.copyOf(12).inputStream())==null)
                check(EmbeddedLyrics.read("not an audio tag".byteInputStream())==null)
            }
        )
        checks.forEach { (name,test) -> test(); println("PASS lyrics: $name") }
        println("PASS: ${checks.size} lyrics groups plus 40 inherited audio/motion groups")
    }
}
