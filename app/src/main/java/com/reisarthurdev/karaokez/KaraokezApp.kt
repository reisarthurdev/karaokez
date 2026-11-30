package com.reisarthurdev.karaokez

import android.app.Application
import android.content.Context
import com.reisarthurdev.karaokez.data.TrackRepository
import com.reisarthurdev.karaokez.data.db.KaraokeDatabase
import com.reisarthurdev.karaokez.data.lyrics.LyricsRepository
import com.reisarthurdev.karaokez.data.youtube.YouTubeRepository
import com.reisarthurdev.karaokez.player.PlayerConnection
import com.reisarthurdev.karaokez.separation.AcceleratorTuner
import com.reisarthurdev.karaokez.separation.LiveSeparation
import com.reisarthurdev.karaokez.separation.ModelManager
import com.reisarthurdev.karaokez.tools.ToolsManager
import com.reisarthurdev.karaokez.work.ProcessingScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class KaraokezApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Músicas que ficaram no meio da separação voltam para a fila sozinhas.
        appScope.launch { runCatching { container.scheduler.resumeInterrupted() } }
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
}

/** Injeção de dependência manual: o app é pequeno demais para justificar Hilt. */
class AppContainer(val context: Context) {
    val okHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val database = KaraokeDatabase.create(context)

    val tracks = TrackRepository(context, database.trackDao())
    val tools = ToolsManager(context, okHttp)
    val youtube = YouTubeRepository(okHttp, tools)
    val lyrics = LyricsRepository(okHttp)
    val models = ModelManager(context, okHttp)
    val accelerators = AcceleratorTuner(context)
    val live = LiveSeparation(context)
    val scheduler = ProcessingScheduler(context, tracks)
    val player = PlayerConnection(context)

    /** Garante que só uma música seja separada por vez. */
    val processingLock = Mutex()
}

val Context.appContainer: AppContainer
    get() = (applicationContext as KaraokezApp).container
