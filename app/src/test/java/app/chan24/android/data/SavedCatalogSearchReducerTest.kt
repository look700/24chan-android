package app.chan24.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedCatalogSearchReducerTest {
    @Test
    fun saveTrimsAndMovesDuplicateToFront() {
        val first = SavedCatalogSearchReducer.save(emptyList(), "  foo  ", "b")
        val second = SavedCatalogSearchReducer.save(first, "FOO", "B", id = "replacement", createdAt = 2L)
        assertEquals(1, second.size)
        assertEquals("replacement", second.first().id)
        assertEquals("FOO", second.first().query)
    }

    @Test
    fun sameQueryOnDifferentBoardsRemainsDistinct() {
        val first = SavedCatalogSearchReducer.save(emptyList(), "foo", "a")
        val second = SavedCatalogSearchReducer.save(first, "foo", "b")
        assertEquals(2, second.size)
    }

    @Test
    fun blankSearchIsIgnoredAndLimitIsEnforced() {
        assertTrue(SavedCatalogSearchReducer.save(emptyList(), "  ", "b").isEmpty())
        val many = (1..60).fold(emptyList<SavedCatalogSearch>()) { acc, value ->
            SavedCatalogSearchReducer.save(acc, "query$value", "b", id = value.toString())
        }
        assertEquals(50, many.size)
        assertEquals("60", many.first().id)
    }

    @Test
    fun deleteRemovesOnlySelectedRecord() {
        val first = SavedCatalogSearchReducer.save(emptyList(), "one", "b", id = "1")
        val second = SavedCatalogSearchReducer.save(first, "two", "b", id = "2")
        assertEquals(listOf("2"), SavedCatalogSearchReducer.delete(second, "1").map { it.id })
    }
}
