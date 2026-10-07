package com.gimw.arco.data.backup

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.local.entity.SeasonEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 派单 §五：BackupCodec 往返单测（纯 JVM）。encode→decode 必须逐字段相等，
 * 尤其钉住可空列（null 不能变成 0/空串）与默认列（format/schemaVersion）。
 * 🔴 时间一律用整数毫秒/秒字面量（PITFALLS B10），源码里不出现日期字符串。
 */
class BackupCodecTest {

    private val sample = BackupFile(
        exportedAt = 1_730_000_000_000L,
        gameUid = "261958214",
        matches = listOf(
            MatchEntity(
                gameUid = "261958214",
                levelId = "lv_101",
                playAt = 1_730_000_001L,
                kill = 5,
                death = 2,
                assist = 1,
                result = "win",
                resultRaw = 1,
                rawKv = "{\"f1\":900001}",
                schemaVersion = 1,
                syncedAt = 1_730_000_002L,
                cloudSynced = false,
            ),
            // 完成/未完成局：K/D/A 与 result 全 null，必须原样还原
            MatchEntity(
                gameUid = "261958214",
                levelId = "lv_101",
                playAt = 1_730_000_010L,
                kill = null,
                death = null,
                assist = null,
                result = null,
                resultRaw = null,
                rawKv = "",
                schemaVersion = 1,
                syncedAt = 1_730_000_011L,
                cloudSynced = true,
            ),
        ),
        levelStats = listOf(
            LevelStatEntity(
                gameUid = "261958214",
                levelId = "lv_101",
                capturedAt = 1_730_000_020L,
                totalPlaySeconds = 3600L,
                lastPlayAt = 1_730_000_001L,
                officialTotalMatches = 7L,
                isFavorited = true,
            ),
        ),
        seasons = listOf(
            SeasonEntity(
                seasonKey = "s_58",
                name = "虚纪",
                versionLabel = "5.8",
                prepStart = null,
                prepEnd = null,
                playStart = 1_730_000_000L,
                playEnd = 1_732_000_000L,
                showStart = null,
                showEnd = null,
                wholeStart = 1_730_000_000L,
                wholeEnd = 1_732_000_000L,
                annId = 999L,
                source = "announcement",
                parsedBy = 1,
                capturedAt = 1_730_000_030L,
            ),
        ),
        profiles = listOf(
            ProfileEntity(
                gameUid = "261958214",
                nickname = "测试昵称",
                avatarType = null,
                avatarFullKey = null,
                avatarThumbKey = "thumb_key",
                fetchedAt = null,
            ),
        ),
    )

    @Test
    fun encodeThenDecode_restoresEveryField() {
        val decoded = BackupCodec.decode(BackupCodec.encode(sample))
        assertEquals(sample, decoded)
    }

    @Test
    fun encode_keepsFormatAndSchemaVersionPresent() {
        val text = BackupCodec.encode(sample)
        // 默认值也必须写进文件，否则老文件/别的格式混进来无从判别
        assertEquals(BackupCodec.FORMAT, BackupCodec.decode(text).format)
        assertEquals(BackupCodec.SUPPORTED_SCHEMA_VERSION, BackupCodec.decode(text).schemaVersion)
        assertEquals(1_730_000_000_000L, BackupCodec.decode(text).exportedAt)
    }

    @Test(expected = IllegalArgumentException::class)
    fun decode_nonJsonObject_throwsReadableError() {
        // 合法 JSON 但结构不对（数组而非对象）→ 包成 IllegalArgumentException，供 UI 映射固定文案
        BackupCodec.decode("[1, 2, 3]")
    }

    @Test(expected = IllegalArgumentException::class)
    fun decode_garbage_throwsReadableError() {
        BackupCodec.decode("这不是 JSON")
    }
}
