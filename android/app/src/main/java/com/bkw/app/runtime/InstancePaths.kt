package com.bkw.app.runtime

import android.content.Context
import java.io.File

/** 单实例的磁盘布局。rootfs 必须放在应用私有可执行目录，不能放外置存储。 */
class InstancePaths(context: Context, instanceId: String) {
    val base = File(File(context.filesDir, "instances"), instanceId)
    val rootfs = File(base, "rootfs")
    val marker = File(base, ".installed")

    fun ensureBase() {
        base.mkdirs()
    }

    fun wipe() {
        base.deleteRecursively()
    }
}

/** 共享运行时目录：proot 二进制与临时目录，所有实例共用一份。 */
class RuntimeDirs(context: Context) {
    val root = File(context.filesDir, "runtime")

    /** proot 运行时包目录：proot、loader、libtalloc.so.2、libandroid-shmem.so。 */
    val prootDir = File(root, "proot.d")
    val prootBinary = File(prootDir, "proot")
    val prootLoader = File(prootDir, "loader")
    val tmp = File(root, "tmp")

    fun ensure() {
        root.mkdirs()
        tmp.mkdirs()
    }
}
