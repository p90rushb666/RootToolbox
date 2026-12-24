import java.util.Properties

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
        versionCode = 22
        versionName = "3.1.0"
    }

    // 正式签名：项目根目录存在 keystore.properties 时启用，否则回退 debug 签名（保持本地可直接安装）。
    // keystore.properties 与 *.keystore 已在 .gitignore 中；正式分发必须配置，
    // 否则任何人用公开口令的 debug keystore 都能伪造同签名的更新包。
    val keystorePropsFile = rootProject.file("keystore.properties")
    val hasReleaseSigning = keystorePropsFile.isFile
    val keystoreProps = Properties().apply {
        if (hasReleaseSigning) keystorePropsFile.inputStream().use { load(it) }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // 和 mochi 官方 demo 一样发优化包：debug 包是解释执行 + 无 R8，启动和滚动都会明显更慢。
            isMinifyEnabled = true
            // 图标资源按名字动态读取，别裁资源。
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // 有正式签名就用正式签名，没有则回退 debug（本地构建仍可直接安装）。
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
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
    // 只设 file.encoding=UTF-8：不要在 Windows 上改 sun.jnu.encoding（它必须与系统 ANSI 代码页一致，
    // 改成 UTF-8 反而会让测试 worker 无法从含中文的工程路径加载 class —— ClassNotFoundException）。
    jvmArgs("-Dfile.encoding=UTF-8")
    systemProperty("file.encoding", "UTF-8")
}

dependencies {
    // mochi-compose 0.6.6 的 Android 制品编译基线为 Compose BOM 2026.02.00（Compose 1.10.3）；
    // 本项目固定用 Compose 1.10.6 运行（同属 1.10 线；Compose 1.12 会要求 AGP 9.1 与 compileSdk 37）。
    val composeVersion = "1.10.6"
    implementation("androidx.compose.ui:ui:$composeVersion")
    implementation("androidx.compose.ui:ui-graphics:$composeVersion")
    implementation("androidx.compose.foundation:foundation:$composeVersion")
    implementation("androidx.compose.runtime:runtime:$composeVersion")
    implementation("androidx.activity:activity-compose:1.12.4")
    // FileProvider / ContextCompat 等直接使用的 API：显式声明，不再只靠传递依赖。
    implementation("androidx.core:core:1.16.0")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-collections-immutable:0.5.2")

    implementation("io.github.feice11:mochi-compose:0.6.6")
    implementation("io.github.feice11:mochi-icons:0.6.6")
    // 3.0 外观系统：iPhone 系统语义色 / 控件配色（MochiIosTheme 同一套常量）与 Nothing 配色；
    // 运行时只换根部 MochiTheme 的 colors / LocalMochiControlPalette / materials，不替换界面树。
    implementation("io.github.feice11:mochi-ios:0.6.6")
    implementation("io.github.feice11:mochi-nothing:0.6.6")

    // 纯 JVM 单测（app/src/test，JUnit 4）：日志脱敏、路径校验、版本比较、模块文件名等纯逻辑。
    // 运行：./gradlew :app:testDebugUnitTest（CI 同此命令）。
    testImplementation("junit:junit:4.13.2")
}
