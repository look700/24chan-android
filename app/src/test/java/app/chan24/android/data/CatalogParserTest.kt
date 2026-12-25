package app.chan24.android.data

import app.chan24.android.domain.CatalogSort
import app.chan24.android.domain.CatalogThread
import org.junit.Assert.*
import org.junit.Test

class CatalogParserTest {
    @Test fun parsesTwoChanCatalogAndFlexibleNumericStrings() {
        val payload = """{"threads":[
          {"num":"101","subject":"<b>Тема</b>","comment":"Текст<br>вторая строка",
           "posts_count":"12","files_count":2,"views":"99","timestamp":"1700000000",
           "files":[{"path":"/src/a.jpg","thumbnail":"/thumb/a.jpg","fullname":"a.jpg","size":"256","width":640,"height":480}]},
          {"num":102,"posts_count":1,"files_count":0}
        ]}"""
        val threads = CatalogParser.parseTwoChan(payload)
        assertEquals(2, threads.size)
        val first = threads.first()
        assertEquals(101, first.id)
        assertEquals("Тема", first.subject)
        assertEquals("Текст\nвторая строка", first.comment)
        assertEquals(12, first.postsCount)
        assertEquals(99, first.views)
        assertEquals(1, first.attachments.size)
        assertEquals(256, first.attachments.single().sizeKb)
        assertEquals("Тема", first.title)
    }

    @Test fun acceptsArrayAndDropsInvalidOrDuplicateThreadNumbers() {
        val payload = """[{"num":7},{"num":7},{"num":0},{"subject":"missing number"}]"""
        assertEquals(listOf(7), CatalogParser.parseTwoChan(payload).map { it.id })
    }

    @Test fun parsesFourChanPagesAndBuildsAttachmentUrlsAndCounts() {
        val payload = """[
          {"page":1,"threads":[
            {"no":123,"sub":"Hello","com":"<span>world</span>","replies":8,"images":3,"time":1700000000,
             "tim":456,"ext":".jpg","filename":"photo","fsize":2048,"w":800,"h":600},
            {"no":124,"replies":0,"images":0}
          ]},
          {"page":2,"threads":[{"no":125,"replies":2,"images":1,"tim":777,"ext":".png","fsize":1024}]}
        ]"""
        val threads = CatalogParser.parseFourChan(payload, "4:g")
        assertEquals(listOf(123, 124, 125), threads.map { it.id })
        val first = threads.first()
        assertEquals(9, first.postsCount)
        assertEquals(4, first.filesCount)
        assertEquals("https://i.4cdn.org/g/456.jpg", first.attachments.single().url)
        assertEquals("https://i.4cdn.org/g/456s.jpg", first.attachments.single().thumbnailUrl)
        assertEquals(2, first.attachments.single().sizeKb)
        assertEquals(0, first.views)
    }

    @Test fun sortsByRepliesFilesViewsAndThreadNumber() {
        val threads = listOf(
            CatalogThread(10, "", "", emptyList(), 3, 8, 20, 0),
            CatalogThread(30, "", "", emptyList(), 9, 2, 5, 0),
            CatalogThread(20, "", "", emptyList(), 9, 2, 30, 0)
        )
        assertEquals(listOf(30, 20, 10), CatalogSort.REPLIES.order(threads).map { it.id })
        assertEquals(listOf(10, 30, 20), CatalogSort.FILES.order(threads).map { it.id })
        assertEquals(listOf(20, 10, 30), CatalogSort.VIEWS.order(threads).map { it.id })
        assertEquals(listOf(30, 20, 10), CatalogSort.NEWEST.order(threads).map { it.id })
        assertEquals(listOf(10, 20, 30), CatalogSort.BUMP.order(threads, ascending = true).map { it.id })
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMalformedFourChanBoardId() {
        CatalogParser.parseFourChan("[]", "g")
    }
}
