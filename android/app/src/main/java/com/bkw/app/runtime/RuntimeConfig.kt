package com.bkw.app.runtime

/**
 * 镜像服务器配置。
 *
 * 约定：在 MIRROR_BASE 下放一个 manifest.json，描述 proot 二进制与各 rootfs 的
 * 相对地址、sha256、大小；客户端只信任这个清单，不写死任何版本。
 *
 * manifest.json 结构：
 * {
 *   "version": 1,
 *   "proot": { "url": "proot-aarch64", "sha256": "...", "size": 123456 },
 *   "roots": {
 *     "ubuntu-xfce": { "url": "ubuntu-24.04-xfce-arm64.tar.gz", "sha256": "...", "size": 413000000 },
 *     "debian-xfce": { ... }
 *   }
 * }
 */
object RuntimeConfig {

    /** 镜像服务器地址（通用 ISO 镜像与 BKW 运行时镜像共用这一台机器）。 */
    const val MIRROR_BASE = "http://39.104.28.191/bkw/linux/"

    val manifestUrl: String get() = MIRROR_BASE.trimEnd('/') + "/manifest.json"

    fun rootKey(distroId: String, desktopId: String): String = "$distroId-$desktopId"
}
