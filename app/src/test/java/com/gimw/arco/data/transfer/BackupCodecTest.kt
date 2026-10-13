package com.gimw.arco.data.transfer

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.transfer.BackupCodec.BadMagicException
import com.gimw.arco.data.transfer.BackupCodec.TamperedOrNotOursException
import com.gimw.arco.data.transfer.BackupCodec.UnsupportedVersionException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * R4 §6.5 验收 1（JVM 单测）：容器往返相等；篡改/坏 magic/版本/截断必拒。
 * 样本全字段填非默认值——往返断言才能覆盖序列化字段全集。
 */
class BackupCodecTest {

    private fun profile(uid: String) = ProfileEntity(
        gameUid = uid,
        nickname = "星轨-$uid",
        avatarType = 2,
        avatarFullKey = "full/$uid/key",
        avatarThumbKey = "thumb/$uid/key",
        fetchedAt = 1_728_800_000_001L,
    )

    private fun match(uid: String, playAt: Long) = MatchEntity(
        gameUid = uid,
        playAt = playAt,
        kill = 7,
        death = 3,
        assist = 11,
        result = "胜利",
        resultRaw = 1,
        rawKv = "a=1;b=2",
        schemaVersion = 3,
        syncedAt = playAt + 60_000L,
        cloudSynced = false,
    )

    private fun levelStat(uid: String, capturedAt: Long) = LevelStatEntity(
        gameUid = uid,
        capturedAt = capturedAt,
        totalPlaySeconds = 5400L,
        lastPlayAt = capturedAt - 86_400L,
        officialTotalMatches = 233L,
        isFavorited = true,
        officialPlayedCnt = 41L,
        seasonLeftSeconds = 90_000L,
    )

    private fun samplePayload() = BackupPayload(
        appVersion = "0.1.0",
        exportedAt = 1_728_800_000_000L,
        accounts = listOf(
            AccountBackup(
                profile = profile("u1"),
                matches = listOf(
                    match("u1", 1_728_700_000_000L),
                    match("u1", 1_728_780_000_000L),
                    match("u1", 1_728_790_000_000L),
                ),
                levelStats = listOf(levelStat("u1", 1_728_795_000_000L)),
            ),
            AccountBackup(
                profile = profile("u2"),
                matches = emptyList(),
                levelStats = emptyList(),
            ),
        ),
    )

    @Test
    fun `roundtrip returns identical payload`() {
        val original = samplePayload()
        val decoded = BackupCodec.decode(BackupCodec.encode(original))
        assertEquals(original, decoded)
    }

    @Test
    fun `flipping one ciphertext byte is rejected`() {
        val bytes = BackupCodec.encode(samplePayload())
        bytes[30] = (bytes[30].toInt() xor 0xFF).toByte() // 首号密文（nonce 之后）
        assertThrows(TamperedOrNotOursException::class.java) { BackupCodec.decode(bytes) }
    }

    @Test
    fun `flipping one length field byte breaks self-consistency and is rejected`() {
        val bytes = BackupCodec.encode(samplePayload())
        bytes[20] = (bytes[20].toInt() xor 0x01).toByte() // len 高字节 ±1 ⇒ N 与剩余字节不再自洽
        assertThrows(TamperedOrNotOursException::class.java) { BackupCodec.decode(bytes) }
    }

    @Test
    fun `wrong magic is rejected`() {
        val bytes = BackupCodec.encode(samplePayload())
        bytes[0] = 'X'.code.toByte()
        assertThrows(BadMagicException::class.java) { BackupCodec.decode(bytes) }
    }

    @Test
    fun `schema 999 fails the version gate on decode`() {
        // 版本闸在 decode：schema != SCHEMA_CURRENT(=1) 即拒（过新提示升级、过旧提示废弃）。
        val bytes = BackupCodec.encode(samplePayload().copy(schema = 999))
        val e = assertThrows(UnsupportedVersionException::class.java) { BackupCodec.decode(bytes) }
        assertEquals(999, e.schema)
    }

    @Test
    fun `input shorter than minimum is rejected not crashed`() {
        assertThrows(TamperedOrNotOursException::class.java) { BackupCodec.decode(ByteArray(39)) }
        assertThrows(TamperedOrNotOursException::class.java) { BackupCodec.decode(ByteArray(0)) }
    }

    @Test
    fun `tail truncated container is rejected`() {
        val bytes = BackupCodec.encode(samplePayload())
        assertThrows(TamperedOrNotOursException::class.java) {
            BackupCodec.decode(bytes.copyOfRange(0, bytes.size - 1))
        }
    }
}
