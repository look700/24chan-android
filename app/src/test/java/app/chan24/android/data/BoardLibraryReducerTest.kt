package app.chan24.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class BoardLibraryReducerTest {
    @Test fun favoritesToggleWithoutDuplicates() {
        val first = BoardLibraryReducer.toggleFavorite(BoardLibraryState(), "b")
        assertEquals(listOf("b"), first.favorites)
        assertEquals(listOf("b", "4:b"), BoardLibraryReducer.toggleFavorite(first, "4:b").favorites)
        assertEquals(emptyList<String>(), BoardLibraryReducer.toggleFavorite(first, "b").favorites)
    }

    @Test fun pinsKeepStableOrderAndCanBeReordered() {
        var state = BoardLibraryState()
        state = BoardLibraryReducer.togglePinned(state, "b")
        state = BoardLibraryReducer.togglePinned(state, "g")
        state = BoardLibraryReducer.togglePinned(state, "4:b")
        assertEquals(listOf("b", "g", "4:b"), state.pinned)
        assertEquals(listOf("4:b", "b", "g"), BoardLibraryReducer.movePinned(state, 2, 0).pinned)
        assertEquals(listOf("b", "4:b"), BoardLibraryReducer.togglePinned(state, "g").pinned)
    }

    @Test fun recentBoardsMoveToFrontAndAreBounded() {
        var state = BoardLibraryState()
        repeat(15) { state = BoardLibraryReducer.visit(state, "b$it") }
        assertEquals(12, state.recent.size)
        assertEquals("b14", state.recent.first())
        assertEquals("b3", state.recent.last())
        assertEquals(state, BoardLibraryReducer.visit(state, "b14"))
        assertEquals("b8", BoardLibraryReducer.visit(state, "b8").recent.first())
    }

    @Test fun privacyPolicyAndInvalidIdsAreRespected() {
        val state = BoardLibraryState(recent = listOf("b"))
        assertEquals(state, BoardLibraryReducer.visit(state, "g", allowHistory = false))
        assertEquals(state, BoardLibraryReducer.toggleFavorite(state, "https://evil.example"))
        assertNotEquals(state, BoardLibraryReducer.toggleFavorite(state, "4:g"))
    }

    @Test fun clearRecentDoesNotTouchOtherLibraryData() {
        val state = BoardLibraryState(favorites = listOf("b"), pinned = listOf("g"), recent = listOf("b"))
        val cleared = BoardLibraryReducer.clearRecent(state)
        assertEquals(emptyList<String>(), cleared.recent)
        assertEquals(state.favorites, cleared.favorites)
        assertEquals(state.pinned, cleared.pinned)
    }
}
