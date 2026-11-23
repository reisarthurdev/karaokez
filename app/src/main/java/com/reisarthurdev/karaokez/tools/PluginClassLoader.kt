package com.reisarthurdev.karaokez.tools

import dalvik.system.DexClassLoader
import java.io.File

/**
 * Carrega o plugin "filho primeiro": as classes que existem dentro do plugin (NewPipe, Rhino,
 * jsoup e a cópia dele das classes de compatibilidade `j$`) vêm sempre do plugin, nunca do app.
 *
 * O carregador padrão faz o contrário (pai primeiro), e o app tem uma versão reduzida de algumas
 * classes `j$` com menos métodos, o que daria NoSuchMethodError dentro do NewPipe.
 *
 * Exceção: o contrato `ytapi` vem sempre do app, senão o cast para YouTubeBackend falharia
 * (mesma classe carregada por dois carregadores = tipos diferentes).
 */
class PluginClassLoader(apk: File, parent: ClassLoader) :
    DexClassLoader(apk.absolutePath, null, null, parent) {

    override fun loadClass(name: String, resolve: Boolean): Class<*> {
        if (name.startsWith(SHARED_PACKAGE)) return super.loadClass(name, resolve)
        synchronized(this) {
            findLoadedClass(name)?.let { return it }
            return try {
                findClass(name)
            } catch (_: ClassNotFoundException) {
                super.loadClass(name, resolve) // java.*, android.* etc.
            }
        }
    }

    private companion object {
        const val SHARED_PACKAGE = "com.reisarthurdev.karaokez.ytapi."
    }
}
