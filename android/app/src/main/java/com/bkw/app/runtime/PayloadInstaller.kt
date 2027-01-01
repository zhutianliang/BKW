package com.bkw.app.runtime

import android.content.Context
import com.bkw.app.data.Instance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * 安装流程：拉清单 → 下载 proot → 下载 rootfs → 解包 → 写启动脚本。
 * 进度 0..100：proot 0-4，rootfs 下载 4-90，解包 90-99。
 */
class PayloadInstaller(private val context: Context) {

    suspend fun install(instance: Instance, onProgress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        val paths = InstancePaths(context, instance.id)
        val dirs = RuntimeDirs(context)
        paths.ensureBase()
        dirs.ensure()
        onProgress(0)

        val manifest = PayloadClient.fetchManifest(RuntimeConfig.manifestUrl)

        // 1. proot 运行时包（Termux 官方构建：bionic 动态链接，含 loader 与依赖库；
        //    包内容变化时通过清单 sha256 判断需要重新安装）
        val prootArt = manifest.proot
        val stamp = File(dirs.prootDir, ".bundle-sha")
        val prootOk = dirs.prootBinary.exists() && dirs.prootBinary.canExecute() &&
            dirs.prootLoader.exists() && dirs.prootLoader.canExecute() &&
            (prootArt.sha256.isBlank() || (stamp.exists() && stamp.readText().trim() == prootArt.sha256))
        if (!prootOk) {
            val bundle = File(dirs.root, "proot-bundle.tar.gz")
            val part = File(dirs.root, "proot-bundle.part")
            if (part.exists() && prootArt.size > 0 && part.length() > prootArt.size) part.delete()
            PayloadDownloader.download(prootArt.url, part, prootArt.sha256, prootArt.size) { }
            if (!part.renameTo(bundle)) throw IOException("无法写入 proot 运行时包")

            val fresh = File(dirs.root, "proot.d.new")
            fresh.deleteRecursively()
            TarExtractor().extractGz(bundle, fresh)
            bundle.delete()
            File(fresh, "proot").setExecutable(true, false)
            File(fresh, "loader").setExecutable(true, false)

            dirs.prootDir.deleteRecursively()
            if (!fresh.renameTo(dirs.prootDir)) throw IOException("无法安装 proot 运行时")
            File(dirs.prootDir, ".bundle-sha").writeText(prootArt.sha256)
        }
        onProgress(4)

        // 2. rootfs 镜像
        val key = RuntimeConfig.rootKey(instance.distro.id, instance.desktop.id)
        val artifact = manifest.roots[key]
            ?: throw IOException("镜像仓库缺少 $key 的镜像")
        val cacheTar = File(context.cacheDir, "rootfs-$key.tar.gz")

        if (cacheTar.exists() && cacheTar.length() == artifact.size && artifact.size > 0) {
            onProgress(90)
        } else {
            if (cacheTar.exists()) cacheTar.delete()
            val part = File(cacheTar.path + ".part")
            PayloadDownloader.download(artifact.url, part, artifact.sha256, artifact.size) { pct ->
                onProgress(4 + pct * 86 / 100)
            }
            if (!part.renameTo(cacheTar)) throw IOException("无法写入镜像缓存")
        }

        // 3. 解包到临时目录，成功后再替换正式 rootfs，避免半成品被当成可用
        val fresh = File(paths.base, "rootfs.new")
        fresh.deleteRecursively()
        TarExtractor { pct -> onProgress(90 + pct * 9 / 100) }.extractGz(cacheTar, fresh)

        val old = File(paths.base, "rootfs.old")
        old.deleteRecursively()
        if (paths.rootfs.exists() && !paths.rootfs.renameTo(old)) throw IOException("无法替换旧系统目录")
        if (!fresh.renameTo(paths.rootfs)) throw IOException("无法完成系统目录安装")
        old.deleteRecursively()
        cacheTar.delete()

        // 4. 安装标记（启动脚本在每次启动时按当时的配置重写）
        paths.marker.writeText(System.currentTimeMillis().toString())
        onProgress(100)
    }
}
