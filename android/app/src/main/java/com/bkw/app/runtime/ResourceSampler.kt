package com.bkw.app.runtime

import android.os.StatFs
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes

/** 运行中实例的一次资源采样。 */
data class ResourceSnapshot(
    val cpuPercent: Int,
    val memMb: Int,
    val memPercent: Int,
    val diskUsedMb: Int = 0,
    val diskTotalMb: Int = 0,
    val diskPercent: Int = 0,
)

/**
 * 从 /proc 采样某个会话的资源占用。
 * proot 没有 cgroup，按「会话根进程 + 进程组 + 后代」把整棵树加起来就行。
 */
object ResourceSampler {

    private const val CLK_TCK = 100f   // Android 的 USER_HZ 固定 100
    private const val PAGE_KB = 4L     // arm64 页 4KB

    private class Proc(
        val pid: Int,
        val ppid: Int,
        val pgrp: Int,
        val session: Int,
        val jiffies: Long,
        val rssKb: Long,
    )

    private class Prev(val jiffies: Long, val at: Long)

    private val prev = HashMap<Int, Prev>()

    @Synchronized
    fun sample(pgid: Int, cores: Int, memLimitMb: Int): ResourceSnapshot {
        val procs = readProcs()
        val members = collect(procs, pgid)
        var jiffies = 0L
        var rssKb = 0L
        for (p in members) {
            jiffies += p.jiffies
            rssKb += p.rssKb
        }

        val now = System.currentTimeMillis()
        val before = prev[pgid]
        val cpu = if (before != null && now > before.at && jiffies >= before.jiffies) {
            val dSec = (now - before.at) / 1000f
            (jiffies - before.jiffies) / (CLK_TCK * dSec) / cores.coerceAtLeast(1) * 100f
        } else {
            0f
        }
        prev[pgid] = Prev(jiffies, now)
        prune(pgid)

        val memMb = (rssKb / 1024).toInt()
        return ResourceSnapshot(
            cpuPercent = cpu.coerceIn(0f, 100f).toInt(),
            memMb = memMb,
            memPercent = if (memLimitMb > 0) {
                (memMb * 100f / memLimitMb).coerceIn(0f, 100f).toInt()
            } else {
                0
            },
        )
    }

    private fun prune(keep: Int) {
        if (prev.size <= 16) return
        val it = prev.keys.iterator()
        while (it.hasNext()) {
            val k = it.next()
            if (k != keep && !File("/proc/$k").exists()) it.remove()
        }
    }

    /** 会话根进程 + 同进程组/同会话的进程 + 它们的全部后代。 */
    private fun collect(all: List<Proc>, root: Int): List<Proc> {
        val byParent = HashMap<Int, MutableList<Proc>>()
        for (p in all) byParent.getOrPut(p.ppid) { mutableListOf() }.add(p)

        val out = ArrayList<Proc>()
        val seen = HashSet<Int>()
        val queue = ArrayDeque<Proc>()
        for (p in all) {
            if (p.pid == root || p.pgrp == root || p.session == root) {
                if (seen.add(p.pid)) queue.add(p)
            }
        }
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            out.add(cur)
            byParent[cur.pid]?.forEach { child ->
                if (seen.add(child.pid)) queue.add(child)
            }
        }
        return out
    }

    private fun readProcs(): List<Proc> {
        val entries = File("/proc").list() ?: return emptyList()
        val list = ArrayList<Proc>(entries.size)
        for (name in entries) {
            val pid = name.toIntOrNull() ?: continue
            try {
                val stat = File("/proc/$name/stat").readText()
                val close = stat.lastIndexOf(')')
                if (close < 0) continue
                val t = stat.substring(close + 2).trim().split(' ')
                if (t.size < 22) continue
                val ppid = t[1].toIntOrNull() ?: continue
                val pgrp = t[2].toIntOrNull() ?: continue
                val session = t[3].toIntOrNull() ?: continue
                list.add(
                    Proc(
                        pid = pid,
                        ppid = ppid,
                        pgrp = pgrp,
                        session = session,
                        jiffies = (t[11].toLongOrNull() ?: 0) + (t[12].toLongOrNull() ?: 0),
                        rssKb = (t[21].toLongOrNull() ?: 0) * PAGE_KB,
                    )
                )
            } catch (_: Exception) {
                // 其它应用/内核线程的 stat 可能读不了，跳过即可
            }
        }
        return list
    }
}

/**
 * 实例的磁盘占用：rootfs 目录总大小 + 宿主数据分区剩余空间。
 * 目录有 5 万多个文件，递归统计很贵，所以带 20 秒缓存。
 */
object DiskSampler {

    private const val TTL_MS = 20_000L

    private class Cached(val bytes: Long, val at: Long)

    private val cache = HashMap<String, Cached>()

    /** rootfs 目录递归占用字节数（不跟随符号链接）。 */
    @Synchronized
    fun dirUsage(dir: File): Long {
        val key = dir.absolutePath
        val now = System.currentTimeMillis()
        cache[key]?.let { if (now - it.at < TTL_MS) return it.bytes }
        val bytes = walk(dir)
        cache[key] = Cached(bytes, now)
        if (cache.size > 8) {
            val it = cache.keys.iterator()
            while (it.hasNext()) {
                val k = it.next()
                if (k != key && !File(k).exists()) it.remove()
            }
        }
        return bytes
    }

    fun freeBytes(dir: File): Long = try {
        StatFs(dir.absolutePath).availableBytes
    } catch (_: Exception) {
        0L
    }

    private fun walk(dir: File): Long {
        var total = 0L
        val stack = ArrayDeque<File>()
        stack.addLast(dir)
        while (stack.isNotEmpty()) {
            val cur = stack.removeLast()
            val children = cur.listFiles() ?: continue
            for (c in children) {
                try {
                    val attrs = Files.readAttributes(
                        c.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS,
                    )
                    if (attrs.isDirectory) {
                        stack.addLast(c)
                    } else if (attrs.isRegularFile) {
                        total += attrs.size()
                    }
                } catch (_: Exception) {
                    // 被裁剪/无权限的目录跳过
                }
            }
        }
        return total
    }
}
