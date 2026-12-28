package app.luma.player

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Normalize decoder and raw WAV output before DSP. Values are Android PCM encoding constants. */
object Pcm16 {
    fun bytesPerSample(encoding: Int): Int = when (encoding) {
        3 -> 1
        2 -> 2
        21 -> 3
        4, 22 -> 4
        else -> throw IllegalArgumentException("Неподдерживаемый PCM-формат: $encoding")
    }
    fun read(buffer: ByteBuffer, offset: Int, size: Int, encoding: Int, destination: ShortArray): Int {
        val bytes = bytesPerSample(encoding)
        require(offset >= 0 && size >= 0 && offset.toLong() + size <= buffer.limit())
        require(size % bytes == 0 && destination.size >= size / bytes)
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        var p = offset
        for (i in 0 until size / bytes) {
            destination[i] = when (encoding) {
                2 -> buffer.getShort(p)
                3 -> (((buffer.get(p).toInt() and 255) - 128) shl 8).toShort()
                21 -> ((buffer.get(p + 1).toInt() and 255) or (buffer.get(p + 2).toInt() shl 8)).toShort()
                22 -> (buffer.getInt(p) shr 16).toShort()
                else -> {
                    val f = buffer.getFloat(p)
                    if (f.isNaN()) 0 else (f.coerceIn(-1f, 32767f / 32768f) * 32768).toInt().toShort()
                }
            }
            p += bytes
        }
        return size / bytes
    }
}
