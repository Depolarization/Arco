package com.gimw.arco.data.transfer

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 备份导入/导出的五道纯函数闸：
 * ① [filterOwnBackupAccounts] —— 导出只打包本机已登录账号（否则自产备份被导入闸整文件拒绝）；
 * ② [validateBackupPayload] —— 导入字段合理性（.arco 容器口令在源码里，文件内容不可信）；
 * ③ [validateBackupPayload] 的数量上限（2026-10-31 工单 F2 导入侧，安全闸非产品限制）；
 * ④ [checkImportAccountMatch] —— 账号闸只认**当前登录**账号（2026-10-31 工单 B6）；
 * ⑤ [selectImportAccounts] —— 同文件里别的账号条目剔除而非整文件拒绝（B6 收口，安全性质与④相同）。
 */
class BackupPayloadGuardTest {

    private fun profile(uid: String) = ProfileEntity(uid, "昵称", null, null, null, 1L)

    private fun match(
        uid: String,
        playAt: Long = 1_790_000_000L,
        resultRaw: Int? = 1,
        kill: Int? = 5,
        death: Int? = 3,
        assist: Int? = 2,
    ) = MatchEntity(
        gameUid = uid, playAt = playAt, kill = kill, death = death, assist = assist,
        result = "win", resultRaw = resultRaw, schemaVersion = 1,
        syncedAt = 1L, cloudSynced = false,
    )

    private fun levelStat(uid: String) =
        LevelStatEntity(gameUid = uid, capturedAt = 1L, totalPlaySeconds = 10L, lastPlayAt = 1L,
            officialTotalMatches = null, isFavorited = null)

    private fun payload(vararg accounts: AccountBackup) = BackupPayload(
        schema = SCHEMA_CURRENT,
        appVersion = "test",
        exportedAt = 0L,
        accounts = accounts.toList(),
    )

    // ── filterOwnBackupAccounts（审计 C1）──

    @Test
    fun `导出过滤 - 只保留本机已登录账号`() {
        val own = AccountBackup(profile("100001"), listOf(match("100001")), emptyList())
        val peer = AccountBackup(profile("200002"), listOf(match("200002")), emptyList())
        val filtered = filterOwnBackupAccounts(listOf(own, peer), ownUids = setOf("100001"))
        assertEquals(listOf(own), filtered)
    }

    @Test
    fun `导出过滤 - 同机第二账号在 ownUids 内则保留`() {
        val a = AccountBackup(profile("100001"), emptyList(), emptyList())
        val b = AccountBackup(profile("100002"), emptyList(), emptyList())
        val filtered = filterOwnBackupAccounts(listOf(a, b), ownUids = setOf("100001", "100002"))
        assertEquals(listOf(a, b), filtered)
    }

    @Test
    fun `导出过滤 - 空 ownUids 不过滤（防御性直通）`() {
        val own = AccountBackup(profile("100001"), emptyList(), emptyList())
        assertEquals(listOf(own), filterOwnBackupAccounts(listOf(own), ownUids = emptySet()))
    }

    // ── validateBackupPayload（审计 C4）──

    @Test
    fun `校验 - 合法负载通过（kill 等可空字段允许 null）`() {
        val p = payload(AccountBackup(profile("100001"), listOf(match("100001", kill = null)), listOf(levelStat("100001"))))
        assertNull(validateBackupPayload(p, nowMillis = 1_790_000_500_000L))
    }

    @Test
    fun `校验 - 账号 UID 非数字拒绝`() {
        val p = payload(AccountBackup(profile("uid-x"), emptyList(), emptyList()))
        assertEquals("账号 UID 非法", validateBackupPayload(p, 1_790_000_500_000L))
    }

    @Test
    fun `校验 - 对局归属与账号不一致拒绝（伪造文件把局塞进别人名下的形态）`() {
        val p = payload(AccountBackup(profile("100001"), listOf(match("200002")), emptyList()))
        assertEquals("对局归属与账号不一致", validateBackupPayload(p, 1_790_000_500_000L))
    }

    @Test
    fun `校验 - 对局时间早于 2000 年或超前 48 小时拒绝`() {
        val tooOld = payload(AccountBackup(profile("100001"), listOf(match("100001", playAt = 0L)), emptyList()))
        assertEquals("对局时间越界", validateBackupPayload(tooOld, 1_790_000_500_000L))
        val tooNew = payload(
            AccountBackup(profile("100001"), listOf(match("100001", playAt = 1_790_000_000L + 49L * 3600)), emptyList()),
        )
        assertEquals("对局时间越界", validateBackupPayload(tooNew, 1_790_000_500_000L))
    }

    @Test
    fun `校验 - 胜负码越界拒绝（resultRaw 超出 0 到 3）`() {
        val p = payload(AccountBackup(profile("100001"), listOf(match("100001", resultRaw = 9)), emptyList()))
        assertEquals("胜负码越界", validateBackupPayload(p, 1_790_000_500_000L))
    }

    @Test
    fun `校验 - KDA 负值拒绝`() {
        val p = payload(AccountBackup(profile("100001"), listOf(match("100001", kill = -1)), emptyList()))
        assertEquals("K/D/A 负值", validateBackupPayload(p, 1_790_000_500_000L))
    }

    @Test
    fun `校验 - 关卡快照归属与账号不一致拒绝`() {
        val p = payload(AccountBackup(profile("100001"), emptyList(), listOf(levelStat("200002"))))
        assertEquals("关卡快照归属与账号不一致", validateBackupPayload(p, 1_790_000_500_000L))
    }

    // ── validateBackupPayload 数量上限（2026-10-31 工单 F2 导入侧）──

    @Test
    fun `数量上限 - 账号条目数超过上限拒绝`() {
        val accounts = (1..MAX_IMPORT_ACCOUNTS + 1).map { i ->
            AccountBackup(profile("10000000$i"), emptyList(), emptyList())
        }
        assertEquals("账号数超过上限", validateBackupPayload(payload(*accounts.toTypedArray()), 1_790_000_500_000L))
    }

    @Test
    fun `数量上限 - 对局总数超过上限拒绝`() {
        val matches = (1..MAX_IMPORT_MATCHES + 1).map { match("100001") }
        val p = payload(AccountBackup(profile("100001"), matches, emptyList()))
        assertEquals("对局数超过上限", validateBackupPayload(p, 1_790_000_500_000L))
    }

    @Test
    fun `数量上限 - 恰好等于上限放行（安全闸不误伤正常备份）`() {
        // 20 个账号条目 × 250 局 = 恰好 5000 局，两条闸同时压线。
        val accounts = (1..MAX_IMPORT_ACCOUNTS).map { i ->
            AccountBackup(profile("10000000$i"), (1..250).map { match("10000000$i") }, emptyList())
        }
        assertNull(validateBackupPayload(payload(*accounts.toTypedArray()), 1_790_000_500_000L))
    }

    @Test
    fun `数量上限 - 多账号自产备份按单账号计（整文件求和会误伤）`() {
        // 🔴 派单审查 A4：导出恒把全部已登录账号打进一份文件，而导入只落当前号那一片
        //    （selectImportAccounts）。两个号各 3000 局 = 整文件 6000 局，按求和计会在
        //    **任何一个**号上都导不回来（等于废掉备份功能）⇒ 上限改按单账号计。
        val accounts = listOf(
            AccountBackup(profile("100001"), (1..3000).map { match("100001") }, emptyList()),
            AccountBackup(profile("100002"), (1..3000).map { match("100002") }, emptyList()),
        )
        assertNull(validateBackupPayload(payload(*accounts.toTypedArray()), 1_790_000_500_000L))
    }

    @Test
    fun `数量上限 - 空账号列表拒绝（否则账号闸会点名一个空列表）`() {
        assertEquals("备份里没有账号数据", validateBackupPayload(payload(), 1_790_000_500_000L))
    }

    // ── checkImportAccountMatch（2026-10-31 工单 B6：只认当前登录账号）──

    @Test
    fun `账号闸 - 备份 uid 等于当前登录账号则放行`() {
        val gate = checkImportAccountMatch(
            backupUids = setOf("100001"),
            currentUid = "100001",
            localCredentialUids = setOf("100001", "100002"),
        )
        assertFalse("当前账号的备份不应被账号闸拦下", gate.blocked)
    }

    @Test
    fun `账号闸 - 本机已登录但不是当前账号则要求切号（旧判据下这会放行）`() {
        val gate = checkImportAccountMatch(
            backupUids = setOf("100002"),
            currentUid = "100001",
            localCredentialUids = setOf("100001", "100002"),
        )
        assertTrue("账号闸应命中", gate.blocked)
        assertEquals(emptyList<String>(), gate.needLoginUids)
        assertEquals(listOf("100002"), gate.needSwitchUids)
    }

    @Test
    fun `账号闸 - 本机无凭据的 uid 归入需登录`() {
        val gate = checkImportAccountMatch(
            backupUids = setOf("999999999", "100002"),
            currentUid = "100001",
            localCredentialUids = setOf("100001", "100002"),
        )
        assertTrue("账号闸应命中", gate.blocked)
        assertEquals(listOf("999999999"), gate.needLoginUids)
        assertEquals(listOf("100002"), gate.needSwitchUids)
    }

    @Test
    fun `账号闸 - 未登录一律拒绝且全部按需登录提示`() {
        val gate = checkImportAccountMatch(
            backupUids = setOf("100002", "100001"),
            currentUid = null,
            localCredentialUids = setOf("100001", "100002"),
        )
        assertTrue("账号闸应命中", gate.blocked)
        // uid 列表排序输出，提示不随文件里账号的排列顺序变化。
        assertEquals(listOf("100001", "100002"), gate.needLoginUids)
        assertEquals(emptyList<String>(), gate.needSwitchUids)
    }

    // ── selectImportAccounts（2026-10-31 工单 B6 收口：别的号条目剔除而非整文件拒绝）──

    private val fileSummary = BackupSummary(
        accountCount = 99, matchCount = 99, levelStatCount = 99,
        earliestPlayAt = 0L, latestPlayAt = 0L,
    )

    @Test
    fun `导入收窄 - 多账号自产备份只留当前号并按留存的号重算摘要`() {
        val a = AccountBackup(
            profile("100001"),
            listOf(match("100001", playAt = 1_790_000_100L), match("100001", playAt = 1_790_000_300L)),
            listOf(levelStat("100001")),
        )
        val b = AccountBackup(profile("100002"), listOf(match("100002", playAt = 1_790_000_900L)), emptyList())
        val picked = selectImportAccounts(payload(a, b), fileSummary, currentUid = "100001")
        assertEquals(listOf(a), picked.accounts)
        assertEquals(listOf("100002"), picked.ignoredUids)
        // 摘要必须是「留下来那些号」的口径，不能沿用整份文件的 99。
        assertEquals(1, picked.summary.accountCount)
        assertEquals(2, picked.summary.matchCount)
        assertEquals(1, picked.summary.levelStatCount)
        assertEquals(1_790_000_100L, picked.summary.earliestPlayAt)
        assertEquals(1_790_000_300L, picked.summary.latestPlayAt)
    }

    @Test
    fun `导入收窄 - 单账号文件原样通过（摘要与账号条目都不动）`() {
        val a = AccountBackup(profile("100001"), listOf(match("100001")), emptyList())
        val p = payload(a)
        val picked = selectImportAccounts(p, fileSummary, currentUid = "100001")
        assertEquals(emptyList<String>(), picked.ignoredUids)
        assertEquals(listOf(a), picked.accounts)
        assertSame("没有别的号时不该重算摘要", fileSummary, picked.summary)
    }

    @Test
    fun `导入收窄 - 未登录时一条都不留（由账号闸出提示）`() {
        val a = AccountBackup(profile("100001"), listOf(match("100001")), emptyList())
        val picked = selectImportAccounts(payload(a), fileSummary, currentUid = null)
        assertTrue("未登录不该留下任何账号条目", picked.accounts.isEmpty())
        assertEquals(listOf("100001"), picked.ignoredUids)
    }

    @Test
    fun `导入收窄 - 文件里没有当前号时留空（走切号提示而非静默导入零行）`() {
        val b = AccountBackup(profile("100002"), listOf(match("100002")), emptyList())
        val picked = selectImportAccounts(payload(b), fileSummary, currentUid = "100001")
        assertTrue(picked.accounts.isEmpty())
        assertEquals(listOf("100002"), picked.ignoredUids)
    }

    @Test
    fun `导入收窄 - 伪造文件的他人 uid 条目绝不落库（B6 要拦的那条）`() {
        val mine = AccountBackup(profile("100001"), listOf(match("100001")), emptyList())
        val victim = AccountBackup(profile("308971656"), (1..50).map { match("308971656", playAt = 1_790_000_000L + it) }, emptyList())
        val picked = selectImportAccounts(payload(mine, victim), fileSummary, currentUid = "100001")
        assertEquals(listOf("308971656"), picked.ignoredUids)
        assertEquals(1, picked.summary.matchCount)
        assertTrue("留存条目里不得出现他人 uid", picked.accounts.none { it.profile.gameUid == "308971656" })
    }
}
