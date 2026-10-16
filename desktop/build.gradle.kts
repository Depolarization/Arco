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

// org.jetbrains.compose 自带 `run` 任务，故不额外套 Gradle 的 application 插件（否则 run 重名冲突）
compose.desktop {
    application {
        mainClass = "com.gimw.arco.desktop.MainKt"
    }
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
