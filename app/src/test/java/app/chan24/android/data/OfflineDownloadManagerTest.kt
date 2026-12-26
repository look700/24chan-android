package app.chan24.android.data

import org.junit.Assert.assertEquals
import org.junit.Test

class OfflineDownloadManagerTest {
    @Test fun jobIdMatchesArchiveEntryKey() {
        val job = ArchiveDownloadJob("b", 123, "title", 1L)
        assertEquals("b/123", job.id)
    }

    @Test fun progressReflectsCompletedResources() {
        val job = ArchiveDownloadJob("b", 123, "title", 1L, completedFiles = 3, totalFiles = 4)
        assertEquals(0.75f, job.fraction, 0.0001f)
    }

    @Test fun progressIsZeroBeforeResourceCountIsKnown() {
        val job = ArchiveDownloadJob("b", 123, "title", 1L)
        assertEquals(0f, job.fraction, 0f)
    }

    @Test fun progressIsClampedWhenCompletedCountExceedsTotal() {
        val job = ArchiveDownloadJob("b", 123, "title", 1L, completedFiles = 9, totalFiles = 4)
        assertEquals(1f, job.fraction, 0f)
    }
}
