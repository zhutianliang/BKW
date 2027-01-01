package com.bkw.app.runtime

import com.bkw.app.data.Instance
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 一次已启动的 proot 桌面会话：负责进程生命周期和输出收集。 */
class DesktopSession(
    val instance: Instance,
    val port: Int,
    private val paths: InstancePaths,
    private val prootBin: File,
    private val tmpDir: File,
) {
    private val lock = Any()
    private val lines = ArrayDeque<String>()
    private val pidFile = File(paths.base, "session.pid")

    @Volatile
    private var process: Process? = null

    @Volatile
    var running: Boolean = false
        private set

    @Volatile
    var exitCode: Int? = null
        private set

    @Throws(IOException::class)
    fun start() {
        pidFile.delete()

        // 先用 sh 把自身 pid 写入文件，再 exec setsid proot：
        // exec 后 pid 不变，且 setsid 让 proot 成为进程组组长（pgid == pid），
        // stop 时就能用 kill -TERM -- -pgid 一次性清掉整个桌面进程树。
        val args = ProotCommand.buildArgs(prootBin, paths, File(tmpDir, "shm"), instance)
        val cmdline = args.joinToString(" ") { shellQuote(it) }
        val wrapper = "echo \$\$ > ${shellQuote(pidFile.absolutePath)}; exec /system/bin/setsid $cmdline"

        val pb = ProcessBuilder("/system/bin/sh", "-c", wrapper)
            .directory(paths.base)
            .redirectErrorStream(true)
        pb.environment().apply {
            clear()
            putAll(ProotCommand.hostEnvironment(paths, tmpDir, prootBin.parentFile!!))
        }

        val p = pb.start()
        process = p
        running = true
        Thread({ drain(p) }, "bkw-session-${instance.id.take(6)}").start()
    }

    private fun shellQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    /** 会话进程组的 id（setsid 后的根进程 pid），资源采样按它找整棵进程树。 */
    fun pid(): Int = runCatching { pidFile.readText().trim().toInt() }.getOrDefault(-1)

    private fun drain(p: Process) {
        try {
            p.inputStream.bufferedReader().use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    appendLog(line)
                }
            }
        } catch (_: Exception) {
            // 进程被杀时读取会抛异常，属于正常收尾
        }
        val code = try {
            p.waitFor()
        } catch (_: InterruptedException) {
            -1
        }
        exitCode = code
        running = false
        appendLog("[会话结束，退出码 $code]")
    }

    fun stop() {
        val p = process ?: return
        process = null
        running = false
        val pid = pidFile.takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull() ?: -1L
        try {
            if (pid > 0) {
                ProcessBuilder("/system/bin/kill", "-TERM", "--", "-$pid")
                    .start().waitFor(1, TimeUnit.SECONDS)
            }
            if (!p.waitFor(1500, TimeUnit.MILLISECONDS)) {
                if (pid > 0) {
                    ProcessBuilder("/system/bin/kill", "-KILL", "--", "-$pid")
                        .start().waitFor(500, TimeUnit.MILLISECONDS)
                }
                p.destroyForcibly()
            }
        } catch (_: Exception) {
            p.destroyForcibly()
        }
        pidFile.delete()
    }

    fun logTail(maxLines: Int = 12): String = synchronized(lock) {
        lines.takeLast(maxLines).joinToString("\n")
    }

    private fun appendLog(line: String) {
        synchronized(lock) {
            lines.addLast(line)
            while (lines.size > 200) lines.removeFirst()
        }
    }
}
