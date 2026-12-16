package com.choir.songbook

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.text.InputFilter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class PlanListAdapter(private val open: (Liturgy) -> Unit) : RecyclerView.Adapter<PlanListAdapter.Holder>() {
    var plans = emptyList<Liturgy>()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    class Holder(v: View) : RecyclerView.ViewHolder(v)

    override fun getItemCount() = plans.size
    override fun onCreateViewHolder(parent: ViewGroup, type: Int) =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_plan, parent, false))

    override fun onBindViewHolder(h: Holder, i: Int) {
        val plan = plans[i]
        h.itemView.findViewById<TextView>(R.id.plan_name).text = plan.name
        h.itemView.findViewById<TextView>(R.id.plan_preview).text = when {
            plan.tracks.isEmpty() -> "添加本次礼仪的第一首歌"
            else -> "${plan.tracks.size} 首  ·  " + plan.tracks.take(3).joinToString(" / ") { it.title }
        }
        h.itemView.setOnClickListener { open(plan) }
    }
}

fun Activity.editPlanText(title: String, hint: String, value: String, limit: Int = 48, save: (String) -> Unit) {
    val field = EditText(this).apply {
        setSingleLine()
        filters = arrayOf(InputFilter.LengthFilter(limit))
        this.hint = hint
        setText(value)
        setSelection(value.length)
        val x = Motion.dp(this, 24f)
        setPadding(x, x / 2, x, x / 2)
    }
    val dialog = MaterialAlertDialogBuilder(this).setTitle(title).setView(field)
        .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.save, null).show()
    field.requestFocus()
    dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        val name = field.text.toString().trim()
        if (name.isBlank() || name.any { it.isISOControl() }) {
            field.error = "请输入名称"
        } else {
            dialog.dismiss()
            save(name)
        }
    }
}

fun Activity.openPlan(plan: Liturgy) =
    Motion.push(this, Intent(this, LiturgyActivity::class.java).putExtra("plan", plan.id))

fun Activity.createPlan(tracks: List<Selection> = emptyList(), done: (Liturgy) -> Unit = { openPlan(it) }) {
    editPlanText("新建礼仪歌单", "例如，圣诞节子夜弥撒", "") {
        val plan = Liturgy(name = it, tracks = tracks)
        if (LiturgyStore.save(this, plan)) done(plan)
    }
}

fun Activity.addToPlan(song: Song) {
    val plans = LiturgyStore.list(this)
    val labels = plans.map { "${it.name}  ·  ${it.tracks.size} 首" } + "＋ 新建礼仪歌单"
    val done = { p: Liturgy -> message("已加入「${p.name}」") }
    MaterialAlertDialogBuilder(this).setTitle("加入礼仪歌单").setItems(labels.toTypedArray()) { _, i ->
        val plan = plans.getOrNull(i)
        if (plan == null) createPlan(listOf(Selection(song)), done)
        else {
            fun add() {
                val changed = plan.copy(tracks = plan.tracks + Selection(song))
                if (LiturgyStore.save(this, changed)) done(changed)
            }
            if (plan.tracks.none { it.no == song.no }) add()
            else MaterialAlertDialogBuilder(this).setTitle("歌单中已有这首歌")
                .setMessage("可以在另一礼仪环节再次使用。")
                .setPositiveButton("再次加入") { _, _ -> add() }.setNegativeButton(R.string.cancel, null).show()
        }
    }.setNegativeButton(R.string.cancel, null).show()
}

fun Fragment.importPlan(uri: Uri) {
    val resolver = requireContext().contentResolver
    viewLifecycleOwner.lifecycleScope.launch {
        val plan = withContext(Dispatchers.IO) {
            try {
                resolver.openInputStream(uri)?.use { Liturgy.read(it) }
            } catch (_: Exception) { null }
              catch (_: StackOverflowError) { null } // 拒绝恶意嵌套的 JSON。
        }
        val host = activity ?: return@launch
        if (plan == null) {
            host.message("无法读取，请选择同声分享的 .cantico 歌单文件")
            return@launch
        }
        val names = LiturgyStore.list(host).map { it.name }.toSet()
        val imported = if (plan.name !in names) plan else {
            val distinct = generateSequence(2) { it + 1 }.map { n ->
                val suffix = "（$n）"
                plan.name.take(48 - suffix.length).trimEnd() + suffix
            }.first { it !in names }
            plan.copy(name = distinct)
        }
        val missing = plan.tracks.filter { it.song == null }
        val preview = buildString {
            appendLine("共 ${plan.tracks.size} 首，将另存为新歌单。")
            if (missing.isNotEmpty()) {
                appendLine("本机有 ${missing.size} 首无法匹配，保留位置并在看谱时跳过。")
            }
            plan.tracks.take(12).forEachIndexed { i, t ->
                append("\n${i + 1}. ")
                if (t.part.isNotBlank()) append("${t.part} · ")
                append(t.title)
                if (t.song == null) append("（缺曲）")
            }
            if (plan.tracks.size > 12) append("\n…")
        }
        MaterialAlertDialogBuilder(host).setTitle(imported.name).setMessage(preview)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton("导入歌单") { _, _ ->
                if (LiturgyStore.save(host, imported)) host.openPlan(imported)
            }.show()
    }
}

fun String.asFileStem() = replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").trim(' ', '.').take(48).ifBlank { "同声" }

fun Activity.sharePlan(plan: Liturgy, asFile: Boolean) {
    try {
        val share = Intent(Intent.ACTION_SEND)
        if (asFile) {
            val dir = File(cacheDir, "shared_plans").apply { mkdirs() }
            dir.listFiles()?.filter { it.isFile && it.lastModified() < System.currentTimeMillis() - 86400000L }
                ?.forEach { it.delete() }
            val file = File(dir, "${plan.name.asFileStem()}-${UUID.randomUUID().toString().take(6)}.cantico")
            file.writeBytes(plan.encode())
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            share.type = "application/octet-stream"
            share.putExtra(Intent.EXTRA_STREAM, uri)
            share.clipData = ClipData.newRawUri(plan.name, uri)
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            share.type = "text/plain"
            share.putExtra(Intent.EXTRA_TEXT, plan.asText())
        }
        startActivity(Intent.createChooser(share, "分享礼仪歌单"))
    } catch (_: Exception) {
        message("暂时无法分享，可先将歌单保存为文件")
    }
}
