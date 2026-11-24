package com.reisarthurdev.karaokez.separation

/**
 * Modelos MDX-Net do Ultimate Vocal Remover (UVR). Parâmetros tirados do model_data.json
 * oficial do UVR (hash do arquivo → n_fft, dim_f, stem principal, compensação).
 *
 * @param outputsVocals true quando o modelo devolve a VOZ; aí o instrumental é
 *                      `mix - voz * compensate` (mesma conta que o UVR faz).
 * @param relativeCost tempo relativo por trecho, medido em CPU (HQ = 1.0).
 * @param fp16Asset versão fp16 embutida no APK (gerada no CI), se houver.
 */
enum class SeparationModel(
    val label: String,
    val description: String,
    val fileName: String,
    val sizeBytes: Long,
    val nFft: Int,
    val dimF: Int,
    val dimT: Int = 256,
    val outputsVocals: Boolean = false,
    val compensate: Float = 1f,
    val relativeCost: Float,
    val fp16Asset: String? = null,
) {
    FAST(
        label = "Rápido",
        description = "Remove as vozes ~3x mais rápido. Qualidade um pouco menor.",
        fileName = "UVR_MDXNET_1_9703.onnx",
        sizeBytes = 29_704_436,
        nFft = 6144,
        dimF = 2048,
        outputsVocals = true,
        compensate = 1.03f,
        relativeCost = 0.33f,
        fp16Asset = "models/UVR_MDXNET_1_9703.fp16.onnx",
    ),
    INST_HQ3(
        label = "Instrumental HQ",
        description = "Remove todas as vozes. Melhor qualidade, mais lento.",
        fileName = "UVR-MDX-NET-Inst_HQ_3.onnx",
        sizeBytes = 66_759_214,
        nFft = 6144,
        dimF = 3072,
        relativeCost = 1f,
    ),
    KARAOKE(
        label = "Karaokê",
        description = "Remove só a voz principal e mantém os backing vocals.",
        fileName = "UVR_MDXNET_KARA_2.onnx",
        sizeBytes = 52_786_726,
        nFft = 5120,
        dimF = 2048,
        relativeCost = 0.63f,
    ),
    ;

    val url: String get() = "$BASE_URL/$fileName"

    companion object {
        private const val BASE_URL =
            "https://github.com/TRvlvr/model_repo/releases/download/all_public_uvr_models"
        val DEFAULT = FAST
    }
}
