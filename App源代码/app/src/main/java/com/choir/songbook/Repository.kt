package com.choir.songbook

/**
 * 歌本与歌曲数据。真实歌名与起始页码来自 PDF 书签，经单调性清洗修正。
 * page 为该歌在对应 PDF 中的起始页（1-based）；扫描本无书签，按页浏览。
 */
data class Song(
    val no: String,
    val title: String,
    val pages: Int = 1,
    val scan: Boolean = false,
    val page: Int = 1,
    var fav: Boolean = false,
    var note: String = ""
)

/** 驱动封面、书内列表与设置页的展示元信息；所有字段都有默认值以保证兼容。 */
data class BookUiMeta(
    val coverText: String = "",
    val coverColor: Int = 0xFF2F4858.toInt(),
    val badgeMode: String = "no_last2",
    val labelTemplate: String = "",
    val settingsStatus: String = "songs",
    val settingsLabel: String = "",
    /** 书上印刷页码与内置页图的差值（印刷页 = 内置页 + 该值）；null 表示两者一致。 */
    val printedOffset: Int? = null,
    /** 跨页歌本：每个内置页（整张跨页图）左半页的印刷页码，0 表示该页不是正文；为空则不使用。 */
    val leftPages: List<Int> = emptyList(),
    /** 与曲目列表一一对应的印刷页码（目录上印的页码）；为空则按 printedPage() 换算。 */
    val songPrinted: List<Int> = emptyList()
) {
    /** 某个内置页对应的印刷页码：优先用跨页页码表，否则用固定差值。 */
    fun printedPage(page: Int): Int {
        leftPages.getOrNull(page - 1)?.takeIf { it > 0 }?.let { return it }
        return page + (printedOffset ?: 0)
    }
}

data class Book(
    val id: String,
    val title: String,
    val desc: String,
    val pages: Int,
    val pdfKey: String,
    val songs: List<Song>,
    val ui: BookUiMeta = BookUiMeta()
)

/**
 * 兼容门面：数据实体已迁移到 [BooksData] / [BookCatalog]，
 * 这里保留原有 API 以少改调用点。init 中的默认收藏/笔记注入逻辑原样保留。
 */
object SongRepository {

    val books: List<Book>
        get() = BookCatalog.books

    val allSongs: List<Song>
        get() = BookCatalog.allSongs

    /** 找到歌曲所属歌本（内部按 no 索引，不依赖 Song 的全字段相等）。 */
    fun bookOf(song: Song): Book? = BookCatalog.bookOf(song)

    init {
        listOf("爱的真谛", "耶稣我爱你", "我愿意").forEach { t ->
            allSongs.firstOrNull { it.title == t }?.fav = true
        }
        allSongs.firstOrNull { it.title == "爱的真谛" }?.note = "副歌进得整齐一点，第二段女生声部注意气口。"
    }
}
