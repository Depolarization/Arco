package com.gimw.arco.data.detail

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 详情页信封的纯解析（无 Context / 无网络 / 无 Room，便于 JVM 单测）。
 *
 * 🔴 走 kotlinx.serialization，**不用 org.json**：org.json 在 JVM 单测里是 android.jar
 * not-mocked 桩，`JSONObject(...)` 直接抛 ⇒ 解析路径无法被单测覆盖（T1-HEAT-DATA 实测踩坑，
 * 详见 data/heat/HeatParser.kt 顶部注释）。
 *
 * 🔴 诚实性：字段缺失 ⇒ null，禁止补 ""/0/占位。update_list 为空 ⇒ emptyList（不是 null，
 * 「没有更新」是确定状态；「没取到信封」才是 null）。
 * content 空串保留 ""（2026-10-15 实测官方给 ""），缺键/JSON null 才为 null。
 */
object DetailParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 详情字段；信封或 `level_info` 缺失 / 垃圾 JSON ⇒ null。updates 由 parseUpdates 单独取。 */
    fun parseDetail(text: String?): StageDetailInfo? {
        val levelInfo = levelInfoNode(text) ?: return null
        return StageDetailInfo(
            levelName = levelInfo.str("level_name"),
            levelIntro = levelInfo.str("level_intro"),
            desc = levelInfo.str("desc"),
            playType = levelInfo.str("play_type"),
            playTags = levelInfo.arr("play_tags")
                ?.mapNotNull { (it as? JsonPrimitive)?.strContent() },
            limitPlayNumMin = levelInfo.intOrNull("limit_play_num_min"),
            limitPlayNumMax = levelInfo.intOrNull("limit_play_num_max"),
            showLimitPlayNumStr = levelInfo.str("show_limit_play_num_str"),
            coverImgUrl = levelInfo.obj("cover_img")?.str("url"),
            imageUrls = levelInfo.arr("images")?.primitivesOrNull()?.mapNotNull { element ->
                (element as? JsonObject)?.str("url")
            },
        )
    }

    /** 更新日志；信封缺失 / `update_list` 缺失或为空 ⇒ emptyList。条目按出现顺序保留。 */
    fun parseUpdates(text: String?): List<UpdateEntry> {
        val news = devNewsNode(text) ?: return emptyList()
        val list = news.arr("update_list")?.primitivesOrNull() ?: return emptyList()
        return list.mapNotNull { element ->
            (element as? JsonObject)?.let {
                UpdateEntry(version = it.str("version"), content = it.str("content"))
            }
        }
    }

    /** `latest_update.version`（3.21 实测）；缺失 ⇒ null。 */
    fun parseLatestVersion(text: String?): String? = devNewsNode(text)?.obj("latest_update")?.str("version")

    /**
     * 评论一页；信封或 `data.reply_list` 缺失 / 垃圾 JSON ⇒ null。
     * 🔴 信封里的 IP 归属地串 / r_user / self_operation 一律不取（他人隐私 / 无用字段）。
     */
    fun parseComments(text: String?): CommentPage? {
        val root = parseRoot(text) ?: return null
        val data = root.obj("data") ?: return null
        val replyList = data.arr("reply_list")?.primitivesOrNull() ?: return null
        val cursor = data.obj("cursor")
        return CommentPage(
            items = replyList.mapNotNull { parseComment(it as? JsonObject) },
            total = data.intOrNull("total"),
            nextCursor = cursor?.str("next"),
            hasMore = cursor?.bool("has_more"),
        )
    }

    // ------------------------------------------------------------------ 内部

    private fun parseRoot(text: String?): JsonObject? {
        if (text.isNullOrEmpty()) return null
        return runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
    }

    private fun levelInfoNode(text: String?): JsonObject? =
        parseRoot(text)?.obj("data")?.obj("resp_map")?.obj("level_detail")
            ?.obj("data")?.obj("level_detail_response")?.obj("level_info")

    private fun devNewsNode(text: String?): JsonObject? =
        parseRoot(text)?.obj("data")?.obj("resp_map")?.obj("developer_info")
            ?.obj("data")?.obj("developer_news_response")

    private fun parseComment(entry: JsonObject?): StageComment? {
        if (entry == null) return null
        val userInfo = entry.obj("user_info")
        val replyStat = entry.obj("reply_stat")
        return StageComment(
            replyId = entry.str("reply_id"),
            floorId = entry.intOrNull("floor_id"),
            uid = userInfo?.str("uid"),
            nickname = userInfo?.str("nickname"),
            avatarUrl = userInfo?.str("avatar"),
            isRecommend = entry.bool("is_recommend"),
            isOwner = entry.bool("is_owner"),
            content = entry.str("content"),
            createdAt = entry.longOrNull("created_at"),
            // 实测是字符串数字："1" / "35"——非纯数字/缺失一律 null，不补 0。
            likeCount = replyStat?.str("like_count")?.trim()?.pureDigitsToInt(),
            replyCount = replyStat?.str("reply_count")?.trim()?.pureDigitsToInt(),
            subReplies = entry.arr("sub_replies")?.primitivesOrNull()
                ?.mapNotNull { parseComment(it as? JsonObject) },
        )
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

    /** 缺键 / JSON null ⇒ null；其余原样取 content（空串保留——"" 与缺失是两种官方状态）。 */
    private fun JsonObject.str(key: String): String? {
        val value = this[key] as? JsonPrimitive ?: return null
        return if (value is JsonNull) null else value.content
    }

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.toBooleanStrictOrNull()

    private fun JsonObject.intOrNull(key: String): Int? = str(key)?.toIntOrNull()
    private fun JsonObject.longOrNull(key: String): Long? = str(key)?.toLongOrNull()

    private fun JsonArray.primitivesOrNull(): List<JsonElement>? = this

    private fun JsonPrimitive.strContent(): String? = if (this is JsonNull) null else content

    /** 只接受纯数字串（"12" ⇒ 12；"" / "--" / "-1" / "1.5" ⇒ null）。 */
    private fun String.pureDigitsToInt(): Int? {
        if (isEmpty() || !all { it.isDigit() }) return null
        return toIntOrNull()
    }
}
