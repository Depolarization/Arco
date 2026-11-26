package com.gimw.arco.data.transfer

import com.gimw.arco.data.local.ArcoDatabase
import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchSource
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
 * 🔴 2026-10-25 审计 C1：导出**只打包本机已登录的账号**（ownUids）。
 *
 * 为什么必须过滤：matches/profiles 表里还有「同玩者（peer）」的行（来自云端公开通道 `arco_public_games`，
 * PeerRepository 落库时 cloudSynced=true，可随时再拉取），它们的 gameUid 不在本机凭据里；
 * 旧版把整表并集打进备份 ⇒ 导出的文件必然含未登录 uid ⇒ 被 2026-10-23 裁决的
 * 「未登录 uid 一律拒绝导入」闸整文件拒绝 —— 用户自己刚导出的备份在同一台机器上都导不回。
 * 剔除 peer 行是**明示取舍**：它们是可再拉取的公开缓存，不是用户历史（云端备份关闭时的迁移
 * 场景也只承诺本机账号数据）。
 *
 * 纯函数（供 JVM 单测）；[ownUids] 为空集时不过滤（防御性：调用方应始终传当前登录全集）。
 */
internal fun filterOwnBackupAccounts(
    accounts: List<AccountBackup>,
    ownUids: Set<String>,
): List<AccountBackup> =
    if (ownUids.isEmpty()) accounts else accounts.filter { it.profile.gameUid in ownUids }

/**
 * 🔴 2026-10-31 工单 F2（导入侧）：单次导入的账号条目上限。
 * **这是安全闸、不是产品限制**——口令硬编码在源码（可被提取），文件不可信，超限即整体拒绝，
 * 用来给「伪造备份 → 骗本人导入」的扇出体积封顶；正常导出的单账号文件远够不到这条线。
 */
internal const val MAX_IMPORT_ACCOUNTS = 20

/** 🔴 同上：**单账号**的对局数上限（安全闸，非产品限制）。按账号而非整文件求和计，
 *  因为导入只落当前登录账号那一片——理由见 [validateBackupPayload] 内的 A4 注释。 */
internal const val MAX_IMPORT_MATCHES = 5000

/**
 * 🔴 2026-10-31 工单 F2（导入侧）：导入账号闸的判定结果（纯数据，文案与 Snackbar 留给 UI 侧选）。
 *
 * @param needLoginUids 本机**没有凭据**的 uid ⇒ 必须先扫码登录该账号。
 * @param needSwitchUids 本机已登录、但**不是当前账号**的 uid ⇒ 必须先切号（B6 收窄出来的新形态）。
 */
internal data class ImportAccountGate(
    val needLoginUids: List<String>,
    val needSwitchUids: List<String>,
) {
    val blocked: Boolean get() = needLoginUids.isNotEmpty() || needSwitchUids.isNotEmpty()
}

/**
 * 🔴 2026-10-31 工单 B6：导入账号闸从「备份 uid ∈ 本机凭据集合」收窄为「备份 uid == 当前登录账号」。
 *
 * 为什么旧判据等于没闸：多账号机器上任意一个已登录 uid 都能过 ⇒ 伪造备份只要挂上本机任一号
 * 就能骗本人导入，再经 `merge` 置 `cloudSynced=false` 上行到云端、经公开视图扩散。
 * 未登录（[currentUid] = null）一律拒绝，且全部归入 [ImportAccountGate.needLoginUids]。
 *
 * 纯函数（供 JVM 单测）；[localCredentialUids] 只用于把「该登哪个号」和「该切哪个号」分给不同提示。
 */
internal fun checkImportAccountMatch(
    backupUids: Set<String>,
    currentUid: String?,
    localCredentialUids: Set<String>,
): ImportAccountGate {
    if (currentUid == null) return ImportAccountGate(backupUids.sorted(), emptyList())
    val foreign = backupUids.filter { it != currentUid }
    return ImportAccountGate(
        needLoginUids = foreign.filter { it !in localCredentialUids }.sorted(),
        needSwitchUids = foreign.filter { it in localCredentialUids }.sorted(),
    )
}

/** [selectImportAccounts] 的结果：只留当前账号的条目 + 被忽略的 uid + 按留存条目重算的摘要。 */
internal data class ImportSelection(
    val accounts: List<AccountBackup>,
    val ignoredUids: List<String>,
    val summary: BackupSummary,
)

/**
 * 🔴 2026-10-31 工单 B6 的可用性收口：文件里「不是当前账号」的条目**剔除**，不是整文件拒绝。
 *
 * 为什么必须这样：导出的账号集合恒为「本机已登录全集」（见 [filterOwnBackupAccounts]），
 * 多账号机器上自产的备份**一定**含第二个号 ⇒ 若按「含他人 uid 即整文件拒绝」实现，
 * 用户在当前号上连自己刚导出的文件都导不回，等于把备份功能废掉一半（与 2026-10-25 审计 C1 同形的回归）。
 * 安全性质不变：落库的只有 [currentUid] 名下的行，其余条目直接丢弃 ⇒ 伪造文件仍然无法
 * 借「本机另一个号」把数据写进别人的账号（方案 §7-B6 要拦的正是那条）。
 * 若一个都不剩（文件里没有当前账号的数据），[checkImportAccountMatch] 已经先把这种情况拦成提示。
 */
internal fun selectImportAccounts(
    payload: BackupPayload,
    summary: BackupSummary,
    currentUid: String?,
): ImportSelection {
    val foreign = payload.accounts.map { it.profile.gameUid }.distinct().filter { it != currentUid }.sorted()
    if (foreign.isEmpty()) return ImportSelection(payload.accounts, emptyList(), summary)
    val keep = payload.accounts.filter { it.profile.gameUid == currentUid }
    val matches = keep.flatMap { it.matches }
    return ImportSelection(
        accounts = keep,
        ignoredUids = foreign,
        summary = BackupSummary(
            accountCount = keep.size,
            matchCount = matches.size,
            levelStatCount = keep.sumOf { it.levelStats.size },
            earliestPlayAt = matches.minOfOrNull { it.playAt },
            latestPlayAt = matches.maxOfOrNull { it.playAt },
        ),
    )
}

/**
 * 🔴 2026-10-25 审计 C4：导入字段校验（inspect 阶段、确认框之前，merge 之前最后一道闸）。
 * 返回首个违规的短描述（进既有 `my_import_failed` 通道，短文案免审口径）；null = 通过。
 *
 * 背景：.arco 容器口令硬编码在源码（可被提取），文件本身不能被信任；导入又是唯一
 * 「以文件为准」的路径。这里只做**数值合理性**闸（防损坏/伪造文件污染本地与云端），
 * 不做来源鉴别（来源闸见 [checkImportAccountMatch]，社工导入不在此防线内，见审计报告）。
 */
internal fun validateBackupPayload(payload: BackupPayload, nowMillis: Long): String? {
    val minPlayAtSec = 946_684_800L          // 2000-01-01（epoch 秒）
    val maxPlayAtSec = nowMillis / 1000 + 48L * 3600   // 容忍 48h 时钟偏差
    // 🔴 2026-10-31 工单 F2（导入侧）：数量上限先于逐行校验——超限文件不必逐行扫。
    if (payload.accounts.isEmpty()) return "备份里没有账号数据"
    if (payload.accounts.size > MAX_IMPORT_ACCOUNTS) return "账号数超过上限"
    for (account in payload.accounts) {
        val uid = account.profile.gameUid
        if (uid.isEmpty() || uid.any { !it.isDigit() }) return "账号 UID 非法"
        // 🔴 局数上限**按单账号**计，不按整文件求和：导入只落当前登录账号那一片（[selectImportAccounts]），
        //    整文件求和会让「两个号各 3000 局」的自产备份在任何一个号上都导不回来（等于废掉备份功能）。
        //    派单审查（2026-10-31 A4）点出的正是这条。
        if (account.matches.size > MAX_IMPORT_MATCHES) return "对局数超过上限"
        for (m in account.matches) {
            if (m.gameUid != uid) return "对局归属与账号不一致"
            if (m.playAt < minPlayAtSec || m.playAt > maxPlayAtSec) return "对局时间越界"
            if (m.source !in MatchSource.ALL) return "对局来源非法"
            m.resultRaw?.takeIf { it !in 0..3 }?.let { return "胜负码越界" }
            if ((m.kill ?: 0) < 0 || (m.death ?: 0) < 0 || (m.assist ?: 0) < 0) return "K/D/A 负值"
        }
        for (s in account.levelStats) {
            if (s.gameUid != uid) return "关卡快照归属与账号不一致"
        }
    }
    return null
}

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
    /**
     * 三表全量打包 → [BackupCodec.encode] → 写 [handle]（Android: "wt" 截断重写，在契约 actual 里）。异常一律上抛，UI Snackbar 呈现。
     *
     * 边界决策：账号集合 = profiles ∪ matches ∪ level_stats 的 gameUid 并集，
     * 🔴 再经 [filterOwnBackupAccounts] 剔除**本机未登录**的 uid（2026-10-25 审计 C1：
     *    同玩者缓存行不进备份，否则自产备份会被导入闸整文件拒绝）。孤儿行（有局/有快照但
     *    profiles 无此人）若属本机登录账号，仍归入以 gameUid 命名的账号、profile 用全 null 占位行
     *    ——占位行合并时走 IGNORE，若本机已有真资料不会被覆盖，若对方库也没有，则留下一个
     *    「仅 uid」的资料行，UI 侧按昵称 null 走兜底展示。
     *
     * @param ownUids 本机已登录账号的 gameUid 全集（调用方从账号列表取）。
     *   🔴 2026-10-31 B6 后：导出仍打包**全部**已登录账号，导入只认**当前**登录账号
     *    （其余条目由 [selectImportAccounts] 剔除）⇒ 一份多账号备份要逐号切号分别导回，
     *    每次只落当前号那一份、其余条目在确认框里点名告知，不会整文件拒绝。
     */
    suspend fun export(handle: Any?, appVersion: String, ownUids: Set<String>): ExportSummary {
        val profiles = db.profileDao().getAll()
        val matches = db.matchDao().observeAll().first()
        val levelStats = readAllLevelStats()

        val profileByUid = profiles.associateBy { it.gameUid }
        val matchesByUid = matches.groupBy { it.gameUid }
        val levelStatsByUid = levelStats.groupBy { it.gameUid }
        val uids = (profileByUid.keys + matchesByUid.keys + levelStatsByUid.keys).sorted()

        val accounts = filterOwnBackupAccounts(
            uids.map { uid ->
                AccountBackup(
                    profile = profileByUid[uid] ?: ProfileEntity(uid, null, null, null, null, null),
                    matches = matchesByUid[uid].orEmpty().sortedBy { it.playAt },
                    levelStats = levelStatsByUid[uid].orEmpty().sortedBy { it.capturedAt },
                )
            },
            ownUids,
        )
        if (accounts.isEmpty()) throw IOException("本地无数据可导出")

        val payload = BackupPayload(
            schema = SCHEMA_CURRENT,
            appVersion = appVersion,
            exportedAt = System.currentTimeMillis(),
            accounts = accounts,
        )
        val bytes = BackupCodec.encode(payload)
        writeBackupBytes(handle, bytes)
        // 🔴 摘要如实反映**过滤后**的行数（C1）：数字变化本身是过滤生效的可见信号。
        return ExportSummary(
            accounts.size,
            accounts.sumOf { it.matches.size },
            accounts.sumOf { it.levelStats.size },
        )
    }

    /** 读容器 + 全量校验 + 算摘要。**只读不写库**——合并由用户在确认对话框点头后另走 [merge]。 */
    suspend fun inspect(handle: Any?): Pair<BackupPayload, BackupSummary> =
        withContext(Dispatchers.IO) {
            val bytes = readBackupBytes(handle)
            val payload = BackupCodec.decode(bytes)
            // 🔴 2026-10-25 审计 C4：字段合理性闸在确认框**之前**——违规文件连确认框都不弹。
            validateBackupPayload(payload, System.currentTimeMillis())?.let { violation ->
                throw IOException("备份文件校验未通过：$violation")
            }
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
            // 🔴 2026-10-25 审计 C4：导入行 cloudSynced 一律归零——文件里的该字段不被信任，
            //    统一走「导入 ⇒ 下次同步补推 ⇒ 服务端主键幂等去重」的既有通道（本方法注释原口径）。
            insertedMatches += db.matchDao()
                .insertAll(account.matches.map { it.copy(cloudSynced = false) })
                .count { it != -1L }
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
