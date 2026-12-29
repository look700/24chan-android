package app.chan24.android.domain

/** What an external link/shortcut/share asks the app to open. Pure parsing, unit-tested. */
sealed interface IncomingTarget {
    data class Thread(val boardId: String, val number: Int, val post: Int = 0) : IncomingTarget
    data class Tab(val tab: AppTab) : IncomingTarget
}

object IncomingLink {
    private val twoChanHosts = setOf("2ch.su", "2ch.hk", "2ch.life", "2ch.org", "2ch.pm", "2ch.cm")
    private val fourChanHosts = setOf("boards.4chan.org", "boards.4channel.org", "4chan.org", "4channel.org")
    private val twoChanPath = Regex("^/([A-Za-z0-9_]+)/res/(\\d+)\\.html$")
    private val fourChanPath = Regex("^/([A-Za-z0-9]+)/thread/(\\d+)(?:/.*)?$")
    private val anyUrl = Regex("https?://[^\\s<>\"]+")

    fun parse(scheme: String?, host: String?, path: String?, fragment: String?): IncomingTarget? {
        val h = host?.lowercase()?.removePrefix("www.") ?: return null
        val p = path ?: return null
        if (scheme.equals("chan24", true) && h == "tab") {
            val name = p.trim('/').uppercase()
            return AppTab.entries.firstOrNull { it.name == name }?.let { IncomingTarget.Tab(it) }
        }
        if (!scheme.equals("https", true) && !scheme.equals("http", true)) return null
        val post = fragment?.trim()?.removePrefix("p")?.toIntOrNull() ?: 0
        if (h in twoChanHosts) {
            val m = twoChanPath.matchEntire(p) ?: return null
            val number = m.groupValues[2].toIntOrNull() ?: return null
            return IncomingTarget.Thread(m.groupValues[1], number, post)
        }
        if (h in fourChanHosts) {
            val m = fourChanPath.matchEntire(p) ?: return null
            val number = m.groupValues[2].toIntOrNull() ?: return null
            return IncomingTarget.Thread("4:" + m.groupValues[1], number, post)
        }
        return null
    }

    /** First recognizable thread link inside shared text. */
    fun parseSharedText(text: String?): IncomingTarget? {
        if (text.isNullOrBlank()) return null
        for (match in anyUrl.findAll(text)) {
            val url = match.value.trimEnd('.', ',', ')', ';')
            val schemeEnd = url.indexOf("://")
            if (schemeEnd < 0) continue
            val rest = url.substring(schemeEnd + 3)
            val hostEnd = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }.let { if (it < 0) rest.length else it }
            val host = rest.substring(0, hostEnd)
            val tail = rest.substring(hostEnd)
            val fragment = tail.substringAfter('#', "").ifEmpty { null }
            val path = tail.substringBefore('#').substringBefore('?')
            parse(url.substring(0, schemeEnd), host, path, fragment)?.let { return it }
        }
        return null
    }
}
