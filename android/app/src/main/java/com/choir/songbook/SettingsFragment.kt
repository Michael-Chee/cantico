package com.choir.songbook

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment

class SettingsFragment : Fragment(R.layout.fragment_settings) {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val prefs = requireContext().getSharedPreferences("reading", 0)
        view.findViewById<android.widget.CompoundButton>(R.id.keep_on).apply {
            isChecked = prefs.getBoolean("keep_on", true)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("keep_on", on).apply() }
        }
        view.findViewById<TextView>(R.id.set_books_status).text = getString(
            R.string.settings_books_sub, SongRepository.books.size, SongRepository.allSongs.size
        )
        view.findViewById<View>(R.id.set_books).setOnClickListener { detail(InventoryFragment()) }
        view.findViewById<View>(R.id.set_books_manager).setOnClickListener {
            Motion.push(requireActivity(), Intent(requireContext(), BookManagerActivity::class.java))
        }
        view.findViewById<View>(R.id.set_offline).setOnClickListener { detail(OfflineFragment()) }
        view.findViewById<View>(R.id.set_about).setOnClickListener { detail(AboutFragment()) }
        val status = view.findViewById<TextView>(R.id.set_update_status)
        status.text = getString(R.string.settings_update_sub, BuildConfig.VERSION_NAME)
        view.findViewById<View>(R.id.set_update).setOnClickListener {
            AppUpdate.checkManual(requireActivity()) { status.text = it }
        }
    }

    private fun detail(page: Fragment) {
        val fm = parentFragmentManager
        if (fm.isStateSaved || fm.backStackEntryCount > 0 || isHidden) return
        fm.beginTransaction()
            .setCustomAnimations(R.anim.slide_in_right, R.anim.fade_out_150, R.anim.fade_in_150, R.anim.slide_out_right)
            .hide(this).add(R.id.fragment_container, page)
            .addToBackStack(null).commit()
    }
}

abstract class SettingDetail(private val heading: Int, private val content: Int) :
    Fragment(R.layout.fragment_setting_detail) {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        view.findViewById<TextView>(R.id.detail_title).setText(heading)
        view.findViewById<View>(R.id.back).setOnClickListener { parentFragmentManager.popBackStack() }
        val column = view.findViewById<LinearLayout>(R.id.detail_content)
        layoutInflater.inflate(content, column, true)
    }
}

class AboutFragment : SettingDetail(R.string.settings_about, R.layout.detail_about) {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.findViewById<TextView>(R.id.version_name).text = "版本 ${BuildConfig.VERSION_NAME}"
    }
}

class OfflineFragment : SettingDetail(R.string.settings_offline, R.layout.detail_offline)

class InventoryFragment : SettingDetail(R.string.settings_books, R.layout.detail_books) {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val column = view.findViewById<LinearLayout>(R.id.set_import_container)
        SongRepository.books.forEachIndexed { i, book ->
            // 未安装的歌本不在这里列，统一到「歌本管理」安装，避免点进去是空白页。
            val available = BookStore.isBuiltIn(requireContext(), book.id) ||
                BookStore.installed(requireContext(), book.id) != null
            if (!available) return@forEachIndexed
            val row = layoutInflater.inflate(R.layout.item_setting_book, column, false)
            row.findViewById<TextView>(R.id.setting_book_label).text = bookLabelWithParish(requireContext(), book)
            row.findViewById<TextView>(R.id.setting_book_status).text = "${book.songs.size} 首 · ${book.pages} 页"
            row.setOnClickListener {
                Motion.push(requireActivity(), Intent(requireContext(), BookActivity::class.java).putExtra("book_index", i))
            }
            column.addView(row)
        }
    }
}
