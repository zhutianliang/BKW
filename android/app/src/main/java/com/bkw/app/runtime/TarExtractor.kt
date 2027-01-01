package com.bkw.app.runtime

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Paths
import java.util.zip.GZIPInputStream

/**
 * 纯 Kotlin 的 tar.gz 解包器，不依赖外部 tar 命令。
 * 支持 ustar 前缀、GNU 长文件名、PAX 扩展头、符号链接、硬链接与权限位。
 */
class TarExtractor(private val onProgress: (Int) -> Unit = {}) {

    // rootfs 里有近 7 万个条目。原先 copyExact/skipFully 每次都新分配 buffer，
    // 一次解包要凭空造出 4GB+ 的垃圾交给 GC，这里改成全程复用同一块内存。
    private val copyBuf = ByteArray(128 * 1024)
    private val skipBuf = ByteArray(16 * 1024)
    private val knownDirs = HashSet<String>()

    private fun ensureParent(target: File) {
        val parent = target.parentFile ?: return
        if (knownDirs.add(parent.path)) parent.mkdirs()
    }

    suspend fun extractGz(source: File, dest: File) {
        dest.mkdirs()
        val totalBytes = source.length().coerceAtLeast(1L)
        val counting = CountingInputStream(FileInputStream(source))
        val buffered = BufferedInputStream(counting, 64 * 1024)
        var lastPct = -1

        GZIPInputStream(buffered, 64 * 1024).use { input ->
            val header = ByteArray(512)
            var longName: String? = null
            var longLink: String? = null
            var pax: Map<String, String> = emptyMap()

            while (true) {
                currentCoroutineContext().ensureActive()
                if (!readBlock(input, header)) break
                if (isZeroBlock(header)) break

                val mode = parseNumber(header, 100, 8).toInt()
                val size = parseNumber(header, 124, 12)
                val type = header[156].toInt().toChar()
                val name = cString(header, 0, 100)
                val prefix = cString(header, 345, 155)
                val linkName = cString(header, 157, 100)
                val padded = ((size + 511) / 512) * 512

                when (type) {
                    'L' -> {
                        longName = readText(input, size, padded)
                        continue
                    }
                    'K' -> {
                        longLink = readText(input, size, padded)
                        continue
                    }
                    'x' -> {
                        pax = parsePax(readText(input, size, padded))
                        continue
                    }
                    'g' -> {
                        skipFully(input, padded)
                        continue
                    }
                }

                val fullName = pax["path"] ?: longName ?: if (prefix.isNotEmpty()) "$prefix/$name" else name
                val fullLink = pax["linkpath"] ?: longLink ?: linkName
                longName = null
                longLink = null
                pax = emptyMap()

                val normalized = fullName.replace('\\', '/').trimStart('/').trimEnd('/')
                val isRootEntry = normalized.isEmpty() || normalized == "." ||
                    normalized.split('/').all { it.isEmpty() || it == "." }

                if (isRootEntry) {
                    // tar 包用 `tar -C rootfs .` 打包时第一个条目就是根目录 "./"，跳过即可
                    if (type == '5') dest.mkdirs()
                    skipFully(input, padded)
                } else {
                    val target = resolveChild(dest, fullName)
                    when (type) {
                        '5' -> {
                            target.mkdirs()
                            skipFully(input, padded)
                        }
                        '0', '\u0000' -> {
                            ensureParent(target)
                            if (target.exists() && target.isDirectory) target.deleteRecursively()
                            if (Files.isSymbolicLink(target.toPath())) target.delete()
                            FileOutputStream(target).use { out ->
                                copyExact(input, out, size)
                            }
                            skipFully(input, padded - size)
                            if (mode and 0x40 != 0) target.setExecutable(true, false)
                        }
                        '2' -> {
                            ensureParent(target)
                            if (target.exists() || Files.isSymbolicLink(target.toPath())) target.delete()
                            target.deleteRecursively()
                            Files.createSymbolicLink(target.toPath(), Paths.get(fullLink))
                            skipFully(input, padded)
                        }
                        '1' -> {
                            ensureParent(target)
                            if (target.exists()) target.delete()
                            val linkTarget = resolveChild(dest, fullLink)
                            try {
                                Files.createLink(target.toPath(), linkTarget.toPath())
                            } catch (_: Exception) {
                                // 文件系统不支持硬链接时退化为复制
                                if (linkTarget.exists()) Files.copy(linkTarget.toPath(), target.toPath()) else throw IOException("硬链接目标不存在：$fullLink")
                            }
                            skipFully(input, padded)
                        }
                        else -> skipFully(input, padded)
                    }
                }

                val pct = (counting.count * 100 / totalBytes).toInt().coerceIn(0, 100)
                if (pct != lastPct) {
                    lastPct = pct
                    onProgress(pct)
                }
            }
        }
        onProgress(100)
    }

    private fun resolveChild(dest: File, rawName: String): File {
        val name = rawName.replace('\\', '/')
        val parts = name.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty()) throw IOException("非法路径：$rawName")
        if (parts.any { it == ".." || it.contains('\u0000') }) throw IOException("非法路径：$rawName")
        // 不用 canonicalPath：Android 上对符号链接路径调用 File.getCanonicalPath 会抛 "Invalid file path"。
        // 路径已按词法限制在 dest 内，tar 包来自自有服务器且经过 sha256 校验。
        return File(dest, parts.joinToString(File.separator))
    }

    private fun readBlock(input: InputStream, buf: ByteArray): Boolean {
        var off = 0
        while (off < 512) {
            val n = input.read(buf, off, 512 - off)
            if (n < 0) {
                if (off == 0) return false
                throw EOFException("tar 数据意外结束")
            }
            off += n
        }
        return true
    }

    private fun isZeroBlock(buf: ByteArray): Boolean {
        for (b in buf) if (b.toInt() != 0) return false
        return true
    }

    private fun cString(buf: ByteArray, off: Int, len: Int): String {
        var end = off
        val limit = minOf(buf.size, off + len)
        while (end < limit && buf[end].toInt() != 0) end++
        return String(buf, off, end - off, Charsets.UTF_8)
    }

    private fun parseNumber(buf: ByteArray, off: Int, len: Int): Long {
        // GNU 的 base-256 编码：最高位为 1
        if (buf[off].toInt() and 0x80 != 0) {
            var v = 0L
            for (i in 1 until len) {
                v = (v shl 8) or (buf[off + i].toLong() and 0xFF)
            }
            return v
        }
        var v = 0L
        var i = off
        val end = off + len
        while (i < end && (buf[i].toInt() == 32 || buf[i].toInt() == 0)) i++
        while (i < end) {
            val c = buf[i].toInt() and 0xFF
            if (c < '0'.code || c > '7'.code) break
            v = v * 8 + (c - '0'.code)
            i++
        }
        return v
    }

    private fun readText(input: InputStream, size: Long, padded: Long): String {
        if (size > 1024 * 1024) throw IOException("tar 扩展头过大")
        val bytes = ByteArray(size.toInt())
        copyExact(input, bytes)
        skipFully(input, padded - size)
        // GNU longname 的载荷以 NUL 结尾；PAX 记录以换行结尾，需要去掉 NUL
        return String(bytes, Charsets.UTF_8).trimEnd('\u0000')
    }

    private fun copyExact(input: InputStream, out: java.io.OutputStream, size: Long) {
        var remaining = size
        while (remaining > 0) {
            val n = input.read(copyBuf, 0, minOf(copyBuf.size.toLong(), remaining).toInt())
            if (n < 0) throw EOFException("tar 数据意外结束")
            out.write(copyBuf, 0, n)
            remaining -= n
        }
    }

    private fun copyExact(input: InputStream, out: ByteArray) {
        var off = 0
        while (off < out.size) {
            val n = input.read(out, off, out.size - off)
            if (n < 0) throw EOFException("tar 数据意外结束")
            off += n
        }
    }

    private fun skipFully(input: InputStream, count: Long) {
        var remaining = count
        while (remaining > 0) {
            val n = input.read(skipBuf, 0, minOf(skipBuf.size.toLong(), remaining).toInt())
            if (n < 0) throw EOFException("tar 数据意外结束")
            remaining -= n
        }
    }

    private fun parsePax(text: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        var pos = 0
        while (pos < text.length) {
            val sp = text.indexOf(' ', pos)
            if (sp < 0) break
            val len = text.substring(pos, sp).toIntOrNull() ?: break
            if (len <= 0) break
            val end = minOf(pos + len, text.length)
            val record = text.substring(pos, end)
            val body = record.substring(sp - pos + 1).trimEnd('\n')
            val eq = body.indexOf('=')
            if (eq > 0) map[body.substring(0, eq)] = body.substring(eq + 1)
            pos = end
        }
        return map
    }

    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        var count: Long = 0
            private set

        override fun read(): Int {
            val b = super.read()
            if (b >= 0) count++
            return b
        }

        override fun read(b: ByteArray): Int = read(b, 0, b.size)

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) count += n
            return n
        }
    }
}
