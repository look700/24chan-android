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

    @Test fun pinnedReorderChangesOnlyTheSelectedServiceSlots() {
        var state = BoardLibraryState(pinned = listOf("b", "4:a", "g", "4:b"))
        state = BoardLibraryReducer.movePinned(state, "4:b", "4:a", app.chan24.android.domain.BoardService.FOUR_CHAN)
        assertEquals(listOf("b", "4:b", "g", "4:a"), state.pinned)
        state = BoardLibraryReducer.movePinned(state, "g", "b", app.chan24.android.domain.BoardService.TWO_CHAN)
        assertEquals(listOf("g", "4:b", "b", "4:a"), state.pinned)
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

    @Test fun recentBoardsKeepTwoChanAndFourChanIdsSeparate() {
        var state = BoardLibraryState()
        state = BoardLibraryReducer.visit(state, "b")
        state = BoardLibraryReducer.visit(state, "4:b")
        assertEquals(listOf("4:b", "b"), state.recent)
        state = BoardLibraryReducer.visit(state, "b")
        assertEquals(listOf("b", "4:b"), state.recent)
    }

    @Test fun clearRecentDoesNotTouchOtherLibraryData() {
        val state = BoardLibraryState(favorites = listOf("b"), pinned = listOf("g"), recent = listOf("b"))
        val cleared = BoardLibraryReducer.clearRecent(state)
        assertEquals(emptyList<String>(), cleared.recent)
        assertEquals(state.favorites, cleared.favorites)
        assertEquals(state.pinned, cleared.pinned)
    }
    @Test fun favoriteGroupsValidateNamesAndAssignments() {
        var state = BoardLibraryState()
        state = BoardLibraryReducer.toggleFavorite(state, "b")
        state = BoardLibraryReducer.createFavoriteGroup(state, "  Work  ")!!
        assertEquals(listOf("Work"), state.favoriteGroupNames)
        assertEquals(null, BoardLibraryReducer.createFavoriteGroup(state, "work"))
        state = BoardLibraryReducer.assignFavoriteBoard(state, "b", "Work")
        assertEquals("Work", state.favoriteBoardGroups["b"])
        assertEquals(state, BoardLibraryReducer.assignFavoriteBoard(state, "4:b", "Work"))
        state = BoardLibraryReducer.renameFavoriteGroup(state, "Work", "Reading")!!
        assertEquals("Reading", state.favoriteBoardGroups["b"])
        state = BoardLibraryReducer.deleteFavoriteGroup(state, "Reading")
        assertEquals(emptyMap<String, String>(), state.favoriteBoardGroups)
        assertEquals(listOf("b"), state.favorites)
    }

    @Test fun favoriteSectionsCannotAllBeHiddenAndVisibilityPersistsInState() {
        var state = BoardLibraryState()
        state = BoardLibraryReducer.setFavoriteSectionVisible(state, "catalog", false)
        state = BoardLibraryReducer.setFavoriteSectionVisible(state, "groups", false)
        assertEquals(true, state.showFavoritesBoards)
        assertEquals(false, state.showFavoritesCatalog)
        assertEquals(false, state.showFavoriteGroups)
        assertEquals(state, BoardLibraryReducer.setFavoriteSectionVisible(state, "boards", false))
        state = BoardLibraryReducer.setFavoriteSectionVisible(state, "catalog", true)
        state = BoardLibraryReducer.setFavoriteSectionVisible(state, "boards", false)
        assertEquals(false, state.showFavoritesBoards)
        assertEquals(true, state.showFavoritesCatalog)
    }

    @Test fun legacyGroupAssignmentsResolveToCanonicalNamesIgnoringCaseAndTruncation() {
        val prefix = "я".repeat(40)
        val result = BoardLibraryReducer.validatedFavoriteGroupAssignments(
            assignments = mapOf(
                "b" to "игры",
                "vg" to (prefix + " вторая"),
                "a" to "Несуществующая",
                "missing" to "Игры"
            ),
            favoriteBoardIds = listOf("b", "vg", "a"),
            groupNames = listOf(prefix, "Игры")
        )
        assertEquals(mapOf("b" to "Игры", "vg" to prefix), result)
    }

    @Test fun removingFavoriteAlsoRemovesItsGroupAssignment() {
        var state = BoardLibraryReducer.toggleFavorite(BoardLibraryState(), "b")
        state = BoardLibraryReducer.createFavoriteGroup(state, "Group")!!
        state = BoardLibraryReducer.assignFavoriteBoard(state, "b", "Group")
        state = BoardLibraryReducer.toggleFavorite(state, "b")
        assertEquals(emptyMap<String, String>(), state.favoriteBoardGroups)
    }

}
