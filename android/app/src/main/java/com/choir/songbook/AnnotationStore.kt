package com.choir.songbook

import android.content.Context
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
        cache?.let { file(context).writeText(it.toString(), Charsets.UTF_8) }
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
        notes.put(songNo, note)
        save(context)
    }

    fun loadNote(context: Context, songNo: String): String =
        load(context).getJSONObject("notes").optString(songNo, "")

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
        val arr = load(context).getJSONArray("favs")
        return (0 until arr.length()).map { arr.getString(it) }.toSet()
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
        cache = JSONObject()
        save(context)
    }
}
