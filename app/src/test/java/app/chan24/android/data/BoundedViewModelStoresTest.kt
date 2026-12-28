package app.chan24.android.data

import androidx.lifecycle.ViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BoundedViewModelStoresTest {
    private class TrackingViewModel : ViewModel() {
        var cleared = false
        override fun onCleared() { cleared = true }
    }

    @Test
    fun lruLimitsAreIndependentForReaderAndCatalogGroups() {
        val stores = BoundedViewModelStores()
        val reader = TrackingViewModel()
        stores.storeFor("reader:b/1", maxEntries = 1).put("model", reader)
        stores.storeFor("catalog:b", maxEntries = 1)
        stores.storeFor("catalog:g", maxEntries = 1)
        assertFalse(reader.cleared)
        assertEquals(2, stores.trackedStoreCount())
    }

    @Test
    fun reusesExistingStoreAndEvictsLeastRecentlyUsedStore() {
        val stores = BoundedViewModelStores()
        val firstStore = stores.storeFor("catalog:first", maxEntries = 2)
        val firstModel = TrackingViewModel()
        firstStore.put("model", firstModel)

        assertSame(firstStore, stores.storeFor("catalog:first", maxEntries = 2))
        stores.storeFor("catalog:second", maxEntries = 2)
        stores.storeFor("catalog:third", maxEntries = 2)

        assertTrue(firstModel.cleared)
        assertEquals(2, stores.trackedStoreCount())
        assertFalse(stores.storeFor("catalog:third", maxEntries = 2) === firstStore)
    }
}
