package tv.quiet.home

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Two clips on disk: the one playing and the one being fetched for the fade. */
class BackdropCache(private val root: File) {
    private val gate = Any()

    fun file(name: String): File = File(root, name)

    fun has(name: String): Boolean {
        val file = file(name)
        return file.isFile && file.length() > 0L
    }

    suspend fun ensure(name: String) {
        withContext(Dispatchers.IO) {
            synchronized(gate) {
                if (has(name)) return@synchronized
                root.mkdirs()
                val partial = File(root, "$name.partial")
                try {
                    download(backdropClipUrl(name), partial)
                    if (!partial.isFile || partial.length() == 0L) throw IOException("empty clip")
                    val dest = file(name)
                    if (dest.exists() && !dest.delete()) throw IOException("replace")
                    if (!partial.renameTo(dest)) throw IOException("rename")
                } catch (error: Exception) {
                    partial.delete()
                    throw error
                }
            }
        }
    }

    fun retain(playing: String?, upcoming: String?) {
        val keep = backdropFilesToKeep(playing, upcoming)
        root.listFiles()?.forEach { file ->
            if (file.name !in keep) file.delete()
        }
    }
}

private fun download(url: String, dest: File) {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.instanceFollowRedirects = true
    connection.useCaches = false
    connection.connectTimeout = 20_000
    connection.readTimeout = 30_000
    connection.setRequestProperty("User-Agent", "QuietHome")
    connection.setRequestProperty("Accept", "*/*")
    try {
        if (connection.responseCode != HttpURLConnection.HTTP_OK) {
            throw IOException("HTTP ${connection.responseCode}")
        }
        dest.outputStream().use { output ->
            connection.inputStream.use { input -> input.copyTo(output) }
        }
    } finally {
        connection.disconnect()
    }
}
