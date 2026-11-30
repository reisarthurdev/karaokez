package com.reisarthurdev.karaokez.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.reisarthurdev.karaokez.data.TrackRepository
import com.reisarthurdev.karaokez.data.youtube.SongResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first

data class ProcessingProgress(val stage: Stage, val progress: Float) {
    val description: String get() = KaraokeWorker.describe(stage, progress)
}

/** Agenda o processamento das músicas (o worker garante uma por vez). */
class ProcessingScheduler(context: Context, private val tracks: TrackRepository) {
    private val workManager = WorkManager.getInstance(context)

    suspend fun enqueue(song: SongResult) {
        tracks.startProcessing(song)
        val request = OneTimeWorkRequestBuilder<KaraokeWorker>()
            .setInputData(workDataOf(KaraokeWorker.KEY_VIDEO_ID to song.videoId, KaraokeWorker.KEY_TITLE to song.title))
            .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED))
            .addTag(TAG)
            .addTag(videoTag(song.videoId))
            .build()
        // Um trabalho por música; a fila de verdade é o Mutex dentro do worker.
        workManager.enqueueUniqueWork(videoTag(song.videoId), ExistingWorkPolicy.REPLACE, request)
    }

    /**
     * Retoma músicas que ficaram "processando" sem trabalho ativo (o Android parou o app em
     * segundo plano, o celular reiniciou...). Chamado ao abrir o app.
     */
    suspend fun resumeInterrupted() {
        val active = workManager.getWorkInfosByTagFlow(TAG).first()
            .filter { !it.state.isFinished }
            .flatMap { it.tags }
            .toSet()
        tracks.processing()
            .filter { videoTag(it.videoId) !in active }
            .forEach { enqueue(SongResult(it.videoId, it.title, it.artist, it.durationMs / 1000, it.thumbnailUrl)) }
    }

    fun cancel(videoId: String) {
        workManager.cancelAllWorkByTag(videoTag(videoId))
    }

    /** Progresso das músicas em processamento, por videoId. */
    fun observeProgress(): Flow<Map<String, ProcessingProgress>> =
        workManager.getWorkInfosByTagFlow(TAG).map { infos ->
            infos.filter { !it.state.isFinished }.mapNotNull { info ->
                val videoId = info.tags.firstOrNull { it.startsWith(VIDEO_TAG_PREFIX) }?.removePrefix(VIDEO_TAG_PREFIX)
                    ?: return@mapNotNull null
                val stage = info.progress.getString(KaraokeWorker.KEY_STAGE)
                    ?.let { name -> Stage.entries.firstOrNull { it.name == name } }
                    ?.takeIf { info.state == WorkInfo.State.RUNNING } ?: Stage.QUEUED
                videoId to ProcessingProgress(
                    stage = stage,
                    progress = info.progress.getFloat(KaraokeWorker.KEY_PROGRESS, 0f),
                )
            }.toMap()
        }

    private fun videoTag(videoId: String) = VIDEO_TAG_PREFIX + videoId

    private companion object {
        const val TAG = "karaoke"
        const val VIDEO_TAG_PREFIX = "video:"
    }
}
