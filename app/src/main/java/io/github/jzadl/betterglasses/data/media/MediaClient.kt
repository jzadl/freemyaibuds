package io.github.jzadl.betterglasses.data.media

import android.content.Context
import io.github.jzadl.betterglasses.core.AppError
import io.github.jzadl.betterglasses.core.AppResult
import io.github.jzadl.betterglasses.domain.MediaEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

class MediaClient(private val context: Context) {
    private val root: File
        get() {
            val base = context.getExternalFilesDir("media") ?: File(context.filesDir, "media")
            return File(base, "downloads").apply { mkdirs() }
        }

    suspend fun fetchCatalogue(baseUrl: String): AppResult<List<String>> = withContext(Dispatchers.IO) {
        val base = EndpointNormalizer.httpBase(baseUrl)
            ?: return@withContext AppResult.Failure(AppError.Wifi("The glasses did not provide a valid HTTP address."))
        val catalogueUrl = EndpointNormalizer.catalogueUrl(base)
        val connection = open(catalogueUrl)
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                return@withContext AppResult.Failure(AppError.Http(code))
            }
            val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val buffer = CharArray(8 * 1024)
                val out = StringBuilder()
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    out.append(buffer, 0, read)
                    if (out.length > MAX_CATALOGUE_CHARS) break
                }
                out.toString()
            }
            AppResult.Success(MediaCatalogParser.parse(text))
        } catch (error: IOException) {
            AppResult.Failure(AppError.Io(error.message ?: "Could not read the media catalogue."))
        } finally {
            connection.disconnect()
        }
    }

    suspend fun download(
        baseUrl: String,
        fileName: String,
        onProgress: (bytes: Long, total: Long) -> Unit,
    ): AppResult<String> = withContext(Dispatchers.IO) {
        val base = EndpointNormalizer.httpBase(baseUrl)
            ?: return@withContext AppResult.Failure(AppError.Wifi("The glasses did not provide a valid HTTP address."))
        val cleanName = sanitize(fileName.substringAfterLast('/').substringAfterLast('\\'))
        if (cleanName.isBlank()) {
            return@withContext AppResult.Failure(AppError.Protocol("The catalogue contains an invalid file name."))
        }

        val directory = File(root, deviceFolder(base)).apply { mkdirs() }
        val target = uniqueTarget(directory, cleanName)
        val encodedName = encodePath(cleanName)
        val connection = open("${base.trimEnd('/')}/$encodedName")
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                return@withContext AppResult.Failure(AppError.Http(code))
            }
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: -1L
            var written = 0L
            var lastReported = 0L
            connection.inputStream.use { input ->
                target.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        written += read
                        if (written - lastReported >= PROGRESS_STEP || read < 0) {
                            lastReported = written
                            onProgress(written, total)
                        }
                    }
                }
            }
            onProgress(written, total)
            AppResult.Success(target.absolutePath)
        } catch (cancelled: CancellationException) {
            // A cancelled transfer must not leave a truncated file in the
            // library, otherwise the UI would offer to play half a video.
            target.delete()
            throw cancelled
        } catch (error: IOException) {
            target.delete()
            AppResult.Failure(AppError.Io(error.message ?: "Download interrupted."))
        } finally {
            connection.disconnect()
        }
    }

    fun library(): List<MediaEntry> {
        val directory = root
        if (!directory.exists()) return emptyList()
        return directory.walkTopDown()
            .filter { it.isFile && it.length() > 0 }
            .map { file ->
                MediaEntry(
                    name = file.relativeTo(directory).path,
                    localPath = file.absolutePath,
                    sizeBytes = file.length(),
                )
            }
            .sortedByDescending { File(it.localPath.orEmpty()).lastModified() }
            .toList()
    }

    fun delete(localPath: String): Boolean {
        val file = File(localPath)
        val canonical = runCatching { file.canonicalFile }.getOrNull() ?: return false
        val allowed = runCatching { root.canonicalFile }.getOrNull() ?: return false
        if (!canonical.path.startsWith(allowed.path + File.separator)) return false
        return canonical.delete()
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("Accept", "*/*")
            setRequestProperty("Connection", "close")
        }

    private fun deviceFolder(base: String): String {
        val host = runCatching { URL(base).host }.getOrNull().orEmpty()
        return sanitize(host.ifBlank { "glasses" })
    }

    private fun uniqueTarget(directory: File, name: String): File {
        var candidate = File(directory, name)
        if (!candidate.exists()) return candidate
        val base = name.substringBeforeLast('.', name)
        val extension = name.substringAfterLast('.', "")
        var index = 1
        while (candidate.exists()) {
            val suffix = if (extension.isBlank()) "" else ".$extension"
            candidate = File(directory, "$base-$index$suffix")
            index += 1
        }
        return candidate
    }

    private fun sanitize(value: String): String =
        value.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().take(120)

    private fun encodePath(value: String): String = buildString {
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val char = byte.toInt() and 0xFF
            if (char in 'A'.code..'Z'.code ||
                char in 'a'.code..'z'.code ||
                char in '0'.code..'9'.code ||
                char == '-'.code || char == '_'.code || char == '.'.code || char == '~'.code
            ) {
                append(char.toChar())
            } else {
                append('%').append(HEX[char ushr 4]).append(HEX[char and 0x0F])
            }
        }
    }

    private companion object {
        const val MAX_CATALOGUE_CHARS = 512 * 1024
        const val PROGRESS_STEP = 256 * 1024L
        const val HEX = "0123456789ABCDEF"
    }
}
