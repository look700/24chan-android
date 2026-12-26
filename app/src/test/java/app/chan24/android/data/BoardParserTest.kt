package app.chan24.android.data

import app.chan24.android.domain.BoardService
import app.chan24.android.domain.Board
import org.junit.Assert.*
import org.junit.Test

class BoardParserTest {
    @Test fun builtInFallbackIsNonEmptyTwoChanOnlyAndHasAdultFlags() {
        val fallback = Board.fallback
        assertTrue(fallback.isNotEmpty())
        assertEquals(fallback.size, fallback.map { it.id }.distinct().size)
        assertTrue(fallback.all { it.service == BoardService.TWO_CHAN })
        assertTrue(fallback.any { it.id == "b" && it.isNsfw })
        assertTrue(fallback.any { it.id == "vg" && !it.isNsfw })
    }

    @Test fun builtInFallbackMatchesTheIOSBoardDirectory() {
        val ids = Board.fallback.map(Board::id).toSet()
        assertTrue(ids.containsAll(setOf("em", "fiz", "fl", "ftb", "mlp", "kpop", "spc", "hry", "ra", "es", "gsg", "tes", "wr", "zog")))
        assertEquals("Тематика", Board.fallback.first().category)
        assertTrue(Board.fallback.indexOfFirst { it.id == "gg" } < Board.fallback.indexOfFirst { it.id == "a" })
        assertEquals("Взрослым (18+)", Board.fallback.first { it.id == "gg" }.category)
        assertEquals("Японская культура", Board.fallback.first { it.id == "a" }.category)
    }

    @Test fun parsesTwoChanArrayAndFlexibleLikeFlag() {
        val payload = """[
          {"id":"b","name":"Бред","category":"Общее","enable_likes":1},
          {"id":"vg","name":"Видеоигры","category":"Игры","enable_likes":false},
          {"id":"sex","name":"18+","category":"Для взрослых (18+)"}
        ]"""
        val boards = BoardParser.parseTwoChan(payload)
        assertEquals(3, boards.size)
        assertEquals(BoardService.TWO_CHAN, boards.first { it.id == "b" }.service)
        assertTrue(boards.first { it.id == "b" }.supportsLikes)
        assertTrue(boards.first { it.id == "sex" }.isNsfw)
    }

    @Test fun parsesGroupedTwoChanObjectAndRejectsEmptyIds() {
        val payload = """{"general":[{"id":"b","name":"Бред","category":"Общее"}],
          "games":[{"id":"vg","name":"Игры","category":"Игры"},{"name":"invalid"}]}"""
        val boards = BoardParser.parseTwoChan(payload)
        assertEquals(listOf("b", "vg"), boards.map { it.id }.sorted())
    }

    @Test fun prefixesFourChanIdsAndKeepsSameNamedBoardsDistinct() {
        val payload = """{"boards":[{"board":"b","title":"Random","ws_board":0},
          {"board":"g","title":"Technology","ws_board":1}]}"""
        val boards = BoardParser.parseFourChan(payload)
        assertEquals(listOf("4:b", "4:g"), boards.map { it.id }.sorted())
        assertTrue(boards.first { it.id == "4:b" }.isNsfw)
        assertFalse(boards.first { it.id == "4:g" }.isNsfw)
        assertEquals(BoardService.FOUR_CHAN, boards.first().service)
    }

    @Test fun fourChanCategoriesFollowTheIOSOrder() {
        val boards = BoardParser.parseFourChan("""{"boards":[
          {"board":"r","title":"Adult","ws_board":0},
          {"board":"v","title":"Games","ws_board":1},
          {"board":"a","title":"Anime","ws_board":1}
        ]}""")
        assertEquals(listOf("Японская культура", "Игры", "Для взрослых (18+)"), boards.map(Board::category))
    }

    @Test fun unsafeFourChanBoardIsMovedToAdultCategory() {
        val boards = BoardParser.parseFourChan("""{"boards":[{"board":"g","title":"Technology","ws_board":0}]}""")
        assertEquals("Для взрослых (18+)", boards.single().category)
        assertTrue(boards.single().isNsfw)
    }

    @Test fun decodesNumericAndNamedHtmlEntitiesInBoardMetadata() {
        val board = BoardParser.parseFourChan("""{"boards":[{"board":"g","title":"A&nbsp;&#x27;B","meta_description":"One &hellip; two"}]}""").single()
        assertEquals("A 'B", board.name)
        assertEquals("One … two", board.info)
    }

    @Test fun stripsBasicHtmlFromBoardMetadata() {
        val payload = """{"boards":[{"board":"g","title":"<b>Technology</b>",
          "meta_description":"Talk &amp; discuss"}]}"""
        val board = BoardParser.parseFourChan(payload).single()
        assertEquals("Technology", board.name)
        assertEquals("Talk & discuss", board.info)
    }
}
