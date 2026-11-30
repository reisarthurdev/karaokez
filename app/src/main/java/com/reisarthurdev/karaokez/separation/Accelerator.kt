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

    /**
     * CPU com as threads presas aos núcleos rápidos. O Android às vezes põe threads nos núcleos
     * fracos (ex.: Cortex-A510), e a mais lenta atrasa todas.
     */
    CPU_BIG_CORES,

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
        setSymbolicDimensionValue("batch_size", 1)
        val threads = CpuInfo.performanceCores()
        when (this@Accelerator) {
            CPU -> setIntraOpNumThreads(threads)
            CPU_BIG_CORES -> {
                val cores = CpuInfo.performanceCoreIds()?.take(threads)
                    ?: throw IllegalStateException("núcleos não identificados")
                setIntraOpNumThreads(cores.size)
                // Uma entrada por thread extra (a thread que chama roda a sua parte também);
                // o ONNX Runtime numera os processadores a partir de 1.
                addConfigEntry("session.intra_op_thread_affinities", cores.drop(1).joinToString(";") { "${it + 1}" })
            }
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

/** Como separar: em qual [Accelerator] e se com o modelo em fp16. */
data class SeparationPlan(val accelerator: Accelerator, val fp16: Boolean) {
    override fun toString() = "${if (fp16) "fp16" else "fp32"}/$accelerator"
}

/**
 * Descobre, uma vez por aparelho e modelo, a forma mais rápida de rodar a separação: testa cada
 * [Accelerator] com o modelo fp32 e (se houver) fp16, mede o tempo e confere se a saída bate com
 * a do fp32 na CPU (aceleradores e fp16 podem errar). O resultado fica salvo.
 */
class AcceleratorTuner(context: Context) {
    private val prefs = context.getSharedPreferences("accelerator", Context.MODE_PRIVATE)

    fun cached(model: SeparationModel): SeparationPlan? {
        val saved = prefs.getString(key(model), null) ?: return null
        val accelerator = Accelerator.entries.firstOrNull { it.name == saved.substringAfter(':') } ?: return null
        return SeparationPlan(accelerator, fp16 = saved.startsWith("FP16:"))
    }

    /** Mede todas as combinações (leva alguns segundos) e salva a mais rápida que acerta. */
    fun tune(fp32File: File, fp16File: File?, model: SeparationModel): SeparationPlan {
        val env = OrtEnvironment.getEnvironment()
        val input = sampleInput(model)
        val shape = longArrayOf(1, 4, model.dimF.toLong(), model.dimT.toLong())
        val candidates = buildList {
            Accelerator.entries.forEach { add(SeparationPlan(it, fp16 = false) to fp32File) }
            if (fp16File != null) Accelerator.entries.forEach { add(SeparationPlan(it, fp16 = true) to fp16File) }
        }

        var reference: FloatArray? = null
        var best = SeparationPlan(Accelerator.CPU, fp16 = false)
        var bestMs = Long.MAX_VALUE
        for ((plan, file) in candidates) {
            val (ms, output) = runCatching { benchmark(env, file, plan.accelerator, input, shape) }
                .onFailure { Log.i(TAG, "$plan indisponível: ${it.message}") }
                .getOrNull() ?: continue
            // A primeira candidata é fp32/CPU: vira a referência de precisão e o tempo base.
            if (reference == null) {
                if (plan.fp16 || plan.accelerator != Accelerator.CPU) continue
                reference = output
                bestMs = ms
                Log.i(TAG, "$plan: ${ms}ms (referência)")
                continue
            }
            val error = relativeError(output, reference)
            Log.i(TAG, "$plan: ${ms}ms, erro relativo=$error")
            // Só troca se acertar e for ao menos 10% mais rápido (evita escolher por ruído).
            if (error < MAX_RELATIVE_ERROR && ms < bestMs * 0.9) {
                best = plan
                bestMs = ms
            }
        }
        prefs.edit { putString(key(model), "${if (best.fp16) "FP16" else "FP32"}:${best.accelerator.name}") }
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
        const val TUNER_VERSION = 3
    }
}
