package app.chan24.android.domain

enum class AppTab(val title: String, val symbol: String) {
    BOARDS("Доски", "▦"),
    FAVORITES("Избранное", "★"),
    MEDIA("Медиа", "▧"),
    BOOKMARKS("Треды", "▤"),
    HISTORY("История", "◷"),
    MY_POSTS("Мои посты", "◉"),
    REPLIES("Ответы", "↩"),
    SETTINGS("Настройки", "⚙");

    companion object {
        val defaultOrder = entries
    }
}
