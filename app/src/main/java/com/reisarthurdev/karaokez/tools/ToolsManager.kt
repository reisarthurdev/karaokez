package com.reisarthurdev.karaokez.tools

import android.content.Context
import androidx.core.content.edit
import com.reisarthurdev.karaokez.ytapi.YouTubeBackend
import dalvik.system.DexClassLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException

data class ToolUpdate(val version: String, val asset: GitHubAsset)

sealed interface ToolsCheck {
    data class Available(val update: ToolUpdate) : ToolsCheck
    data object UpToDate : ToolsCheck
    data object NeedsToken : ToolsCheck
    data class Failed(val message: String) : ToolsCheck
}

/**
 * Gerencia o plugin do YouTube (NewPipeExtractor), que fica fora do app para poder ser
 * atualizado sem reinstalar:
 *
 * - o APK do app traz uma cópia do plugin nos assets (funciona offline desde a 1ª abertura);
 * - "Atualizar ferramentas" baixa a release `tools` do GitHub (publicada pelo workflow diário);
 * - o plugin é carregado com [DexClassLoader] e só substitui o atual se carregar sem erro.
 */
class ToolsManager(context: Context, client: OkHttpClient) {
    private val appContext = context.applicationContext
    private val dir = File(appContext.filesDir, "tools").apply { mkdirs() }
    private val prefs = appContext.getSharedPreferences("tools", Context.MODE_PRIVATE)
    private val http = OkHttpExecutor(client)
    private val releases = GitHubReleases(client) { token }
    private val lock = Mutex()

    @Volatile
    private var backend: YouTubeBackend? = null

    private val _installedVersion = MutableStateFlow(prefs.getString(KEY_VERSION, null))
    /** Versão do NewPipeExtractor em uso (null até carregar a primeira vez). */
    val installedVersion: StateFlow<String?> = _installedVersion.asStateFlow()

    var token: String?
        get() = prefs.getString(KEY_TOKEN, null)?.takeIf { it.isNotBlank() }
        set(value) = prefs.edit { putString(KEY_TOKEN, value?.trim()) }

    /** Plugin carregado e pronto (carrega na primeira chamada). */
    suspend fun backend(): YouTubeBackend = backend ?: lock.withLock {
        backend ?: withContext(Dispatchers.IO) { loadBest() }.also { backend = it }
    }

    /** Backend já carregado, se houver (para chamadas síncronas, ex.: User-Agent na prévia). */
    fun loadedBackend(): YouTubeBackend? = backend

    suspend fun check(): ToolsCheck = try {
        val release = releases.release(RELEASE_TAG)
        val (version, api) = parseTitle(release.name.orEmpty())
            ?: return ToolsCheck.Failed("Release de ferramentas em formato desconhecido")
        val asset = release.assets.firstOrNull { it.name == ASSET_NAME }
            ?: return ToolsCheck.Failed("Release de ferramentas sem o plugin")
        val current = installedVersion.value ?: backend().extractorVersion()
        when {
            api != YouTubeBackend.API_VERSION -> ToolsCheck.Failed("Essa versão das ferramentas exige atualizar o app")
            compareVersions(version, current) <= 0 -> ToolsCheck.UpToDate
            else -> ToolsCheck.Available(ToolUpdate(version, asset))
        }
    } catch (e: GitHubAuthException) {
        if (token == null) ToolsCheck.NeedsToken else ToolsCheck.Failed("Token sem acesso ao repo, ou release ainda não publicada")
    } catch (e: IOException) {
        ToolsCheck.Failed(e.message ?: "Sem conexão")
    }

    /** Baixa, valida e troca o plugin em uso. */
    suspend fun install(update: ToolUpdate, onProgress: (Float) -> Unit) = lock.withLock {
        val target = File(dir, "youtube-plugin-${update.version}.apk")
        val part = File(dir, "download.part")
        part.delete()
        releases.download(update.asset, part, onProgress)
        withContext(Dispatchers.IO) {
            target.delete()
            if (!part.renameTo(target)) throw IOException("Não consegui salvar o plugin")
            val loaded = try {
                load(target)
            } catch (e: Throwable) {
                target.delete()
                throw IOException("O plugin novo não carregou: ${e.message}", e)
            }
            activate(loaded, target)
        }
    }

    /** Usa o plugin baixado, a não ser que o embutido no APK seja mais novo (app atualizado). */
    private fun loadBest(): YouTubeBackend {
        val bundledVersion = readAsset(ASSET_VERSION)?.trim()
        val installed = prefs.getString(KEY_FILE, null)?.let(::File)?.takeIf { it.exists() }
        val installedVersion = prefs.getString(KEY_VERSION, null)

        if (installed != null && installedVersion != null &&
            (bundledVersion == null || compareVersions(installedVersion, bundledVersion) >= 0)
        ) {
            runCatching { return load(installed).also { activate(it, installed) } }
        }
        val bundled = File(dir, "youtube-plugin-bundled-${bundledVersion ?: "0"}.apk")
        if (!bundled.exists()) {
            val tmp = File(dir, "bundled.part").apply { delete() }
            appContext.assets.open(ASSET_APK).use { input -> tmp.outputStream().use { input.copyTo(it) } }
            if (!tmp.renameTo(bundled)) throw IOException("Não consegui preparar o plugin embutido")
        }
        return load(bundled).also { activate(it, bundled) }
    }

    private fun load(apk: File): YouTubeBackend {
        // Android 14+ exige que código carregado dinamicamente esteja em arquivo somente leitura.
        apk.setReadOnly()
        val loader = DexClassLoader(apk.absolutePath, null, null, javaClass.classLoader)
        val backend = loader.loadClass(BACKEND_CLASS).getDeclaredConstructor().newInstance() as YouTubeBackend
        if (backend.apiVersion() != YouTubeBackend.API_VERSION) {
            throw IllegalStateException("plugin com contrato ${backend.apiVersion()}, app espera ${YouTubeBackend.API_VERSION}")
        }
        backend.init(http, "pt", "BR")
        return backend
    }

    private fun activate(loaded: YouTubeBackend, file: File) {
        backend = loaded
        val version = loaded.extractorVersion()
        prefs.edit {
            putString(KEY_FILE, file.absolutePath)
            putString(KEY_VERSION, version)
        }
        _installedVersion.value = version
        // Remove plugins antigos (o arquivo em uso fica).
        dir.listFiles { f -> f.name.endsWith(".apk") && f != file }?.forEach { it.delete() }
    }

    private fun readAsset(name: String): String? =
        runCatching { appContext.assets.open(name).bufferedReader().use { it.readText() } }.getOrNull()

    companion object {
        private const val BACKEND_CLASS = "com.reisarthurdev.karaokez.ytplugin.NewPipeBackend"
        private const val RELEASE_TAG = "tools"
        private const val ASSET_NAME = "youtube-plugin.apk"
        private const val ASSET_APK = "tools/youtube-plugin.apk"
        private const val ASSET_VERSION = "tools/youtube-plugin.version"
        private const val KEY_FILE = "plugin_file"
        private const val KEY_VERSION = "plugin_version"
        private const val KEY_TOKEN = "github_token"

        /** Título da release: "newpipe v0.27.1 (api 1)" → ("v0.27.1", 1). */
        private val TITLE_REGEX = Regex("""newpipe\s+(\S+)\s+\(api\s+(\d+)\)""")

        fun parseTitle(title: String): Pair<String, Int>? =
            TITLE_REGEX.find(title)?.let { it.groupValues[1] to it.groupValues[2].toInt() }

        /** Compara "v0.27.1" com "v0.27.10" numericamente. */
        fun compareVersions(a: String, b: String): Int {
            val pa = a.trimStart('v').split('.', '-').map { it.toIntOrNull() ?: 0 }
            val pb = b.trimStart('v').split('.', '-').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(pa.size, pb.size)) {
                val diff = pa.getOrElse(i) { 0 } - pb.getOrElse(i) { 0 }
                if (diff != 0) return diff
            }
            return 0
        }
    }
}
