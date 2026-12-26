package app.chan24.android.data

import app.chan24.android.domain.AppTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppNavigationReducerTest {
    @Test fun orderNormalizationRetainsEveryTabExactlyOnce() {
        val normalized = AppNavigationReducer.normalizeOrder(
            listOf(AppTab.MEDIA, AppTab.BOARDS, AppTab.MEDIA)
        )
        assertEquals(AppTab.defaultOrder.toSet(), normalized.toSet())
        assertEquals(normalized.size, normalized.distinct().size)
        assertEquals(AppTab.MEDIA, normalized.first())
    }

    @Test fun settingsTabCannotBeHidden() {
        val state = AppNavigationReducer.setVisible(AppNavigationState(), AppTab.SETTINGS, false)
        assertFalse(AppTab.SETTINGS in state.hiddenTabs)
        assertTrue(AppTab.SETTINGS in state.visibleTabs)
    }

    @Test fun tabsCanBeHiddenAndRestored() {
        val hidden = AppNavigationReducer.setVisible(AppNavigationState(), AppTab.MEDIA, false)
        assertFalse(AppTab.MEDIA in hidden.visibleTabs)
        val restored = AppNavigationReducer.setVisible(hidden, AppTab.MEDIA, true)
        assertTrue(AppTab.MEDIA in restored.visibleTabs)
    }

    @Test fun moveReordersTabsWithoutLosingEntries() {
        val moved = AppNavigationReducer.move(AppNavigationState(), AppTab.HISTORY, -2)
        assertEquals(AppTab.HISTORY, moved.order[2])
        assertEquals(AppTab.defaultOrder.toSet(), moved.order.toSet())
    }

    @Test fun disabledHistoryHidesItsTab() {
        val state = AppNavigationState(historyEnabled = false)
        assertFalse(AppTab.HISTORY in state.visibleTabs)
    }
}
