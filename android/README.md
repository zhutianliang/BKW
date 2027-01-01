# BKW Android

BKW 的 Android 客户端源码（Kotlin + Jetpack Compose），包名 `com.bkw.app`。

## 环境要求

- JDK 17 或 21
- Android SDK（compileSdk 35，build-tools 35）
- 在 `android/local.properties` 写入本机 SDK 路径，例如：

```properties
sdk.dir=/path/to/Android/sdk
```

## 构建

```bash
./gradlew :app:assembleDebug
# Windows: gradlew.bat :app:assembleDebug
```

APK 输出在 `app/build/outputs/apk/debug/app-debug.apk`。也可以直接用 Android Studio 打开 `android/` 目录。

## 说明

- 应用使用 proot 在私有目录中运行 Ubuntu 24.04 + GNOME rootfs，因此 `targetSdk` 固定为 28。
- Dock 启动微信、QQ、VLC 的修复位于 `runtime/ProotCommand.kt` 与 `runtime/AppFixes.kt`。
- 应用内更新接口地址与格式见仓库根目录的官网文档及 `docs/api/update.json`。
