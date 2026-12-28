package app.luma.player

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

data class LyricsResult(val raw: String,val source: String) {
    val document: LyricsDocument by lazy { Lrc.parse(raw) }
    val userSelected get()=source=="Импортированный текст" || source=="Выбранный текст"
}
data class LyricsMatch(val title: String,val artist: String,val duration: Int,val result: LyricsResult)

class LyricsRepository(private val context: Context) {
    private val requestLock=Any()
    private var activeConnection: HttpURLConnection?=null
    @Volatile private var cancellation=0
    fun requestToken()=cancellation
    fun cancel() {
        val previous=synchronized(requestLock) {
            cancellation++
            activeConnection.also { activeConnection=null }
        }
        previous?.disconnect()
    }
    private val directory=File(context.filesDir,"lyrics").apply { mkdirs() }
    fun key(song: Song)=MessageDigest.getInstance("SHA-256").digest("${song.uri}|${song.title}|${song.artist}|${song.duration}".toByteArray()).joinToString("") { "%02x".format(it) }
    fun cached(song: Song): LyricsResult? = synchronized(cacheLock) {
        runCatching {
            val file=File(directory,key(song)+".json"); require(file.length()<=2097152)
            val json=JSONObject(android.util.AtomicFile(file).openRead().use { readBounded(it,2097152) })
            validated(json.getString("raw"),json.getString("source"))
        }.getOrNull()
    }
    private fun validated(raw: String,source: String): LyricsResult? = runCatching {
        LyricsResult(raw,source).takeIf { it.document.plain.isNotBlank() }
    }.getOrNull()
    fun save(song: Song,result: LyricsResult)=synchronized(cacheLock) {
        result.document
        val file=android.util.AtomicFile(File(directory,key(song)+".json"))
        val stream=file.startWrite()
        try { stream.write(JSONObject().put("raw",result.raw).put("source",result.source).toString().toByteArray()); file.finishWrite(stream) }
        catch(e: Exception) { file.failWrite(stream); throw e }
    }
    fun remove(song: Song)=synchronized(cacheLock) { android.util.AtomicFile(File(directory,key(song)+".json")).delete() }
    fun saveAutomatic(song: Song,result: LyricsResult,token: Int): Unit=synchronized(cacheLock) {
        // Check inside the same lock as deletion and manual imports. A cancelled
        // response must not recreate lyrics after the user removed them.
        requireCurrent(token)
        if(cached(song)?.userSelected!=true) save(song,result)
    }
    fun local(song: Song): LyricsResult? = context.contentResolver.openInputStream(song.uri)?.use { EmbeddedLyrics.read(it) }
        ?.let { validated(it,"Встроенный текст") }
    fun namesFor(song: Song): LyricsIdentity {
        val prefs=context.getSharedPreferences("luma",0)
        val prefix="lyrics.alias.${key(song)}"
        val title=prefs.getString("$prefix.title",null)
        val artist=prefs.getString("$prefix.artist",null)
        if(!title.isNullOrBlank()) return LyricsIdentity(title,artist.orEmpty())
        val filename=runCatching {
            context.contentResolver.query(song.uri,arrayOf("_display_name"),null,null,null)?.use { cursor -> if(cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull()
        return LyricsNames.preferred(song.title,song.artist,filename)
    }
    fun saveAlias(song: Song,title: String,artist: String) {
        val prefix="lyrics.alias.${key(song)}"
        check(context.getSharedPreferences("luma",0).edit().putString("$prefix.title",title).putString("$prefix.artist",artist).commit()) { "Не удалось сохранить исправление названия" }
    }
    fun online(song: Song,token: Int): LyricsResult? {
        requireCurrent(token)
        val identity=namesFor(song)
        val deadline=System.nanoTime()+20000000000L
        return LyricsLookup.find(identity,song.duration) { query ->
            if(System.nanoTime()>=deadline) emptyList() else {
                val raw=request(query.endpoint,query.parameters,token,deadline)
                if(raw==null) emptyList() else if(query.endpoint=="get") listOfNotNull(match(JSONObject(raw))) else matches(raw)
            }
        }
    }
    fun search(title: String,artist: String,token: Int): List<LyricsMatch> {
        val deadline=System.nanoTime()+16000000000L
        val identity=LyricsNames.identity(title.take(240),artist.take(240))
        val structured=request("search",mapOf("track_name" to identity.title,"artist_name" to identity.artist),token,deadline)?.let { matches(it) }.orEmpty()
        if(structured.isNotEmpty()) return structured
        val raw=request("search",mapOf("q" to "${LyricsNames.artists(identity.artist).firstOrNull() ?: identity.artist} ${identity.title}".trim()),token,deadline)
        return raw?.let { matches(it) }.orEmpty()
    }
    private fun matches(raw: String): List<LyricsMatch> {
        val array=JSONArray(raw)
        return (0 until minOf(array.length(),30)).mapNotNull { array.optJSONObject(it)?.let(::match) }
    }
    private fun match(row: JSONObject)=result(row)?.let { LyricsMatch(row.optString("trackName"),row.optString("artistName"),row.optDouble("duration").toInt(),it) }
    private fun result(json: JSONObject): LyricsResult? {
        val synced=json.optString("syncedLyrics","").takeUnless { it=="null" }.orEmpty()
        val plain=json.optString("plainLyrics","").takeUnless { it=="null" }.orEmpty()
        if(json.optBoolean("instrumental")) return LyricsResult("Инструментальная композиция","LRCLIB")
        val timed=validated(synced,"LRCLIB")
        return timed?.takeIf { it.document.synced } ?: validated(plain,"LRCLIB") ?: timed
    }
    private fun requireCurrent(token: Int) {
        if(token!=cancellation) throw java.io.InterruptedIOException("Поиск отменён")
    }
    private fun request(endpoint: String,parameters: Map<String,String>,token: Int,deadline: Long): String? {
        requireCurrent(token)
        val remaining=((deadline-System.nanoTime())/1000000).coerceAtMost(6000).toInt()
        if(remaining<=0) throw java.net.SocketTimeoutException("Истекло время поиска")
        val query=parameters.filterValues { it.isNotBlank() }.entries.joinToString("&") { URLEncoder.encode(it.key,"UTF-8")+"="+URLEncoder.encode(it.value,"UTF-8") }
        val connection=URL("https://lrclib.net/api/$endpoint?$query").openConnection() as HttpURLConnection
        val registered=synchronized(requestLock) {
            if(token!=cancellation) false else { activeConnection=connection; true }
        }
        if(!registered) {
            connection.disconnect()
            throw java.io.InterruptedIOException("Поиск отменён")
        }
        try {
            connection.connectTimeout=remaining; connection.readTimeout=remaining
            connection.instanceFollowRedirects=false
            connection.setRequestProperty("User-Agent","CMP (Android lyrics)")
            connection.setRequestProperty("Accept","application/json")
            val status=connection.responseCode
            when(status) { 404 -> return null; 429 -> error("Сервис просит подождать. Повторите поиск позже.") }
            require(status in 200..299) { "Сервис текста недоступен ($status)" }
            val body=connection.inputStream.use { readBounded(it,2097152) {
                requireCurrent(token)
                if(System.nanoTime()>=deadline) throw java.net.SocketTimeoutException("Истекло время поиска")
            } }
            return body
        } finally {
            synchronized(requestLock) { if(activeConnection===connection) activeConnection=null }
            connection.disconnect()
        }
    }
    companion object {
        private val cacheLock=Any()
        fun readBounded(stream: InputStream,limit: Int=524288,checkRead: ()->Unit={}): String {
            val output=java.io.ByteArrayOutputStream(); val buffer=ByteArray(8192)
            while(true) {
                checkRead()
                val count=stream.read(buffer)
                if(count<0) break
                if(count==0) throw java.io.IOException("Файл не читается")
                require(output.size()+count<=limit) { "Файл слишком большой" }
                output.write(buffer,0,count)
            }
            val bytes=output.toByteArray()
            val encoding=when {
                bytes.size>=2 && bytes[0]==0xff.toByte() && bytes[1]==0xfe.toByte() -> Charsets.UTF_16
                bytes.size>=2 && bytes[0]==0xfe.toByte() && bytes[1]==0xff.toByte() -> Charsets.UTF_16
                else -> Charsets.UTF_8
            }
            return encoding.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        }
    }
}
