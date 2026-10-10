plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.kotlin.kapt")
}

// release 签名口令只从环境变量取，不回退默认值：**仅当**本次请求了 release 产物时才校验并拦下。
// ⚠️ Windows 下用 setx 写的是用户级环境变量，只对「之后新启动」的进程生效——改完必须重启终端/Android Studio。
// 详见 ARCO-产品设计规格.md §12.6。密码本身严禁写入任何入库文件。
//
// 为什么改成条件守卫（勿改回无条件抛）：GIGI V39-A1 实测——旧版在配置阶段无条件抛，挡死了
// debug/test/lint 等根本不用 release signingConfig 的任务（debug 走 Android 默认 debug keystore），
// 逼得排障者去 `reg query` 读注册表、把 keystore 口令明文打进会话日志。条件守卫后，
// 只有真正要打 release 包的任务才需要口令，其余棒可正常构建。
val requestedTasks = gradle.startParameter.taskNames
val needsReleaseSigning = requestedTasks.any { name ->
    name.contains("Release", ignoreCase = true) ||
        name.contains("Bundle", ignoreCase = true) ||
        name == "build" || name.endsWith(":build")
}
val arcoStorePassword = System.getenv("ARCO_STORE_PASSWORD")
val arcoKeyPassword = System.getenv("ARCO_KEY_PASSWORD")
if (needsReleaseSigning && (arcoStorePassword.isNullOrEmpty() || arcoKeyPassword.isNullOrEmpty())) {
    throw GradleException(
        "缺少 release 签名所需环境变量 ARCO_STORE_PASSWORD / ARCO_KEY_PASSWORD（或为空）。\n" +
            "修复（Windows 用户级，cmd 执行）：\n" +
            "    setx ARCO_STORE_PASSWORD \"<keystore 口令>\"\n" +
            "    setx ARCO_KEY_PASSWORD   \"<keystore 口令>\"\n" +
            "    setx ARCO_KEY_ALIAS      arco_key\n" +
            "⚠️ setx 只对之后新启动的进程生效——设置完必须重启终端 / Android Studio 再构建。\n" +
            "详见 ARCO-产品设计规格.md §12.6。禁止以空口令或默认口令产出未签名/错签名的 release 包。"
    )
}

android {
    namespace = "com.gimw.arco"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.gimw.arco"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "com.gimw.arco.debug.DebugCredentialInjector"
        // debug 共存：debug 包名加 .debug 后缀，与正式版同机共存；启动器标签一并区分
        manifestPlaceholders["appLabel"] = "Arco"

        // 云密码派生盐（规格 §4.2）：只从环境变量读，**缺省空串** ⇒ SaltProvider.available()=false
        // ⇒ 云封装层整体走 disabled 分支（不崩、不请求）。盐值不进任何入库文件、不进日志（§12.8）。
        // 未配置时构建照常通过——这是 M5 代码先行、现场验证等 SALT 的既定安排。
        val arcoCloudSalt = (System.getenv("ARCO_CLOUD_SALT") ?: "")
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
        buildConfigField("String", "ARCO_CLOUD_SALT", "\"$arcoCloudSalt\"")
    }

    signingConfigs {
        create("release") {
            storeFile = file("../arco_release.keystore")
            storePassword = arcoStorePassword
            keyAlias = System.getenv("ARCO_KEY_ALIAS") ?: "arco_key"
            keyPassword = arcoKeyPassword
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            manifestPlaceholders["appLabel"] = "Arco.debug"
        }
        release {
            // 2026-10-11 起开启 R8 混淆 + 资源裁剪（用户裁决：小圈子 200-300 人 + 云端隐私数据，须提高逆向门槛）。
            // 🔴 配套 keep 规则见 app/proguard-rules.pro；每次发版必须归档 mapping.txt 并做 release 真机冒烟。
            // ⚠️ R8 不改字符串常量：BuildConfig.ARCO_CLOUD_SALT 仍是明文，混淆 ≠「盐不可提取」（见规格 §3.1/§4.2）。
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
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
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(platform("androidx.compose:compose-bom:2025.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.navigation:navigation-compose:2.9.8")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose")
    implementation("androidx.lifecycle:lifecycle-runtime-compose")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.google.zxing:core:3.5.3")
    // Theme.Material3.* 主题 parent 由 Material Components 库提供
    implementation("com.google.android.material:material:1.12.0")

    implementation("androidx.room:room-runtime:2.7.1")
    implementation("androidx.room:room-ktx:2.7.1")
    kapt("androidx.room:room-compiler:2.7.1")

    implementation("androidx.work:work-runtime-ktx:2.10.2")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-tooling-preview")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")

    // debug 取证：凭据注入/导出（共存包之间转移登录态），参照 GIGI DebugCredentialInjector
    androidTestImplementation("androidx.test:runner:1.6.2")
}

kapt {
    arguments {
        arg("room.schemaLocation", "$projectDir/schemas")
    }
}
