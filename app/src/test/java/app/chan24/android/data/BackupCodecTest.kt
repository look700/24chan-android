package app.chan24.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class BackupCodecTest {
    @Test
    fun roundTripsSupportedSharedPreferenceTypesAndOnlyAllowlistedStores() {
        val bytes = BackupCodec.encode(
            mapOf(
                "app-settings" to mapOf(
                    "theme" to "midnight",
                    "paranoia" to true,
                    "fontSize" to 17,
                    "lastRead" to 1234567890123L,
                    "scale" to 1.25f,
                    "hiddenBoards" to setOf("b", "g")
                ),
                "posting-drafts" to mapOf("draft:b/123" to "private text"),
                "offline-archives" to mapOf("entries.v1" to "physical file refs")
            ),
            createdAt = 42L
        )
        val decoded = BackupCodec.decode(bytes)
        assertEquals(42L, decoded.createdAt)
        assertEquals(1, decoded.stores.size)
        val values = decoded.stores.getValue("app-settings")
        assertEquals("midnight", values["theme"])
        assertEquals(true, values["paranoia"])
        assertEquals(17, values["fontSize"] as Int)
        assertEquals(1234567890123L, values["lastRead"] as Long)
        assertEquals(1.25f, values["scale"] as Float, 0f)
        assertEquals(setOf("b", "g"), values["hiddenBoards"])
    }

    @Test
    fun threadCollectionsAreIncludedInBackups() {
        val bytes = BackupCodec.encode(
            mapOf("thread-collections" to mapOf("collections" to "[{\"id\":\"one\",\"name\":\"Reading\"}]"))
        )
        val decoded = BackupCodec.decode(bytes)
        assertEquals(
            "[{\"id\":\"one\",\"name\":\"Reading\"}]",
            decoded.stores.getValue("thread-collections")["collections"]
        )
        assertTrue(BackupCodec.isAllowedKey("collections"))
    }

    @Test
    fun sensitiveAndPhysicalDataKeysAreNeverIncluded() {
        listOf(
            "passcode", "sessionCookie", "apiToken", "passwordValue",
            "offlineArchiveEntries", "offlineDownloadRecovery",
            "savedMediaEntries", "composeDraftLibrary", "appLogEntries",
            "draft.board", "fourChanDraft.board", "postSubmissionUncertain.board"
        ).forEach { assertFalse("Expected excluded: $it", BackupCodec.isAllowedKey(it)) }
        assertTrue(BackupCodec.isAllowedKey("catalogGrid"))
        assertTrue(BackupCodec.isAllowedKey("postName"))
    }

    @Test
    fun rejectsWrongApplicationFormatAndOversizedInput() {
        val wrongApp = """{"app":"other","format":1,"stores":{}}""".toByteArray()
        val wrongFormat = """{"app":"24chan","format":99,"stores":{}}""".toByteArray()
        listOf(wrongApp, wrongFormat).forEach {
            try {
                BackupCodec.decode(it)
                throw AssertionError("Expected IOException")
            } catch (_: IOException) {
            }
        }
        try {
            BackupCodec.decode(ByteArray(BackupCodec.MAX_BYTES + 1))
            throw AssertionError("Expected IOException")
        } catch (_: IOException) {
        }
    }

    @Test
    fun rejectsUnknownStoreAndMalformedValueTypes() {
        val unknown = """{"app":"24chan","format":1,"stores":{"unknown":{"x":{"type":"string","value":"a"}}}}""".toByteArray()
        val malformed = """{"app":"24chan","format":1,"stores":{"app-settings":{"x":{"type":"not-real","value":"a"}}}}""".toByteArray()
        listOf(unknown, malformed).forEach {
            try {
                BackupCodec.decode(it)
                throw AssertionError("Expected IOException")
            } catch (_: IOException) {
            } catch (_: RuntimeException) {
                // A malformed JSON value must never be accepted as a partial restore.
            }
        }
    }
}
