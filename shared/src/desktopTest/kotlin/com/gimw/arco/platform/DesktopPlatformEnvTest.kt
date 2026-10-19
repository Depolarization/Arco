package com.gimw.arco.platform

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * W7a 门槛⑤：DesktopPlatformEnv 的路径拼接与契约成员。
 * 数据根目录用真实 `%APPDATA%\Arco`（裁决①），只断言**拼接关系**，不依赖具体基目录。
 */
class DesktopPlatformEnvTest {

    @Test
    fun platformContractValues() {
        val env = DesktopPlatformEnv()
        assertEquals("windows", env.platformName)
        // 裁决③：复用 Android :app 的版本号（1.0.1 / 16）。
        // 🔴 升版时必须三处同步：app/build.gradle.kts（权威）· 本文件断言的
        //    PlatformEnv.desktop 常量 · desktop/build.gradle.kts 的 arcoVersionName。
        assertEquals("1.0.1", env.versionName)
        assertEquals(16, env.versionCode)
    }

    @Test
    fun filesDirCreatedAndDataStoreIsomorphicToAndroid() {
        val env = DesktopPlatformEnv()
        val filesDir = File(env.filesDirPath())
        assertTrue("filesDirPath 目录应已被创建", filesDir.isDirectory)

        // 🔴 与 Android `<filesDir>/datastore/<name>` 同构（name 已含 .preferences_pb 后缀）。
        val name = "arco_settings.preferences_pb"
        val expected = File(File(env.filesDirPath(), "datastore"), name).absolutePath
        assertEquals(expected, env.dataStorePath(name))
    }

    @Test
    fun openUrlNeverThrowsOnBadInput() {
        val env = DesktopPlatformEnv()
        // 非法 URI / 无默认浏览器 ⇒ 必须 catch 后返回 false，绝不抛。
        assertFalse(env.openUrl("http://[:::invalid"))
    }
}
