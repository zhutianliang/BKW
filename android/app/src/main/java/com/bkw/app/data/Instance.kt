package com.bkw.app.data

import java.util.UUID

/** 发行版：只提供各发行版官方桌面。 */
enum class Distro(val id: String, val label: String, val vendor: String) {
    UBUNTU("ubuntu", "Ubuntu 24.04", "Ubuntu"),
    KALI("kali", "Kali Linux", "Kali");

    /** 该发行版官方提供的桌面。 */
    val desktops: List<Desktop>
        get() = when (this) {
            UBUNTU -> listOf(Desktop.GNOME)
            KALI -> listOf(Desktop.XFCE)
        }

    companion object {
        fun of(id: String) = entries.firstOrNull { it.id == id } ?: UBUNTU
    }
}

/** 桌面环境，全部为发行版官方桌面。 */
enum class Desktop(val id: String, val label: String, val sizeMb: Int, val minRamGb: Int) {
    GNOME("gnome", "GNOME（官方）", 620, 4),
    XFCE("xfce", "XFCE（官方）", 480, 3);

    companion object {
        fun of(id: String) = entries.firstOrNull { it.id == id } ?: GNOME
    }
}

/** 桌面分辨率；AUTO 会按手机屏幕比例生成，横屏时正好撑满。 */
enum class ScreenSize(val id: String, val label: String, val width: Int, val height: Int) {
    AUTO("auto", "自动适配", 0, 0),
    HD("720p", "1280×720", 1280, 720),
    HD_PLUS("900p", "1600×900", 1600, 900),
    FHD("1080p", "1920×1080", 1920, 1080);

    val isAuto: Boolean get() = this == AUTO

    companion object {
        val DEFAULT = AUTO
        fun of(id: String) = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

/** 实例内存上限，作用于 guest 进程的地址空间。 */
enum class MemorySize(val mb: Int, val label: String) {
    GB2(2048, "2 GB"),
    GB4(4096, "4 GB"),
    GB6(6144, "6 GB"),
    GB8(8192, "8 GB");

    companion object {
        val DEFAULT = GB4
        fun ofMb(mb: Int) = entries.firstOrNull { it.mb == mb } ?: DEFAULT
    }
}

/** CPU 核心分配，启动时通过 taskset 绑定到指定核心。 */
enum class CpuCores(val count: Int, val label: String) {
    C2(2, "2 核"),
    C4(4, "4 核"),
    C6(6, "6 核"),
    C8(8, "8 核");

    companion object {
        val DEFAULT = C4
        fun ofCount(count: Int) = entries.firstOrNull { it.count == count } ?: DEFAULT
    }
}

/** 实例磁盘容量上限（用于资源圆环的磁盘占比显示）。 */
enum class DiskSize(val gb: Int, val label: String) {
    GB8(8, "8 GB"),
    GB16(16, "16 GB"),
    GB32(32, "32 GB"),
    GB64(64, "64 GB");

    val mb: Int get() = gb * 1024

    companion object {
        val DEFAULT = GB32
        fun ofMb(mb: Int) = entries.firstOrNull { it.mb == mb } ?: DEFAULT
    }
}

enum class InstanceState { NOT_INSTALLED, INSTALLING, READY, RUNNING }

/**
 * 可以共享给 Linux 桌面的 Android 目录，全部位于内部存储根下。
 * 选中后会被绑定到 guest 的 /root/Android/<dir>，桌面里直接读写手机文件。
 */
enum class ShareDir(val dir: String, val label: String) {
    DOWNLOAD("Download", "下载"),
    DOCUMENTS("Documents", "文档"),
    PICTURES("Pictures", "图片"),
    DCIM("DCIM", "相机"),
    MOVIES("Movies", "视频"),
    MUSIC("Music", "音乐");

    companion object {
        fun of(dir: String) = entries.firstOrNull { it.dir == dir }
    }
}

data class Instance(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val distro: Distro = Distro.UBUNTU,
    val desktop: Desktop = Desktop.GNOME,
    val screen: ScreenSize = ScreenSize.DEFAULT,
    val memoryMb: Int = MemorySize.DEFAULT.mb,
    val cores: Int = CpuCores.DEFAULT.count,
    val diskMb: Int = DiskSize.DEFAULT.mb,
    val sharedDirs: List<String> = emptyList(),
    val iconPath: String? = null,
    val state: InstanceState = InstanceState.NOT_INSTALLED,
    val progress: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val sizeMb: Int get() = desktop.sizeMb
    val subtitle: String
        get() = buildString {
            append("${distro.vendor} · ${desktop.label} · ${screen.label} · ${memoryMb / 1024}G · ${cores}核")
            if (sharedDirs.isNotEmpty()) append(" · 共享 ${sharedDirs.size} 个目录")
        }
}

/** 新建实例时提交的参数。 */
data class NewInstance(
    val name: String,
    val distro: Distro,
    val desktop: Desktop,
    val screen: ScreenSize,
    val memoryMb: Int = MemorySize.DEFAULT.mb,
    val cores: Int = CpuCores.DEFAULT.count,
    val diskMb: Int = DiskSize.DEFAULT.mb,
)
