package io.github.tanay7.cleaner.core

import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files

/** A storage volume in a temporary folder, to scan and clean for real. */
class TestTree : AutoCloseable {
    val dir: File = Files.createTempDirectory("vol").toFile().canonicalFile
    val root: String = dir.path
    val now = System.currentTimeMillis()

    /** A file of [size] bytes (sparse, so big ones cost nothing), last changed [daysAgo] days ago. */
    fun file(rel: String, size: Long = 10, daysAgo: Int = 0, fill: Byte? = null): File {
        val f = File(dir, rel)
        f.parentFile!!.mkdirs()
        if (fill != null) f.writeBytes(ByteArray(size.toInt()) { fill }) else RandomAccessFile(f, "rw").use { it.setLength(size) }
        f.setLastModified(now - daysAgo * 86_400_000L)
        return f
    }

    fun bytes(rel: String, data: ByteArray, daysAgo: Int = 0): File {
        val f = File(dir, rel)
        f.parentFile!!.mkdirs()
        f.writeBytes(data)
        f.setLastModified(now - daysAgo * 86_400_000L)
        return f
    }

    fun folder(rel: String): File = File(dir, rel).apply { mkdirs() }

    fun path(rel: String) = "$root/$rel"

    fun volume() = Volume("Phone", root)

    override fun close() {
        dir.deleteRecursively()
    }
}
