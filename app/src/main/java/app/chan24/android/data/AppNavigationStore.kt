package app.chan24.android.data

import android.content.Context
import app.chan24.android.domain.AppTab
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppNavigationState(
    val order: List<AppTab> = AppTab.defaultOrder,
    val hiddenTabs: Set<AppTab> = emptySet(),
    val autoHideBottomBar: Boolean = true,
    val reselectTabReturnsToRoot: Boolean = true,
    val historyEnabled: Boolean = true
) {
    val visibleTabs: List<AppTab>
        get() = order.filter { it == AppTab.SETTINGS || it !in hiddenTabs }
            .filter { it != AppTab.HISTORY || historyEnabled }
            .ifEmpty { listOf(AppTab.SETTINGS) }
}

internal object AppNavigationReducer {
    fun normalizeOrder(order: List<AppTab>): List<AppTab> =
        (order.distinct() + AppTab.defaultOrder.filterNot(order::contains))

    fun setVisible(state: AppNavigationState, tab: AppTab, visible: Boolean): AppNavigationState {
        if (tab == AppTab.SETTINGS) return state
        val hidden = state.hiddenTabs.toMutableSet()
        if (visible) hidden.remove(tab) else hidden.add(tab)
        return state.copy(hiddenTabs = hidden)
    }

    fun move(state: AppNavigationState, tab: AppTab, offset: Int): AppNavigationState {
        val from = state.order.indexOf(tab)
        val to = from + offset
        if (from < 0 || to !in state.order.indices) return state
        val updated = state.order.toMutableList()
        val item = updated.removeAt(from)
        updated.add(to, item)
        return state.copy(order = updated)
    }
}

class AppNavigationStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("app-navigation", Context.MODE_PRIVATE)
    private val lock = Any()
    private val mutableState = MutableStateFlow(readState())
    val state = mutableState.asStateFlow()

    fun reload() { synchronized(lock) { mutableState.value = readState() } }

    fun setTabVisible(tab: AppTab, visible: Boolean) =
        update { AppNavigationReducer.setVisible(it, tab, visible) }

    fun moveTab(tab: AppTab, offset: Int) =
        update { AppNavigationReducer.move(it, tab, offset) }

    fun setAutoHideBottomBar(enabled: Boolean) =
        update { it.copy(autoHideBottomBar = enabled) }

    fun setReselectTabReturnsToRoot(enabled: Boolean) =
        update { it.copy(reselectTabReturnsToRoot = enabled) }

    fun setHistoryEnabled(enabled: Boolean) =
        update { it.copy(historyEnabled = enabled) }

    private fun update(transform: (AppNavigationState) -> AppNavigationState) {
        synchronized(lock) {
            val next = transform(mutableState.value)
            if (next == mutableState.value) return
            mutableState.value = next
            preferences.edit()
                .putString(KEY_ORDER, next.order.joinToString(",") { it.name })
                .putString(KEY_HIDDEN, next.hiddenTabs.joinToString(",") { it.name })
                .putBoolean(KEY_AUTO_HIDE, next.autoHideBottomBar)
                .putBoolean(KEY_RESELECT, next.reselectTabReturnsToRoot)
                .putBoolean(KEY_HISTORY, next.historyEnabled)
                .apply()
        }
    }

    private fun readState(): AppNavigationState {
        val order = preferences.getString(KEY_ORDER, null)
            ?.split(",")
            ?.mapNotNull { raw -> AppTab.entries.firstOrNull { it.name == raw } }
            .orEmpty()
        val hidden = preferences.getString(KEY_HIDDEN, null)
            ?.split(",")
            ?.mapNotNull { raw -> AppTab.entries.firstOrNull { it.name == raw } }
            ?.toSet()
            .orEmpty()
        return AppNavigationState(
            order = AppNavigationReducer.normalizeOrder(order),
            hiddenTabs = hidden - AppTab.SETTINGS,
            autoHideBottomBar = preferences.getBoolean(KEY_AUTO_HIDE, true),
            reselectTabReturnsToRoot = preferences.getBoolean(KEY_RESELECT, true),
            historyEnabled = preferences.getBoolean(KEY_HISTORY, true)
        )
    }

    private companion object {
        const val KEY_ORDER = "tab_order"
        const val KEY_HIDDEN = "hidden_tabs"
        const val KEY_AUTO_HIDE = "auto_hide_bottom_bar"
        const val KEY_RESELECT = "reselect_to_root"
        const val KEY_HISTORY = "history_enabled"
    }
}
