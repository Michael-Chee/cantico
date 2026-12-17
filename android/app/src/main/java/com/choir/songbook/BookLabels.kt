package com.choir.songbook

import android.content.Context
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan

/**
 * 书名 + 堂区。堂区另起一行、字号略小、颜色弱化，避免长书名被挤掉；
 * 没有堂区的歌本只返回书名本身。
 */
fun bookLabelWithParish(context: Context, book: Book): CharSequence {
    if (book.parish.isBlank()) return book.title
    val text = "${book.title}\n${book.parish}"
    val start = book.title.length + 1
    return SpannableString(text).apply {
        setSpan(RelativeSizeSpan(0.8f), start, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(
            ForegroundColorSpan(context.getColor(R.color.muted)),
            start,
            text.length,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
    }
}
