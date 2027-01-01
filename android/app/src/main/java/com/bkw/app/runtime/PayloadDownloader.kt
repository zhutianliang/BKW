package com.bkw.app.runtime

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.channels.ClosedChannelException
import java.security.MessageDigest

/** 支持断点续传、sha256 校验、可取消的下载器。 */
object PayloadDownloader {

    private const val BUFFER = 64 * 1024

    /**
     * 把 [url] 下载到 [partFile]。如果 partFile 已有部分数据会自动用 Range 续传；
     * 下载、校验通过后由调用方负责改名到最终位置。
     */
    suspend fun download(
        url: String,
        partFile: File,
        expectedSha256: String,
        expectedSize: Long,
        onProgress: (Int) -> Unit,
    ) = withContext(Dispatchers.IO) {
        partFile.parentFile?.mkdirs()

        var existing = if (partFile.exists()) partFile.length() else 0L
        if (expectedSize > 0 && existing > expectedSize) {
            partFile.delete()
            existing = 0L
        }

        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
        }

        try {
            val code = conn.responseCode
            if (code != 200 && code != 206) throw IOException("下载失败：服务器返回 $code")

            val resuming = existing > 0 && code == 206
            if (!resuming) existing = 0L

            val total = when {
                expectedSize > 0 -> expectedSize
                conn.contentLengthLong > 0 -> existing + conn.contentLengthLong
                else -> -1L
            }

            val digest = MessageDigest.getInstance("SHA-256")
            if (resuming) hashExisting(partFile, digest)

            FileOutputStream(partFile, resuming).use { out ->
                conn.inputStream.use { input ->
                    val buf = ByteArray(BUFFER)
                    var written = existing
                    var lastPct = -1
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        written += n
                        if (total > 0) {
                            val pct = (written * 100 / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                }
            }

            if (expectedSize > 0 && partFile.length() != expectedSize) {
                throw IOException("下载不完整：${partFile.length()}/$expectedSize 字节")
            }
            if (expectedSha256.isNotBlank()) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(expectedSha256, ignoreCase = true)) {
                    partFile.delete()
                    throw IOException("校验失败：文件 sha256 不匹配")
                }
            }
        } catch (e: ClosedChannelException) {
            throw IOException("下载被中断", e)
        } finally {
            conn.disconnect()
        }
    }

    private fun hashExisting(file: File, digest: MessageDigest) {
        FileInputStream(file).use { input ->
            val buf = ByteArray(BUFFER)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
    }
}
