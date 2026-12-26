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
            val table = """
                Тематика|au:Автомобили,bi:Велосипеды,biz:Бизнес,bo:Книги,c:Комиксы,cc:Криптовалюты,em:Другие страны,fa:Мода и стиль,fiz:Физкультура,fl:Ин.языки,ftb:Футбол,hi:История,me:Медицина,mg:Магия,mlp:Пони,mo:Мотоциклы,mov:Фильмы,mu:Музыка,ne:Животные,psy:Психология,re:Религия,sci:Наука,sf:Науч. фантастика,kpop:K-Pop,sn:Паранормальное,sp:Спорт,spc:Космос,tv:Сериалы,un:Образование,w:Оружие,wh:Warhammer,wm:Военная техника,wp:Обои и хайрез,zog:Теории заговора
                Творчество|de:Дизайн,di:Столовая,diy:Хобби,izd:Графомания,mus:Музыканты,pa:Живопись,p:Фотография,wrk:Работа
                Политика и новости|po:Политика,news:Новости,int:International,hry:Х Р Ю
                Техника и софт|ai:Искусственный интеллект,gd:Gamedev,hw:Комп. железо,mobi:Моб. устройства,pr:Программирование,ra:Радиотехника,s:Программы,t:Техника
                Игры|bg:Настольные игры,cg:Консоли,es:Бесконечное лето,gacha:Гача-игры,gsg:Grand Strategy Games,ruvn:RU виз.новеллы,tes:The Elder Scrolls,v:Video Games,vg:Video Games General,wr:Текстовые РПГ
                Взрослым (18+)|gg:Красивые девушки,sex:Секс и отношения,fag:Фагготрия
                Японская культура|a:Аниме,fd:Фэндом,ja:Японская культура,ma:Манга,vn:Виз-ые новеллы
                Разное (18+)|d:Дискуссии о Два.ч,b:Бред,soc:Общение,media:Анимация,r:Реквесты,rf:Убежище,o:Рисовач,man:Мужикач,nf:NeuroFap
            """.trimIndent()
            val seen = mutableSetOf<String>()
            table.lineSequence().flatMap { line ->
                val parts = line.split('|', limit = 2)
                if (parts.size != 2) emptySequence() else {
                    val category = parts[0].trim()
                    parts[1].split(',').asSequence().mapNotNull { entry ->
                        val pair = entry.split(':', limit = 2)
                        if (pair.size != 2 || !seen.add(pair[0])) null else Board(
                            id = pair[0],
                            name = pair[1],
                            category = category,
                            info = "",
                            service = BoardService.TWO_CHAN,
                            isNsfw = category.contains("18+", ignoreCase = true)
                        )
                    }
                }
            }.toList()
        }
    }
}

data class CachedBoardCatalog(val boards: List<Board>, val usingFallbackTwoChan: Boolean)

interface BoardRepository {
    suspend fun cachedBoards(): CachedBoardCatalog
    suspend fun refreshBoards(service: BoardService): List<Board>
}
