package com.choir.songbook

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 标注 / 笔记 / 段落标签的本地持久化。
 * 全部存到应用私有目录 files/annotations.json，不联网、不上传。
 * 数据量小（几十首歌），单文件 JSON 足够，无需引入数据库。
 */
object AnnotationStore {

    data class StrokeDto(val color: Int, val points: List<Pair<Float, Float>>)

    data class PageAnno(val strokes: MutableList<StrokeDto> = mutableListOf())

    data class Segment(val label: String, val x: Float, val y: Float, val page: Int)

    private var cache: JSONObject? = null

    private fun file(context: Context) = File(context.filesDir, "annotations.json")

    private fun load(context: Context): JSONObject {
        cache?.let { return it }
        val f = file(context)
        val obj = try {
            if (f.exists()) JSONObject(f.readText(Charsets.UTF_8)) else JSONObject()
        } catch (e: Exception) {
            // 解析失败先保留现场，避免下一次保存把原数据覆盖成空文件。
            Log.e("AnnotationStore", "annotations.json corrupt, keep a copy", e)
            runCatching {
                f.copyTo(
                    File(context.filesDir, "annotations.corrupt-${System.currentTimeMillis()}.json"),
                    overwrite = true
                )
            }
            JSONObject()
        }
        // 确保三个顶层键存在
        if (!obj.has("strokes")) obj.put("strokes", JSONObject())
        if (!obj.has("notes")) obj.put("notes", JSONObject())
        if (!obj.has("segments")) obj.put("segments", JSONObject())
        if (!obj.has("favs")) obj.put("favs", JSONArray())
        cache = obj
        return obj
    }

    private fun save(context: Context) {
        val root = cache ?: return
        val dest = AtomicFile(file(context))
        try {
            val out = dest.startWrite()
            try {
                out.write(root.toString().toByteArray(Charsets.UTF_8))
                dest.finishWrite(out)
            } catch (e: Exception) {
                // 原子写失败时保留原文件，避免半截 JSON 让下次启动读到空数据。
                dest.failWrite(out)
                throw e
            }
        } catch (e: Exception) {
            Log.e("AnnotationStore", "save annotations failed", e)
        }
    }

    // ---------- 手写笔迹 ----------
    fun saveStrokes(context: Context, pageKey: String, strokes: List<StrokeDto>) {
        val root = load(context)
        val all = root.getJSONObject("strokes")
        val arr = JSONArray()
        strokes.forEach { s ->
            val o = JSONObject()
            o.put("c", s.color)
            val pts = JSONArray()
            s.points.forEach { (x, y) ->
                val p = JSONArray(); p.put(x.toDouble()); p.put(y.toDouble()); pts.put(p)
            }
            o.put("p", pts)
            arr.put(o)
        }
        all.put(pageKey, arr)
        save(context)
    }

    fun loadStrokes(context: Context, pageKey: String): List<StrokeDto> {
        val all = load(context).getJSONObject("strokes")
        val arr = all.optJSONArray(pageKey) ?: return emptyList()
        val out = mutableListOf<StrokeDto>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val pts = mutableListOf<Pair<Float, Float>>()
            val pa = o.getJSONArray("p")
            for (j in 0 until pa.length()) {
                val p = pa.getJSONArray(j)
                pts.add(p.getDouble(0).toFloat() to p.getDouble(1).toFloat())
            }
            out.add(StrokeDto(o.getInt("c"), pts))
        }
        return out
    }

    // ---------- 文字笔记 ----------
    fun saveNote(context: Context, songNo: String, note: String) {
        val notes = load(context).getJSONObject("notes")
        if (note.isBlank()) notes.remove(songNo) else notes.put(songNo, note)
        save(context)
    }

    fun loadNote(context: Context, songNo: String): String =
        load(context).getJSONObject("notes").optString(songNo, "")

    /** 一次性取出全部笔记，避免启动时对 4000+ 首逐条查 JSONObject。 */
    fun loadNotes(context: Context): Map<String, String> {
        val notes = load(context).getJSONObject("notes")
        val out = HashMap<String, String>(notes.length())
        notes.keys().forEach { key -> out[key] = notes.optString(key, "") }
        return out
    }

    // ---------- 段落标签 ----------
    fun saveSegment(context: Context, songNo: String, seg: Segment) {
        val segs = load(context).getJSONObject("segments")
        val arr = segs.optJSONArray(songNo) ?: JSONArray().also { segs.put(songNo, it) }
        val o = JSONObject()
        o.put("label", seg.label)
        o.put("x", seg.x.toDouble())
        o.put("y", seg.y.toDouble())
        o.put("page", seg.page)
        arr.put(o)
        save(context)
    }

    fun loadSegments(context: Context, songNo: String): List<Segment> {
        val arr = load(context).getJSONObject("segments").optJSONArray(songNo) ?: return emptyList()
        val out = mutableListOf<Segment>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(Segment(o.getString("label"), o.getDouble("x").toFloat(),
                o.getDouble("y").toFloat(), o.getInt("page")))
        }
        return out
    }

    /** 删除一个段落标记（index 为 loadSegments 里「有名称」的段落的序号；旧版清除功能留下的空名记录会被跳过） */
    fun deleteSegment(context: Context, songNo: String, index: Int) {
        val segs = load(context).getJSONObject("segments")
        val arr = segs.optJSONArray(songNo) ?: return
        var seen = -1
        for (i in 0 until arr.length()) {
            if (arr.getJSONObject(i).optString("label").isEmpty()) continue
            seen++
            if (seen == index) {
                arr.remove(i)
                if (arr.length() == 0) segs.remove(songNo) else segs.put(songNo, arr)
                save(context)
                return
            }
        }
    }

    /** 删除这首歌的全部段落标记 */
    fun clearSegments(context: Context, songNo: String) {
        val segs = load(context).getJSONObject("segments")
        segs.remove(songNo)
        save(context)
    }

    // ---------- 收藏 ----------
    fun loadFavs(context: Context): Set<String> {
        val arr = load(context).optJSONArray("favs") ?: return emptySet()
        return (0 until arr.length())
            .mapNotNull { arr.optString(it, "").takeIf(String::isNotEmpty) }
            .toSet()
    }

    fun saveFav(context: Context, songNo: String, fav: Boolean) {
        val root = load(context)
        val arr = root.getJSONArray("favs")
        val list = (0 until arr.length()).map { arr.getString(it) }.toMutableList()
        if (fav && !list.contains(songNo)) list.add(songNo)
        if (!fav) list.remove(songNo)
        root.put("favs", JSONArray(list))
        save(context)
    }

    fun clearAll(context: Context) {
        // 必须补齐四个顶层键：load() 会直接复用 cache，缺键会在 loadFavs 等处抛 JSONException。
        cache = JSONObject()
            .put("strokes", JSONObject())
            .put("notes", JSONObject())
            .put("segments", JSONObject())
            .put("favs", JSONArray())
        save(context)
    }
}
