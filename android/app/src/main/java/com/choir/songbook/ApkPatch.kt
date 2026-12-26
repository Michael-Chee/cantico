package com.choir.songbook

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile

/**
 * CDP1 增量补丁应用器，与仓库里的 脚本/apk_patch.py 对应。
 *
 * 补丁 = 头部（"CDP1" + int64 newSize）+ 若干记录：
 *   0x01 COPY：int64 oldOffset + int32 length —— 从旧 APK 的该偏移复制 length 字节
 *   0x02 DATA：int32 length + bytes          —— 直接写入补丁里带的新字节
 *   0x00 END
 * 所有整数为小端。产物应与发布的整包逐字节一致（由调用方校验 sha256）。
 */
object ApkPatch {
    private const val MAGIC = "CDP1"
    private const val T_COPY = 1
    private const val T_DATA = 2
    private const val T_END = 0
    private const val BUFFER = 1 shl 20

    /** 应用补丁；成功返回输出大小，失败抛 IllegalArgumentException / IOException。 */
    fun apply(oldApk: File, patch: File, out: File): Long {
        val oldLen = oldApk.length()
        out.parentFile?.mkdirs()
        var newSize = -1L
        BufferedInputStream(FileInputStream(patch), 1 shl 16).use { p ->
            BufferedOutputStream(FileOutputStream(out), 1 shl 16).use { o ->
                val magic = ByteArray(4)
                readFully(p, magic)
                require(String(magic, Charsets.US_ASCII) == MAGIC) { "bad patch magic" }
                newSize = readLongLE(p)
                require(newSize >= 0) { "bad new size" }
                RandomAccessFile(oldApk, "r").use { old ->
                    val buf = ByteArray(BUFFER)
                    while (true) {
                        val t = p.read()
                        if (t < 0) throw IllegalArgumentException("truncated patch")
                        if (t == T_END) break
                        when (t) {
                            T_COPY -> {
                                val off = readLongLE(p)
                                val len = readIntLE(p)
                                require(off >= 0 && len >= 0 && off + len <= oldLen) { "copy out of range" }
                                old.seek(off)
                                var left = len
                                while (left > 0) {
                                    val n = old.read(buf, 0, minOf(buf.size, left))
                                    if (n <= 0) throw IllegalArgumentException("old apk truncated")
                                    o.write(buf, 0, n)
                                    left -= n
                                }
                            }
                            T_DATA -> {
                                var left = readIntLE(p)
                                require(left >= 0) { "bad data length" }
                                while (left > 0) {
                                    val n = p.read(buf, 0, minOf(buf.size, left))
                                    if (n <= 0) throw IllegalArgumentException("patch truncated")
                                    o.write(buf, 0, n)
                                    left -= n
                                }
                            }
                            else -> throw IllegalArgumentException("bad record type $t")
                        }
                    }
                }
            }
        }
        val got = out.length()
        if (got != newSize) {
            out.delete()
            throw IllegalArgumentException("size mismatch: $got != $newSize")
        }
        return newSize
    }

    private fun readFully(ins: InputStream, b: ByteArray) {
        var off = 0
        while (off < b.size) {
            val n = ins.read(b, off, b.size - off)
            if (n < 0) throw IllegalArgumentException("truncated patch")
            off += n
        }
    }

    private fun readIntLE(ins: InputStream): Int {
        val b = ByteArray(4)
        readFully(ins, b)
        return (b[0].toInt() and 0xFF) or
            ((b[1].toInt() and 0xFF) shl 8) or
            ((b[2].toInt() and 0xFF) shl 16) or
            ((b[3].toInt() and 0xFF) shl 24)
    }

    private fun readLongLE(ins: InputStream): Long {
        val lo = readIntLE(ins).toLong() and 0xFFFFFFFFL
        val hi = readIntLE(ins).toLong() and 0xFFFFFFFFL
        return lo or (hi shl 32)
    }
}
