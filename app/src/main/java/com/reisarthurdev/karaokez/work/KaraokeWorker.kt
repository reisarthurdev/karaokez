package com.reisarthurdev.karaokez.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.reisarthurdev.karaokez.KaraokezApp
import com.reisarthurdev.karaokez.MainActivity
import com.reisarthurdev.karaokez.R
import com.reisarthurdev.karaokez.data.db.TrackEntity
import com.reisarthurdev.karaokez.data.youtube.HttpStatusException
import com.reisarthurdev.karaokez.ytapi.BackendException
import com.reisarthurdev.karaokez.dsp.MdxNetProcessor
import com.reisarthurdev.karaokez.separation.AacEncoder
import com.reisarthurdev.karaokez.separation.AudioDecoder
import com.reisarthurdev.karaokez.separation.VocalSeparator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.UnknownHostException
import kotlin.coroutines.cancellation.CancellationException

/** Etapas do processamento, na ordem. O peso define quanto de cada etapa conta na barra geral. */
enum class Stage(val label: String, val weight: Float) {
    QUEUED("Na fila", 0f),
    DOWNLOADING("Baixando áudio", 0.10f),
    MODEL("Baixando modelo de IA (só na 1ª vez)", 0.10f),
    DECODING("Preparando áudio", 0.05f),
    SEPARATING("Separando a voz", 0.75f),
}

/**
 * Pipeline completo de uma música: download do YouTube → (modelo) → decodificação →
 * separação da voz → AAC; a letra é buscada em paralelo. Roda como foreground service
 * para o Android não matar no meio.
 */
class KaraokeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val container = (context.applicationContext as KaraokezApp).container
    private val videoId = inputData.getString(KEY_VIDEO_ID)!!
    private val notificationId = videoId.hashCode()

    override suspend fun doWork(): Result {
        val track = container.tracks.get(videoId) ?: return Result.failure()
        val workDir = File(applicationContext.cacheDir, "work/$videoId").apply { mkdirs() }

        return try {
            runCatching { setForeground(foregroundInfo(track.title, Stage.QUEUED, 0f)) }
            setProgress(workDataOf(KEY_STAGE to Stage.QUEUED.name, KEY_PROGRESS to 0f))
            // Uma música por vez: separar duas em paralelo só deixa as duas lentas.
            container.processingLock.withLock {
                container.tracks.markProcessing(videoId)
                process(track, workDir)
            }
            Result.success()
        } catch (e: CancellationException) {
            // Parada pelo sistema (será reagendada) ou pelo usuário (a UI já tratou o registro).
            throw e
        } catch (e: MdxNetProcessor.CancelledException) {
            Result.failure()
        } catch (e: Throwable) {
            Log.e(TAG, "Falha processando $videoId", e)
            withContext(NonCancellable) { container.tracks.markFailed(videoId, friendlyError(e)) }
            Result.failure()
        } finally {
            workDir.deleteRecursively()
        }
    }

    private suspend fun process(track: TrackEntity, workDir: File) = coroutineScope {
        val title = track.title
        val trackDir = container.tracks.dirFor(videoId)
        val model = container.models.selected.value

        val lyricsJob = async(Dispatchers.IO) {
            runCatching { container.lyrics.find(track.title, track.artist, track.durationMs / 1000) }
                .onFailure { Log.w(TAG, "Letra não encontrada", it) }
                .getOrNull()
        }
        val thumbnailJob = async(Dispatchers.IO) { downloadThumbnail(track.thumbnailUrl, trackDir) }

        val audio = File(workDir, "source.audio")
        report(title, Stage.DOWNLOADING, 0f)
        container.youtube.downloadAudio(videoId, audio) { report(title, Stage.DOWNLOADING, it) }

        val modelFile = container.models.ensure(model) { report(title, Stage.MODEL, it) }

        val pcm = File(workDir, "mix.f32")
        report(title, Stage.DECODING, 0f)
        val frames = AudioDecoder.decode(audio, pcm) { report(title, Stage.DECODING, it) }
        audio.delete()

        val tmpOut = File(workDir, "instrumental.m4a")
        withContext(Dispatchers.Default) {
            VocalSeparator(modelFile, model).use { separator ->
                AacEncoder(tmpOut).use { encoder ->
                    separator.separate(pcm, frames, encoder) { fraction ->
                        if (isStopped) return@separate false
                        // Chamado de dentro do loop Java (thread de cálculo), por isso o runBlocking.
                        runBlocking { report(title, Stage.SEPARATING, fraction) }
                        true
                    }
                    encoder.finish()
                }
            }
        }
        val instrumental = File(trackDir, "instrumental.m4a")
        tmpOut.copyTo(instrumental, overwrite = true)

        val lyrics = lyricsJob.await()
        container.tracks.markReady(
            videoId = videoId,
            instrumental = instrumental,
            thumbnail = thumbnailJob.await(),
            durationMs = frames * 1000 / AudioDecoder.SAMPLE_RATE,
            lyrics = lyrics?.text,
            synced = lyrics?.synced ?: false,
        )
        notifyDone(title, hasLyrics = lyrics != null)
    }

    private fun notifyDone(title: String, hasLyrics: Boolean) {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        val openApp = PendingIntent.getActivity(
            applicationContext,
            notificationId,
            Intent(applicationContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Karaokê pronto")
            .setContentText(if (hasLyrics) title else "$title (sem letra encontrada)")
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        // Id diferente da notificação de progresso, que some quando o worker termina.
        runCatching { manager.notify(notificationId + 1, notification) }
    }

    private var lastReport = 0L
    private var currentStage: Stage? = null
    private var stageStartedAt = 0L

    /**
     * Publica o progresso para a UI (WorkManager) e para a notificação, no máximo 1x/s
     * (o Android descarta atualizações de notificação muito frequentes).
     */
    private suspend fun report(title: String, stage: Stage, fraction: Float) {
        val now = SystemClock.elapsedRealtime()
        if (stage != currentStage) {
            currentStage = stage
            stageStartedAt = now
        } else if (now - lastReport < REPORT_INTERVAL_MS && fraction < 1f) {
            return
        }
        lastReport = now
        val overall = overallProgress(stage, fraction)
        // Estimativa só na separação (é a etapa longa e de ritmo constante).
        val etaSec = if (stage == Stage.SEPARATING && fraction >= 0.03f) {
            ((now - stageStartedAt) / fraction * (1 - fraction) / 1000).toLong()
        } else {
            -1L
        }
        setProgress(workDataOf(KEY_STAGE to stage.name, KEY_PROGRESS to overall, KEY_ETA to etaSec))
        val info = foregroundInfo(title, stage, overall, etaSec)
        runCatching { setForeground(info) }
    }

    private fun downloadThumbnail(url: String?, dir: File): File? {
        url ?: return null
        return runCatching {
            val file = File(dir, "cover.jpg")
            container.okHttp.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) return null
                response.body?.byteStream()?.use { input -> file.outputStream().use { input.copyTo(it) } }
            }
            file.takeIf { it.length() > 0 }
        }.getOrNull()
    }

    private fun foregroundInfo(title: String, stage: Stage, progress: Float, etaSec: Long = -1): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Processamento de músicas", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(describe(stage, progress, etaSec))
            .setProgress(1000, (progress * 1000).toInt(), stage == Stage.QUEUED)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo =
        foregroundInfo(inputData.getString(KEY_TITLE) ?: "karaokez", Stage.QUEUED, 0f)

    private fun friendlyError(e: Throwable): String = when (e) {
        is BackendException -> when (e.kind) {
            BackendException.Kind.CAPTCHA -> "O YouTube pediu verificação (captcha). Tente mais tarde."
            BackendException.Kind.AGE_RESTRICTED -> "Vídeo com restrição de idade."
            BackendException.Kind.UNAVAILABLE -> "Vídeo indisponível."
            else -> "${e.message ?: "Erro no YouTube"}. $UPDATE_TOOLS_HINT"
        }
        // 403 em todos os streams costuma ser mudança no YouTube: NewPipe novo resolve.
        is HttpStatusException -> "${e.message}. $UPDATE_TOOLS_HINT"
        is UnknownHostException -> "Sem conexão com a internet."
        is OutOfMemoryError -> "Memória insuficiente para processar esta música."
        is IOException -> e.message ?: "Erro de rede."
        else -> e.message ?: e.javaClass.simpleName
    }

    companion object {
        const val TAG = "KaraokeWorker"
        const val KEY_VIDEO_ID = "videoId"
        const val KEY_TITLE = "title"
        const val KEY_STAGE = "stage"
        const val KEY_PROGRESS = "progress"
        private const val CHANNEL_ID = "processing"

        const val KEY_ETA = "eta"
        private const val UPDATE_TOOLS_HINT = "Tente ⋮ → Atualizar ferramentas"
        private const val REPORT_INTERVAL_MS = 1_000L

        /** "Separando a voz • 42% • ~2 min", usado na notificação e na biblioteca. */
        fun describe(stage: Stage, overall: Float, etaSec: Long): String = buildString {
            append(stage.label)
            if (stage != Stage.QUEUED) append(" • ${(overall * 100).toInt()}%")
            when {
                etaSec < 0 -> Unit
                etaSec < 60 -> append(" • ~${etaSec}s")
                else -> append(" • ~${(etaSec + 30) / 60} min")
            }
        }

        fun overallProgress(stage: Stage, fraction: Float): Float {
            val before = Stage.entries.takeWhile { it != stage }.sumOf { it.weight.toDouble() }.toFloat()
            return (before + stage.weight * fraction.coerceIn(0f, 1f)).coerceIn(0f, 1f)
        }
    }
}
