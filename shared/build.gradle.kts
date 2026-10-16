import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.multiplatform")
    // CMP 插件：提供 compose.* 依赖访问器（Task 5 迁 UI 时直接用 compose.foundation/material3）
    id("org.jetbrains.compose")
    // Compose 编译器插件：🔴 要求 classpath 上有 compose runtime，故 commonMain 必须声明 compose.runtime
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

kotlin {
    // JVM 族两端对齐 :app 的 jvmTarget 17（不启 toolchain，本机只有 JDK 11/21）
    androidTarget {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    jvm("desktop") {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    sourceSets {
        val commonMain by getting
        val commonTest by getting

        // jvmShared* = androidMain / desktopMain 共同 dependsOn 的 JVM 族中间源集。
        // 🔴 默认层级模板不为 android+jvm 建共享层（androidTarget 与 jvm() 不同组），故手动建；
        //    并必须显式 dependsOn(commonMain/commonTest)，否则看不到 common 声明。
        val jvmSharedMain by creating { dependsOn(commonMain) }
        val jvmSharedTest by creating { dependsOn(commonTest) }
        val androidMain by getting { dependsOn(jvmSharedMain) }
        val desktopMain by getting { dependsOn(jvmSharedMain) }
        val androidUnitTest by getting { dependsOn(jvmSharedTest) }
        val desktopTest by getting { dependsOn(jvmSharedTest) }

        commonMain.dependencies {
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
            // 满足 Compose 编译器插件的 runtime 前置（同时为 Task 5 的 UI 迁入铺路）
            implementation(compose.runtime)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmSharedMain.dependencies {
            implementation("com.squareup.okhttp3:okhttp:4.12.0")
        }
        jvmSharedTest.dependencies {
            implementation(kotlin("test"))
            implementation("junit:junit:4.13.2")
        }
    }
}

android {
    namespace = "com.gimw.arco.shared"
    compileSdk = 36

    defaultConfig {
        minSdk = 24
    }

    compileOptions {
        // domain 用 java.time，minSdk=24 ⇒ android 侧需 core library desugaring（与 :app 同版本 2.1.5）
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
}
