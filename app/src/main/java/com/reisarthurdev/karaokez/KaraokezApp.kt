package com.reisarthurdev.karaokez

import android.app.Application
import android.content.Context
import com.reisarthurdev.karaokez.data.TrackRepository
import com.reisarthurdev.karaokez.data.db.KaraokeDatabase
import com.reisarthurdev.karaokez.data.lyrics.LyricsRepository
import com.reisarthurdev.karaokez.data.youtube.YouTubeRepository
import com.reisarthurdev.karaokez.player.PlayerConnection
import com.reisarthurdev.karaokez.separation.ModelManager
import com.reisarthurdev.karaokez.update.UpdateRepository
import com.reisarthurdev.karaokez.work.ProcessingScheduler
import kotlinx.coroutines.sync.Mutex
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class KaraokezApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** Injeção de dependência manual: o app é pequeno demais para justificar Hilt. */
class AppContainer(val context: Context) {
    val okHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val database = KaraokeDatabase.create(context)

    val tracks = TrackRepository(context, database.trackDao())
    val youtube by lazy { YouTubeRepository(okHttp) }
    val lyrics = LyricsRepository(okHttp)
    val models = ModelManager(context, okHttp)
    val scheduler = ProcessingScheduler(context, tracks)
    val player = PlayerConnection(context)
    val updates = UpdateRepository(context, okHttp)

    /** Garante que só uma música seja separada por vez. */
    val processingLock = Mutex()
}

val Context.appContainer: AppContainer
    get() = (applicationContext as KaraokezApp).container
