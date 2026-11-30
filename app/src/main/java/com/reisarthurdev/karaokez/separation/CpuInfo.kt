package com.reisarthurdev.karaokez.separation

import java.io.File

/** Descobre quantos núcleos "grandes" o celular tem (big.LITTLE). */
object CpuInfo {
    private const val MAX_THREADS = 6

    /**
     * Conta os núcleos cuja frequência máxima chega a 80% da maior do aparelho
     * (ex.: 1 prime + 3 big de 3,2/2,8 GHz contam; 4 little de 2,0 GHz não).
     * Se não der pra ler o sysfs, usa até 4.
     */
    fun performanceCores(): Int {
        val total = Runtime.getRuntime().availableProcessors()
        val ids = performanceCoreIds() ?: return total.coerceIn(1, 4)
        return ids.size.coerceIn(2, MAX_THREADS).coerceAtMost(total)
    }

    /**
     * Índices (a partir de 0) dos núcleos rápidos, do mais rápido para o mais lento.
     * Null se o sysfs não puder ser lido.
     */
    fun performanceCoreIds(): List<Int>? {
        val total = Runtime.getRuntime().availableProcessors()
        val freqs = (0 until total).map { cpu ->
            runCatching {
                File("/sys/devices/system/cpu/cpu$cpu/cpufreq/cpuinfo_max_freq").readText().trim().toLong()
            }.getOrNull() ?: return null
        }
        if (freqs.isEmpty()) return null
        val max = freqs.max()
        return freqs.indices.filter { freqs[it] >= max * 0.8 }.sortedByDescending { freqs[it] }
    }
}
