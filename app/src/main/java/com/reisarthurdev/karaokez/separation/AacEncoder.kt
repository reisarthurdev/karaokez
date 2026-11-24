package com.reisarthurdev.karaokez.separation

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteOrder

/**
 * Codifica PCM estéreo em AAC-LC (.m4a) em streaming. Guardar o instrumental em AAC 256 kbps
 * ocupa ~8 MB por música, contra ~40 MB em WAV.
 */
class AacEncoder(
    output: File,
    private val sampleRate: Int = AudioDecoder.SAMPLE_RATE,
    bitrate: Int = 256_000,
) : PcmSink, AutoCloseable {
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    private val muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val info = MediaCodec.BufferInfo()
    private var track = -1
    private var muxerStarted = false
    private var framesQueued = 0L
    private var finished = false

    init {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, CHANNELS).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
    }

    override fun write(left: FloatArray, right: FloatArray, count: Int) {
        var i = 0
        while (i < count) {
            val index = codec.dequeueInputBuffer(TIMEOUT_US)
            if (index < 0) {
                drain(endOfStream = false)
                continue
            }
            val buffer = codec.getInputBuffer(index)!!.order(ByteOrder.nativeOrder())
            buffer.clear()
            val frames = minOf(count - i, buffer.remaining() / BYTES_PER_FRAME)
            for (j in i until i + frames) {
                buffer.putShort(toPcm16(left[j]))
                buffer.putShort(toPcm16(right[j]))
            }
            codec.queueInputBuffer(index, 0, frames * BYTES_PER_FRAME, presentationTimeUs(), 0)
            framesQueued += frames
            i += frames
            drain(endOfStream = false)
        }
    }

    /** Fecha o stream e finaliza o arquivo .m4a. */
    fun finish() {
        if (finished) return
        while (true) {
            val index = codec.dequeueInputBuffer(TIMEOUT_US)
            if (index >= 0) {
                codec.queueInputBuffer(index, 0, 0, presentationTimeUs(), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                break
            }
            drain(endOfStream = false)
        }
        drain(endOfStream = true)
        finished = true
    }

    private fun drain(endOfStream: Boolean) {
        while (true) {
            val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) return
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    muxerStarted = true
                }
                index >= 0 -> {
                    val buffer = codec.getOutputBuffer(index)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0 && muxerStarted) {
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        muxer.writeSampleData(track, buffer, info)
                    }
                    codec.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    private fun presentationTimeUs() = framesQueued * 1_000_000L / sampleRate

    private fun toPcm16(sample: Float): Short = (sample.coerceIn(-1f, 1f) * 32767f).toInt().toShort()

    override fun close() {
        runCatching { codec.stop() }
        codec.release()
        if (muxerStarted) runCatching { muxer.stop() }
        muxer.release()
    }

    private companion object {
        const val CHANNELS = 2
        const val BYTES_PER_FRAME = 4
        const val TIMEOUT_US = 10_000L
    }
}
