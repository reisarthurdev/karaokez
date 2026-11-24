package com.reisarthurdev.karaokez.separation

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap

/** Destino de PCM estéreo da separação (o encoder AAC e o WAV "ao vivo"). */
fun interface PcmSink {
    fun write(left: FloatArray, right: FloatArray, count: Int)
}

/**
 * Instrumental "ao vivo": enquanto a separação roda, o resultado também é gravado num WAV que
 * vai crescendo. O player toca esse arquivo (ver GrowingFileDataSource) e, quando o .m4a final
 * fica pronto, troca para ele na mesma posição.
 */
class LiveSeparation(context: Context) {
    private val workRoot = File(context.cacheDir, "work")
    private val active = ConcurrentHashMap.newKeySet<String>()

    fun file(videoId: String): File = File(File(workRoot, videoId), "live.wav")

    /** true enquanto o worker ainda escreve no WAV dessa faixa. */
    fun isActive(videoId: String): Boolean = videoId in active

    /** Abre o WAV com o cabeçalho já no tamanho final ([frames] é conhecido antes de separar). */
    fun open(videoId: String, frames: Long): LiveWavWriter =
        LiveWavWriter(file(videoId), frames).also { active += videoId }

    fun finish(videoId: String) {
        active -= videoId
    }
}

/**
 * WAV PCM 16 bits estéreo 44.1 kHz. O cabeçalho declara o tamanho final, então o player sabe a
 * duração desde o começo; cada bloco é gravado e liberado logo (o player lê enquanto cresce).
 */
class LiveWavWriter(file: File, frames: Long) : PcmSink, AutoCloseable {
    private val raf = RandomAccessFile(file.apply { parentFile?.mkdirs(); delete() }, "rw")
    private var buffer = ByteBuffer.allocate(0)

    init {
        val dataSize = frames * BYTES_PER_FRAME
        val header = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt((36 + dataSize).toInt())
            put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1) // PCM
            putShort(2); putInt(AudioDecoder.SAMPLE_RATE); putInt(AudioDecoder.SAMPLE_RATE * BYTES_PER_FRAME)
            putShort(BYTES_PER_FRAME.toShort()); putShort(16)
            put("data".toByteArray()); putInt(dataSize.toInt())
        }
        raf.write(header.array())
    }

    override fun write(left: FloatArray, right: FloatArray, count: Int) {
        val bytes = count * BYTES_PER_FRAME
        if (buffer.capacity() < bytes) buffer = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.clear()
        for (i in 0 until count) {
            buffer.putShort(toPcm16(left[i]))
            buffer.putShort(toPcm16(right[i]))
        }
        raf.write(buffer.array(), 0, bytes) // RandomAccessFile não tem buffer: já fica visível ao leitor
    }

    override fun close() = raf.close()

    private fun toPcm16(sample: Float): Short = (sample.coerceIn(-1f, 1f) * 32767f).toInt().toShort()

    private companion object {
        const val HEADER_SIZE = 44
        const val BYTES_PER_FRAME = 4
    }
}
