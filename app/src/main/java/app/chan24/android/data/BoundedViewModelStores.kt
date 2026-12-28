package app.chan24.android.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import java.util.LinkedHashMap

/**
 * Holds small LRU groups of screen-scoped ViewModelStores across Activity recreation.
 * SaveableStateHolder owns UI state; these stores own only a bounded amount of loaded data.
 */
class BoundedViewModelStores : ViewModel() {
    private val groups = mutableMapOf<String, LinkedHashMap<String, ViewModelStore>>()

    @Synchronized
    fun storeFor(key: String, maxEntries: Int): ViewModelStore {
        require(key.isNotBlank())
        require(maxEntries > 0)
        val groupName = key.substringBefore(':')
        val group = groups.getOrPut(groupName) { LinkedHashMap(4, 0.75f, true) }
        val store = group[key] ?: ViewModelStore().also { group[key] = it }
        while (group.size > maxEntries) {
            val eldest = group.entries.iterator().next()
            group.remove(eldest.key)
            eldest.value.clear()
        }
        return store
    }

    @Synchronized
    internal fun trackedStoreCount(): Int = groups.values.sumOf { it.size }

    @Synchronized
    override fun onCleared() {
        groups.values.flatMap { it.values }.forEach(ViewModelStore::clear)
        groups.clear()
    }
}
