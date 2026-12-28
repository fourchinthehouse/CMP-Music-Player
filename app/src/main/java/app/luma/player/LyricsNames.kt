package app.luma.player

import java.text.Normalizer
import java.util.Locale

data class LyricsIdentity(val title: String,val artist: String)

object LyricsNames {
    private val brackets=Regex("\\([^)]*\\)|\\[[^]]*]")
    private val noise=Regex("(?i)(vk\\.(?:com|cc)|t\\.me|https?://|official|\\blyrics?\\b|music\\s+video|\\bvideo\\b|\\b(?:hd|hq)\\b|\\d{3}\\s*k(?:bps|bit|b/s)|new\\s+music|новая\\s+музыка|новинк[аи]|музыка\\s+20\\d{2})")
    fun normalized(value: String)=Normalizer.normalize(value,Normalizer.Form.NFKD).replace(Regex("\\p{M}+"),"")
        .lowercase(Locale.ROOT).replace('ё','е').replace(Regex("[^\\p{L}\\p{N}]+")," ").trim()
    private val unknownNames=setOf("","unknown","unknown artist","неизвестный исполнитель","неизвестно","various artists").map { normalized(it) }.toSet()
    fun unknown(value: String)=normalized(value) in unknownNames
    fun cleanTitle(value: String): String {
        var clean=value.replace('_',' ').trim().replace(Regex("(?i)\\.(mp3|flac|m4a|ogg|opus|wav|aac|wma)$"),"")
        clean=clean.replace(Regex("^\\d{1,3}[. )_-]*[.)_-]\\s*"),"")
        clean=brackets.replace(clean) { block ->
            when {
                noise.containsMatchIn(block.value) && versions(block.value).isEmpty() -> ""
                noise.containsMatchIn(block.value) -> noise.replace(block.value,"")
                block.value.matches(Regex("[\\[(](?:19|20)\\d{2}[])]")) -> ""
                else -> block.value
            }
        }
        clean=clean.replace(Regex("(?i)\\s*\\((?:feat|ft|featuring)\\b\\.?\\s*[^)]*\\)"),"")
            .replace(Regex("(?i)\\s+(?:feat|ft|featuring)\\b\\.?\\s*.*$"),"")
            .replace(Regex("(?i)\\s*[-–—(]?\\s*(?:\\d{4}\\s+)?remaster(?:ed)?(?:\\s+\\d{4})?\\)?\\s*$"),"")
            .replace(Regex("(?i)\\s*[-–—]\\s*(?:official(?:\\s+audio)?|music\\s+video|official\\s+video|lyric\\s+video|lyrics|audio|hd|hq)\\s*$"),"")
            .replace(Regex("\\s+")," ").trim(' ','-','–','—')
        clean=clean.replace(Regex("(?i)\\s+(?:[-–—]\\s*)?(?:новая\\s+музыка|новинка|new\\s+music|official\\s+(?:music\\s+)?video|lyrics)\\s*(?:20\\d{2})?\\s*$"),"")
            .replace(Regex("(?i)\\s+\\d{2,3}\\s*(?:kbps|kbit/s|кбит/с)\\s*$"),"").trim()
        return clean.ifBlank { value.trim() }
    }
    fun artists(value: String): List<String> = value.replace('(',' ').replace(')',' ').split(Regex("(?i)\\s+(?:(?:feat|ft|featuring)\\b\\.?\\s*|(?:and|x)\\s+)|\\s*[,;&]\\s*"))
        .map { it.trim().trim('(',')','[',']') }.filter { !unknown(it) }.distinctBy { normalized(it) }
    fun identity(rawTitle: String,rawArtist: String): LyricsIdentity {
        val title=rawTitle.replace('_',' ').replace(Regex("(?i)\\.(mp3|flac|m4a|ogg|opus|wav|aac|wma)$"),"").trim().replace(Regex("^\\d{1,3}[. )_-]*[.)_-]\\s*"),"")
        val split=title.split(Regex("\\s+[-–—]\\s+"),limit=2)
        val artist=rawArtist.takeUnless { unknown(it) }.orEmpty().trim()
        if(split.size==2 && (artist.isBlank() || normalized(split[0])==normalized(artist) || artists(split[0]).any { prefix -> artists(artist).any { normalized(it)==normalized(prefix) } })) {
            return LyricsIdentity(cleanTitle(split[1]),if(artist.isBlank()) split[0].trim() else artist)
        }
        return LyricsIdentity(cleanTitle(title),artist)
    }
    fun preferred(rawTitle: String,rawArtist: String,filename: String?): LyricsIdentity {
        val tags=identity(rawTitle,rawArtist)
        if(filename.isNullOrBlank()) return tags
        val file=identity(filename,"")
        val generic=normalized(tags.title).matches(Regex("(?:track|audio|music|song|трек|аудио) ?\\d+"))
        if(file.artist.isNotBlank() && (generic || (tags.artist.isBlank() && normalized(tags.title)==normalized(file.title)))) return file
        return tags
    }
    fun versions(value: String): Set<String> = normalized(value).split(' ').mapNotNull { word -> when(word) {
        "live","лайв","лаив" -> "live"
        "acoustic","акустика","акустическая" -> "acoustic"
        "remix","ремикс" -> "remix"
        "karaoke","караоке" -> "karaoke"
        "instrumental","инструментал","минус" -> "instrumental"
        "slowed","замедленная" -> "slowed"
        "sped","speed","ускоренная","ускоренный" -> "sped"
        "nightcore" -> "nightcore"
        "cover","кавер" -> "cover"
        else -> null
    } }.toSet()
    fun remixDetail(value: String): String? = brackets.findAll(value).firstOrNull { "remix" in versions(it.value) }
        ?.value?.let { normalized(it).replace(Regex("\\b(?:remix|ремикс)\\b"),"").trim() }?.takeIf { it.isNotBlank() }
    fun transliterate(value: String): String {
        val from="абвгдеёжзийклмнопрстуфхцчшщъыьэюяіїєґ"
        val to=listOf("a","b","v","g","d","e","e","zh","z","i","y","k","l","m","n","o","p","r","s","t","u","f","kh","ts","ch","sh","shch","","y","","e","yu","ya","i","yi","ye","g")
        return value.lowercase(Locale.ROOT).map { c -> val i=from.indexOf(c); if(i>=0) to[i] else c.toString() }.joinToString("")
    }
}
