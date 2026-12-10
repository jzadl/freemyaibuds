package io.github.jzadl.betterglasses.data.media

import java.net.URI

object EndpointNormalizer {
    /** Turns a device-provided RTSP endpoint into a URL Media3 can open. */
    fun rtspUrl(raw: String): String? {
        val cleaned = raw.takeWhile { it != '\u0000' }
            .trim()
            .replace("\r", "")
            .replace("\n", "")
            .trim('"', '\'')
        if (cleaned.isEmpty()) return null

        val withScheme = when {
            cleaned.startsWith("rtsp://", ignoreCase = true) -> cleaned
            cleaned.startsWith("//") -> "rtsp:$cleaned"
            cleaned.contains("://") -> return null
            else -> "rtsp://$cleaned"
        }
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        if (!uri.scheme.equals("rtsp", ignoreCase = true)) return null
        if (uri.host.isNullOrBlank()) return null
        return withScheme
    }

    /**
     * Normalises the `0xE7` HTTP base. Adds `http://` when absent and the stock
     * default port 8080 when the device omits it.
     */
    fun httpBase(raw: String): String? {
        val cleaned = raw.takeWhile { it != '\u0000' }
            .trim()
            .replace("\r", "")
            .replace("\n", "")
            .trim('"', '\'')
        if (cleaned.isEmpty()) return null

        val withScheme = if (cleaned.contains("://")) cleaned else "http://$cleaned"
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        if (!uri.scheme.equals("http", ignoreCase = true)) return null
        val host = uri.host ?: return null
        if (host.isBlank()) return null

        var port = uri.port
        if (port <= 0) port = 8080
        val path = uri.path.orEmpty().trimEnd('/')
        val rebuilt = URI("http", null, host, port, path.ifEmpty { null }, null, null)
        return rebuilt.toASCIIString().trimEnd('/')
    }

    fun catalogueUrl(base: String): String = "${base.trimEnd('/')}/media.config"
}
