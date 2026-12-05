plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.mochi.rootbox"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.mochi.rootbox"
        minSdk = 29
        targetSdk = 36
        versionCode = 8
        versionName = "2.4.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            // 和 mochi 官方 demo 一样发优化包：debug 包是解释执行 + 无 R8，启动和滚动都会明显更慢。
            isMinifyEnabled = true
            // 图标资源按名字动态读取，别裁资源。
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // 用 debug 签名，方便直接安装（分发时再换正式签名）。
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets["main"].assets.srcDir(rootProject.file("modules"))

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// Windows + 含中文的工程路径：test worker 默认用系统编码（GBK）解析 classpath，
// 会把中文目录名读坏导致 ClassNotFoundException，这里强制 UTF-8。
tasks.withType<Test>().configureEach {
    jvmArgs("-Dfile.encoding=UTF-8", "-Dsun.jnu.encoding=UTF-8")
    systemProperty("file.encoding", "UTF-8")
}

dependencies {
    // mochi-compose 0.3.0 仍以 Compose 1.10 为基线（POM 的 BOM 与 0.2.0 相同），整条 Compose 栈保持 1.10。
    val composeVersion = "1.10.6"
    implementation("androidx.compose.ui:ui:$composeVersion")
    implementation("androidx.compose.ui:ui-graphics:$composeVersion")
    implementation("androidx.compose.foundation:foundation:$composeVersion")
    implementation("androidx.compose.runtime:runtime:$composeVersion")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-collections-immutable:0.5.2")

    implementation("io.github.feice11:mochi-compose:0.3.0")
    implementation("io.github.feice11:mochi-icons:0.3.0")

    // 纯 JVM 单测：验证日志脱敏等不依赖 Android 框架的逻辑。
    testImplementation("junit:junit:4.13.2")

    // 设备端测试：中文工程路径下 JVM test worker 无法加载测试类，改用 instrumentation 跑。
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}
