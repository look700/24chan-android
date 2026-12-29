package app.chan24.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadLibraryReducerTest {
    @Test fun bookmarkToggleAndFolderAssignmentCleanup() {
        var state = ThreadLibraryReducer.toggleBookmark(ThreadLibraryState(), "b", 100, "Thread")
        assertEquals("b/100", state.bookmarks.single().id)
        state = ThreadLibraryReducer.createFolder(state, "folder-a", " Work ")!!
        state = ThreadLibraryReducer.assignBookmarks(state, setOf("b/100"), "folder-a")
        assertEquals("folder-a", state.folderAssignments["b/100"])
        state = ThreadLibraryReducer.toggleBookmark(state, "b", 100, "Thread")
        assertTrue(state.bookmarks.isEmpty())
        assertTrue(state.folderAssignments.isEmpty())
    }

    @Test fun bookmarkSortModesMatchUnreadAndLatestActivityPriorities() {
        val bookmarks = listOf(
            ThreadBookmark("b", 1, "No activity"),
            ThreadBookmark("b", 2, "Old active", lastActivityEpochMillis = 100L, unreadCount = 1),
            ThreadBookmark("b", 3, "More unread", lastActivityEpochMillis = 50L, unreadCount = 3),
            ThreadBookmark("b", 4, "Latest", lastActivityEpochMillis = 200L, unreadCount = 1)
        )
        assertEquals(listOf(1, 2, 3, 4), ThreadLibraryReducer.sortedBookmarks(bookmarks, 0).map { it.number })
        assertEquals(listOf(3, 4, 2, 1), ThreadLibraryReducer.sortedBookmarks(bookmarks, 1).map { it.number })
        assertEquals(listOf(4, 2, 3, 1), ThreadLibraryReducer.sortedBookmarks(bookmarks, 2).map { it.number })
    }

    @Test fun folderNamesAreTrimmedLimitedAndUniqueIgnoringCase() {
        var state = ThreadLibraryState()
        state = ThreadLibraryReducer.createFolder(state, "a", "  Reading  ")!!
        assertEquals("Reading", state.folders.single().name)
        assertNull(ThreadLibraryReducer.createFolder(state, "b", "reading"))
        assertNull(ThreadLibraryReducer.createFolder(state, "c", "  "))
        val longName = "x".repeat(60)
        state = ThreadLibraryReducer.createFolder(state, "d", longName)!!
        assertEquals(40, state.folders.last().name.length)
    }

    @Test fun deletingFolderKeepsBookmarksButClearsAssignments() {
        var state = ThreadLibraryReducer.toggleBookmark(ThreadLibraryState(), "b", 1, "Saved")
        state = ThreadLibraryReducer.createFolder(state, "folder", "Read later")!!
        state = ThreadLibraryReducer.assignBookmarks(state, setOf("b/1"), "folder")
        state = ThreadLibraryReducer.deleteFolder(state, "folder")
        assertEquals(1, state.bookmarks.size)
        assertTrue(state.folderAssignments.isEmpty())
    }

    @Test fun historyIsNewestFirstDeduplicatedAndBounded() {
        var state = ThreadLibraryState()
        repeat(105) { state = ThreadLibraryReducer.addHistory(state, "b", it + 1, "T$it", it.toLong()) }
        assertEquals(100, state.history.size)
        assertEquals(105, state.history.first().number)
        assertEquals(6, state.history.last().number)
        val same = ThreadLibraryReducer.addHistory(state, "b", 105, "Updated", 999)
        assertEquals(100, same.history.size)
        assertEquals("Updated", same.history.first().title)
        assertEquals(state, ThreadLibraryReducer.addHistory(state, "b", 106, "Private", 1000, allowHistory = false))
    }

    @Test fun readProgressIsMonotonicAndScopedByBoard() {
        var state = ThreadLibraryReducer.markVisited(ThreadLibraryState(), "b", 100)
        state = ThreadLibraryReducer.markRead(state, "b", 100, 120)
        state = ThreadLibraryReducer.markRead(state, "b", 100, 110)
        state = ThreadLibraryReducer.markRead(state, "4:b", 100, 5)
        assertEquals(120, state.readProgress["b/100"])
        assertEquals(5, state.readProgress["4:b/100"])
        assertTrue(ThreadLibraryReducer.markRead(state, "b", 100, 0) == state)
    }

    @Test fun scrollPositionAndBookmarkActivityUseReadMarker() {
        var state = ThreadLibraryReducer.toggleBookmark(ThreadLibraryState(), "b", 100, "Saved")
        state = ThreadLibraryReducer.markRead(state, "b", 100, 102)
        state = ThreadLibraryReducer.setScrollPosition(state, "b", 100, 103)
        state = ThreadLibraryReducer.updateBookmarkActivity(
            state, "b", 100, listOf(100 to 1L, 102 to 2L, 104 to 3L, 105 to 4L), 10L
        )
        val bookmark = state.bookmarks.single()
        assertEquals(105, bookmark.lastPostNumber)
        assertEquals(2, bookmark.unreadCount)
        assertEquals(4L, bookmark.lastActivityEpochMillis)
        assertEquals(10L, bookmark.lastCheckedEpochMillis)
        assertEquals(103, state.scrollPositions["b/100"])
        state = ThreadLibraryReducer.setScrollPosition(state, "b", 100, 103, 37)
        assertEquals(37, state.scrollOffsets["b/100"])
    }

    @Test fun restoredAssignmentsAreValidatedAndOrphansDroppedByReducer() {
        var state = ThreadLibraryReducer.toggleBookmark(ThreadLibraryState(), "b", 1, "Saved")
        state = ThreadLibraryReducer.createFolder(state, "folder", "Folder")!!
        state = ThreadLibraryReducer.assignBookmarks(state, setOf("b/1", "b/2"), "folder")
        assertEquals(mapOf("b/1" to "folder"), state.folderAssignments)
        state = ThreadLibraryReducer.removeBookmarks(state, setOf("b/1", "b/2"))
        assertTrue(state.folderAssignments.isEmpty())
        assertFalse(state.bookmarks.any { it.id == "b/1" })
        assertNotNull(state.folders.singleOrNull())
    }
}
