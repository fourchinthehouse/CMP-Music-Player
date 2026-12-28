package app.luma.player

import java.io.InputStream

/** Bounded ID3v2.3/2.4 USLT reader; an embedded LRC is parsed by the same timeline parser. */
object EmbeddedLyrics {
    private fun sync(bytes: ByteArray,start: Int)= (0..3).fold(0) { value,i -> (value shl 7) or (bytes[start+i].toInt() and 127) }
    fun read(stream: InputStream): String? {
        val header=ByteArray(10); if(!fully(stream,header)) return null
        if(String(header,0,3,Charsets.ISO_8859_1)!="ID3" || header[3].toInt() !in 3..4) return null
        val size=sync(header,6); if(size !in 10..4194304 || header[5].toInt() and 0xc0!=0) return null
        val data=ByteArray(size); if(!fully(stream,data)) return null
        var cursor=0
        while(cursor+10<=size) {
            val id=String(data,cursor,4,Charsets.ISO_8859_1)
            val length=if(header[3].toInt()==4) sync(data,cursor+4) else (0..3).fold(0L) { v,i -> (v shl 8) or (data[cursor+4+i].toLong() and 255) }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            if(length<=0 || length>size-cursor-10) break
            if(id=="USLT" && data[cursor+9].toInt()==0 && length>4) {
                val start=cursor+10; val encoding=data[start].toInt(); val end=start+length
                val wide=encoding==1 || encoding==2
                var body=start+4
                while(body+(if(wide) 1 else 0)<end) {
                    if(data[body].toInt()==0 && (!wide || data[body+1].toInt()==0)) { body+=if(wide) 2 else 1; break }
                    body+=if(wide) 2 else 1
                }
                if(body<end) return String(data,body,end-body,when(encoding) { 0 -> Charsets.ISO_8859_1; 1 -> Charsets.UTF_16; 2 -> Charsets.UTF_16BE; else -> Charsets.UTF_8 }).trim('\u0000',' ','\n','\r')
            }
            cursor+=length+10
        }
        return null
    }
    private fun fully(stream: InputStream,bytes: ByteArray): Boolean {
        var offset=0
        while(offset<bytes.size) { val n=stream.read(bytes,offset,bytes.size-offset); if(n<=0) return false; offset+=n }
        return true
    }
}
