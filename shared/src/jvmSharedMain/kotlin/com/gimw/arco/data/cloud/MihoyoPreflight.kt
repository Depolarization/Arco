package com.gimw.arco.data.cloud

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 换票预检（2026-11-15「换票下放」①，见加固报告 §9.2-①）：
 * 客户端**直连米哈游**自查登录态可用性，走用户自己的 IP（绕开服务端共享出口被限流/拥塞的暴露面）。
 *
 * - `Ok(evidence)` ⇒ 登录态活；v10 起 [AttestEvidence] 随票上报，服务端未绑定凭据可据此**零上游**签发
 *   （attested 票——PG 天梯咽喉闸拒绝其提交榜分，见 v10 改造方案）；
 * - `Dead`    ⇒ 凭据被上游拒 / 归属不符 ⇒ **本地判死**，抛 [CloudException.GameLoginDead] 引导重扫，
 *               **不再发 arco-auth**（省一次注定失败的服务端调用，UX 即时）；
 * - `NetworkError` ⇒ 预检自身网络失败 ⇒ **不拦换票**（绑定命中时换票不需要上游，仍可成功；
 *   evidence 缺省时服务端对未绑定凭据回 verify_unavailable——与「上游不可达」同分类）。
 *
 * 频率：每次真正换票前至多 1 次（JWT 内存缓存命中时不走到这里）；与游戏数据同步同量级。
 * 🔴 evidence 只含 retcode + 角色 game_uid/game_biz（最小隐私面，不带 nick 等其余字段）；
 * 🔴 Cookie 头含凭据——绝不进日志/异常消息（沿用 ScanCredential 的脱敏纪律）。
 */
sealed interface PreflightResult {
    /** 登录态活。[evidence] = 预检响应的精简摘要（v10 零上游签发的依据）。 */
    data class Ok(val evidence: AttestEvidence) : PreflightResult

    data object Dead : PreflightResult

    data object NetworkError : PreflightResult
}

/**
 * v10 换票证据：设备直连米哈游 `getUserGameRolesByCookie` 响应的精简摘要。
 * 🔴 服务端按「协议卫生」对待它（形状校验 + retcode/uid 判定），**不作为安全锚点**
 * （米哈游响应无签名，伪造自由——真正的锚是 PG 侧天梯咽喉闸与 RLS，见 v10 改造报告 §3/§5）。
 */
data class AttestEvidence(
    val retcode: Int,
    val roles: List<RoleRef>,
) {
    /** 角色：只留 game_uid / game_biz 两列（其余字段一律丢弃）。 */
    data class RoleRef(val gameUid: String, val gameBiz: String?)
}

/** 换票前预检抽象：单测注入 fake，不碰外网。 */
fun interface CloudPreflight {
    suspend fun check(credential: ScanCredential): PreflightResult
}

class MihoyoPreflight(
    private val rolesUrl: String = MIHOYO_ROLES_URL,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build(),
) : CloudPreflight {

    override suspend fun check(credential: ScanCredential): PreflightResult = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url(rolesUrl)
                .header(
                    "Cookie",
                    "account_id=${credential.accountId}; cookie_token=${credential.cookieToken}",
                )
                .header("Accept", "application/json")
                .build()
            client.newCall(request).execute().use { response ->
                if (response.code != 200) return@use PreflightResult.NetworkError
                val payload = parsePayload(response.body?.string().orEmpty())
                    ?: return@use PreflightResult.NetworkError
                when {
                    payload.retcode == 0 && payload.containsUid(credential.gameUid) ->
                        PreflightResult.Ok(AttestEvidence(payload.retcode, payload.roles.map { AttestEvidence.RoleRef(it.first, it.second) }))
                    // retcode≠0（凭据被拒）或 retcode=0 但本 UID 不在角色列表（归属异常）⇒ 本地判死
                    else -> PreflightResult.Dead
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 异常/响应原文可能含 Cookie，绝不外传。
            PreflightResult.NetworkError
        }
    }

    /** 角色对：(game_uid, game_biz)；biz 缺省即 null。 */
    private data class RolesPayload(val retcode: Int?, val roles: List<Pair<String, String?>>) {
        fun containsUid(gameUid: String): Boolean = roles.any { it.first == gameUid }
    }

    private fun parsePayload(text: String): RolesPayload? = try {
        val root = kotlinx.serialization.json.Json.parseToJsonElement(text)
            as? kotlinx.serialization.json.JsonObject ?: return null
        val retcode = (root["retcode"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
        val list = (root["data"] as? kotlinx.serialization.json.JsonObject)
            ?.get("list") as? kotlinx.serialization.json.JsonArray
        val roles = list?.mapNotNull { entry ->
            val obj = entry as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            val uid = (obj["game_uid"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return@mapNotNull null
            val biz = (obj["game_biz"] as? kotlinx.serialization.json.JsonPrimitive)?.content
            uid to biz
        }.orEmpty()
        RolesPayload(retcode, roles)
    } catch (_: Exception) {
        null
    }

    companion object {
        /** 与 arco-auth 服务端上游同一端点（getUserGameRolesByCookie）。 */
        const val MIHOYO_ROLES_URL =
            "https://api-takumi.mihoyo.com/binding/api/getUserGameRolesByCookie?game_biz=hk4e_cn"
    }
}
