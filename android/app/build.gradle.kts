plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.bkw.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.bkw.app"
        minSdk = 26
        // 必须是 28：Android 10+ 禁止 targetSdk>=29 的应用执行私有目录里的文件，
        // 而 proot 与 rootfs 里的可执行文件都在 filesDir 下。代价是上不了 Google Play，
        // 只能自建渠道分发（Termux 当年也是靠 targetSdk 28 才能跑 proot）。
        targetSdk = 28
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    // foundation 是直接 import 的（layout / lazy / shape / background），显式声明不靠传递依赖
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.13.1")
    // viewModelScope / delay 直接使用，不依赖 lifecycle 的传递依赖
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

// Android Studio 同步时会把 prepareKotlinBuildScriptModel 当作每个模块的任务去请求，
// 而 Kotlin 插件只在根项目注册它，于是同步报 "not found in project ':app'"。
// 这里补一个空任务供 IDE 调用，不参与任何实际构建。
tasks.register("prepareKotlinBuildScriptModel")
