plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 签名口令守卫照抄 :app 的模式（ARCO-产品设计规格.md §12.6）：release 产物必须用
// 与中枢（:app）同一把 arco_release.keystore 签名——signature 权限按证书比对，
// probe 若用默认 debug keystore 签名，中枢的 signature 权限系统层就会拒绝，测试无从谈起。
val requestedTasks = gradle.startParameter.taskNames
val needsReleaseSigning = requestedTasks.any { name ->
    name.contains("Release", ignoreCase = true) ||
        name.contains("Bundle", ignoreCase = true) ||
        name == "build" || name.endsWith(":build")
}
val arcoStorePassword = System.getenv("ARCO_STORE_PASSWORD")
val arcoKeyPassword = System.getenv("ARCO_KEY_PASSWORD")
if (needsReleaseSigning && (arcoStorePassword.isNullOrBlank() || arcoKeyPassword.isNullOrBlank())) {
    throw GradleException(
        "缺少 release 签名所需环境变量 ARCO_STORE_PASSWORD / ARCO_KEY_PASSWORD（或为空）。\n" +
            "修复（Windows 用户级，cmd 执行）：\n" +
            "    setx ARCO_STORE_PASSWORD \"<keystore 口令>\"\n" +
            "    setx ARCO_KEY_PASSWORD   \"<keystore 口令>\"\n" +
            "    setx ARCO_KEY_ALIAS      arco_key\n" +
            "⚠️ setx 只对之后新启动的进程生效——设置完必须重启终端 / Android Studio 再构建。"
    )
}

android {
    namespace = "com.gimw.arco.probe"
    compileSdk = 36

    defaultConfig {
        // applicationId **必须**不同于中枢（com.gimw.arco）：这台设备上的双态就是
        // 「probe=未登录的独立应用」 vs 「Arco=已登录中枢」，同包名会覆盖真机登录态（红线）。
        applicationId = "com.gimw.arco.brokerprobe"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.3-probe"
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
        release {
            isMinifyEnabled = false // 测试工具不混淆：logcat 里可读的栈比体积重要
            signingConfig = signingConfigs.getByName("release")
        }
    }

    // 与 :app 对齐（compileOptions 17 + kotlin jvmTarget 17），否则 javac 1.8 vs kotlin 21 不一致直接拒绝。
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // 零依赖：不依赖 :shared（独立实现线协议是有意为之的符合性验证），也不引入 Compose/协程。
}
