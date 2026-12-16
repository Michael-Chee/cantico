package com.choir.songbook

import android.util.Log

/** 启动自检结果。errors 为空表示全部书可用；否则 skippedBookIds 中的书在 release 构建被跳过。 */
data class ValidationReport(
    val ok: Boolean,
    val errors: List<String>,
    val skippedBookIds: Set<String>
)

/**
 * 歌本目录：持有编译期生成的书单，负责启动自检与按 no 反查书。
 *
 * 设计约束：
 *  - no 是 annotations.json 的持久化主键，bookOf 绝不能再依赖 Song 的 data class
 *    equals（fav/note 是可变字段，同名歌曲也会造成误判），改为 no → Book 索引。
 *  - 自检失败时 debug 抛异常便于暴露，release 仅记录日志并跳过冲突书；
 *    本类从不读写 annotations.json，任何回退路径都不会触碰用户标注。
 */
object BookCatalog {

    private const val TAG: String = "BookCatalog"

    private val rawBooks: List<Book> = BooksData.books

    val validationReport: ValidationReport by lazy { validate(rawBooks) }

    /** 实际对外书单：正常情况与配置顺序一致（b1、b2、新书追加在后）。 */
    val books: List<Book> = run {
        val report: ValidationReport = validationReport
        if (!report.ok && BuildConfig.DEBUG) {
            throw IllegalStateException(
                "歌本数据自检失败（debug 构建）：" + report.errors.joinToString("; ")
            )
        }
        if (!report.ok) {
            Log.e(TAG, "歌本数据自检失败，release 构建跳过冲突书：" + report.errors.joinToString("; "))
            rawBooks.filterNot { it.id in report.skippedBookIds }
        } else {
            rawBooks
        }
    }

    val allSongs: List<Song> = books.flatMap { it.songs }

    /** 按 no 建立稳定索引；等价于按段位反查，但不依赖任何可变字段。 */
    val bookByNoPrefix: Map<String, Book> = buildMap {
        books.forEach { book ->
            book.songs.forEach { song -> put(song.no, book) }
        }
    }

    /** 找到歌曲所属歌本；传回的 Song 即使 fav/note 已变化也能正确命中。 */
    fun bookOf(song: Song): Book? = bookByNoPrefix[song.no]

    /** 对外暴露当前自检报告，供设置页/日志排查使用。 */
    fun validate(): ValidationReport = validationReport

    private fun validate(source: List<Book>): ValidationReport {
        val errors = mutableListOf<String>()
        val skipped = mutableSetOf<String>()

        // 1) no 全局唯一：这是防止跨书标注互相串写的最后一道闸。
        val seenNo = HashSet<String>()
        source.forEach { book ->
            book.songs.forEach { song ->
                if (!seenNo.add(song.no)) {
                    errors.add("no 重复：${song.no}（${book.id} / ${song.title}）")
                    skipped.add(book.id)
                }
            }
        }

        // 2) 段位不重叠：任意两本书的 no 数值区间不得相交。
        val ranges = source.mapNotNull { book ->
            val numbers = book.songs.mapNotNull { it.no.toIntOrNull() }
            if (numbers.isEmpty()) null else Triple(book.id, numbers.minOrNull()!!, numbers.maxOrNull()!!)
        }
        for (i in ranges.indices) {
            for (j in i + 1 until ranges.size) {
                val a = ranges[i]
                val b = ranges[j]
                if (a.second <= b.third && b.second <= a.third) {
                    errors.add("no 段位重叠：${a.first}[${a.second},${a.third}] 与 ${b.first}[${b.second},${b.third}]")
                    skipped.add(a.first)
                    skipped.add(b.first)
                }
            }
        }

        // 3) 页范围合法：page 已是最终物理页，运行时不做任何换算。
        source.forEach { book ->
            book.songs.forEach { song ->
                if (song.page < 1 || song.page + song.pages - 1 > book.pages) {
                    errors.add(
                        "${book.id} 页范围非法：${song.no} ${song.title} page=${song.page} pages=${song.pages} total=${book.pages}"
                    )
                    skipped.add(book.id)
                }
            }
        }

        // 4) pdfKey 唯一（资产目录与 pdfKey 同名；资产存在性由 offline check_assets.py 校验）。
        val seenKey = HashSet<String>()
        source.forEach { book ->
            if (!seenKey.add(book.pdfKey)) {
                errors.add("pdfKey 重复：${book.pdfKey}")
                skipped.add(book.id)
            }
        }

        return ValidationReport(errors.isEmpty(), errors.toList(), skipped.toSet())
    }
}
