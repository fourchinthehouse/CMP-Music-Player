package app.luma.player

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.os.CancellationSignal
import android.util.LruCache

data class Song(val id: Long, val uri: Uri, val title: String, val artist: String, val duration: Long, val size: Long, val albumId: Long=0, val modified: Long=0) {
    val estimatedBitrate: Int get() = if(duration > 0 && size>0) (size.toDouble()*8/duration).coerceAtMost(Int.MAX_VALUE.toDouble()).toInt() else 0
}
object Library {
    val audioPermission get()=if(Build.VERSION.SDK_INT>=33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    fun hasAccess(context: Context)=Build.VERSION.SDK_INT<23 || context.checkSelfPermission(audioPermission)==PackageManager.PERMISSION_GRANTED
    private val audioUri=MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    private const val AUDIO_SELECTION="duration > 0"
    private val controlCharacters=Regex("[\\p{Cntrl}]+")
    private val artworkCache=object: LruCache<String,Triple<Bitmap?,Int,String>>(4*1024*1024) {
        override fun sizeOf(key: String,value: Triple<Bitmap?,Int,String>)=maxOf(16384,value.first?.byteCount ?: 0)
    }
    fun scan(context: Context,signal: CancellationSignal?=null): List<Song> {
        val result = ArrayList<Song>()
        val p = arrayOf("_id","title","artist","duration","_size","album_id","date_modified")
        val cursor=context.contentResolver.query(audioUri,p,AUDIO_SELECTION,null,"title COLLATE NOCASE ASC, _id ASC",signal)
            ?: throw java.io.IOException("Хранилище музыки недоступно")
        cursor.use { c ->
            while(c.moveToNext()) {
                signal?.throwIfCanceled()
                val id = c.getLong(0)
                result.add(Song(id,ContentUris.withAppendedId(audioUri,id),
                    clean(c.getString(1),"Без названия"),clean(c.getString(2),"Неизвестный исполнитель"),c.getLong(3),c.getLong(4),c.getLong(5),c.getLong(6)))
            }
        }
        return result
    }
    fun count(context: Context,signal: CancellationSignal): Int =
        context.contentResolver.query(audioUri,arrayOf("_id"),AUDIO_SELECTION,null,null,signal)
            ?.use { signal.throwIfCanceled(); it.count }
            ?: throw java.io.IOException("Хранилище музыки недоступно")
    fun metadata(context: Context, song: Song): Triple<Bitmap?,Int,String> {
        val key="${song.uri}:${song.size}:${song.duration}:${song.albumId}:${song.modified}"
        artworkCache.get(key)?.let { return it }
        val r = MediaMetadataRetriever()
        var bitrate=0; var mime=""
        val embedded=try {
            r.setDataSource(context,song.uri)
            bitrate=runCatching { ((r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0)/1000).coerceIn(0,Int.MAX_VALUE.toLong()).toInt() }.getOrDefault(0)
            mime=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE).orEmpty()
            r.embeddedPicture?.takeIf { it.size<=12*1024*1024 }?.let { decodeCover(it) }
        } catch(_: Exception) { null } finally { runCatching { r.release() } }
        val cover=embedded ?: if(song.albumId>0) runCatching {
            val uri=ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"),song.albumId)
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val out=java.io.ByteArrayOutputStream(); val buffer=ByteArray(8192)
                while(true) { val n=stream.read(buffer); if(n<0) break; require(n>0 && out.size()+n<=12*1024*1024); out.write(buffer,0,n) }
                decodeCover(out.toByteArray())
            }
        }.getOrNull() else null
        if(mime !in setOf("audio/mpeg","audio/flac","audio/x-flac","audio/alac","audio/x-alac","audio/raw","audio/aac","audio/mp4a-latm","audio/opus","audio/vorbis")) {
            val extractor=MediaExtractor()
            try {
                extractor.setDataSource(context,song.uri,null)
                for(i in 0 until extractor.trackCount) {
                    val type=extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                    if(type.startsWith("audio/")) { mime=type; break }
                }
            } catch(_: Exception) { /* Unknown format remains unclassified if bitrate is unavailable. */ }
            finally { runCatching { extractor.release() } }
        }
        return Triple(cover,bitrate,mime).also { if(cover!=null || bitrate>0 || mime.isNotBlank()) artworkCache.put(key,it) }
    }
    private fun decodeCover(bytes: ByteArray): Bitmap? {
        val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
        if(bounds.outWidth<=0 || bounds.outHeight<=0) return null
        val options=BitmapFactory.Options().apply {
            inSampleSize=1
            while(maxOf(bounds.outWidth,bounds.outHeight)/inSampleSize>1024) inSampleSize*=2
        }
        return BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
    }
    private fun clean(raw: String?,fallback: String): String = raw?.replace(controlCharacters," ")?.trim()?.take(512)
        ?.takeIf { it.isNotBlank() && it!="<unknown>" } ?: fallback
}
