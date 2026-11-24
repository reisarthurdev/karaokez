package com.reisarthurdev.karaokez.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import java.io.File
import java.io.InterruptedIOException
import java.io.RandomAccessFile

/**
 * Lê um arquivo que ainda está sendo escrito (o WAV "ao vivo" da separação). Quando a leitura
 * alcança o fim do que já existe, espera mais dados em vez de encerrar; o player mostra
 * "carregando" nesse meio tempo. Só encerra quando [isGrowing] fica false.
 */
@UnstableApi
class GrowingFileDataSource(
    private val file: File,
    private val isGrowing: () -> Boolean,
) : BaseDataSource(/* isNetwork = */ false) {
    private var raf: RandomAccessFile? = null
    private var uri: Uri? = null
    private var bytesRemaining = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        uri = dataSpec.uri
        raf = RandomAccessFile(file, "r").apply { seek(dataSpec.position) }
        bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else C.LENGTH_UNSET.toLong()
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val toRead = if (bytesRemaining == C.LENGTH_UNSET.toLong()) length else minOf(length.toLong(), bytesRemaining).toInt()
        val file = raf ?: return C.RESULT_END_OF_INPUT
        while (true) {
            val read = file.read(buffer, offset, toRead)
            if (read > 0) {
                if (bytesRemaining != C.LENGTH_UNSET.toLong()) bytesRemaining -= read
                bytesTransferred(read)
                return read
            }
            if (!isGrowing()) return C.RESULT_END_OF_INPUT
            if (Thread.interrupted()) throw InterruptedIOException()
            try {
                Thread.sleep(WAIT_MS)
            } catch (e: InterruptedException) {
                throw InterruptedIOException()
            }
        }
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        raf?.close()
        raf = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private companion object {
        const val WAIT_MS = 40L
    }
}
