package com.reisarthurdev.karaokez.separation

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.reisarthurdev.karaokez.dsp.MdxNetProcessor
import java.io.File
import java.nio.FloatBuffer

/**
 * Remove a voz de um PCM (gerado pelo [AudioDecoder]) usando um modelo MDX-Net via ONNX Runtime.
 * Toda a matemática de STFT/blocos fica no [MdxNetProcessor] (Java puro, testado contra numpy).
 */
class VocalSeparator(
    modelFile: File,
    private val model: SeparationModel,
    accelerator: Accelerator,
) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val options = accelerator.sessionOptions()
    private val session: OrtSession = runCatching { env.createSession(modelFile.absolutePath, options) }
        // Se o acelerador escolhido falhar agora (driver, memória), cai para a CPU.
        .getOrElse { env.createSession(modelFile.absolutePath, Accelerator.CPU.sessionOptions()) }
    private val inputName = session.inputNames.first()
    private val shape = longArrayOf(1, 4, model.dimF.toLong(), model.dimT.toLong())

    /**
     * Escreve o instrumental em todos os [sinks] (ex.: encoder AAC e WAV "ao vivo"), em ordem.
     * @param onProgress recebe 0..1; devolver false cancela.
     */
    fun separate(pcm: File, frames: Long, sinks: List<PcmSink>, onProgress: (Float) -> Boolean) {
        val samples = AudioDecoder.map(pcm)
        val processor = MdxNetProcessor(model.nFft, model.dimF, model.dimT)

        val source = MdxNetProcessor.Source { start, left, right, count ->
            for (i in 0 until count) {
                val frame = start + i
                if (frame < 0 || frame >= frames) {
                    left[i] = 0f
                    right[i] = 0f
                } else {
                    val idx = (frame * 2).toInt()
                    left[i] = samples[idx]
                    right[i] = samples[idx + 1]
                }
            }
        }

        val onnxModel = MdxNetProcessor.Model { input, output ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(input), shape).use { tensor ->
                session.run(mapOf(inputName to tensor)).use { result ->
                    (result[0] as OnnxTensor).floatBuffer.get(output)
                }
            }
        }

        // O processador entrega os blocos em ordem; o contador diz de onde é cada amostra.
        var written = 0L
        val sink = MdxNetProcessor.Sink { left, right, count ->
            if (model.outputsVocals) {
                // Modelo de voz: instrumental = mistura - voz * compensação (conta do UVR).
                val c = model.compensate
                for (i in 0 until count) {
                    val idx = ((written + i) * 2).toInt()
                    left[i] = samples[idx] - left[i] * c
                    right[i] = samples[idx + 1] - right[i] * c
                }
            }
            sinks.forEach { it.write(left, right, count) }
            written += count
        }

        processor.process(frames, source, onnxModel, sink) { done, total -> onProgress(done.toFloat() / total) }
    }

    override fun close() {
        session.close()
        options.close()
    }
}
