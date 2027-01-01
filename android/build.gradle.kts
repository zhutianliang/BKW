plugins {
    id("com.android.application") version "8.7.3" apply false
    // Kotlin 2.0.x 比 Android Studio 2026.2 老太多：它只在根项目注册
    // prepareKotlinBuildScriptModel，新版 IDE 会去 :app 找这个任务导致同步失败。
    id("org.jetbrains.kotlin.android") version "2.2.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.20" apply false
}
