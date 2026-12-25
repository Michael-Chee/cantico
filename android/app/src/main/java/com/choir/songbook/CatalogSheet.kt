package com.choir.songbook

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * 歌本目录：按原书顺序列出「编号 · 曲名 · 页码」，可筛选，点某一行交给调用方跳转。
 * 歌本页和阅读页共用，避免两处各写一套列表。
 */
object CatalogSheet {

    fun show(activity: Activity, book: Book, onPick: (Song) -> Unit) {
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_catalog)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        dialog.findViewById<TextView>(R.id.cat_title).text = activity.getString(R.string.catalog_title)
        dialog.findViewById<TextView>(R.id.cat_sub).text =
            activity.getString(R.string.catalog_sub, book.title, book.songs.size)

        val list = dialog.findViewById<RecyclerView>(R.id.cat_list)
        val empty = dialog.findViewById<TextView>(R.id.cat_empty)
        val count = dialog.findViewById<TextView>(R.id.cat_count)
        val box = dialog.findViewById<EditText>(R.id.search)
        val clear = dialog.findViewById<View>(R.id.search_clear)

        val adapter = Adapter(book) { song ->
            dialog.dismiss()
            onPick(song)
        }
        list.layoutManager = LinearLayoutManager(activity)
        list.adapter = adapter

        fun render(items: List<Song>) {
            adapter.submit(items)
            count.text = activity.getString(R.string.catalog_count, items.size, book.songs.size)
            val none = items.isEmpty()
            list.visibility = if (none) View.GONE else View.VISIBLE
            empty.visibility = if (none) View.VISIBLE else View.GONE
        }

        render(book.songs)

        clear.setOnClickListener { box.text.clear() }
        box.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim().orEmpty()
                clear.visibility = if (q.isEmpty()) View.GONE else View.VISIBLE
                render(
                    if (q.isEmpty()) book.songs
                    else book.songs.filter {
                        it.title.contains(q, ignoreCase = true) || it.no.startsWith(q)
                    }
                )
            }
        })

        dialog.findViewById<View>(R.id.cat_close).setOnClickListener { dialog.dismiss() }
    }

    private class Adapter(
        private val book: Book,
        private val onPick: (Song) -> Unit
    ) : RecyclerView.Adapter<Adapter.VH>() {

        private var items: List<Song> = emptyList()

        fun submit(list: List<Song>) {
            items = list
            notifyDataSetChanged()
        }

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val no: TextView = v.findViewById(R.id.cat_no)
            val name: TextView = v.findViewById(R.id.cat_name)
            val page: TextView = v.findViewById(R.id.cat_page)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_catalog, parent, false))

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val song = items[position]
            holder.no.text = song.no
            holder.name.text = song.title
            holder.page.text = holder.itemView.context.getString(R.string.catalog_page, song.printedNumber())
            holder.itemView.setOnClickListener { onPick(song) }
        }
    }
}
