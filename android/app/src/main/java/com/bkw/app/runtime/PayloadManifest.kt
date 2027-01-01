package com.bkw.app.runtime

import org.json.JSONObject
import java.io.IOException
import java.net.URL

data class Artifact(
    val url: String,
    val sha256: String,
    val size: Long,
)

data class PayloadManifest(
    val version: Int,
    val proot: Artifact,
    val roots: Map<String, Artifact>,
) {
    companion object {
        fun parse(text: String, baseUrl: String): PayloadManifest {
            val json = JSONObject(text)

            fun artifactOf(key: String, o: JSONObject): Artifact {
                val rawUrl = o.optString("url")
                if (rawUrl.isBlank()) throw IOException("manifest 缺少 $key.url")
                val resolved = URL(URL(baseUrl), rawUrl).toString()
                return Artifact(
                    url = resolved,
                    sha256 = o.optString("sha256"),
                    size = o.optLong("size", 0L),
                )
            }

            val rootsJson = json.optJSONObject("roots") ?: JSONObject()
            val roots = mutableMapOf<String, Artifact>()
            val keys = rootsJson.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                roots[k] = artifactOf("roots.$k", rootsJson.getJSONObject(k))
            }

            val prootJson = json.optJSONObject("proot") ?: throw IOException("manifest 缺少 proot")
            return PayloadManifest(
                version = json.optInt("version", 1),
                proot = artifactOf("proot", prootJson),
                roots = roots,
            )
        }
    }
}

/** 下载与清单获取。全部是阻塞调用，调用方负责放到 IO 线程。 */
object PayloadClient {

    fun fetchManifest(url: String): PayloadManifest {
        val conn = try {
            (URL(url).openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
            }
        } catch (e: Exception) {
            throw IOException("无法连接镜像服务器", e)
        }
        try {
            val code = conn.responseCode
            if (code != 200) throw IOException("镜像服务器返回 $code")
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return PayloadManifest.parse(text, url)
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("解析镜像清单失败：${e.message}", e)
        } finally {
            conn.disconnect()
        }
    }
}
