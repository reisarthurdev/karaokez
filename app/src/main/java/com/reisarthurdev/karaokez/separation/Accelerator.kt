package com.reisarthurdev.karaokez.separation

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.providers.NNAPIFlags
import android.content.Context
import com.reisarthurdev.karaokez.BuildConfig
import android.util.Log
import androidx.core.content.edit
import java.io.File
import java.nio.FloatBuffer
import java.util.EnumSet
import kotlin.math.abs
import kotlin.random.Random

/** Onde o modelo roda. Qual é mais rápido varia muito de celular para celular. */
enum class Accelerator {
    /** CPU padrão do ONNX Runtime (kernels ARM otimizados). Funciona sempre. */
    CPU,

    /** XNNPACK: biblioteca de redes neurais do Google, muito otimizada para ARM. */
    XNNPACK,

    /** NNAPI: GPU/NPU do aparelho via Android, em fp16. Pode ser bem mais rápido, ou errado. */
    NNAPI,
    ;

    fun sessionOptions(): OrtSession.SessionOptions = OrtSession.SessionOptions().apply {
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        setInterOpNumThreads(1)
        setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
        // Lote fixo em 1: alguns aceleradores só aceitam formas estáticas.
        addFreeDimensionOverrideByName("batch_size", 1)
        val threads = CpuInfo.performanceCores()
        when (this@Accelerator) {
            CPU -> setIntraOpNumThreads(threads)
            XNNPACK -> {
                // Recomendação do ONNX Runtime: as threads ficam com o XNNPACK, não com a sessão.
                setIntraOpNumThreads(1)
                addConfigEntry("session.intra_op.allow_spinning", "0")
                addXnnpack(mapOf("intra_op_num_threads" to threads.toString()))
            }
            NNAPI -> {
                setIntraOpNumThreads(threads) // para as partes que o NNAPI não suportar
                addNnapi(EnumSet.of(NNAPIFlags.USE_FP16, NNAPIFlags.CPU_DISABLED))
            }
        }
    }
}

/**
 * Descobre, uma vez por aparelho e modelo, qual [Accelerator] separa mais rápido: roda o modelo
 * em cada um, mede o tempo e confere se a saída bate com a da CPU (aceleradores em fp16 podem
 * errar). O resultado fica salvo.
 */
class AcceleratorTuner(context: Context) {
    private val prefs = context.getSharedPreferences("accelerator", Context.MODE_PRIVATE)

    fun cached(model: SeparationModel): Accelerator? =
        prefs.getString(key(model), null)?.let { name -> Accelerator.entries.firstOrNull { it.name == name } }

    /** Mede todos os aceleradores (leva alguns segundos) e salva o mais rápido que acerta. */
    fun tune(modelFile: File, model: SeparationModel): Accelerator {
        val env = OrtEnvironment.getEnvironment()
        val input = sampleInput(model)
        val shape = longArrayOf(1, 4, model.dimF.toLong(), model.dimT.toLong())

        var reference: FloatArray? = null
        var best = Accelerator.CPU
        var bestMs = Long.MAX_VALUE
        for (accelerator in Accelerator.entries) {
            val result = runCatching { benchmark(env, modelFile, accelerator, input, shape) }
                .onFailure { Log.i(TAG, "$accelerator indisponível: ${it.message}") }
                .getOrNull() ?: continue
            val (ms, output) = result
            if (accelerator == Accelerator.CPU) reference = output
            val accurate = reference?.let { relativeError(output, it) < MAX_RELATIVE_ERROR } ?: false
            Log.i(TAG, "$accelerator: ${ms}ms, preciso=$accurate")
            if (!accurate) continue
            // A CPU é a base (vem primeiro); outro só ganha se for ao menos 10% mais rápido,
            // para não escolher por ruído de medição.
            if (accelerator == Accelerator.CPU || ms < bestMs * 0.9) {
                best = accelerator
                bestMs = ms
            }
        }
        prefs.edit { putString(key(model), best.name) }
        return best
    }

    /** Tempo da 2ª execução (a 1ª inclui compilação/aquecimento) e a saída do modelo. */
    private fun benchmark(
        env: OrtEnvironment,
        modelFile: File,
        accelerator: Accelerator,
        input: FloatArray,
        shape: LongArray,
    ): Pair<Long, FloatArray> {
        accelerator.sessionOptions().use { options ->
            env.createSession(modelFile.absolutePath, options).use { session ->
                val name = session.inputNames.first()
                fun run(): FloatArray = OnnxTensor.createTensor(env, FloatBuffer.wrap(input), shape).use { tensor ->
                    session.run(mapOf(name to tensor)).use { result ->
                        val buffer = (result[0] as OnnxTensor).floatBuffer
                        FloatArray(buffer.remaining()).also { buffer.get(it) }
                    }
                }
                run()
                val start = System.nanoTime()
                val output = run()
                return (System.nanoTime() - start) / 1_000_000 to output
            }
        }
    }

    /** Entrada com escala parecida com a de um espectrograma real (determinística). */
    private fun sampleInput(model: SeparationModel): FloatArray {
        val random = Random(42)
        return FloatArray(4 * model.dimF * model.dimT) { i ->
            val bin = (i / model.dimT) % model.dimF
            (random.nextFloat() * 2 - 1) * 8f / (1 + bin / 64f)
        }
    }

    private fun relativeError(a: FloatArray, b: FloatArray): Double {
        if (a.size != b.size) return Double.MAX_VALUE
        var diff = 0.0
        var norm = 0.0
        for (i in a.indices) {
            diff += abs(a[i] - b[i])
            norm += abs(b[i])
        }
        return if (norm == 0.0) diff else diff / norm
    }

    /** Mede de novo a cada versão do app (o ONNX Runtime pode ter mudado). */
    private fun key(model: SeparationModel) = "${model.name}_${BuildConfig.VERSION_CODE}_v$TUNER_VERSION"

    private companion object {
        const val TAG = "AcceleratorTuner"
        const val MAX_RELATIVE_ERROR = 0.02
        /** Incrementar quando a lógica de teste mudar, para refazer a medição. */
        const val TUNER_VERSION = 1
    }
}
