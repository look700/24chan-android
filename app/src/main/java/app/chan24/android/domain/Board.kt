package app.chan24.android.domain

enum class BoardService { TWO_CHAN, FOUR_CHAN }

data class Board(
    val id: String,
    val name: String,
    val category: String,
    val info: String,
    val service: BoardService,
    val isNsfw: Boolean,
    val supportsLikes: Boolean = false
) {
    companion object {
        /** Built-in 2ch directory used when neither network nor a valid disk cache is available. */
        val fallback: List<Board> by lazy {
            val groups = listOf(
                "Тематика" to "au:Автомобили,bi:Велосипеды,biz:Бизнес,bo:Книги,c:Комиксы,cc:Криптовалюты,fa:Мода и стиль,hi:История,me:Медицина,mov:Фильмы,mu:Музыка,ne:Животные,psy:Психология,sci:Наука,sf:Научная фантастика,sp:Спорт,tv:Сериалы,un:Образование,w:Оружие",
                "Творчество" to "de:Дизайн,diy:Хобби,izd:Графомания,mus:Музыканты,pa:Живопись,p:Фотография,wrk:Работа",
                "Политика и новости" to "po:Политика,news:Новости,int:International",
                "Техника и софт" to "ai:Искусственный интеллект,gd:Gamedev,hw:Компьютерное железо,mobi:Мобильные устройства,pr:Программирование,s:Программы,t:Техника",
                "Игры" to "bg:Настольные игры,cg:Консоли,gacha:Гача-игры,v:Video Games,vg:Video Games General",
                "Японская культура" to "a:Аниме,fd:Фэндом,ja:Японская культура,ma:Манга,vn:Визуальные новеллы",
                "Взрослым (18+)" to "gg:Красивые девушки,sex:Секс и отношения,fag:Фагготрия",
                "Разное (18+)" to "d:Дискуссии о Два.ч,b:Бред,soc:Общение,media:Анимация,r:Реквесты,rf:Убежище,o:Рисовач,man:Мужикач,nf:NeuroFap"
            )
            groups.flatMap { (category, entries) ->
                entries.split(",").mapNotNull { entry ->
                    val parts = entry.split(":", limit = 2)
                    if (parts.size != 2) null else Board(
                        id = parts[0], name = parts[1], category = category, info = "",
                        service = BoardService.TWO_CHAN,
                        isNsfw = category.contains("18+", ignoreCase = true)
                    )
                }
            }.distinctBy(Board::id)
        }
    }
}

data class CachedBoardCatalog(val boards: List<Board>, val usingFallbackTwoChan: Boolean)

interface BoardRepository {
    suspend fun cachedBoards(): CachedBoardCatalog
    suspend fun refreshBoards(service: BoardService): List<Board>
}
