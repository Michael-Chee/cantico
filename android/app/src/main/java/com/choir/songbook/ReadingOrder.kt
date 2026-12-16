package com.choir.songbook

/** 同一首可多次出现，同一张谱也可能属于不同曲目。用歌单中的位置区分每次演唱。 */
class ReadingOrder(val plan: Liturgy) {
    data class Sheet(val index: Int, val song: Song, val source: Book, val page: Int)

    val sheets = buildList {
        plan.tracks.forEachIndexed { i, track ->
            val song = track.song ?: return@forEachIndexed
            val book = SongRepository.bookOf(song) ?: return@forEachIndexed
            repeat(song.pages) { offset -> add(Sheet(i, song, book, song.page + offset)) }
        }
    }
    val starts = sheets.indices.filter { sheets[it].page == sheets[it].song.page }
    fun first(index: Int) = starts.firstOrNull { sheets[it].index >= index } ?: 0

    fun labels() = starts.map { position ->
        val item = sheets[position]
        val part = plan.tracks[item.index].part
        "${item.index + 1}. " + (if (part.isBlank()) "" else "$part · ") + item.song.title
    }.toTypedArray()
}
