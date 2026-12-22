package com.hippo.ehviewer.desktop.platform

import com.hippo.ehviewer.core.platform.StorageRef
import org.jetbrains.skia.Image
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.function.BooleanSupplier

internal object PageImages {
    // Read only the edges of existing pages. A library can contain hundreds of GB.
    private const val HEADER = 16
    private const val TAIL = 12
    private val pngEnd = byteArrayOf(0, 0, 0, 0, 73, 69, 78, 68, -82, 66, 96, -126)

    fun complete(path: Path): Boolean = try {
        RandomAccessFile(path.toFile(), "r").use { file ->
            val size = file.length()
            if (size < HEADER + TAIL) return false
            val edges = ByteArray(HEADER + TAIL)
            file.readFully(edges, 0, HEADER)
            file.seek(size - TAIL)
            file.readFully(edges, HEADER, TAIL)
            complete(edges, size)
        }
    } catch (_: IOException) {
        false
    }

    private fun complete(bytes: ByteArray, size: Long): Boolean {
        if (bytes.size < HEADER + TAIL) return false
        val data = ByteBuffer.wrap(bytes)
        val end = bytes.size
        return when {
            data.getShort(0).toInt() and 0xffff == 0xffd8 && bytes[2] == (-1).toByte() ->
                data.getShort(end - 2).toInt() and 0xffff == 0xffd9
            data.getInt(0) == 0x89504e47.toInt() && data.getInt(4) == 0x0d0a1a0a ->
                pngEnd.indices.all { bytes[end - TAIL + it] == pngEnd[it] }
            data.getInt(0) == 0x47494638 -> // GIF87a / GIF89a
                (bytes[4].toInt() == '7'.code || bytes[4].toInt() == '9'.code) &&
                    bytes[5].toInt() == 'a'.code && bytes.last().toInt() == 0x3b
            data.getInt(0) == 0x52494646 && data.getInt(8) == 0x57454250 -> // RIFF WEBP
                (data.order(ByteOrder.LITTLE_ENDIAN).getInt(4).toLong() and 0xffffffffL) + 8 == size
            else -> false
        }
    }

    fun complete(bytes: ByteArray): Boolean = complete(bytes, bytes.size.toLong())

    fun validDownload(bytes: ByteArray): Boolean {
        if (!complete(bytes)) return false
        return try {
            Image.makeFromEncoded(bytes).close()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun publish(path: Path, bytes: ByteArray, cancelled: BooleanSupplier, commit: StorageRef.ImageCommit) {
        if (!validDownload(bytes)) throw IOException("图片损坏或下载不完整：${path.fileName}")
        val temp = Files.createTempFile(path.parent, ".${path.fileName}-", ".part")
        try {
            Files.write(temp, bytes)
            if (Files.size(temp) != bytes.size.toLong()) throw IOException("图片写入不完整：$path")
            if (cancelled.asBoolean) throw IOException("下载已取消")
            commit.publish { Files.move(temp, path, ATOMIC_MOVE, REPLACE_EXISTING) }
        } finally {
            Files.deleteIfExists(temp)
        }
    }
}
