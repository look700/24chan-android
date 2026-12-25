package app.chan24.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CombinedCatalogReducerTest {
    @Test fun createRequiresNameAndAtLeastOneValidBoard() {
        val empty = CombinedCatalogState()
        assertNull(CombinedCatalogReducer.create(empty, "   ", listOf("b")))
        assertNull(CombinedCatalogReducer.create(empty, "News", emptyList()))
        assertNull(CombinedCatalogReducer.create(empty, "News", listOf("../bad")))
        val created = CombinedCatalogReducer.create(empty, "  News   Feed ", listOf("b", "4:g", "b"))
        assertNotNull(created)
        assertEquals("News Feed", created!!.catalogs.single().name)
        assertEquals(listOf("4:g", "b"), created.catalogs.single().boardIds)
    }

    @Test fun namesAreUniqueIgnoringCaseAndCanBeRenamed() {
        val first = CombinedCatalogReducer.create(CombinedCatalogState(), "General", listOf("b"))!!
        assertNull(CombinedCatalogReducer.create(first, "general", listOf("g")))
        val id = first.catalogs.single().id
        assertNull(CombinedCatalogReducer.rename(first, id, " "))
        assertNull(CombinedCatalogReducer.rename(first, "missing", "Other"))
        val renamed = CombinedCatalogReducer.rename(first, id, "  Tech  ")!!
        assertEquals("Tech", renamed.catalogs.single().name)
        assertNotEquals("General", renamed.catalogs.single().name)
    }

    @Test fun deletingCatalogDoesNotAffectOtherCatalogs() {
        val first = CombinedCatalogReducer.create(CombinedCatalogState(), "One", listOf("b"))!!
        val second = CombinedCatalogReducer.create(first, "Two", listOf("g"))!!
        val removedId = second.catalogs.last().id
        val after = CombinedCatalogReducer.delete(second, removedId)
        assertEquals(1, after.catalogs.size)
        assertEquals("One", after.catalogs.single().name)
        assertTrue(after.catalogs.none { it.id == removedId })
    }
}
