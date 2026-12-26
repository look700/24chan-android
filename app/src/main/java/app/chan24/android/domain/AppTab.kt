package app.chan24.android.domain

enum class AppTab(val title: String) {
    BOARDS("Доски"),
    FAVORITES("Избранное"),
    MEDIA("Медиа"),
    BOOKMARKS("Треды"),
    HISTORY("История"),
    SETTINGS("Настройки");

    companion object {
        // Keep this order identical to the six root tabs in the iOS app.
        val defaultOrder = entries
    }
}
