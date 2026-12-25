package app.chan24.android.data

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Resolves server-provided media paths without allowing arbitrary hosts, schemes,
 * credentials, non-standard ports, fragments, or path traversal.
 */
internal object MediaUrlResolver {
    private const val TWO_CHAN_HOST = "2ch.su"
    private val FOUR_CHAN_HOSTS = setOf("i.4cdn.org", "is.4chan.org")

    fun resolve(boardId: String, rawPath: String): HttpUrl? {
        val value = rawPath.trim()
        if (value.isEmpty() || value.startsWith("\\\\")) return null

        val isFourChan = boardId.startsWith("4:")
        val board = if (isFourChan) boardId.removePrefix("4:") else ""
        if (isFourChan && !board.matches(Regex("[a-z0-9]+"))) return null

        val mediaHost = if (isFourChan) "i.4cdn.org" else TWO_CHAN_HOST
        val candidate = when {
            value.startsWith("//") -> "https:" + value
            hasScheme(value) -> value
            value.startsWith("/") -> "https://" + mediaHost + value
            else -> "https://" + mediaHost + "/" + value
        }

        val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true) ||
            uri.rawUserInfo != null || uri.rawFragment != null ||
            (uri.port != -1 && uri.port != 443)
        ) return null

        val host = uri.host?.lowercase() ?: return null
        val allowed = if (isFourChan) host in FOUR_CHAN_HOSTS else host == TWO_CHAN_HOST
        if (!allowed) return null

        val path = uri.rawPath?.takeIf { it.startsWith("/") && it.length > 1 } ?: return null
        if (path.contains('\\')) return null
        val segments = path.split('/')
        if (segments.any { segment ->
                val decoded = runCatching {
                    URLDecoder.decode(segment.replace("+", "%2B"), StandardCharsets.UTF_8.name())
                }.getOrNull() ?: return@any true
                decoded == "." || decoded == ".." || decoded.contains('/') || decoded.contains('\\')
            }
        ) return null

        if (isFourChan) {
            val firstSegment = segments.getOrNull(1) ?: return null
            if (firstSegment != board) return null
        }

        return candidate.toHttpUrlOrNull()?.takeIf {
            it.host == host && it.scheme == "https" && it.port == 443
        }
    }

    private fun hasScheme(value: String): Boolean =
        Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(value)
}
