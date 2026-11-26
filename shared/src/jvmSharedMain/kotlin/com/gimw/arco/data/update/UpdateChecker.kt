package com.gimw.arco.data.update

import com.gimw.arco.domain.ArcoConstants
import java.io.IOException
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

/**
 * F5：清单的下载入口被判为**不可信**的原因（两条闸各一个）。
 * 非 null ⇒ [UpdateResult.Available] 的 `links` 已被清空，上层**只能出纯文本提示**
 * （告诉用户有新版本、让他自己去发布页看），绝不渲染可点外链、绝不发起下载。
 *
 * TODO(新增文案-待审批)：降级正文需要一条新的用户可见字符串，建议
 * `update_untrusted_body` = 「发现新版本 %1$s，本次更新信息未通过校验，请前往 GitHub 发布页手动下载。」
 * （标题沿用现成的 `update_dialog_title`，按钮沿用 `action_ok`；未授权改 strings.xml，故只留建议。）
 */
enum class UpdateUntrustedReason {
    /** 清单给出的下载 URL 有 host 不在 [UpdateUrlPolicy.TRUSTED_DOWNLOAD_HOSTS] 内。 */
    OffWhitelistHost,

    /** 清单 `versionName` 高于 `fetchLatestRelease()` 的 tag（或压根拿不到可比对的 tag）。 */
    VersionNotCorroborated,
}

sealed interface UpdateResult {
    data class UpToDate(val versionName: String) : UpdateResult

    /**
     * @param untrusted null ⇒ 链接可信、可下载；非 null ⇒ 已降级（`info.links` 为空，只出文本）。
     */
    data class Available(
        val info: RemoteUpdateInfo,
        val source: String,
        val untrusted: UpdateUntrustedReason? = null,
    ) : UpdateResult

    /**
     * T3-b：通道类失败（断网 / 超时 / 非 2xx / 响应体解析不出）。
     * 与 [NoSource] 分开是为了**说真话**：这种情况该让用户去查网络，而不是含糊成「没有更新源」。
     */
    data class NetworkFailure(val cause: Throwable?) : UpdateResult

    /**
     * T3-b：清单**验签失败**。这是攻击信号 ⇒ 上层绝不降级，正文也必须区别于普通失败
     * （骗用户「检查网络」会把注意力从真正的安全问题上调开）。
     */
    data object SignatureFailure : UpdateResult

    /** 不明原因的失败（发布页是草稿 / 缺 tag / 非网络非验签的异常）。 */
    data object NoSource : UpdateResult
}

class UpdateChecker(
    http: OkHttpClient,
    json: Json,
    private val currentVersionName: String,
    private val currentVersionCode: Int,
    // 🔴 同 UpdateApi：公钥可注入，单测用现生成的测试密钥对走通「镜像成功」分支
    //    （否则镜像必然验签失败，F5 两条闸根本到不了）。生产调用方不传 ⇒ 内置公钥。
    pubKeys: Map<String, String> = ArcoConstants.UPDATE_PUBKEYS,
) {
    private val api = UpdateApi(http, json, pubKeys)

    suspend fun check(): UpdateResult {
        return try {
            checkInternal()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            classifyFailure(error)
        }
    }

    /**
     * 异常 → 失败原因（T3-b「说真话」的判据）。
     *
     * 🔴 顺序不能反：[ManifestSignatureException] 本身**就是** IOException 的子类，
     *    先判 IO 会把验签失败误报成「网络不通」，上层据此降级就等于绕过验签。
     *    UpdateApi 把 JSON 解析失败也包装成 IOException ⇒ 归网络类（响应本身没读对，重试是对的）。
     */
    private fun classifyFailure(error: Throwable): UpdateResult = when {
        error is ManifestSignatureException -> UpdateResult.SignatureFailure
        error is IOException || error is TimeoutException -> UpdateResult.NetworkFailure(error)
        else -> UpdateResult.NoSource
    }

    private suspend fun checkInternal(): UpdateResult {
        val mirrorResult = runCatching { api.fetchVerifiedManifests() }
        if (mirrorResult.isSuccess) {
            val winner = pickVerified(mirrorResult.getOrThrow())
            return evaluateMirrorResult(winner.info, winner.source)
        }

        // 🔴 验签失败 ⇒ **禁止降级**到未签名的 GitHub Releases 路径。
        //    理由是攻击面：清单验签唯一的用途就是防假清单；若「打挂四个镜像即可退回未签名路径」，
        //    那验签等于没做。反之，镜像纯网络故障（非验签类）仍允许回落，避免更新提示长期不可用。
        if (mirrorResult.exceptionOrNull() is ManifestSignatureException) {
            return UpdateResult.SignatureFailure
        }

        return try {
            val release = api.fetchLatestRelease()
            evaluateReleaseResult(release)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            classifyFailure(error)
        }
    }

    /**
     * 当前平台名；**未安装平台环境时返回 null**（纯 JVM 单测不装 `ArcoRuntime`）。
     * 🔴 调用方必须把 null 当「不知道平台 ⇒ 不过滤」处理，否则会在单测里 fail-fast。
     */
    private fun currentPlatformOrNull(): String? =
        runCatching { com.gimw.arco.platform.ArcoRuntime.platform.platformName }.getOrNull()

    /**
     * 竞速择优（T36 §5.3）：并行竞速可能同时拿回「新鲜」与「缓存陈旧」的多份已验签清单。
     * 权威序三层：
     * ① `publishedAt` 新者优先（**权威时间戳**——运维回滚=新时间戳+旧版本号，也能正确表达；
     *    若按 versionCode 择优会把回滚误判成陈旧镜像）；
     * ② 缺 `publishedAt` 的旧清单退回 `versionCode` 大者优先（缓存错配时新鲜的赢，1.0.5 实测主坑）；
     * ③ 同分保持镜像候选顺序（stable sort ⇒ jsDelivr 在前，与旧「顺序首个成功」行为一致）。
     * 🔴 设计说明：曾按调研报告 §5.3 设「seenMax 水位纠偏」，推演证明是**不可达死代码**——
     *    满足「≥ 水位且 publishedAt 不早于胜者」的候选在 (publishedAt, versionCode) 字典序下
     *    必然排在胜者之前（排序早已选中它）；水位唯一可能独立生效的路径是「复活时间戳已判旧的
     *    高版本清单」，那恰好破坏运维回滚。故砍掉：择优只信时间戳与版本号，
     *    全镜像同陈旧的极端态由既有 F5 闸二（release tag 佐证）兜底。
     */
    private fun pickVerified(candidates: List<VerifiedManifest>): VerifiedManifest =
        candidates.sortedWith(
            compareByDescending<VerifiedManifest> { it.info.publishedAt.orEmpty() }
                .thenByDescending { it.info.versionCode },
        ).first()

    private suspend fun evaluateMirrorResult(info: RemoteUpdateInfo, source: String): UpdateResult {
        val scoped = platformScoped(info)
        if (!isClaimingUpdate(scoped)) return UpdateResult.UpToDate(currentVersionName)
        // 🔴 F5 闸二（版本交叉约束，`ARCO-发版与分发标准流程.md` §5.5）：清单**只有**在声称有新版本时
        //    才需要拿 GitHub Release tag 佐证（常态「已是最新」不多打一次 API）。
        //    releases API 取不到（断网 / 404）⇒ 是「无从比对」而不是「比对不过」：清单已经过验签，
        //    不因 api.github.com 不可达（国内网络常见）就把可用更新判死；
        //    但 200 却拿不到可比对的 tag（草稿 / 缺 tag）⇒ 没有发布佐证，按不一致处理。
        val release = fetchReleaseOrNull()
        return buildAvailable(scoped, source, versionCrossCheck(scoped, release))
    }

    /**
     * 本平台的链接筛选（原 P2-8 修正的规则）：`update.json` 的 links 带 platform，
     * 原样透出会让桌面端看到「安卓版下载」这类本平台用不了的条目。
     * 规则：**本平台有专属链接 ⇒ 只出这些**；否则（含取不到平台名）⇒ 全部透出（绝不让人无路可走）。
     */
    private fun platformScoped(info: RemoteUpdateInfo): RemoteUpdateInfo {
        val platform = currentPlatformOrNull() ?: return info
        val mine = info.links.filter { it.platform == platform }
        return if (mine.isNotEmpty()) info.copy(links = mine) else info
    }

    /** 清单是否声称比本机新：`versionName` 优先，缺名时退回 `versionCode`（与旧实现同一规则）。 */
    private fun isClaimingUpdate(info: RemoteUpdateInfo): Boolean =
        if (info.versionName.isNotEmpty()) {
            isNewerVersion(info.versionName, currentVersionName)
        } else {
            info.versionCode > currentVersionCode
        }

    private suspend fun fetchReleaseOrNull(): GitHubRelease? =
        try {
            api.fetchLatestRelease()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            null
        }

    /** F5 闸二的判据：清单 `versionName` **不得高于** release tag；老清单（只有 versionCode）退一步要求 tag 确实比本机新。 */
    private fun versionCrossCheck(info: RemoteUpdateInfo, release: GitHubRelease?): UpdateUntrustedReason? {
        if (release == null) return null
        // 🔴 括号是必需的：`?:` 原本只绑到 `else` 分支的 parseVersion 上，草稿分支会让 tag 留在可空类型。
        val tag = (if (release.draft) null else parseVersion(release.tagName))
            ?: return UpdateUntrustedReason.VersionNotCorroborated
        val claimed = parseVersion(info.versionName)
        return when {
            claimed != null -> if (claimed > tag) UpdateUntrustedReason.VersionNotCorroborated else null
            isNewerVersion(release.tagName, currentVersionName) -> null
            else -> UpdateUntrustedReason.VersionNotCorroborated
        }
    }

    /**
     * 🔴 **所有 `Available` 结果的唯一出口 —— F5 两条闸都收在这里**：
     *    UI 的可点链接只可能来自 [UpdateResult.Available.info] 的 `links`（`downloadUrlFor` → `PlatformEnv.openUrl`），
     *    而该字段只能由本函数产出 ⇒ 白名单外的 URL 到不了下载动作，「版本没佐证」与「可下载地址」也在类型上互斥
     *    （不可信 ⇒ `links` 必为空 + `untrusted` 非 null）。
     *
     * host 闸的口径：**逐条剔除**白名单外的链接（绝不外发下载），只在「本平台一条可信链接都不剩」时
     * 整体降级为纯文本；若清单同时给了白名单内的一条，用户仍能正常更新，且点的必然是可信 host。
     */
    private fun buildAvailable(
        info: RemoteUpdateInfo,
        source: String,
        untrusted: UpdateUntrustedReason?,
    ): UpdateResult {
        val trusted = UpdateUrlPolicy.keepTrusted(info.links)
        val reason = untrusted
            ?: UpdateUntrustedReason.OffWhitelistHost.takeIf { trusted.isEmpty() && info.links.isNotEmpty() }
        return UpdateResult.Available(info.copy(links = if (reason == null) trusted else emptyList()), source, reason)
    }

    private fun evaluateReleaseResult(release: GitHubRelease): UpdateResult {
        if (release.draft) return UpdateResult.NoSource
        val tag = release.tagName.takeIf { it.isNotEmpty() } ?: return UpdateResult.NoSource
        if (!isNewerVersion(tag, currentVersionName)) {
            return UpdateResult.UpToDate(currentVersionName)
        }
        // 🔴 F5 闸一在这条兜底路径上同样适用：API 返回的 html_url 也要过白名单，
        //    不可信/缺失就退回**代码里写死的**本站发布页（绝不让外部响应替我们决定下载入口）。
        val htmlUrl = release.htmlUrl?.takeIf { UpdateUrlPolicy.isTrustedDownloadUrl(it) }
            ?: UpdateMirror.RELEASES_URL
        // 🔴 P2-8 修正：原实现**同时**给出 android + windows 两条链接，且 URL 都指向同一个
        //    GitHub release 页 ⇒ 桌面端会看到「Windows 版」点进去却只放着 APK（误导）。
        //    改为**只出本平台**的一条链接；取不到平台名（纯 JVM 单测未装 ArcoRuntime）时
        //    保持原两条，避免在单测里 fail-fast。将来把绿色 ZIP 挂到同一 release 资产后，
        //    桌面端点它即达对应产物（发布流程见 W9 探针 §7）。
        val platform = currentPlatformOrNull()
        val links = if (platform != null) {
            listOf(
                UpdateLink(
                    platform = platform,
                    label = if (platform == "windows") "Windows 版" else "安卓版",
                    url = htmlUrl,
                ),
            )
        } else {
            listOf(
                UpdateLink(platform = "android", label = "安卓版", url = htmlUrl),
                UpdateLink(platform = "windows", label = "Windows 版", url = htmlUrl),
            )
        }
        val info = RemoteUpdateInfo(
            versionName = tag,
            versionCode = 0,
            body = release.body,
            links = links,
        )
        // 这条路径的 versionName **就是** tag 本身 ⇒ 交叉约束天然成立，只走 host 闸。
        return buildAvailable(info, "api:releases/latest", null)
    }
}

/**
 * 自动检查失败后的「回前台补查」节流（T36 §5.6）。
 *
 * 背景：自动检查 = VM init 冷启动单次，失败静默无重试（用户问题①：检查未完成就退出 ⇒ 本次作废）。
 * 竞速收紧预算（≈20s）已大幅缩小暴露窗口，本策略再加一层「回前台且距失败 ≥60s 才补、
 * 同进程 ≤3 次」的兜底；不落盘（跨进程下次冷启动本来就会重新检查）。
 *
 * 🔴 只补「网络类 / 无源」失败：验签失败是攻击信号，静默重试会把注意力从安全问题上调开。
 */
object UpdateCheckPolicy {
    const val AUTO_RETRY_MIN_INTERVAL_MS: Long = 60_000L
    const val AUTO_RETRY_MAX_PER_PROCESS: Int = 3

    fun shouldAutoRetry(lastAutoFailAtMs: Long, nowMs: Long, retryCount: Int): Boolean =
        lastAutoFailAtMs > 0L &&
            retryCount < AUTO_RETRY_MAX_PER_PROCESS &&
            (nowMs - lastAutoFailAtMs) >= AUTO_RETRY_MIN_INTERVAL_MS
}
