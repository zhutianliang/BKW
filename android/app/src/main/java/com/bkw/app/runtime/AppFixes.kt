package com.bkw.app.runtime

import android.content.Context
import java.io.File

/**
 * 随 APK 携带的运行时补丁，启动前铺进 rootfs。
 * 镜像为了体积裁掉的东西（libatomic1）和需要在宿主侧生成的库（VLC 的 root 检测 shim），
 * 都从这里补，避免为了几 KB 的库重新下发整个 rootfs。
 */
object AppFixes {

    private val FILES = mapOf(
        "libatomic1.deb" to "tmp/appfix/libatomic1.deb",
        "libbkw-nonroot.so" to "tmp/appfix/libbkw-nonroot.so",
    )

    fun ensure(context: Context, paths: InstancePaths) {
        FILES.forEach { (asset, relative) ->
            val target = File(paths.rootfs, relative)
            try {
                target.parentFile?.mkdirs()
                context.assets.open("appfix/$asset").use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            } catch (_: Exception) {
                // 补丁没铺上不该拦住桌面启动，对应应用会自己报缺库
            }
        }
    }
}
