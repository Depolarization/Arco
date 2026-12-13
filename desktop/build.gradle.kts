import java.io.BufferedOutputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    // W7c 桌面壳真启动发现：`viewModelScope`/AppGate 走 `Dispatchers.Main`，桌面 JVM 无主调度器 provider ⇒
    // "Module with the Main dispatcher is missing"。Android 侧由 kotlinx-coroutines-android 提供；
    // 桌面 JVM 的标准 provider 是 swing（把 Main 绑到 EDT）。版本对齐运行时已收敛的 core 1.8.1，不新增版本轴。
    runtimeOnly("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.8.1")
}

// 发布包默认不含调试入口（--screenshot / --inject-credential / --sync-now）；开发用 -ParcoDevTools=true 重新编进来。
val devToolsEnabled = providers.gradleProperty("arcoDevTools").getOrNull() == "true"
sourceSets {
    named("main") {
        if (devToolsEnabled) kotlin.srcDir("src/devTools/kotlin")
    }
}

// 🔴 W9 绿色 ZIP 打包：版本号 = 交付物目录名/包体元数据来源。
// 🔴 权威版本只有两处（用户裁决③：桌面复用 Android 版本号）：
//   ① app/build.gradle.kts defaultConfig.versionName/versionCode；② desktopMain PlatformEnv.desktop 的 DESKTOP_VERSION_*。
//   本常量是第三处「派生值」，仅用于 jpackage 元数据与 ZIP 目录名 ⇒ 改版本时三处一起改。
val arcoVersionName = "1.2.0"

// org.jetbrains.compose 自带 `run` 任务，故不额外套 Gradle 的 application 插件（否则 run 重名冲突）
compose.desktop {
    application {
        mainClass = "com.gimw.arco.desktop.MainKt"
        nativeDistributions {
            packageName = "Arco"
            packageVersion = arcoVersionName
            vendor = "Dexphase"
            description = "Arco 桌面端（Windows 免安装绿色版）"
            // spec §Non-Goals：不做 MSI/EXE 安装包 ⇒ 只用 jpackage --type app-image。
            // 🔴 targetFormats 只留 AppImage（= jpackage --type app-image，跨 OS 通用），
            //   不放 Msi/Exe：① Non-Goals 明确不做安装包；② Msi/Exe 会把根任务 `:downloadWix`
            //   （WiX 工具集）拉进任务图，而本构建全程 --offline，该任务的 offline 守卫在 onlyIf
            //   阶段直接抛异常 ⇒ 连「跳过判断」都过不了。空集合插件会报 "Collection is empty"，
            //   所以「只要 app-image」必须显式写 AppImage。
            targetFormats(TargetFormat.AppImage)
            // 🔴 P0 修复（2026-10-17，用户实测「打开后弹 Error: sun/misc/Unsafe 即崩」）：
            //    compose 插件 1.8.2 的 jlink 默认模块清单只有
            //    java.base / java.datatransfer / java.xml / java.prefs / java.desktop /
            //    java.logging / jdk.crypto.ec —— **不含 jdk.unsupported**。
            //    `sun.misc.Unsafe` 就在 jdk.unsupported 里；而 datastore-preferences-core
            //    的 protobuf-lite（MessageSchema）与 kotlinx-coroutines-core 都引用它
            //    ⇒ 绿色 ZIP 自带运行时一碰 DataStore 就 NoClassDefFoundError。
            //    ⚠️ 这个坑只在 jlink 精简运行时暴露：`:desktop:run` 走完整 JDK 永远复现不了
            //    ⇒ **凡改 runtime 模块集，必须用打出来的 ZIP/exe 复验，不能用 gradlew run 代替**。
            //    实测：加此模块后 ZIP 仅 +1.4MB（远低于 NFR-6 的 80MB 上限）。
            //    已全量扫过 65 个 jar 的 JDK 类引用：java.sql 零命中（sqlite-bundled 走 JNI），
            //    无 jdk/internal 裸引用 ⇒ 只需补这一个。
            modules("jdk.unsupported")
            windows {
                iconFile.set(project.file("packaging/arco.ico"))
            }
        }
    }
}

// ============ W9 绿色 ZIP（免安装、含自带运行时；spec NFR-6 ≤ 80MB） ============
// 链路：createDistributable（= jpackage --type app-image：目录 + jlink 精简运行时 + exe 启动器）
//       → subsetMaterialIconsJar（把整套图标语料裁成「按字节码引用」的子集）
//       → packageGreenZip（app-image 目录 + README.txt ⇒ Arco-<版本>-windows-<arch>.zip）。
// 产物只落 desktop/build/… 下，**不入库**。

// 🔴 WiX 占位目录：插件在 Windows 上**无条件**把 `wixToolsetDir` 声明成 jpackage 任务的输入，
//   但 WiX 只有 MSI/EXE 才真用到 ⇒ app-image 根本不碰它。为满足「输入目录必须存在」的校验，
//   建一个空目录占位，省得为打绿色包去下载 WiX（Non-Goals 不做安装包 + 本机全程 --offline）。
val wixPlaceholder = tasks.register("prepareWixPlaceholder") {
    group = "distribution"
    description = "为空目录的 WiX 输入占位（app-image 不使用 WiX）"
    val dir = rootProject.layout.buildDirectory.dir("wix311")
    outputs.dir(dir)
    doLast { dir.get().asFile.mkdirs() }
}
// 依赖方向必须是「占位任务 → jpackage 任务」：Gradle 在执行前就快照/校验输入，用 doFirst 补目录来不及。
tasks.matching { it.name in setOf("createDistributable", "createReleaseDistributable") }
    .configureEach { dependsOn(wixPlaceholder) }

val appImageDir = layout.buildDirectory.dir("compose/binaries/main/app/Arco")
val greenArch = when (val osArch = System.getProperty("os.arch")) {
    "amd64", "x86_64" -> "x64"
    else -> osArch
}
val greenDirName = "Arco-$arcoVersionName-windows-$greenArch"

// ---- 体积收敛：material-icons-extended 按引用裁剪（不砍功能） ----
// 事实：该 jar 单包 37MB / 11105 个图标类，压进 ZIP 后原样占 **36.1MB** ⇒ 整包 103MB，超 NFR-6 的 80MB；
//   而桌面 UI 真正引用到的「只存在于 extended」的类只有 14 个（子集 jar 约 45KB）。
// 处置（dispatch 指定的 jdeps 路线）：**扫 class 常量池**取真实引用，只保留命中的类。
//   🔴 不是砍功能：凡代码引用到的类必然出现在常量池里 ⇒ 必然进子集；子集每次构建重新生成 ⇒
//      以后新增图标自动跟上，不存在手工清单过期。
//   🔴 素材与引用方都从**已产出的 app-image/app/** 里取 ⇒ 「扫的就是要发的」，不碰依赖声明
//      （:app、:shared 的依赖一字不改，Android 侧照旧拿完整库）。
//   🔴 校验兜底：ZIP 产物启动一次（登录墙 + 四 tab + about/seasons 全页面有图标），缺类必在合成期抛。
val iconsSubsetJar = layout.buildDirectory.file("iconSubset/material-icons-extended-subset.jar")
val iconsJarPrefix = "material-icons-extended-"
val subsetMaterialIcons = tasks.register("subsetMaterialIconsJar") {
    group = "distribution"
    description = "按字节码引用裁剪 material-icons-extended（37MB → 数十 KB）"
    dependsOn("createDistributable")
    inputs.dir(appImageDir)
    outputs.file(iconsSubsetJar)
    doLast {
        val appDir = appImageDir.get().asFile.resolve("app")
        val source = appDir.listFiles()!!.single { it.name.startsWith(iconsJarPrefix) }
        // extended 内部互相引用（AllIcons 聚合等），必须排除自己，否则子集退化成整包
        val consumers = appDir.listFiles()!!.filter {
            it.name.endsWith(".jar") && !it.name.startsWith(iconsJarPrefix)
        }
        val refs = linkedSetOf<String>()
        val iconRef = Regex("""androidx/compose/material/icons/[A-Za-z0-9_$/./]*""")
        consumers.forEach { jar ->
            ZipFile(jar).use { z ->
                z.entries().toList().filter { it.name.endsWith(".class") }.forEach { e ->
                    // Latin-1 逐字节 1:1，常量池里的内部名不会被编码转换破坏
                    iconRef.findAll(String(z.getInputStream(e).readBytes(), Charsets.ISO_8859_1))
                        .forEach { refs.add(it.value + ".class") }
                }
            }
        }
        val retained = ZipFile(source).use { z ->
            z.entries().toList().filter { it.name.endsWith(".class") && it.name in refs }
        }
        // 空子集 = 裁剪失效（扫描没抓到引用）。宁可打包停住，也不要交付一个「图标全崩」的包。
        if (retained.isEmpty()) {
            throw GradleException(
                "subsetMaterialIconsJar：引用扫描命中 0 个类，疑似 classpath 结构变化 ⇒ 拒绝产出空图标子集"
            )
        }
        val out = iconsSubsetJar.get().asFile
        out.parentFile.mkdirs()
        ZipOutputStream(BufferedOutputStream(FileOutputStream(out))).use { outZ ->
            ZipFile(source).use { inZ ->
                retained.forEach { e ->
                    outZ.putNextEntry(ZipEntry(e.name))
                    inZ.getInputStream(e).use { it.copyTo(outZ) }
                    outZ.closeEntry()
                }
            }
        }
        logger.lifecycle(
            "material-icons 子集：保留 ${retained.size} 个类（完整库共 ${ZipFile(source).use { it.entries().toList().count { e -> e.name.endsWith(".class") } }} 个）"
        )
    }
}

tasks.register<Zip>("packageGreenZip") {
    group = "distribution"
    description = "绿色免安装 ZIP：app-image 目录（含自带 runtime 运行时）+ README.txt，顶层目录名带版本"
    dependsOn("createDistributable", subsetMaterialIcons)
    destinationDirectory.set(layout.buildDirectory.dir("greenZip"))
    archiveFileName.set("$greenDirName.zip")
    // 图标库整包不进 ZIP，改由下面的子集 jar **同名替换** ⇒ app/Arco.cfg 的 classpath 行一字不改
    from(appImageDir) {
        into(greenDirName)
        exclude("app/${iconsJarPrefix}*.jar")
    }
    from(iconsSubsetJar) {
        into("$greenDirName/app")
        // rename 在执行期求值：此时 app-image 已产出，可直接取插件 mangled 出来的原文件名
        rename {
            appImageDir.get().asFile.resolve("app").listFiles()!!
                .single { it.name.startsWith(iconsJarPrefix) }.name
        }
    }
    from(file("packaging/README.txt")) { into(greenDirName) }
}

// 🔴 W7c 真启动实测：:shared 的 jvmSharedMain 直接依赖 Google 的 KMP 库
//   （androidx.lifecycle:lifecycle-*-compose、androidx.navigation:navigation-compose），
//   它们把 Google 版 `androidx.compose.*:1.7.2` 连同 `-jvmstubs`（"Implemented only in JetBrains fork"
//   的抛异常桩实现）拖进桌面 runtimeClasspath，与 CMP 插件解析出的 JetBrains fork `org.jetbrains.compose.*`
//   **同包同名**冲突 ⇒ material3 顶栏在桌面命中 Google 桩 ⇒ 启动即崩。
// 处置：桌面只应存在 JetBrains compose 实现。按组排除 Google androidx.compose.*，
//   JetBrains `org.jetbrains.compose.*` 提供同一套 `androidx.compose.*` 包名 ⇒ 运行时类不缺，桩不残留。
configurations.matching { it.name.endsWith("Classpath") }.configureEach {
    exclude(group = "androidx.compose.animation")
    exclude(group = "androidx.compose.foundation")
    exclude(group = "androidx.compose.runtime")
    exclude(group = "androidx.compose.ui")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}
