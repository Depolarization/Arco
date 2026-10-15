package com.gimw.arco.data.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * T3-DETAIL-DATA 单测：fixture 用 2026-10-15 免登录实测证据的三份 JSON 副本
 * （`app/src/test/resources/heat_probe/`，已入库 ⇒ 新环境 clone 后也能跑）。
 *
 * 🔴 为什么不直接读 `.agent_work/evidence/`：那里按工程约定 `.json` 不入 git，
 *    外部 clone 后测试会因「证据文件未找到」而挂 ⇒ 测试必须自包含。
 *    副本是**死数据快照**（接口只读、无凭据依赖），与线上现拉值允许有时差；
 *    需要更新时同步改副本并把证据 README 的实测值一起更新。
 *
 * 纯 JVM：走 kotlinx.serialization，不依赖 org.json 桩（见 DetailParser 顶部注释）。
 */
class DetailParserTest {

    private fun evidence(name: String): String {
        // ① 优先走 classpath（入库副本，任何环境可用）
        javaClass.getResourceAsStream("/heat_probe/$name")?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?.let { return it }
        // ② 兜底：本地 .agent_work 现场（开发者本机有、CI 上没有）
        val rel = ".agent_work/evidence/heat_probe/$name"
        val userDir = System.getProperty("user.dir") // Gradle JVM 测试通常在 app/ 模块目录
        val file = listOf(File(userDir, rel), File(userDir, "../$rel"))
            .firstOrNull { it.isFile }
            ?: throw AssertionError(" fixture 未找到：classpath:/heat_probe/$name 与 $rel 都不存在")
        return file.readText(Charsets.UTF_8)
    }

    private val detailJson get() = evidence("level_detail_anon_20261015.json")
    private val devJson get() = evidence("developer_info_anon_20261015.json")
    private val replyJson get() = evidence("reply_list_anon_20261015.json")

    // ---------------------------------------------------------------- ① 详情

    @Test
    fun `真实证据——level_name 与人数限制正确取出`() {
        val info = DetailParser.parseDetail(detailJson)
        assertNotNull(info)
        assertEquals("元素战争：猛弓", info!!.levelName)
        assertEquals(4, info.limitPlayNumMin)
        assertEquals(8, info.limitPlayNumMax)
        assertEquals("4,8", info.showLimitPlayNumStr)
        assertEquals("第三人称射击", info.playType)
        assertEquals(listOf("第三人称", "越肩视角", "动态难度"), info.playTags)
        assertNotNull(info.levelIntro)
        assertNotNull(info.desc)
        assertTrue(info.coverImgUrl!!.startsWith("https://"))
        assertEquals(4, info.imageUrls!!.size)
        assertTrue(info.imageUrls!!.all { it.startsWith("https://") })
        // 热度由 T1 负责，本数据结构不重复承载。
        assertEquals(emptyList<UpdateEntry>(), info.updates)
    }

    // ---------------------------------------------------------------- ② 更新日志

    @Test
    fun `真实证据——update_list 5 条且 latest 3_21 content 空串不崩`() {
        val updates = DetailParser.parseUpdates(devJson)
        assertEquals(5, updates.size)
        assertEquals("3.21", updates.first().version)
        assertEquals("3.17", updates.last().version)
        // 🔴 实测 content 为空串 ""（官方没写内容）——保留 ""，不是 null、不崩、不报错。
        assertTrue(updates.all { it.content == "" })
        assertEquals("3.21", DetailParser.parseLatestVersion(devJson))
    }

    // ---------------------------------------------------------------- ③ 评论

    @Test
    fun `真实证据——20 条评论 total 2257 like_count reply_count 正确`() {
        val page = DetailParser.parseComments(replyJson)
        assertNotNull(page)
        assertEquals(20, page!!.items.size)
        assertEquals(2257, page.total)
        assertEquals("20", page.nextCursor)
        assertEquals(true, page.hasMore)

        val first = page.items.first()
        assertEquals("1985009515208601600", first.replyId)
        assertEquals(1575, first.floorId)
        // reply_stat 实测是字符串数字（"1"/"35"）⇒ 正确转 Int。
        assertEquals(1, first.likeCount)
        assertEquals(35, first.replyCount)
        assertEquals(true, first.isRecommend)
        assertNotNull(first.createdAt)
        // sub_replies 首条实测 2 条——官方预览楼中楼，疑非全量（UI 须标）。
        assertEquals(2, first.subReplies!!.size)
        assertEquals(0, first.subReplies!!.first().likeCount)

        assertTrue(page.items.any { it.isRecommend == true })
        assertTrue(page.items.all { it.replyId != null })
        // 实测：主帖 avatar 均非空；楼中楼存在 avatar=""（空串原样保留、不造假 URL）。
        assertTrue(page.items.all { it.avatarUrl != null })
        assertTrue(page.items.flatMap { it.subReplies ?: emptyList() }.any { it.avatarUrl == "" })
    }

    // ---------------------------------------------------------------- ④ 坏输入不抛

    @Test
    fun `空串与垃圾 JSON——全部 null 或 emptyList 且不抛异常`() {
        for (bad in listOf("", "   ", "not json at all", "{broken", "[]", "{\"data\":null}")) {
            assertNull("parseDetail($bad)", DetailParser.parseDetail(bad))
            assertNull("parseComments($bad)", DetailParser.parseComments(bad))
            assertEquals("parseUpdates($bad)", emptyList<UpdateEntry>(), DetailParser.parseUpdates(bad))
            assertNull("parseLatestVersion($bad)", DetailParser.parseLatestVersion(bad))
        }
    }

    @Test
    fun `缺字段——null 而非补默认 total 缺失不为 0`() {
        // 评论信封缺 total / cursor / reply_stat / user_info ⇒ 对应字段 null，不补 0/""。
        val sparse = """{"data":{"reply_list":[{}]}}"""
        val page = DetailParser.parseComments(sparse)!!
        assertEquals(1, page.items.size)
        val c = page.items.first()
        assertNull(page.total) // total 缺键 ⇒ null（0 条与未取到是两回事）
        assertNull(c.replyId)
        assertNull(c.nickname)
        assertNull(c.likeCount)
        assertNull(c.subReplies) // 键缺失 = 官方没给 ⇒ null（区别于给了空数组）

        // level_info 存在但字段缺 ⇒ 各字段 null（parseDetail 只在 level_info 缺失时整体 null）。
        val thinDetail = """{"data":{"resp_map":{"level_detail":{"data":{"level_detail_response":{"level_info":{}}}}}}}"""
        val info = DetailParser.parseDetail(thinDetail)
        assertNotNull(info)
        assertNull(info!!.levelName)
        assertNull(info.limitPlayNumMin)
        assertNull(info.playTags)

        // update_list 给空数组 ⇒ emptyList（不是 null）。
        val emptyUpdates = """{"data":{"resp_map":{"developer_info":{"data":{"developer_news_response":{"update_list":[]}}}}}}"""
        assertEquals(emptyList<UpdateEntry>(), DetailParser.parseUpdates(emptyUpdates))
    }

    @Test
    fun `非数字脏值——like_count "--" 一律 null 不补 0`() {
        val dirty = """
            {"data":{"total":0,"reply_list":[
              {"reply_id":"1","reply_stat":{"like_count":"--","reply_count":"1.5"},"user_info":{"nickname":"x"}}
            ]}}
        """.trimIndent()
        val page = DetailParser.parseComments(dirty)!!
        assertEquals(0, page.total) // total=0 是确定状态「0 条评论」，与缺失 null 不同
        assertNull(page.items.first().likeCount)
        assertNull(page.items.first().replyCount)
    }
}
