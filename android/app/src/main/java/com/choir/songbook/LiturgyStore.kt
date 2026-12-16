package com.choir.songbook

import android.content.Context
import android.util.AtomicFile
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.UUID

/** 跨版本交换只传曲目引用和礼仪环节。每次导入分配新 ID，绝不覆盖原歌单。 */
data class Selection(val no: String, val bookId: String, val title: String, val part: String = "") {
    constructor(song: Song) : this(song.no, requireNotNull(SongRepository.bookOf(song)).id, song.title)

    // 编号不一致时宁可标为缺失，也不打开同名的另一版谱子。
    val song: Song? get() = songsByNo[no]?.takeIf {
        it.title == title && SongRepository.bookOf(it)?.id == bookId
    }

    companion object {
        private val songsByNo by lazy { SongRepository.allSongs.associateBy { it.no } }
    }
}

data class Liturgy(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val tracks: List<Selection> = emptyList()
) {
    fun encode(): ByteArray {
        val rows = JSONArray()
        for (t in tracks) rows.put(JSONObject().put("no", t.no).put("book", t.bookId)
            .put("title", t.title).put("part", t.part))
        return JSONObject().put("format", "cantico.ritual").put("version", 1)
            .put("name", name).put("tracks", rows).toString().toByteArray()
    }

    fun asText() = buildString {
        appendLine(name)
        tracks.forEachIndexed { i, t ->
            append("${i + 1}. ")
            if (t.part.isNotEmpty()) append("${t.part} · ")
            appendLine(t.title)
            appendLine("    " + (t.song?.sourceLabel() ?: "本机缺曲 · ${t.no}"))
        }
    }.trimEnd()

    companion object {
        const val MAX_TRACKS = 200
        private const val MAX_BYTES = 512 * 1024

        fun read(input: InputStream, id: String = UUID.randomUUID().toString()): Liturgy {
            val buffer = ByteArray(MAX_BYTES + 1)
            var count = 0
            while (count < buffer.size) {
                val n = input.read(buffer, count, buffer.size - count)
                if (n < 0) break
                require(n > 0)
                count += n
            }
            require(count in 1..MAX_BYTES)
            val root = JSONObject(String(buffer, 0, count, Charsets.UTF_8))
            require(root.getString("format") == "cantico.ritual" && root.getInt("version") == 1)
            val rows = root.getJSONArray("tracks")
            require(rows.length() <= MAX_TRACKS)
            fun JSONObject.field(key: String, limit: Int): String {
                val value = get(key) as String
                require(value.length <= limit && value.none { it.isISOControl() })
                require(key == "part" || value.isNotBlank())
                return value
            }
            val tracks = List(rows.length()) { i ->
                val o = rows.getJSONObject(i)
                Selection(o.field("no", 32), o.field("book", 64), o.field("title", 512), o.field("part", 20))
            }
            return Liturgy(id, root.field("name", 48), tracks)
        }
    }
}

/** 独立于 annotations.json，保存在 Android 不参与自动备份的应用私有目录。 */
object LiturgyStore {
    private fun folder(c: Context) = File(c.noBackupFilesDir, "liturgies")
    private fun file(c: Context, id: String) = AtomicFile(File(folder(c), "${UUID.fromString(id)}.json"))

    fun list(c: Context): List<Liturgy> = folder(c).listFiles().orEmpty()
        .filter { it.extension == "json" || it.name.endsWith(".json.bak") }
        .sortedByDescending { it.lastModified() }.map { it.name.substringBefore('.') }.distinct()
        .mapNotNull { load(c, it) }

    fun load(c: Context, id: String): Liturgy? = try {
        file(c, id).openRead().use { Liturgy.read(it, id) }
    } catch (_: Exception) { null }

    fun save(c: Context, plan: Liturgy): Boolean {
        if (plan.tracks.size > Liturgy.MAX_TRACKS) {
            c.message("一份歌单最多可添加 ${Liturgy.MAX_TRACKS} 首")
            return false
        }
        return try {
            val bytes = plan.encode()
            // 保证写入的文件可按同样的版本规则读回。
            Liturgy.read(bytes.inputStream(), plan.id)
            val dest = file(c, plan.id)
            val out = dest.startWrite()
            try {
                out.write(bytes)
                dest.finishWrite(out)
            } catch (e: Exception) {
                dest.failWrite(out)
                throw e
            }
            true
        } catch (e: Exception) {
            // 格式校验失败（如名称过长）与磁盘写入失败要区分，避免误导。
            c.message(
                if (e is IllegalArgumentException) "歌单内容不合法，请检查名称与曲目"
                else "歌单未保存，请检查可用空间"
            )
            false
        }
    }

    fun delete(c: Context, id: String): Boolean = try {
        val dest = file(c, id)
        dest.delete()
        !dest.baseFile.exists()
    } catch (e: Exception) {
        false
    }
}

fun Context.message(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

fun Song.printedNumber(): Int {
    val book = requireNotNull(SongRepository.bookOf(this))
    val i = if (book.ui.songPrinted.isEmpty()) -1 else (book.songIndex[no] ?: -1)
    return book.ui.songPrinted.getOrNull(i) ?: book.ui.printedPage(page)
}

/** 同时匹配曲目编号、目录页码和谱本上可见的编号。 */
fun Iterable<Song>.searchSongs(query: String): List<Song> {
    val number = query.toIntOrNull()
    val simple = Chinese.simplify(query)
    return filter { song ->
        song.no.contains(query) || Chinese.simplify(song.title).contains(simple, ignoreCase = true) ||
            (number != null && SongRepository.bookOf(song)?.ui?.badgeMode != "no_last2" &&
                song.printedNumber() == number)
    }
}

fun Song.sourceLabel(): String {
    val book = requireNotNull(SongRepository.bookOf(this))
    if (book.ui.badgeMode == "no_last2") return "${book.ui.settingsLabel.ifBlank { book.title }} · 第 $no 首"
    return book.ui.labelTemplate.ifBlank { "${book.title} · 第 {page} 页" }
        .replace("{no}", no).replace("{page}", printedNumber().toString())
}
