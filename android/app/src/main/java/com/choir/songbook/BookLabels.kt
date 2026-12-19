package com.choir.songbook

import android.content.Context
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan

/**
 * 书名 + 堂区。堂区另起一行、字号略小、颜色弱化，避免长书名被挤掉；
 * 没有堂区的歌本补一行「内置歌本」，保持书架卡片高度一致。
 */
fun bookLabelWithParish(context: Context, book: Book): CharSequence {
    val second = book.parish.ifBlank {
        if (BookStore.isBuiltIn(context, book.id)) "内置歌本" else ""
    }
    if (second.isBlank()) return book.title
    val text = "${book.title}\n$second"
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
