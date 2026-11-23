package com.reisarthurdev.karaokez.separation

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.channels.FileChannel

/**
 * Converte o áudio baixado (m4a/webm) em PCM float32 estéreo intercalado a 44.1 kHz,
 * que é o formato que os modelos MDX-Net esperam. O PCM vai pra disco (e não pra memória)
 * porque 4 minutos de áudio em float já dão ~85 MB.
 */
object AudioDecoder {
    const val SAMPLE_RATE = 44_100

    /** @return número de quadros (amostras por canal) escritos em [output]. */
    suspend fun decode(input: File, output: File, onProgress: suspend (Float) -> Unit): Long =
        withContext(Dispatchers.IO) {
            val native = File(output.path + ".native")
            val (rate, frames) = decodeNative(input, native, onProgress)
            if (rate == SAMPLE_RATE) {
                output.delete()
                if (!native.renameTo(output)) throw IOException("Falha ao mover o PCM decodificado")
                frames
            } else {
                try {
                    resampleLinear(native, frames, rate, output)
                } finally {
                    native.delete()
                }
            }
        }

    /** Abre um arquivo PCM gerado por [decode] como FloatBuffer somente leitura. */
    fun map(pcm: File): FloatBuffer =
        RandomAccessFile(pcm, "r").use { raf ->
            raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length())
                .order(ByteOrder.LITTLE_ENDIAN)
                .asFloatBuffer()
        }

    private suspend fun decodeNative(input: File, output: File, onProgress: suspend (Float) -> Unit): Pair<Int, Long> {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(input.absolutePath)
            val trackIndex = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("O arquivo baixado não tem trilha de áudio")
            extractor.selectTrack(trackIndex)
            val format = extractor.getTrackFormat(trackIndex)
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L

            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var encoding = AudioFormat.ENCODING_PCM_16BIT

            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var frames = 0L
            PcmWriter(output).use { writer ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (!inputDone) {
                        val inIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                        if (inIndex >= 0) {
                            val buffer = decoder.getInputBuffer(inIndex)!!
                            val size = extractor.readSampleData(buffer, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIndex = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                    if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val out = decoder.outputFormat
                        sampleRate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (out.containsKey(MediaFormat.KEY_PCM_ENCODING)) encoding = out.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    } else if (outIndex >= 0) {
                        val buffer = decoder.getOutputBuffer(outIndex)!!
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        frames += writer.writeStereo(buffer.order(ByteOrder.nativeOrder()), channels, encoding)
                        decoder.releaseOutputBuffer(outIndex, false)
                        if (durationUs > 0) onProgress((info.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f))
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
            if (frames == 0L) throw IOException("Não foi possível decodificar o áudio")
            return sampleRate to frames
        } finally {
            runCatching { codec?.stop() }
            codec?.release()
            extractor.release()
        }
    }

    /** Reamostragem linear (só usada quando o YouTube não entrega áudio em 44.1 kHz). */
    private suspend fun resampleLinear(native: File, frames: Long, fromRate: Int, output: File): Long {
        val src = map(native)
        val outFrames = frames * SAMPLE_RATE / fromRate
        val step = fromRate.toDouble() / SAMPLE_RATE
        PcmWriter(output).use { writer ->
            for (i in 0 until outFrames) {
                if (i % 65_536 == 0L) currentCoroutineContext().ensureActive()
                val pos = i * step
                val i0 = pos.toLong().coerceAtMost(frames - 1)
                val i1 = (i0 + 1).coerceAtMost(frames - 1)
                val frac = (pos - i0).toFloat()
                val l = src[(i0 * 2).toInt()] * (1 - frac) + src[(i1 * 2).toInt()] * frac
                val r = src[(i0 * 2 + 1).toInt()] * (1 - frac) + src[(i1 * 2 + 1).toInt()] * frac
                writer.write(l, r)
            }
        }
        return outFrames
    }

    private const val TIMEOUT_US = 10_000L
}

/** Escreve quadros estéreo float32 little-endian em disco com buffer. */
class PcmWriter(file: File) : AutoCloseable {
    private val channel = RandomAccessFile(file, "rw").apply { setLength(0) }.channel
    private val buffer = ByteBuffer.allocateDirect(1 shl 16).order(ByteOrder.LITTLE_ENDIAN)

    fun write(left: Float, right: Float) {
        if (buffer.remaining() < 8) flush()
        buffer.putFloat(left)
        buffer.putFloat(right)
    }

    /** Converte um buffer de saída do decoder (qualquer nº de canais) em estéreo. */
    fun writeStereo(pcm: ByteBuffer, channels: Int, encoding: Int): Int {
        var frames = 0
        if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
            while (pcm.remaining() >= channels * 4) {
                val l = pcm.float
                val r = if (channels > 1) pcm.float else l
                repeat(channels - 2) { pcm.float }
                write(l, r)
                frames++
            }
        } else {
            while (pcm.remaining() >= channels * 2) {
                val l = pcm.short / 32768f
                val r = if (channels > 1) pcm.short / 32768f else l
                repeat(channels - 2) { pcm.short }
                write(l, r)
                frames++
            }
        }
        return frames
    }

    private fun flush() {
        buffer.flip()
        while (buffer.hasRemaining()) channel.write(buffer)
        buffer.clear()
    }

    override fun close() {
        flush()
        channel.close()
    }
}
