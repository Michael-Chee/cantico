package com.choir.songbook

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ApkPatchTest {

    private fun temp(name: String): File {
        val f = File.createTempFile("apkpatch_$name", ".tmp")
        javaClass.classLoader!!.getResourceAsStream("apkpatch/$name")!!.use { ins ->
            f.outputStream().use { ins.copyTo(it) }
        }
        return f
    }

    @Test
    fun applyReconstructsNewBytes() {
        val old = temp("old.apk")
        val new = temp("new.apk")
        val patch = temp("patch.cdp1")
        val out = File.createTempFile("apkpatch_out_", ".tmp")
        try {
            val size = ApkPatch.apply(old, patch, out)
            assertEquals(new.length(), size)
            assertArrayEquals(new.readBytes(), out.readBytes())
        } finally {
            old.delete(); new.delete(); patch.delete(); out.delete()
        }
    }

    @Test
    fun rejectsBadMagic() {
        val old = temp("old.apk")
        val bad = File.createTempFile("apkpatch_bad_", ".tmp")
        val out = File.createTempFile("apkpatch_out_", ".tmp")
        try {
            bad.writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
            var threw = false
            try {
                ApkPatch.apply(old, bad, out)
            } catch (e: IllegalArgumentException) {
                threw = true
            }
            assertTrue(threw)
        } finally {
            old.delete(); bad.delete(); out.delete()
        }
    }
}
