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
class VocalSeparator(modelFile: File, private val model: SeparationModel) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession = env.createSession(
        modelFile.absolutePath,
        OrtSession.SessionOptions().apply {
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            // Celulares big.LITTLE: usar todos os núcleos joga trabalho nos núcleos fracos e
            // deixa tudo mais lento. 4 threads ≈ núcleos de performance.
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
        },
    )
    private val inputName = session.inputNames.first()
    private val shape = longArrayOf(1, 4, model.dimF.toLong(), model.dimT.toLong())

    /**
     * @param onProgress recebe 0..1; devolver false cancela.
     */
    fun separate(pcm: File, frames: Long, encoder: AacEncoder, onProgress: (Float) -> Boolean) {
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

        processor.process(
            frames,
            source,
            onnxModel,
            { left, right, count -> encoder.write(left, right, count) },
            { done, total -> onProgress(done.toFloat() / total) },
        )
    }

    override fun close() {
        session.close()
    }
}
