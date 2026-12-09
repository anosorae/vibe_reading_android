import java.util.Properties
import org.gradle.api.tasks.testing.Test

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// ── 从 git tag 推导版本号：tag v1.2.3 → versionName "1.2.3", versionCode 10203 ──
fun gitVersionName(): String {
    val tag = providers.exec {
        commandLine("git", "describe", "--tags", "--abbrev=0")
    }.standardOutput.asText.get().trim().removePrefix("v")
    return if (tag.isNotEmpty()) tag else "0.0.0-dev"
}

fun gitVersionCode(): Int {
    val name = gitVersionName()
    val parts = name.split(".")
    val major = parts.getOrNull(0)?.toIntOrNull() ?: 0
    val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
    val patch = parts.getOrNull(2)?.toIntOrNull() ?: 0
    return major * 10000 + minor * 100 + patch
}

// ── 从 local.properties 读取调试用 LLM 默认配置（已 gitignore，不入库） ──
val localProps = Properties()
val localPropsFile = rootProject.file("local.properties")
if (localPropsFile.exists()) localProps.load(localPropsFile.inputStream())
val debugLlmApiBase = localProps.getProperty("llm.api.base", "")
val debugLlmApiKey = localProps.getProperty("llm.api.key", "")
val debugLlmModel = localProps.getProperty("llm.model", "")

// ── Release 签名配置：优先读环境变量（CI），否则读 local.properties（本地） ──
val keystorePath = System.getenv("KEYSTORE_PATH") ?: localProps.getProperty("keystore.path", "")
val keystorePassword = System.getenv("KEYSTORE_PASSWORD") ?: localProps.getProperty("keystore.password", "")
val keyAliasEnv = System.getenv("KEY_ALIAS") ?: localProps.getProperty("key.alias", "")
val keyPasswordEnv = System.getenv("KEY_PASSWORD") ?: localProps.getProperty("key.password", "")

android {
    namespace = "com.vibereading.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.vibereading.app"
        minSdk = 26
        targetSdk = 35
        versionCode = gitVersionCode()
        versionName = gitVersionName()

        // 调试用 LLM 默认配置（从 local.properties 注入，DataStore 无值时回退）
        buildConfigField("String", "DEBUG_LLM_API_BASE", "\"$debugLlmApiBase\"")
        buildConfigField("String", "DEBUG_LLM_API_KEY", "\"$debugLlmApiKey\"")
        buildConfigField("String", "DEBUG_LLM_MODEL", "\"$debugLlmModel\"")

        ksp {
            arg("room.schemaLocation", "$projectDir/schemas")
        }
    }

    signingConfigs {
        create("release") {
            if (keystorePath.isNotEmpty() && keystorePassword.isNotEmpty()
                && keyAliasEnv.isNotEmpty() && keyPasswordEnv.isNotEmpty()
            ) {
                storeFile = rootProject.file(keystorePath)
                storePassword = keystorePassword
                keyAlias = keyAliasEnv
                keyPassword = keyPasswordEnv
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (keystorePath.isNotEmpty()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    // 按架构拆分 APK，每个架构独立包，体积更小
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            isUniversalApk = true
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
        buildConfig = true
    }

    androidResources {
        // 词典资产已 gzip 预压缩（tools/build_dict_db.py），扩展名用 .dict 避免
        // AGP 对 .gz 资产自动解压；noCompress 原样打包避免 AAPT 二次 deflate 膨胀
        // （实测默认 deflate 20.3MB → 原样打包 18.7MB）
        noCompress += "dict"
    }

    testOptions {
        unitTests {
            // Robolectric 单测走真实 Android 类，避免 mockable jar 抛 "not mocked"
            isReturnDefaultValues = true
            isIncludeAndroidResources = true
        }
    }

    lint {
        // 基线起步：不因 lint 问题中断构建，遗留问题随迭代逐步清理
        abortOnError = false
    }
}

dependencies {
    // Compose BOM（2026.06.01 = compose 1.11.4 + material3 1.4.0：
    // 含 ModalBottomSheet「内容变高保持全开」上游修复 b/324934884；
    // 再往上 2026.08.00 起映射 compose 1.12.x，需 compileSdk 37 + AGP 9.1，暂不跟）
    val composeBom = platform("androidx.compose:compose-bom:2026.06.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // Core
    implementation("androidx.core:core-ktx:1.15.0")
    // 启动页：Android 12+ SplashScreen API 的兼容库（API 26–30 走兼容实现），
    // 配合 Theme.VibeReading.Starting 消除启动闪白与图标跳动（见 docs/ADR-008）
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    // Navigation
    implementation("androidx.navigation:navigation-compose:2.8.5")

    // Room
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    // DataStore
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    // 用户上传封面的 EXIF 方向读取（minSdk 26 用不了 API 28 才有的 ImageDecoder）
    implementation("androidx.exifinterface:exifinterface:1.3.7")

    // OkHttp（SSE 流式响应由 LlmApiService 自行解析，未用 okhttp-sse）
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // JSON
    implementation("com.google.code.gson:gson:2.11.0")

    // HTML/XML 解析（EPUB 正文提取；ADR-002）
    implementation("org.jsoup:jsoup:1.18.3")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // 内嵌 HTTP 服务器（Web 伴读服务，ADR-005；legado 同款）
    implementation("org.nanohttpd:nanohttpd:2.3.1")

    // ── 单测（排版引擎：Robolectric NATIVE 提供真实换行测量） ──
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-text")
    testImplementation("androidx.compose.ui:ui-unit")
    testImplementation("androidx.compose.ui:ui-graphics")
    // 气泡点按手势单测：Robolectric + Compose UI 测试（注入指针事件验证消费契约）。
    // 注意 Robolectric 单测使用 debug 变体合并清单（test_config.properties 的
    // android_merged_manifest 指向 debug），ComponentActivity 必须经 debugImplementation 提供
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("androidx.room:room-testing:2.6.1")
    testImplementation("androidx.sqlite:sqlite-framework:2.4.0")
    testImplementation("androidx.test:runner:1.6.2")
    testImplementation("androidx.test.ext:junit:1.2.1")
}

// ── Robolectric android-all 离线供给 ──
// Robolectric 运行时默认按需从 Maven 拉 android-all 到 ~/.m2，CI 冷缓存时
// 一次拉取抖动会让整批 Robolectric 单测在沙箱初始化阶段全灭（Failed to fetch
// maven artifact）。改由 Gradle 解析下载（进 setup-gradle 持久化的依赖缓存），
// 拷贝到固定目录并开启 offline 模式：测试运行期零网络拉取，本地与 CI 一致。
// 两个构件版本须与 robolectric:4.14.1 对 SDK 34/35 期望的 android-all 修订一致。
// 两个版本必须分属不同配置：同模块双版本声明在同一配置里会被冲突解析只留一个
val robolectricDeps14 = configurations.detachedConfiguration(
    dependencies.create("org.robolectric:android-all-instrumented:14-robolectric-10818077-i7")
)
val robolectricDeps15 = configurations.detachedConfiguration(
    dependencies.create("org.robolectric:android-all-instrumented:15-robolectric-12650502-i7")
)
val robolectricDepsDir = layout.buildDirectory.dir("robolectric-deps")
tasks.register<Copy>("copyRobolectricDeps") {
    from(robolectricDeps14, robolectricDeps15)
    into(robolectricDepsDir)
}
tasks.withType<Test> {
    dependsOn("copyRobolectricDeps")
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricDepsDir.get().asFile.absolutePath)
}
