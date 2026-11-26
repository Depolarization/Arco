package com.gimw.arco.data.gateway

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * ① friend_rate 响应解析（2026-10-29 双账号真机抓包复测：261958214 / 277195128）。
 *
 * 真实结构（自 2026-10-10 首测以来未变）：
 * ```
 * 顶层 f2 = "success"（状态消息，解析时忽略）
 * 顶层 f4(len) = 好友列表容器（无好友时长度 0；缺失 = 结构不可识别）
 *   容器内每条好友 = f1(msg){ f1(msg){ f1(varint)=uid }, f2=标记 }   // 标记语义未定，不消费
 * ```
 *
 * 🔴 2026-10-29 更正留痕：本响应一度被误读成「拼接消息流 / f14 SGROUP 包裹 / 每个好友一条顶层消息」——
 * 实为**截断 hex 打印的手工对齐错误** + 临时探针脚本的 `fields()` 不推进 wire-2 body 所致。
 * 双账号复测证明：结构稳定；变的是条目顺序（每次请求随机）与好友集合（社交关系变化）。
 *
 * 解析契约：[parseFriendRate] 找不到顶层 f4 容器返回 null（结构不可识别 ⇒ 调用方按失败处理，
 * 绝不当成空列表去覆盖云端行）；容器存在但为空返回空列表（合法的「没有好友玩过」）。
 */
class ParseFriendRateTest {

    private fun hex(s: String): ByteArray =
        s.split(" ").filter { it.isNotBlank() }
            .map { it.toInt(16).toByte() }
            .toByteArray()

    /**
     * 账号 261958214 真机抓包全文（关卡 7027512957，2026-10-29 07:5x，214 字节）。
     * 逐条注释 = 该条目解出的 uid（f2 标记 1/2 语义未定）。
     */
    private val captured = hex(
        "12 07 73 75 63 63 65 73 73 " + // f2 = "success"
            "22 ca 01 " + // f4，长度 varint(ca 01) = 202
            "0a 0a 0a 06 08 92 b8 b6 a1 01 10 01 " + // 338533394
            "0a 0a 0a 06 08 a9 94 a0 8b 01 10 01 " + // 292031017
            "0a 09 0a 05 08 8f e4 ed 2f 10 02 " + // 100364815
            "0a 09 0a 05 08 d1 cd d4 62 10 02 " + // 206907089
            "0a 09 0a 05 08 b5 d1 86 78 10 02 " + // 251766965
            "0a 09 0a 05 08 e5 a2 cb 76 10 01 " + // 248697189
            "0a 09 0a 05 08 9e 8e f0 4c 10 01 " + // 161220382
            "0a 09 0a 05 08 bc f7 85 7b 10 01 " + // 258046908
            "0a 09 0a 05 08 93 80 85 5a 10 01 " + // 188825619
            "0a 09 0a 05 08 89 8f a6 59 10 01 " + // 187271049
            "0a 09 0a 05 08 ec ce c7 64 10 01 " + // 210888556
            "0a 09 0a 05 08 c0 9a ba 7f 10 01 " + // 267291968
            "0a 0a 0a 06 08 f8 d2 96 84 01 10 01 " + // 277195128
            "0a 09 0a 05 08 b3 f7 cb 69 10 01 " + // 221445043
            "0a 09 0a 05 08 e3 bf de 70 10 01 " + // 236429283
            "0a 09 0a 05 08 84 e4 d8 2f 10 02 " + // 100020740
            "0a 0a 0a 06 08 88 97 d3 86 01 10 01 " + // 282381192
            "0a 09 0a 05 08 8c f4 87 6b 10 01", // 224524812
    )

    private val expected = listOf(
        338533394L, 292031017L, 100364815L, 206907089L, 251766965L, 248697189L,
        161220382L, 258046908L, 188825619L, 187271049L, 210888556L, 267291968L,
        277195128L, 221445043L, 236429283L, 100020740L, 282381192L, 224524812L,
    )

    /** 账号 277195128 视角（2026-10-29 Windows 端凭据实测，22 字节，仅 1 位好友 = 261958214）。 */
    private val captured277 = hex(
        "12 07 73 75 63 63 65 73 73 " + // f2 = "success"
            "22 0b " + // f4 容器，长度 11
            "0a 09 0a 05 08 c6 d4 f4 7c 10 01", // f1 条目 → f1(uid=261958214) + f2=1
    )

    @Test
    fun `真实抓包响应（f2 状态前缀 + f4 容器）解析出全部 18 个好友 uid`() {
        assertEquals(expected, parseFriendRate(captured))
    }

    @Test
    fun `跨账号抓包（277 视角单好友）解析出 261958214`() {
        assertEquals(listOf(261958214L), parseFriendRate(captured277))
    }

    @Test
    fun `无 f2 状态前缀的旧形态（10-10 口径）同样解析`() {
        // 去掉前 9 字节（f2 tag+len+body），从顶层 f4 容器直接开始。
        assertEquals(expected, parseFriendRate(captured.copyOfRange(9, captured.size)))
    }

    @Test
    fun `顶层新增未知 varint 字段不影响容器解析`() {
        // 失败信封里有 f1=负 retcode；未来也可能新增正向顶层字段。解析必须只看 f4 容器。
        val withExtra = byteArrayOf(0x08, 0x7b) + captured // f1 = 123
        assertEquals(expected, parseFriendRate(withExtra))
    }

    @Test
    fun `空容器（真实 11 字节响应）返回空列表`() {
        // f2="success" + f4 长度 0：合法的「没有好友玩过该关卡」。
        val empty = hex("12 07 73 75 63 63 65 73 73 22 00")
        assertEquals(emptyList<Long>(), parseFriendRate(empty))
    }

    @Test
    fun `缺少 f4 容器返回 null（结构不可识别，不得当成空列表）`() {
        // 只有 f2="success"：若当成空列表上报，覆盖式 RPC 会清空云端已有行。
        assertNull(parseFriendRate(captured.copyOfRange(0, 9)))
        assertNull(parseFriendRate(ByteArray(0)))
    }

    @Test
    fun `畸形内层条目跳过不中断（条目体可重同步）`() {
        // 容器内：条目1 = f1(len 1){ 0x08 }（内层截断 varint）；条目2 = 正常 uid。
        // 内层 walk 截断，外层按条目长度跳过后继续。
        val malformedEntry = byteArrayOf(0x0a, 0x01, 0x08)
        val validEntry = ProtoCodec.Writer()
            .bytes(1, ProtoCodec.Writer().varint(1, 277195128L).toByteArray())
            .toByteArray()
        val container = ProtoCodec.Writer()
            .bytes(1, malformedEntry)
            .bytes(1, validEntry)
            .toByteArray()
        val body = ProtoCodec.Writer().bytes(4, container).toByteArray()
        assertEquals(listOf(277195128L), parseFriendRate(body))
    }
}
