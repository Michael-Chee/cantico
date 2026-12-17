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
    /** 歌本所属堂区/教区，如「北京南堂」；没有则为空。 */
    val parish: String = "",
    val pages: Int,
    val pdfKey: String,
    val songs: List<Song>,
    val ui: BookUiMeta = BookUiMeta()
) {
    /**
     * no → 曲目下标。printedNumber() 原来用 songs.indexOfFirst 全表扫描，
     * 列表滚动和按页码搜索会退化成 O(n²)；这里一次建表，查询降到 O(1)。
     */
    val songIndex: Map<String, Int> = songs.mapIndexed { index, song -> song.no to index }.toMap()
}

/**
 * 歌本数据来自 [BookCatalog]。收藏与笔记只读取用户本机数据。
 */
object SongRepository {

    val books: List<Book>
        get() = BookCatalog.books

    val allSongs: List<Song>
        get() = BookCatalog.allSongs

    /** 找到歌曲所属歌本（内部按 no 索引，不依赖 Song 的全字段相等）。 */
    fun bookOf(song: Song): Book? = BookCatalog.bookOf(song)

}
