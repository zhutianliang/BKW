# BKW

BKW 是运行在 Android 上的 Linux 桌面环境（Ubuntu 24.04 + GNOME，免 Root）。本仓库包含：

- `android/`：Android 客户端源码（Kotlin + Jetpack Compose）
- `docs/`：官网与更新接口的 GitHub Pages 静态产物

## 官网

BKW 官方站点使用 Python 构建与提供更新检测接口，静态产物托管在 GitHub Pages。

- 官网：https://zhutianliang.github.io/windroid/
- 仓库：https://github.com/zhutianliang/windroid
- 更新检测接口：https://zhutianliang.github.io/windroid/api/update.json

## 目录结构

```
website/
├─ release.json          # 唯一版本信息源（版本号、更新说明、下载地址）
├─ templates/index.html  # 官网模板（单文件内联 CSS/JS，毛玻璃风格）
├─ build.py              # Python 构建脚本：模板 + release.json -> docs/
├─ server.py             # Python 标准库 HTTP 服务（含动态更新接口）
├─ docs/                 # GitHub Pages 静态站点产物
│  ├─ index.html
│  ├─ .nojekyll
│  └─ api/update.json
└─ README.md
```

## 本地运行

要求 Python 3.9+，无需安装第三方依赖。

```bash
cd website
python build.py            # 重新生成 docs/
python server.py           # http://127.0.0.1:8000
```

自定义端口：

```bash
set PORT=9000 && python server.py        # Windows CMD
$env:PORT=9000; python server.py         # PowerShell
PORT=9000 python server.py               # macOS / Linux
```

## 应用内检测更新接口

### 静态接口（GitHub Pages，直接可用）

```
GET https://zhutianliang.github.io/windroid/api/update.json
```

返回示例：

```json
{
  "ok": true,
  "latestVersionCode": 1,
  "latestVersionName": "0.1.0",
  "minSupportedVersionCode": 1,
  "forceUpdate": false,
  "downloadUrl": "https://github.com/zhutianliang/windroid/releases/latest",
  "releasePage": "https://github.com/zhutianliang/windroid/releases",
  "homepage": "https://zhutianliang.github.io/windroid/",
  "releaseNotes": "BKW 首个公开版本：……",
  "publishedAt": "2027-01-02"
}
```

### Python 动态接口

```
GET /api/update
GET /api/update?versionCode=1
GET /api/download        # 302 跳转到最新 APK 下载地址
```

带 `versionCode` 时会额外返回：

| 字段 | 说明 |
| --- | --- |
| `currentVersionCode` | 客户端当前版本号 |
| `hasUpdate` | `latestVersionCode > currentVersionCode` |
| `mustUpdate` | `forceUpdate == true` 或 `currentVersionCode < minSupportedVersionCode` |

所有接口均返回 `Access-Control-Allow-Origin: *`，响应带 `Cache-Control: no-store`。

### Android / Kotlin 调用示例

```kotlin
// 读取 release.json 中的 apiUrl 或直接写死
val url = "https://zhutianliang.github.io/windroid/api/update.json"
val json = URL(url).openStream().bufferedReader().use { it.readText() }
val obj = JSONObject(json)
val latestCode = obj.getInt("latestVersionCode")
val force = obj.optBoolean("forceUpdate", false)
val minSupported = obj.optInt("minSupportedVersionCode", 1)
val current = BuildConfig.VERSION_CODE

if (latestCode > current) {
    // 提示更新；强制更新条件：force || current < minSupported
}
```

## 发布新版本

1. 修改 `release.json` 中的 `versionCode`、`versionName`、`releaseNotes`、`publishedAt` 与 `downloadUrl`（同步更新 Android 工程的 `versionCode` / `versionName`）。
2. 运行 `python build.py` 重新生成 `docs/`。
3. 提交并推送到 `main` 分支，GitHub Pages 会自动更新。
4. 如需让下载按钮直接指向 APK，在 GitHub 创建对应 Release 并上传 APK，然后把 `downloadUrl` 改为该 Release 资产地址，再次构建推送。

## 部署说明

- GitHub Pages 配置：`main` 分支 / `docs` 目录。
- 站点使用单文件 HTML（CSS/JS 内联）、无外部图片依赖；字体来自 `miaoda.feishu.cn` CDN，并带系统字体回退。
- `docs/api/update.json` 由 `build.py` 自动生成，不需要手工维护。
