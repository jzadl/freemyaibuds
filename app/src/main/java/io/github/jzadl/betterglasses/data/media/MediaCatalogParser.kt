package io.github.jzadl.betterglasses.data.media

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Parses the three catalogue shapes the stock downloader accepts:
 * a JSON array, a JSON object with a file array, or plain text lines.
 */
object MediaCatalogParser {
    private val arrayKeys = listOf("files", "fileList", "list", "media", "items")
    private val nameKeys = listOf("name", "fileName", "filename", "path")

    fun parse(raw: String): List<String> {
        val trimmed = raw.removePrefix("\uFEFF").trim()
        if (trimmed.isEmpty()) return emptyList()

        // Only '[' or '{' starts a JSON document. JSONTokener also accepts
        // bare literals, which would swallow a plain-text catalogue (and its
        // media.config / over-length filtering) into the JSON path.
        val fromJson = if (trimmed.firstOrNull() == '[' || trimmed.firstOrNull() == '{') {
            runCatching { parseJson(trimmed) }.getOrNull()
        } else {
            null
        }
        if (fromJson != null) return fromJson

        return parseLines(trimmed)
    }

    private fun parseJson(raw: String): List<String> {
        val value = JSONTokener(raw).nextValue()
        val names = ArrayList<String>()
        collect(value, names, depth = 0)
        return names.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { it.substringAfterLast('/').substringAfterLast('\\') }
            .filter { it.isNotBlank() && it.length <= MAX_NAME_LENGTH && !it.equals("media.config", ignoreCase = true) }
            .distinct()
            .take(MAX_FILES)
            .toList()
    }

    private fun collect(value: Any?, out: MutableList<String>, depth: Int) {
        if (depth > 4) return
        when (value) {
            is JSONArray -> for (index in 0 until value.length()) collect(value.opt(index), out, depth + 1)
            is JSONObject -> {
                val matchedArray = arrayKeys.firstNotNullOfOrNull { key -> value.optJSONArray(key) }
                if (matchedArray != null) {
                    collect(matchedArray, out, depth + 1)
                    return
                }
                val name = nameKeys.firstNotNullOfOrNull { key -> value.optString(key).takeIf { it.isNotBlank() } }
                if (name != null) {
                    out += name
                    return
                }
                for (key in value.keys()) collect(value.opt(key), out, depth + 1)
            }
            is String -> if (value.isNotBlank()) out += value
        }
    }

    private fun parseLines(raw: String): List<String> =
        raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("//") }
            .map { line -> line.removeSurrounding("\"").substringBefore('\t').substringBefore('|') }
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.length <= MAX_NAME_LENGTH }
            .filter { !it.equals("media.config", ignoreCase = true) }
            .distinct()
            .take(MAX_FILES)
            .toList()

    private const val MAX_FILES = 500
    private const val MAX_NAME_LENGTH = 255
}
