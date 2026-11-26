package com.gimw.arco.data.cloud

import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.platform.ArcoRuntime
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * 客户端遥测（2026-11-15，加固报告 §10）：把预检/换票/REST 三层结果上报
 * `arco_client_event_bump` RPC（服务端白名单 + 每 game_uid 日限 50 + 90 天留存）。
 *
 * 设计纪律：
 * - **fire-and-forget**：异步 enqueue、永不抛出、绝不阻塞/影响主链路；
 * - **未安装 = 纯 no-op**（单测与未接线场景零副作用）；
 * - **会话级洪泛保护**：每进程 ≤40 条（服务端另有日限兜底）；
 * - 🔴 **覆盖边界（诚实声明）**：遥测本身是云端请求 ⇒ ②类（永不可达）用户一条都传不上来，
 *   他们靠 [CloudDiagnostics] 本机环 + net-check 页。本遥测服务①③类与健康度分析。
 *
 * kind 白名单（服务端校验一致）：preflight_ok / preflight_dead / preflight_net /
 * mint_ok / mint_fail_timeout / mint_fail_401 / mint_fail_403 / mint_fail_other / rest_fail。
 */
object CloudTelemetry {

    /** 服务端上报通道；AppGate 装配时安装（首个生效）。未安装 = no-op。 */
    interface Sink {
        fun bump(kind: String, gameUid: String, detail: String, version: String)
    }

    private val sink = AtomicReference<Sink?>()
    private val sessionCount = AtomicInteger(0)

    /** 采纳上报通道（首个生效；多处接线时后来的忽略）。 */
    fun install(target: Sink) {
        sink.compareAndSet(null, target)
    }

    fun bump(kind: String, gameUid: String = "", detail: String = "") {
        val target = sink.get() ?: return
        if (sessionCount.incrementAndGet() > 40) return
        try {
            target.bump(kind, gameUid, detail, ArcoRuntime.platform.versionName)
        } catch (_: Exception) {
            // 上报绝不影响主链路
        }
    }

    /** 从 [CloudException] 推导 kind/detail 的统一入口（CloudAccess 各 catch 处调用）。 */
    fun bumpFailure(gameUid: String, e: CloudException) {
        val (kind, detail) = when (e) {
            is CloudException.Transport -> "mint_fail_timeout" to "transport"
            is CloudException.InvalidCredentials -> "mint_fail_401" to "credentials_rejected"
            CloudException.GameLoginDead -> "preflight_dead" to "preflight"
            is CloudException.UpdateRequired -> "mint_fail_other" to "update_required"
            CloudException.Unauthorized, is CloudException.ProtocolChanged ->
                "mint_fail_other" to "protocol"
            CloudException.Disabled -> return // 未登录不是故障，不上报
        }
        bump(kind, gameUid, detail)
    }
}

/** 生产上报通道：REST RPC（anon 可调；换票失败、无 JWT 的时刻恰是本表核心观测对象）。 */
class RestTelemetrySink(
    private val baseUrl: String = ArcoConstants.SUPABASE_URL,
    private val client: OkHttpClient = CloudBaseHttpImpl.defaultClient(),
) : CloudTelemetry.Sink {

    override fun bump(kind: String, gameUid: String, detail: String, version: String) {
        val body = kotlinx.serialization.json.buildJsonObject {
            put("p_kind", sanitize(kind, 32))
            put("p_game_uid", sanitize(gameUid, 16))
            put("p_detail", sanitize(detail, 32))
            put("p_version", sanitize(version, 32))
        }
        val request = Request.Builder()
            .url(baseUrl + ArcoConstants.SUPABASE_REST_PREFIX + "/rpc/arco_client_event_bump")
            .header("apikey", ArcoConstants.SUPABASE_ANON_KEY)
            .header("Content-Type", "application/json; charset=utf-8")
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        // fire-and-forget：enqueue 回调里什么也不做，失败静默。
        client.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) = Unit
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                response.close()
            }
        })
    }

    /** 与服务端 RPC 同口径的清洗（双保险）。 */
    private fun sanitize(raw: String, maxLen: Int): String =
        raw.replace(Regex("[^A-Za-z0-9._-]"), "").take(maxLen)
}
