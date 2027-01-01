package com.bkw.app.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bkw.app.data.Instance
import com.bkw.app.data.InstanceState
import com.bkw.app.data.InstanceStore
import com.bkw.app.data.NewInstance
import com.bkw.app.data.ScreenSize
import com.bkw.app.runtime.DiskSampler
import com.bkw.app.runtime.InstancePaths
import com.bkw.app.runtime.PayloadInstaller
import com.bkw.app.runtime.ResourceSampler
import com.bkw.app.runtime.ResourceSnapshot
import com.bkw.app.runtime.SessionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

class HomeViewModel(app: Application) : AndroidViewModel(app) {

    private val store = InstanceStore(app)
    private val installer = PayloadInstaller(app)

    private val _instances = MutableStateFlow(store.load())
    val instances: StateFlow<List<Instance>> = _instances.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** 每个运行中实例的实时资源占用（CPU / 内存），供主页圆环图展示。 */
    private val _stats = MutableStateFlow<Map<String, ResourceSnapshot>>(emptyMap())
    val stats: StateFlow<Map<String, ResourceSnapshot>> = _stats.asStateFlow()

    private val installJobs = mutableMapOf<String, Job>()

    init {
        // 上次安装被系统杀进程打断的实例，启动后自动续装
        _instances.value.filter { it.state == InstanceState.INSTALLING }.forEach { install(it.id) }
        startStatsPolling()
    }

    private fun startStatsPolling() {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                val next = HashMap<String, ResourceSnapshot>()
                for (inst in _instances.value) {
                    if (inst.state != InstanceState.RUNNING) continue
                    val session = SessionManager.get(inst.id) ?: continue
                    val pid = session.pid()
                    if (pid <= 0) continue
                    val snap = ResourceSampler.sample(pid, inst.cores, inst.memoryMb)
                    // 磁盘：rootfs 实际占用 / 用户配置的容量上限
                    val used = DiskSampler.dirUsage(InstancePaths(app, inst.id).rootfs)
                    val usedMb = (used / 1048576L).toInt()
                    val totalMb = inst.diskMb.coerceAtLeast(1)
                    next[inst.id] = snap.copy(
                        diskUsedMb = usedMb,
                        diskTotalMb = totalMb,
                        diskPercent = (usedMb * 100 / totalMb).coerceIn(0, 100),
                    )
                }
                _stats.value = next
                delay(1500)
            }
        }
    }

    fun create(request: NewInstance) {
        val instance = Instance(
            name = request.name.trim().ifEmpty { suggestName() },
            distro = request.distro,
            desktop = request.desktop,
            screen = request.screen,
            memoryMb = request.memoryMb,
            cores = request.cores,
            diskMb = request.diskMb,
        )
        _instances.update { listOf(instance) + it }
        persist()
        install(instance.id)
    }

    fun rename(id: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        update(id) { it.copy(name = trimmed) }
    }

    fun updateConfig(
        id: String,
        memoryMb: Int,
        cores: Int,
        diskMb: Int,
        screen: ScreenSize,
        sharedDirs: List<String>,
    ) {
        update(id) {
            it.copy(
                memoryMb = memoryMb,
                cores = cores,
                diskMb = diskMb,
                screen = screen,
                sharedDirs = sharedDirs,
            )
        }
    }

    /** 把裁剪好的图标（192×192）存进应用私有目录。 */
    fun setIconBitmap(id: String, bitmap: Bitmap) {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val dir = File(app.filesDir, "icons").apply { mkdirs() }
            // 文件名带时间戳：iconPath 每次都会变，StateFlow 才会推送新值、
            // 卡片的 remember(iconPath) 也会重新解码。固定文件名的话第二次改图标界面不会刷新。
            val file = File(dir, "${id}_${System.currentTimeMillis()}.png")
            val ok = runCatching {
                FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
                true
            }.getOrDefault(false)
            if (ok) {
                val old = find(id)?.iconPath
                update(id) { it.copy(iconPath = file.absolutePath) }
                if (!old.isNullOrEmpty() && old != file.absolutePath) {
                    runCatching { File(old).delete() }
                }
            } else {
                file.delete()
                _message.value = "图标保存失败"
            }
        }
    }

    fun delete(id: String) {
        installJobs.remove(id)?.cancel()
        val paths = InstancePaths(getApplication(), id)
        _instances.update { list -> list.filterNot { it.id == id } }
        persist()
        viewModelScope.launch(Dispatchers.IO) {
            SessionManager.stop(id)
            paths.wipe()
            // 图标文件名是 <id>_<时间戳>.png，按前缀一起清掉
            File(getApplication<Application>().filesDir, "icons")
                .listFiles()
                ?.filter { it.name.startsWith(id) }
                ?.forEach { it.delete() }
        }
    }

    /** 真实安装：从镜像服务器下载 proot 与 rootfs 并解包。 */
    fun install(id: String) {
        if (installJobs[id]?.isActive == true) return
        val current = find(id) ?: return

        update(id) { it.copy(state = InstanceState.INSTALLING, progress = 0) }

        installJobs[id] = viewModelScope.launch {
            try {
                installer.install(current) { pct ->
                    // 进度回调在 IO 线程，只更新内存状态，不频繁写盘
                    _instances.update { list ->
                        list.map { if (it.id == id) it.copy(progress = pct) else it }
                    }
                }
                update(id) { it.copy(state = InstanceState.READY, progress = 100) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("BKW", "install failed", e)
                update(id) { it.copy(state = InstanceState.NOT_INSTALLED, progress = 0) }
                _message.value = "安装失败：${e.message ?: "未知错误"}"
            } finally {
                installJobs.remove(id)
            }
        }
    }

    fun cancelInstall(id: String) {
        installJobs.remove(id)?.cancel()
        update(id) { it.copy(state = InstanceState.NOT_INSTALLED, progress = 0) }
    }

    /** 启动 proot 会话；成功返回 true，调用方据此进入桌面页。 */
    fun start(id: String): Boolean {
        val inst = find(id) ?: return false
        if (inst.state != InstanceState.READY) return false
        return try {
            SessionManager.start(getApplication(), inst)
            update(id) { it.copy(state = InstanceState.RUNNING) }
            true
        } catch (e: Exception) {
            android.util.Log.e("BKW", "start failed", e)
            _message.value = "启动失败：${e.message ?: "未知错误"}"
            false
        }
    }

    fun stop(id: String) {
        update(id) { if (it.state == InstanceState.RUNNING) it.copy(state = InstanceState.READY) else it }
        viewModelScope.launch(Dispatchers.IO) { SessionManager.stop(id) }
    }

    fun clearMessage() {
        _message.value = null
    }

    private fun find(id: String): Instance? = _instances.value.firstOrNull { it.id == id }

    private fun update(id: String, block: (Instance) -> Instance) {
        _instances.update { list -> list.map { if (it.id == id) block(it) else it } }
        persist()
    }

    private fun persist() = store.save(_instances.value)

    private fun suggestName(): String {
        var index = 1
        val taken = _instances.value.map { it.name }.toSet()
        while ("实例 $index" in taken) index++
        return "实例 $index"
    }
}
