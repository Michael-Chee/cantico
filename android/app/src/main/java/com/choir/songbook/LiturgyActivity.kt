package com.choir.songbook

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LiturgyActivity : AppCompatActivity() {
    private lateinit var plan: Liturgy
    private val rows = mutableListOf<Selection>()
    private val adapter = Tracks()
    private val drag = ItemTouchHelper(DragCallback())
    private val export = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri == null) return@registerForActivityResult
        val data = plan.encode()
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { requireNotNull(contentResolver.openOutputStream(uri, "wt")).use { it.write(data) } }.isSuccess
            }
            message(if (ok) "歌单已保存" else "保存失败，请检查位置与可用空间")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_liturgy)
        val list = findViewById<RecyclerView>(R.id.plan_rows)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        drag.attachToRecyclerView(list)
        findViewById<View>(R.id.back).setOnClickListener { Motion.pop(this) }
        findViewById<View>(R.id.add_songs).setOnClickListener { pick() }
        findViewById<View>(R.id.start_plan).setOnClickListener { read(0) }
        findViewById<View>(R.id.manage_plan).setOnClickListener { manage() }
        findViewById<View>(R.id.share_plan).setOnClickListener {
            MaterialAlertDialogBuilder(this).setTitle("分享礼仪歌单")
                .setItems(arrayOf("分享文字清单", "分享歌单文件 · 团员可导入", "保存歌单文件到本地")) { _, i ->
                    when (i) {
                        0 -> sharePlan(plan, false)
                        1 -> sharePlan(plan, true)
                        2 -> export.launch(plan.name.asFileStem() + ".cantico")
                    }
                }.setNegativeButton(R.string.cancel, null).show()
        }
    }

    override fun onStart() {
        super.onStart()
        val loaded = LiturgyStore.load(this, intent.getStringExtra("plan").orEmpty())
        if (loaded == null) { message("无法读取这份歌单"); finish(); return }
        render(loaded)
    }

    private fun render(data: Liturgy) {
        plan = data
        rows.clear()
        rows.addAll(data.tracks)
        adapter.notifyDataSetChanged()
        findViewById<TextView>(R.id.plan_name).text = data.name
        val missing = rows.count { it.song == null }
        findViewById<TextView>(R.id.plan_count).text = when {
            rows.isEmpty() -> "礼仪歌单  ·  仅保存在本机"
            missing > 0 -> "${rows.size} 首  ·  ${missing} 首本机缺曲，点按可替换"
            else -> "${rows.size} 首  ·  拖动排序，轻点环节名称可修改"
        }
        findViewById<View>(R.id.plan_empty).isVisible = rows.isEmpty()
        findViewById<View>(R.id.start_plan).isVisible = rows.size > missing
        findViewById<View>(R.id.share_plan).isVisible = rows.isNotEmpty()
    }

    private fun persist(next: Liturgy = plan.copy(tracks = rows.toList())) {
        if (LiturgyStore.save(this, next)) render(next) else render(plan)
    }

    private fun pick(index: Int = -1) {
        Motion.push(this, Intent(this, PickSongsActivity::class.java)
            .putExtra("plan", plan.id).putExtra("replace", index))
    }

    private fun read(i: Int) {
        Motion.push(this, Intent(this, ReaderActivity::class.java)
            .putExtra("plan", plan.id).putExtra("track", i))
    }

    private fun manage() {
        MaterialAlertDialogBuilder(this).setTitle(plan.name)
            .setItems(arrayOf("重命名", "复制为新歌单", "删除歌单")) { _, option ->
                when (option) {
                    0 -> editPlanText("重命名", "歌单名称", plan.name) { persist(plan.copy(name = it)) }
                    1 -> createPlan(plan.tracks)
                    2 -> MaterialAlertDialogBuilder(this).setTitle("删除「${plan.name}」？")
                        .setMessage("只删除这份歌单，保留原谱、收藏和笔记。")
                        .setPositiveButton("删除") { _, _ ->
                            if (LiturgyStore.delete(this, plan.id)) finish() else message("未能删除歌单")
                        }.setNegativeButton(R.string.cancel, null).show()
                }
            }.show()
    }

    private fun part(i: Int) {
        val parts = arrayOf("进堂咏", "垂怜曲", "光荣颂", "答唱咏", "福音前欢呼", "信经", "信友祷词",
            "奉献咏", "圣圣圣", "信德的奥迹", "大阿们", "天主经", "羔羊颂", "领主咏", "谢主咏", "礼成咏")
        fun applyPart(text: String) {
            rows[i] = rows[i].copy(part = text)
            persist()
        }
        MaterialAlertDialogBuilder(this).setTitle("礼仪环节")
            .setItems(arrayOf("自定义环节…", "不标注环节", *parts)) { _, option ->
                when (option) {
                    0 -> editPlanText("自定义环节", "例如，领圣体后默想", rows[i].part, 20, ::applyPart)
                    1 -> applyPart("")
                    else -> applyPart(parts[option - 2])
                }
            }.show()
    }

    private fun edit(i: Int) {
        val choices = mutableListOf("设置礼仪环节", "替换歌曲", "再唱一次")
        if (i > 0) choices.add("上移")
        if (i < rows.lastIndex) choices.add("下移")
        choices.add("移出歌单")
        MaterialAlertDialogBuilder(this).setTitle(rows[i].title)
            .setItems(choices.toTypedArray()) { _, option ->
                when (choices[option]) {
                    "设置礼仪环节" -> part(i)
                    "替换歌曲" -> pick(i)
                    "再唱一次" -> { rows.add(i + 1, rows[i]); persist() }
                    "上移" -> { rows.add(i - 1, rows.removeAt(i)); persist() }
                    "下移" -> { rows.add(i + 1, rows.removeAt(i)); persist() }
                    else -> MaterialAlertDialogBuilder(this).setTitle("从本次礼仪中移出这首歌？")
                        .setPositiveButton("移出") { _, _ -> rows.removeAt(i); persist() }
                        .setNegativeButton(R.string.cancel, null).show()
                }
            }.show()
    }

    private class Holder(v: View) : RecyclerView.ViewHolder(v)

    private inner class Tracks : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = rows.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int) =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_plan_track, parent, false))

        @SuppressLint("ClickableViewAccessibility")
        override fun onBindViewHolder(h: Holder, i: Int) {
            val row = rows[i]
            val v = h.itemView
            v.findViewById<TextView>(R.id.track_part).text = "${i + 1}  /  ${row.part.ifBlank { "设置环节" }}"
            fun atPosition(action: (Int) -> Unit) {
                val index = h.bindingAdapterPosition
                if (index in rows.indices) action(index)
            }
            v.findViewById<View>(R.id.track_part).setOnClickListener { atPosition(::part) }
            v.findViewById<TextView>(R.id.track_title).text = row.title
            v.findViewById<TextView>(R.id.track_source).text = row.song?.sourceLabel() ?: "本机缺曲 · 点按替换"
            v.setOnClickListener {
                atPosition { index -> if (rows[index].song == null) pick(index) else read(index) }
            }
            v.findViewById<View>(R.id.edit_track).setOnClickListener { atPosition(::edit) }
            v.findViewById<View>(R.id.drag).apply {
                setOnClickListener { atPosition(::edit) }
                setOnTouchListener { _, event ->
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) drag.startDrag(h)
                    false
                }
            }
        }
    }

    private inner class DragCallback : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
        override fun onSwiped(h: RecyclerView.ViewHolder, dir: Int) = Unit

        override fun onMove(rv: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder): Boolean {
            val a = from.bindingAdapterPosition
            val b = to.bindingAdapterPosition
            if (a !in rows.indices || b !in rows.indices) return false
            rows.add(b, rows.removeAt(a))
            adapter.notifyItemMoved(a, b)
            return true
        }

        override fun onSelectedChanged(h: RecyclerView.ViewHolder?, state: Int) {
            super.onSelectedChanged(h, state)
            if (state == ItemTouchHelper.ACTION_STATE_IDLE && ::plan.isInitialized && rows != plan.tracks) persist()
        }
    }
}
