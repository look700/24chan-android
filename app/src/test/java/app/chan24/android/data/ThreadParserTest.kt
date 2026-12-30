package app.chan24.android.data

import app.chan24.android.domain.MediaKind
import org.junit.Assert.*
import kotlinx.serialization.json.*
import org.junit.Test

class ThreadParserTest {
    @Test fun parsesTwoChanPostsAndPreservesRichHtmlAndMetadata() {
        val payload = """{"threads":[{"posts":[
          {"num":"100","op":"1","subject":"<b>Тема</b>","name":"Аноним ID: ABC123",
           "date":"25.12.26","timestamp":"1798200000","comment":"<p>Привет &amp; мир</p><br><a data-num=\"99\">ответ</a> >>101",
           "likes":"4","dislikes":1,"poster_id":"poster-1","country":"RU",
           "icon":"<img src=\"/icons/flags/ru.gif\">",
           "files":[{"path":"/src/a.webp","thumbnail":"/thumb/a.jpg","fullname":"a.webp","size":"256","width":640,"height":480}]},
          {"num":101,"op":0,"name":"Anonymous","comment":"<span class=\"spoiler\">секрет</span> >>100"}
        ]}]}"""
        val posts = ThreadParser.parseTwoChan(payload)
        assertEquals(listOf(100, 101), posts.map { it.number })
        val op = posts.first()
        assertTrue(op.isOriginalPost)
        assertEquals("Тема", op.subject)
        assertEquals("Аноним", op.name)
        assertEquals("poster-1", op.posterId)
        assertEquals("Привет & мир\n\nответ >>101", op.plainText)
        assertTrue(op.html.contains("<a data-num="))
        assertEquals(listOf(99, 101), op.references)
        assertEquals(4, op.likes)
        assertEquals("RU", op.countryCode)
        assertEquals("/icons/flags/ru.gif", op.flagPath)
        assertEquals(1, op.files.size)
        assertEquals(MediaKind.IMAGE, op.files.single().kind)
    }

    @Test fun parsesFourChanThreadAndMapsFilesAndQuoteLinks() {
        val payload = """{"posts":[
          {"no":200,"sub":"Hello","name":"Anonymous","now":"Today","time":1700000000,
           "com":"<span class=\"quote\">sage</span><br>>>201","tim":12345,"ext":".webm",
           "filename":"clip","fsize":2048,"w":1280,"h":720,"trip":"!!trip","id":"ABCD","country":"US"},
          {"no":201,"com":"reply","filedeleted":1,"tim":9,"ext":".jpg"}
        ]}"""
        val posts = ThreadParser.parseFourChan(payload, "4:g")
        assertEquals(listOf(200, 201), posts.map { it.number })
        assertTrue(posts.first().isOriginalPost)
        assertEquals("sage\n>>201", posts.first().plainText)
        assertEquals(listOf(201), posts.first().references)
        val file = posts.first().files.single()
        assertEquals("https://i.4cdn.org/g/12345.webm", file.path)
        assertEquals(MediaKind.VLC, file.kind)
        assertEquals(2, file.sizeKb)
        assertTrue(posts.last().files.isEmpty())
        assertEquals("ABCD", posts.first().posterId)
    }

    @Test fun decodesNumericAndNamedEntitiesAndKeepsParagraphBreaks() {
        assertEquals("A & B\nC … 😀", ThreadParser.cleanHtml("A &amp; B</p>C &hellip; &#x1F600;"))
    }

    @Test fun ignoresInvalidPostNumbersAndDeduplicatesByNumber() {
        val payload = """{"posts":[{"num":0},{"num":4,"comment":"first"},{"num":"4","comment":"duplicate"}]}"""
        assertEquals(listOf(4), ThreadParser.parseTwoChan(payload).map { it.number })
    }


    @Test fun parsesIncrementalTwoChanPostsWithoutRequiringNonEmptyDelta() {
        val delta = """{"result":1,"posts":[{"num":10,"comment":"edited"},{"num":12,"comment":"new"}]}"""
        val posts = ThreadParser.parseTwoChanDelta(delta)
        assertEquals(listOf(10, 12), posts.map { it.number })
        assertEquals("edited", posts.first().plainText)
        assertTrue(ThreadParser.parseTwoChanDelta("""{"result":1,"posts":[]}""").isEmpty())
    }

    @Test fun incrementalDuplicateBoundaryUsesNewestPost() {
        val delta = """{"result":1,"posts":[{"num":10,"comment":"stale"},{"num":10,"comment":"latest"},{"num":12,"comment":"new"}]}"""
        val posts = ThreadParser.parseTwoChanDelta(delta)
        assertEquals(listOf(10, 12), posts.map { it.number })
        assertEquals("latest", posts.first().plainText)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsFailedIncrementalTwoChanParserResult() {
        ThreadParser.parseTwoChanDelta("""{"result":0,"posts":[]}""")
    }

    @Test fun mergesTwoChanIncrementalPostsByNumberAndRefreshesBoundaryPost() {
        val existing = """{"threads":[{"posts":[{"num":10,"comment":"old"},{"num":11,"comment":"keep"}]}]}"""
        val delta = """{"result":1,"posts":[{"num":10,"comment":"updated"},{"num":12,"comment":"new"}]}"""
        val merged = ThreadRemoteDataSource(HttpClient()).mergeTwoChan(existing, delta)
        val posts = ThreadParser.parseTwoChan(merged)
        assertEquals(listOf(10, 11, 12), posts.map { it.number })
        assertEquals("updated", posts.first().plainText)
        assertEquals("keep", posts[1].plainText)
    }

    @Test fun preservesTwoChanEnvelopeAndThreadMetadataWhenMerging() {
        val existing = """{"board":"b","threads":[{"thread_meta":"keep","posts":[{"num":10}]},{"other_thread":true}],"extra":7}"""
        val delta = """{"result":1,"posts":[{"num":11}]}"""
        val merged = Json.parseToJsonElement(ThreadRemoteDataSource(HttpClient()).mergeTwoChan(existing, delta)).jsonObject
        assertEquals("b", merged["board"]?.jsonPrimitive?.content)
        assertEquals("7", merged["extra"]?.jsonPrimitive?.content)
        val threads = merged["threads"]!!.jsonArray
        assertEquals("keep", threads[0].jsonObject["thread_meta"]?.jsonPrimitive?.content)
        assertEquals(true, threads[1].jsonObject["other_thread"]?.jsonPrimitive?.boolean)
        assertEquals(listOf(10, 11), ThreadParser.parseTwoChan(merged.toString()).map { it.number })
    }

    @Test fun rejectsFailedTwoChanIncrementalResponse() {
        val existing = """{"threads":[{"posts":[{"num":10}]}]}"""
        val delta = """{"result":0,"posts":[{"num":11}]}"""
        try {
            ThreadRemoteDataSource(HttpClient()).mergeTwoChan(existing, delta)
            fail("Expected failed incremental result to be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected: callers must fall back to a full response.
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnnamespacedFourChanBoard() {
        ThreadParser.parseFourChan("""{"posts":[]}""", "g")
    }
}
