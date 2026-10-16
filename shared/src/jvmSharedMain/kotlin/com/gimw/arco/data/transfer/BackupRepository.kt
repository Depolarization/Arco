package com.gimw.arco.data.transfer

import com.gimw.arco.data.local.ArcoDatabase
import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** 导出结果摘要：写进容器的三表行数，供 Snackbar「已导出 N 个账号 · M 局」。 */
data class ExportSummary(
    val accountCount: Int,
    val matchCount: Int,
    val levelStatCount: Int,
)

/** 导入前确认对话框摘要（R4 §6.3）：账号/局/行数 + 时间范围（epoch 秒，随 playAt 原值）。 */
data class BackupSummary(
    val accountCount: Int,
    val matchCount: Int,
    val levelStatCount: Int,
    val earliestPlayAt: Long?,
    val latestPlayAt: Long?,
)

/** 合并结果摘要：IGNORE 落库后各表真正新增行数 + 文件内局数（-insertedMatches = 重复跳过数）。 */
data class MergeSummary(
    val insertedProfiles: Int,
    val insertedMatches: Int,
    val insertedLevelStats: Int,
    val totalMatchesInFile: Int,
)

/**
 * 文件句柄 ⇄ 本地库的桥（R4 §6.3）。隔离纪律：只依赖 ArcoDatabase + DAO + transfer 包自身 + 协程；
 * 不引用 `data/` 下 sync、cloud 子包的任何符号（BackupIsolationTest 静态守护）。
 *
 * 🔴 W5e：SAF 读写抽到 [BackupFileIo] 契约（`handle` = 平台不透明句柄，Android 侧为所选文档 Uri）；
 * `withTransaction` 与 level_stats 全表游标两处 Room 平台面差异（jvm 变体两者都不存在，实测见 W5e 探针）
 * 走 expect，Android 侧行为逐字不变。
 */
class BackupRepository(private val db: ArcoDatabase) {

    /**
     * 三表全量打包 → [BackupCodec.encode] → 写 [handle]（Android: "wt" 截断重写，在契约 actual 里）。异常一律上抛，UI Snackbar 呈现。
     *
     * 边界决策（照派单写死）：账号集合 = profiles ∪ matches ∪ level_stats 的 gameUid 并集。
     * 孤儿行（有局/有快照但 profiles 无此人）不归丢弃，而是归入以 gameUid 命名的账号，
     * profile 用全 null 占位行——占位行合并时走 IGNORE，若本机已有真资料不会被覆盖，
     * 若对方库也没有，则留下一个「仅 uid」的资料行，UI 侧按昵称 null 走兜底展示。
     */
    suspend fun export(handle: Any?, appVersion: String): ExportSummary {
        val profiles = db.profileDao().getAll()
        val matches = db.matchDao().observeAll().first()
        val levelStats = readAllLevelStats()

        val profileByUid = profiles.associateBy { it.gameUid }
        val matchesByUid = matches.groupBy { it.gameUid }
        val levelStatsByUid = levelStats.groupBy { it.gameUid }
        val uids = (profileByUid.keys + matchesByUid.keys + levelStatsByUid.keys).sorted()

        val accounts = uids.map { uid ->
            AccountBackup(
                profile = profileByUid[uid] ?: ProfileEntity(uid, null, null, null, null, null),
                matches = matchesByUid[uid].orEmpty().sortedBy { it.playAt },
                levelStats = levelStatsByUid[uid].orEmpty().sortedBy { it.capturedAt },
            )
        }
        if (accounts.isEmpty()) throw IOException("本地无数据可导出")

        val payload = BackupPayload(
            schema = SCHEMA_CURRENT,
            appVersion = appVersion,
            exportedAt = System.currentTimeMillis(),
            accounts = accounts,
        )
        val bytes = BackupCodec.encode(payload)
        writeBackupBytes(handle, bytes)
        return ExportSummary(accounts.size, matches.size, levelStats.size)
    }

    /** 读容器 + 全量校验 + 算摘要。**只读不写库**——合并由用户在确认对话框点头后另走 [merge]。 */
    suspend fun inspect(handle: Any?): Pair<BackupPayload, BackupSummary> =
        withContext(Dispatchers.IO) {
            val bytes = readBackupBytes(handle)
            val payload = BackupCodec.decode(bytes)
            val allMatches = payload.accounts.flatMap { it.matches }
            payload to BackupSummary(
                accountCount = payload.accounts.size,
                matchCount = allMatches.size,
                levelStatCount = payload.accounts.sumOf { it.levelStats.size },
                earliestPlayAt = allMatches.minOfOrNull { it.playAt },
                latestPlayAt = allMatches.maxOfOrNull { it.playAt },
            )
        }

    /**
     * 事务合并（R4 §6.3）：三表主键 IGNORE——缺的补、有的不动，一个事务要么全成要么全败。
     * 不改 cloudSynced 标志：文件行的该字段带原值，下次云同步自然补推并走既有去重。
     */
    suspend fun merge(payload: BackupPayload): MergeSummary = db.inBackupTransaction {
        val existingUids = db.profileDao().uidList().toSet()
        var insertedMatches = 0L
        var insertedLevelStats = 0L
        var totalMatchesInFile = 0
        for (account in payload.accounts) {
            db.profileDao().insertIgnore(listOf(account.profile))
            insertedMatches += db.matchDao().insertAll(account.matches).count { it != -1L }
            insertedLevelStats += db.levelStatDao().insertAll(account.levelStats).count { it != -1L }
            totalMatchesInFile += account.matches.size
        }
        // ProfileDao.insertIgnore 无返回值（既有调用方在，签名不动），故用 uid 差集计数新增账号
        val fileUids = payload.accounts.mapTo(mutableSetOf()) { it.profile.gameUid }
        MergeSummary(
            insertedProfiles = (fileUids - existingUids).size,
            insertedMatches = insertedMatches.toInt(),
            insertedLevelStats = insertedLevelStats.toInt(),
            totalMatchesInFile = totalMatchesInFile,
        )
    }

    // level_stats 全表读取：DAO 无全量查询方法，而本棒对 LevelStatDao 的独占改动只允许新增 insertAll，
    // 故走只读游标兜底（列名与 ArcoDatabase v5 DDL 逐字一致），下棒若补 DAO 方法可无缝替换。
    // 🔴 W5e：游标 API（openHelper/readableDatabase）只存在于 Room 的 android 变体（实测 room-runtime-jvm
    // 无 openHelper），抽为 expect；Android actual 为迁移前逐字代码，见 BackupRepository.android.kt。
    // 🔴 W7b：本函数与 [readAllLevelStatsRows] 加 `suspend` —— 桌面侧 Room KMP 没有 Android 的 openHelper
    // 同步游标，连接 API（useReaderConnection/usePrepared）全是挂起函数。Android actual 函数体逐字未变，
    // 仅多一个修饰符 ⇒ 行为零变化。
    private suspend fun readAllLevelStats(): List<LevelStatEntity> = db.readAllLevelStatsRows()
}

/**
 * 🔴 W5e：Room 事务的平台接缝。`androidx.room.withTransaction` 实测只在 android 变体存在
 * （jvm 变体 RoomDatabase 既无该方法也不实现 Transactor）⇒ 抽 expect：
 * Android actual = 迁移前的 `db.withTransaction { … }` 逐字；desktop actual = KMP 对等
 * `useWriterConnection { it.withTransaction { … } }`（同为写连接单事务，原子性语义一致）。
 */
internal expect suspend fun <R> ArcoDatabase.inBackupTransaction(block: suspend () -> R): R

/** [readAllLevelStats] 的游标实现，见上；列名与 ArcoDatabase v5 DDL 逐字一致。 */
internal expect suspend fun ArcoDatabase.readAllLevelStatsRows(): List<LevelStatEntity>

/**
 * 🔴 W5b 先例的 Any? 容错工厂（同 [com.gimw.arco.data.local.ArcoDatabase.getInstance] / CredentialStore）：
 * 共享 UI 没有平台上下文，android actual 经 appContextOf 兜底取库，desktop actual 忽略 context。
 */
expect fun BackupRepository(context: Any? = null): BackupRepository
