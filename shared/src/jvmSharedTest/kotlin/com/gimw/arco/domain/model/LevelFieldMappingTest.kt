package com.gimw.arco.domain.model

import com.gimw.arco.domain.ArcoConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 关卡字段映射表（`LEVEL_FIELD_MAPPINGS`）的守护测试 —— 2026-12-13 新关卡迁移。
 *
 * 🔴 这张表是**唯一**能让新关卡数据进库的开关：`ArcoConstants.LEVEL_ID` 改了而表里没有对应 key，
 *    首刷会直接 `DataFormatFailure("No mapping for level ...")`，一条记录都进不来。
 *    风险矩阵里它是「严重度高 / 概率高」的第一项，所以这里把它钉死。
 *
 * 🔴 只断言「新关卡映射存在且与旧关卡语义等价」，**不再**断言表里只有一条 ——
 *    迁移后旧 key 仍保留作历史批次解码与回滚对照。
 */
class LevelFieldMappingTest {

    private val newLevel = "33023432589"
    private val oldLevel = "7027512957"

    @Test
    fun `当前关卡 ID 必须是新关卡`() {
        assertEquals(newLevel, ArcoConstants.LEVEL_ID)
    }

    @Test
    fun `新关卡 mapping 必须存在且 key 与 levelId 一致`() {
        val mapping = LEVEL_FIELD_MAPPINGS[ArcoConstants.LEVEL_ID]
        assertNotNull("缺 mapping ⇒ 首刷直接 DataFormatFailure", mapping)
        assertEquals(mapping!!.levelId, ArcoConstants.LEVEL_ID)
    }

    @Test
    fun `新关卡 mapping 与旧关卡语义等价`() {
        val new = requireNotNull(LEVEL_FIELD_MAPPINGS[newLevel])
        val old = requireNotNull(LEVEL_FIELD_MAPPINGS[oldLevel])
        assertEquals(old.schemaVersion, new.schemaVersion)
        assertEquals(old.recordResultField, new.recordResultField)
        assertEquals(old.recordResultMap, new.recordResultMap)
        assertEquals(old.killKeys, new.killKeys)
        assertEquals(old.deathKeys, new.deathKeys)
        assertEquals(old.assistKeys, new.assistKeys)
        assertEquals(old.valueKind, new.valueKind)
    }

    @Test
    fun `f2 结果字段实测语义 1胜 2负 0完成`() {
        val mapping = requireNotNull(LEVEL_FIELD_MAPPINGS[newLevel])
        // 2026-12-13 真机实测（UID 2619****14 新关卡 3 局）：resultRaw 1=胜、2=负；0=完成；3 未观察到。
        assertEquals("WIN", mapResult(1, mapping))
        assertEquals("LOSE", mapResult(2, mapping))
        assertEquals("FINISHED", mapResult(0, mapping))
        assertEquals("UNFINISHED", mapResult(3, mapping))
        assertEquals("FINISHED", mapResult(null, mapping))
    }

    @Test
    fun `击杀与击败两个键名都能解出 K`() {
        val mapping = requireNotNull(LEVEL_FIELD_MAPPINGS[newLevel])
        assertTrue(mapping.killKeys.contains("击杀"))
        assertTrue(mapping.killKeys.contains("击败"))
        assertEquals(9, matchSemanticValue(listOf("击杀" to "9"), mapping.killKeys))
        assertEquals(12, matchSemanticValue(listOf("击败" to "12"), mapping.killKeys))
    }

    @Test
    fun `旧关卡 key 保留但不再是当前关卡`() {
        assertNotNull("旧 key 保留用于历史批次解码", LEVEL_FIELD_MAPPINGS[oldLevel])
        assertNull(LEVEL_FIELD_MAPPINGS["1234567890"])
    }
}
