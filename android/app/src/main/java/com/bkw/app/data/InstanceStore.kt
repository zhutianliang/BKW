package com.bkw.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 实例清单持久化。数据量很小，用一个 JSON 文件即可，不引入数据库。 */
class InstanceStore(context: Context) {

    private val file = File(context.filesDir, "instances.json")

    fun load(): List<Instance> = runCatching {
        if (!file.exists()) return@runCatching emptyList()

        val array = JSONArray(file.readText())
        (0 until array.length()).map { index ->
            val o = array.getJSONObject(index)
            Instance(
                id = o.getString("id"),
                name = o.getString("name"),
                distro = Distro.of(o.optString("distro")),
                desktop = Desktop.of(o.optString("desktop")),
                screen = ScreenSize.of(o.optString("screen")),
                memoryMb = o.optInt("memoryMb", MemorySize.DEFAULT.mb),
                cores = o.optInt("cores", CpuCores.DEFAULT.count),
                diskMb = o.optInt("diskMb", DiskSize.DEFAULT.mb),
                iconPath = o.optString("iconPath").takeIf { it.isNotEmpty() },
                sharedDirs = o.optJSONArray("sharedDirs")?.let { arr ->
                    (0 until arr.length()).mapNotNull { i ->
                        arr.optString(i).takeIf { it.isNotEmpty() && ShareDir.of(it) != null }
                    }
                } ?: emptyList(),
                // 进程退出后运行态不会保留，重启一律回到可用态
                state = o.optString("state").toState(),
                progress = o.optInt("progress"),
                createdAt = o.optLong("createdAt"),
            )
        }
    }.getOrDefault(emptyList())

    fun save(instances: List<Instance>) {
        runCatching {
            val array = JSONArray()
            instances.forEach { instance ->
                array.put(
                    JSONObject().apply {
                        put("id", instance.id)
                        put("name", instance.name)
                        put("distro", instance.distro.id)
                        put("desktop", instance.desktop.id)
                        put("screen", instance.screen.id)
                        put("memoryMb", instance.memoryMb)
                        put("cores", instance.cores)
                        put("diskMb", instance.diskMb)
                        put("iconPath", instance.iconPath ?: "")
                        put("sharedDirs", JSONArray().apply { instance.sharedDirs.forEach { put(it) } })
                        put("state", instance.state.name)
                        put("progress", instance.progress)
                        put("createdAt", instance.createdAt)
                    }
                )
            }
            file.writeText(array.toString())
        }
    }

    private fun String.toState(): InstanceState = when (this) {
        InstanceState.INSTALLING.name -> InstanceState.INSTALLING
        InstanceState.RUNNING.name -> InstanceState.READY
        else -> runCatching { InstanceState.valueOf(this) }.getOrDefault(InstanceState.NOT_INSTALLED)
    }
}
