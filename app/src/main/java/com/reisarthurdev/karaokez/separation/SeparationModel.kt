package com.reisarthurdev.karaokez.separation

/**
 * Modelos MDX-Net do Ultimate Vocal Remover (UVR). Parâmetros tirados do model_data.json
 * oficial do UVR (hash do arquivo → n_fft, dim_f, dim_t).
 */
enum class SeparationModel(
    val label: String,
    val description: String,
    val fileName: String,
    val sizeBytes: Long,
    val nFft: Int,
    val dimF: Int,
    val dimT: Int = 256,
) {
    INST_HQ3(
        label = "Instrumental HQ",
        description = "Remove todas as vozes. Melhor qualidade.",
        fileName = "UVR-MDX-NET-Inst_HQ_3.onnx",
        sizeBytes = 66_759_214,
        nFft = 6144,
        dimF = 3072,
    ),
    KARAOKE(
        label = "Karaokê",
        description = "Remove só a voz principal e mantém os backing vocals.",
        fileName = "UVR_MDXNET_KARA_2.onnx",
        sizeBytes = 52_786_726,
        nFft = 5120,
        dimF = 2048,
    ),
    ;

    val url: String get() = "$BASE_URL/$fileName"

    companion object {
        private const val BASE_URL =
            "https://github.com/TRvlvr/model_repo/releases/download/all_public_uvr_models"
        val DEFAULT = INST_HQ3
    }
}
