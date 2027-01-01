package com.bkw.app.runtime

import android.content.Context
import com.bkw.app.data.Instance
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/** 进程级的运行中会话表。 */
object SessionManager {

    private val sessions = ConcurrentHashMap<String, DesktopSession>()

    /** 每个实例一个固定的本机 VNC 端口，避免多实例端口冲突。 */
    fun portFor(instanceId: String): Int = 5900 + (abs(instanceId.hashCode()) % 400)

    /** 选一个真正空闲的端口，避开上一次会话残留的 Xvnc 监听。 */
    private fun pickPort(instanceId: String): Int {
        val preferred = portFor(instanceId)
        for (p in preferred until preferred + 60) {
            if (isPortFree(p)) return p
        }
        return preferred
    }

    private fun isPortFree(port: Int): Boolean = try {
        java.net.ServerSocket(port, 1, java.net.InetAddress.getByName("127.0.0.1")).close()
        true
    } catch (_: Exception) {
        false
    }

    @Synchronized
    @Throws(IllegalStateException::class)
    fun start(context: Context, instance: Instance): DesktopSession {
        stop(instance.id)

        val paths = InstancePaths(context, instance.id)
        val dirs = RuntimeDirs(context)
        val proot = dirs.prootBinary

        if (!paths.marker.exists()) throw IllegalStateException("系统还没有安装完成")
        if (!proot.exists() || !proot.canExecute() || !dirs.prootLoader.exists()) {
            throw IllegalStateException("运行环境缺失，请重新安装")
        }
        paths.ensureBase()
        dirs.ensure()

        val port = pickPort(instance.id)
        AppFixes.ensure(context, paths)
        ProotCommand.writeStartScript(paths, instance, port, geometryFor(context, instance))
        val session = DesktopSession(
            instance = instance,
            port = port,
            paths = paths,
            prootBin = proot,
            tmpDir = dirs.tmp,
        )
        session.start()
        sessions[instance.id] = session
        return session
    }

    @Synchronized
    fun stop(instanceId: String) {
        sessions.remove(instanceId)?.stop()
    }

    fun get(instanceId: String): DesktopSession? = sessions[instanceId]

    /**
     * 计算 Xvnc 的屏幕尺寸。
     * AUTO 时按手机横屏的宽高比生成，桌面横屏显示时刚好撑满、不留黑边也不裁切。
     */
    private fun geometryFor(context: Context, instance: Instance): String {
        val s = instance.screen
        if (!s.isAuto) return "${s.width}x${s.height}"
        val (long, short) = screenSize(context)
        val w = 1600
        // 严格按屏幕宽高比取整，横屏铺满时不裁切也不留黑边
        val h = ((w.toFloat() * short / long).toInt()).coerceAtLeast(1)
        return "${w}x$h"
    }

    private fun screenSize(context: Context): Pair<Int, Int> {
        val a = if (android.os.Build.VERSION.SDK_INT >= 30) {
            val wm = context.getSystemService(android.view.WindowManager::class.java)
            val b = wm?.currentWindowMetrics?.bounds
            if (b != null && b.width() > 0 && b.height() > 0) b.width() to b.height() else null
        } else null
        val (w, h) = a ?: run {
            val dm = context.resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
        return maxOf(w, h) to minOf(w, h)
    }
}
