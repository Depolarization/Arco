import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.multiplatform")
    // CMP 插件：提供 compose.* 依赖访问器（Task 5 迁 UI 时直接用 compose.foundation/material3）
    id("org.jetbrains.compose")
    // Compose 编译器插件：🔴 要求 classpath 上有 compose runtime，故 commonMain 必须声明 compose.runtime
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    // Room 注解处理：KMP 只有 KSP 形态（kapt 不支持非 JVM 目标），Task 3 起接管 data/local
    id("com.google.devtools.ksp")
}

kotlin {
    // JVM 族两端对齐 :app 的 jvmTarget 17（不启 toolchain，本机只有 JDK 11/21）
    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            // expect/actual object（ArcoLog 等 W3b 平台契约）在 Kotlin 2.1 仍标 Beta，会刷 KT-61573 警告；显式放行。
            freeCompilerArgs.add("-Xexpect-actual-classes")
        }
    }
    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            freeCompilerArgs.add("-Xexpect-actual-classes")
        }
    }

    sourceSets {
        val commonMain by getting
        val commonTest by getting

        // jvmShared* = androidMain / desktopMain 共同 dependsOn 的 JVM 族中间源集。
        // 🔴 默认层级模板不为 android+jvm 建共享层（androidTarget 与 jvm() 不同组），故手动建；
        //    并必须显式 dependsOn(commonMain/commonTest)，否则看不到 common 声明。
        val jvmSharedMain by creating { dependsOn(commonMain) }
        val jvmSharedTest by creating { dependsOn(commonTest) }
        val androidMain by getting {
            dependsOn(jvmSharedMain)
            // Android 平台壳的 DataStore：平台环境用 `preferencesDataStoreFile` 复用既有委托的落点，
            // 保证迁移到 preferences-core 后与老用户盘上 pb 文件逐字节同路径（设置不丢）。
            dependencies {
                implementation("androidx.datastore:datastore-preferences:1.1.1")
                // W3d2：KeepAliveWorker/Schedule 迁入 androidMain（WorkManager 是 Android 库）。
                // 版本与 :app 逐字一致（2.10.2），不新增版本轴。
                implementation("androidx.work:work-runtime-ktx:2.10.2")
                // W5a：ArcoAvatar 的远程头像 actual（Coil2 是 Android-only，LocalContext+ImageRequest
                // 留在 androidMain 平台壳）。版本与 :app 逐字一致（2.7.0），不新增版本轴。
                implementation("io.coil-kt:coil-compose:2.7.0")
                // W5d：LoginScreen 的 BackHandler 壳（版本与 :app 逐字一致 1.8.2，不新增版本轴）。
                // Google 的 activity-compose 没有 JVM/desktop 变体 ⇒ 共享侧走 expect，桌面 actual 为 no-op。
                implementation("androidx.activity:activity-compose:1.8.2")
                // W5d：QrImageSaver/二维码编码迁入 androidMain（MediaStore + ZXing 是 Android 侧实现）。
                // zxing core 本身是纯 JVM 库，但桌面侧 actual 本轮留空 ⇒ 只挂 androidMain，版本与 :app 逐字一致。
                implementation("com.google.zxing:core:3.5.3")
            }
        }
        val desktopMain by getting {
            dependsOn(jvmSharedMain)
            // 桌面端 Room 驱动：把 SQLite 原生库打进 JVM 侧（android 侧由框架自带）
            dependencies {
                implementation("androidx.sqlite:sqlite-bundled:2.7.1")
                // W7a：DPAPI 凭据存储（Crypt32Util）。版本主代理实测可解析（aliyun/public 镜像）。
                implementation("net.java.dev.jna:jna-platform:5.19.1")
                // W7a：二维码编码 actual（ZXing core 纯 JVM 库，版本与 :app 逐字一致，不新增版本轴）。
                implementation("com.google.zxing:core:3.5.3")
            }
        }
        val androidUnitTest by getting { dependsOn(jvmSharedTest) }
        val desktopTest by getting {
            dependsOn(jvmSharedTest)
            dependencies {
                implementation("androidx.sqlite:sqlite-bundled:2.7.1")
                // W7b：`:shared:desktopTest` 原本只有 skiko 的 **Java** 层（skiko-awt），没有宿主平台的
                // 原生库（skiko-awt-runtime-windows-x64）⇒ 任何 `Image.makeFromEncoded` 都会
                // ExceptionInInitializerError（W7a 的二维码出图因此只能人工复测）。头像解码要真跑单测，
                // 就把桌面运行时同一份原生栈拿进来：compose.desktop.currentOs（CMP 插件管的坐标，
                // 与 :desktop 运行时同一 artifact，本机 --offline 已实测可解析 ⇒ 不新增版本轴）。
                implementation(compose.desktop.currentOs)
            }
        }

        commonMain.dependencies {
            // 1.8.1：room-migration 2.8.5 的运行时下限（其 schema bundle 序列化器由该版本 core 生成），
            // 与 KSP 处理类路径共用同一个 classloader ⇒ 留在 1.7.3 会 AbstractMethodError: typeParametersSerializers
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
            // 满足 Compose 编译器插件的 runtime 前置（同时为 Task 5 的 UI 迁入铺路）
            implementation(compose.runtime)
            // 🔴 W4：资源库必须用 **api** —— :app 原地改调用点后要直接 import
            //    org.jetbrains.compose.resources.{stringResource,painterResource,Res}，implementation 不外露。
            api(compose.components.resources)
            // 🔴 W5a：UI 叶子层（ui/theme + ui/components）迁入 jvmSharedMain。
            // 这三条解析出的仍是 androidx.compose.* 坐标（CMP 对 AndroidX 的 thin wrapper），
            // 与 :app bom 2025.09.00 是同一 artifact 组 ⇒ Gradle 取高版本收敛，用 implementation 即可
            //（:app 自己已声明 material3/ui/icons-extended，不需要 shared 再 api 暴露一层版本源）。
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.materialIconsExtended)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmSharedMain.dependencies {
            implementation("com.squareup.okhttp3:okhttp:4.12.0")
            // v9 DoH 解析（ArcoDns）：绕开 ISP 对 supabase.co 的 DNS 污染；坐标与 okhttp 逐字对齐。
            implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")
            // 扫码授权的**亮度解码**（QrLuminanceDecoder）是纯 JVM 逻辑，放在 jvmSharedMain 才能被
            // JVM 单测覆盖（相机 Y 平面拷贝的 stride 处理是最容易错的一环）。坐标/版本与
            // androidMain、desktopMain 逐字一致 ⇒ 不新增版本轴，离线缓存已有。
            implementation("com.google.zxing:core:3.5.3")
            // Room KMP：runtime 必须在 android/desktop 两端源集共同可见（jvmSharedMain 是它们的父集）
            implementation("androidx.room:room-runtime:2.8.5")
            // 🔴 W3d 实测项：org.json 是 Android 框架自带、桌面 JVM 类路径没有。
            // 加进 jvmSharedMain 让两端都能编译（Android 侧运行时仍由 boot classpath 的框架实现优先）。
            implementation("org.json:json:20240303")
            // DataStore 偏好设置跨平台核心：设置/窗口/自启三张 pb 表迁入 jvmSharedMain 后，
            // 用 PreferenceDataStoreFactory.create(produceFile = { File }) 建实例，落点由 PlatformEnv 提供；
            // 版本与 :app / androidMain 一致（1.1.1），不新增版本轴。
            implementation("androidx.datastore:datastore-core:1.1.1")
            implementation("androidx.datastore:datastore-preferences-core:1.1.1")
            // 🔴 W5b：三屏 ViewModel 用到 viewModel()/collectAsStateWithLifecycle()。
            // 2.9.0 = :app 经 compose-bom 2025.09.00 在 debugRuntimeClasspath 上实际解析到的 lifecycle 版本
            //（实测 :app:dependencies 得出），共享侧同值 ⇒ 运行时不产生第二套 lifecycle。
            implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
            implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
            // W5d 探测：ArcoNavHost 迁入需要 navigation-compose；LoginScreen 的 BackHandler 需要 activity-compose。
            // W5d：ArcoNavHost 迁入。实测 Google 的 navigation-compose 2.9.8 **有 JVM 变体**
            //（`:shared:compileKotlinDesktop` 解析通过），与 :app 同版本 ⇒ 两端同一份 artifact，不新增版本轴。
            implementation("androidx.navigation:navigation-compose:2.9.8")
        }
        jvmSharedTest.dependencies {
            implementation(kotlin("test"))
            implementation("junit:junit:4.13.2")
            // 随 auth/update/window 的纯单测迁入：版本与 :app 现有一致（不新增版本轴）。
            // coroutines-test 1.8.1 = :app testRuntimeClasspath 实际解析到的版本；mockwebserver 钉 4.12.0 对齐 okhttp。
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
            implementation("com.squareup.okhttp3:mockwebserver:4.12.0")
        }
    }
}

android {
    namespace = "com.gimw.arco.shared"
    compileSdk = 36

    defaultConfig {
        minSdk = 24
    }

    // 🔴 2026-10-18：android 单元测试里 `android.util.Log` 未 mock ⇒ 任何走到 ArcoLog 的生产路径
    //    （如 CloudBaseGateway 的失败分支日志）会抛「Method w in android.util.Log not mocked」。
    //    桌面变体走 stdout 不受影响，故此前从未暴露。返回默认值 = 单元测试标准做法（仅测试期生效）。
    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    compileOptions {
        // domain 用 java.time，minSdk=24 ⇒ android 侧需 core library desugaring（与 :app 同版本 2.1.5）
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // W3c：AGP 不认 KMP 的 jvmSharedTest 源集目录，只按自己的 `test` 源集收资源，
    // 故把同一份 resources 挂进 unit test 的 sourceset ⇒ testDebugUnitTest 才读得到取证文件。
    sourceSets.getByName("test") {
        resources.srcDir("src/jvmSharedTest/resources")
    }
}

// 🔴 W4：把 Res 类的生成包钉死为 com.gimw.arco.shared.generated —— :app 与未来 :shared UI 都 import 这一个名字，
//    不依赖默认推导（默认推导随 module 名变化，改名会打断所有调用点）。
compose.resources {
    publicResClass = true
    packageOfResClass = "com.gimw.arco.shared.generated"
}

// KSP 在 desktop 目标的 javac/kotlin 目标要对齐：jvmTarget 已锁 17，但 KMP 的 desktop JavaCompile
// 默认取运行 JDK（21）⇒ 校验报 "Inconsistent JVM-target compatibility"，显式钉回 17。
tasks.withType<JavaCompile>().configureEach {
    sourceCompatibility = "17"
    targetCompatibility = "17"
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    // 🔴 KMP 下 KSP 没有 kapt 那种「一个配置管全部」的形态：每个目标一条配置，两端都得挂，
    //    否则只有一侧生成 Room 代码（另一侧运行时 "could not create an instance of ArcoDatabase_Impl"）。
    add("kspAndroid", "androidx.room:room-compiler:2.8.5")
    add("kspDesktop", "androidx.room:room-compiler:2.8.5")
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// W3c：jvmSharedTest 的离线取证 / 赛季资源（P1_game_records_menggong.bin、ann*.{html,json}）
// 需同时进入 desktopTest 与 android unit test 的**运行时 classpath**——这些测试用
// `classLoader.getResourceAsStream(name)` 从 classpath 根读取。两条目标各有一套机制：
//  • desktop：KMP 的 jvm 目标不给 jvmSharedTest/desktopTest 跑 processResources ⇒ 直接把目录挂上 classpath；
//  • android：AGP 只认自己的 `test` 源集（上面 sourceSets 那段）。
// 目录条目 = classpath 根，等价于原 :app 测试资源布局。
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    classpath += files("src/jvmSharedTest/resources")
}

// 🔴 2026-10-17 P0（桌面用户实测「主页滑动即崩」）：androidx.navigation:navigation-compose:2.9.8 的 JVM
//    变体解析把整个 compose 1.7.2 的 *-jvmstubs 桩家族拖上 desktop 编译类路径，其中
//    ui-graphics-jvmstubs 的 Path_commonStubsKt（桩函数体 = throw NotImplementedError）与 CMP 1.8.2
//    ui-graphics-desktop 的真实现构成同包同签名顶级函数 ⇒ Kotlin 编译器绑定了桩 facade（实测全量扫描：
//    打包产物 65 jar 中唯一引用者 = ArcoChartsKt → Path_commonStubsKt；:desktop 自身产物零引用）。
//    桩 jar 是 androidx 内部跨模块编译用的、不进打包运行时 ⇒ ArcoCharts 首次画图即 NoClassDefFoundError。
//    修法 = 按模块排除桩（CMP 对 compose.ui 家族都有真 desktop 实现兜底；jvmSharedMain/desktopMain
//    无任何 androidx.navigation 代码引用，W7d 已因此重写导航路由）。回归闸：.agent_work/verify_no_stub_bindings.py
configurations.configureEach {
    exclude(group = "androidx.compose.ui", module = "ui-graphics-jvmstubs")
    // 同一桩家族：navigation-compose-jvmstubs 被运行时类路径带进打包产物（DialogHostKt → Dialog_commonStubsKt）。
    // 桌面侧零代码引用 androidx.navigation（W7d 已重写路由，expect/actual 无 import）⇒ 整 jar 排除，
    // 桩代码不进包。回归闸 verify_no_stub_bindings.py 对「包内任何 *_commonStubsKt 引用」零容忍。
    exclude(group = "androidx.navigation", module = "navigation-compose-jvmstubs")
}

// 🔴 KSP 的 kspPluginClasspath 里 symbol-processing-2.1.20-1.0.32 自带 kotlinx-serialization 1.6.3，
//    且处理器类加载器 parent-first ⇒ room-migration 2.8.5 的 schema bundle 序列化器（按 1.8.1 生成）
//    对不上 1.6.3 的 GeneratedSerializer ⇒ 只要 schemas/ 里已有 json 可读就 AbstractMethodError。
//    冲突解法：把这条配置里的 serialization 钉到 1.8.1（与 room-migration 2.8.5 的运行时下限一致）。
configurations.matching { it.name == "kspPluginClasspath" }.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.jetbrains.kotlinx" &&
            requested.name.startsWith("kotlinx-serialization-")
        ) {
            useVersion("1.8.1")
        }
    }
}
