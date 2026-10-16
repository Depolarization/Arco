package com.gimw.arco.data.transfer

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * R4 §6.5 隔离断言（JVM 静态扫描）：transfer 包源码不得触碰云同步链路。
 * 用文本子串而非编译期依赖——sync/cloud 里符号改名也不影响守护目标（包路径与三个关键类名）。
 */
class BackupIsolationTest {

    // 🔴 W5e：transfer 包随 UI 迁移落入 :shared 的 jvmSharedMain（原 :app src/main/java 路径已消失）。
    private fun transferDir(): File {
        val userDir = System.getProperty("user.dir")
        val candidates = listOf(
            File(userDir, "src/jvmSharedMain/kotlin/com/gimw/arco/data/transfer"),
            File(userDir, "shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/transfer"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: throw AssertionError("未找到 transfer 源码目录，user.dir=$userDir")
    }

    private fun transferFiles(): List<File> =
        transferDir().listFiles { f -> f.isFile && f.extension == "kt" }!!
            .sortedBy { it.name }

    @Test
    fun transferFilesNeverReferenceSyncOrCloud() {
        val banned = listOf(
            "com.gimw.arco.data.cloud",
            "com.gimw.arco.data.sync",
            "SyncOrchestrator",
            "CloudBaseGateway",
            "CloudResultStore",
        )
        val violations = buildList {
            for (f in transferFiles()) {
                val text = f.readText()
                for (b in banned) {
                    if (text.contains(b)) add("${f.name} 命中禁串 \"$b\"")
                }
            }
        }
        if (violations.isNotEmpty()) {
            fail("transfer 隔离被破坏：\n" + violations.joinToString("\n"))
        }
    }

    @Test
    fun transferPackageHasSentinelFileCount() {
        val count = transferFiles().size
        assertTrue("transfer 包 .kt 文件数=$count（应 >=3：Models/Codec/Repository），检查是否漏建", count >= 3)
    }
}
