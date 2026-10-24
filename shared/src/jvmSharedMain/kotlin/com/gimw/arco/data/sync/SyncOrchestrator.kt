package com.gimw.arco.data.sync

import com.gimw.arco.data.auth.AuthManager
import com.gimw.arco.data.auth.StoredCredential
import com.gimw.arco.data.auth.UgcCredentialUnavailableException
import com.gimw.arco.data.cloud.CloudAccess
import com.gimw.arco.data.cloud.CloudBaseGateway
import com.gimw.arco.data.cloud.CloudDataMapper
import com.gimw.arco.data.cloud.CloudGateway
import com.gimw.arco.data.cloud.CloudResultStore
import com.gimw.arco.data.cloud.CloudSnapshot
import com.gimw.arco.data.cloud.LADDER_VISIBLE_LISTED
import com.gimw.arco.data.cloud.LADDER_VISIBLE_UNLISTED
import com.gimw.arco.data.gateway.CreatorHomeInfo
import com.gimw.arco.data.gateway.GatewayClient
import com.gimw.arco.data.gateway.LevelFullInfoClient
import com.gimw.arco.data.gateway.OwnRecordsClient
import com.gimw.arco.data.gateway.ProtoCodec
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.PlayProbeEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.local.entity.SyncLogEntity
import com.gimw.arco.data.local.entity.SyncStateEntity
import com.gimw.arco.data.local.entity.TierScoreEntity
import com.gimw.arco.data.season.ManualSeasonSeed
import com.gimw.arco.data.season.OkHttpAnnouncementHttp
import com.gimw.arco.data.season.SeasonCapture
import com.gimw.arco.data.season.SeasonCaptureResult
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.LevelFieldMapping
import com.gimw.arco.domain.model.LEVEL_FIELD_MAPPINGS
import com.gimw.arco.domain.model.mapResult
import com.gimw.arco.domain.model.matchSemanticValue
import com.gimw.arco.domain.rank.MatchInput
import com.gimw.arco.domain.rank.SeasonInput
import com.gimw.arco.domain.rank.simulate
import com.gimw.arco.domain.sync.ProbeSnapshot
import com.gimw.arco.domain.sync.decideFullSync
import com.gimw.arco.domain.sync.restoreSinceOf
import com.gimw.arco.domain.sync.shouldRestoreFromCloud
import com.gimw.arco.domain.time.dayBoundsEpoch
import com.gimw.arco.platform.ArcoLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException
import java.time.LocalDate
import kotlin.random.Random

class SyncOrchestrator internal constructor(
    private val auth: AuthManager,
    private val records: OwnRecordsClient,
    private val fullInfoClient: LevelFullInfoClient,
    private val local: LocalRepository,
    private val cloud: CloudGateway,
    private val cloudResults: CloudResultStore,
    private val settings: SettingsPreferences,
) {
    companion object {
        private const val TAG = "ArcoSync"

        // 云下行增量水位重叠窗口:1 天(秒)。
        private const val CLOUD_RESTORE_OVERLAP_SEC = 86_400L

        /**
         * 🔴 伴生**成员**（非扩展）+ `Any?` 参数：`:app` 调用点（AppGate / PeerRepository /
         * KeepAliveWorker）跨模块只传 Context，签名向后兼容零改动。真实类型校验、单例持有与
         * 组件装配（依赖各平台的 Context 工厂）一律下沉到 androidMain actual，照 `ArcoDatabase.getInstance` 范式。
         */
        fun get(context: Any? = null): SyncOrchestrator = createSyncOrchestrator(context)
    }

    private val runMutex = Mutex()

    /**
     * 云通道判据（T17 阶段 3 换库）：Edge Function 可达 ∧ JWT 获取成功。
     *
     * 🔴 判定与票面都缓存在 [CloudAccess]（正例到票面到期、负例 60s 冷却），重复调用**不发请求**；
     * 「我的」页的云入口只读这个判定，不参与同步决策链路。
     */
    suspend fun cloudChannelAvailable(): Boolean = CloudAccess.Shared.probe(activeGameUid())

    private suspend fun activeGameUid(): String? {
        val accountKey = auth.activeAccountKey() ?: return null
        return auth.loadCredential(accountKey)?.gameUid
    }

    /**
     * E6 creator/home_info 的对外通道（peer 资料补源用）。
     *
     * 🔴 借同步链路**同一个** [OwnRecordsClient]：token 缓存与官方节流预算只此一份，
     *    另起一个客户端等于多开一套鉴权与限速账户。失败原样上抛，由调用方按 best-effort 处理。
     */
    suspend fun fetchHomeInfo(gameUid: Long): CreatorHomeInfo = records.creatorHomeInfo(gameUid)

    /**
     * @param force 米哈游层：跳过「已是最新」探测，强制全量（下拉刷新 / 手动同步）。
     *
     * 🔴 spec §1 重构后**云端层不再有独立放行位**（旧 `forceCloud` 形参已随「立即同步」按钮下架删除）：
     * 上行走 10min 合并窗口 +「云端备份」总闸，下行走 12h 节流（[shouldRestoreFromCloud]），
     * 二者都不由本方法的调用方决定。
     */
    suspend fun sync(
        force: Boolean,
        onCloudRestore: ((restored: Int, total: Int) -> Unit)? = null,
    ): SyncOutcome = withContext(Dispatchers.IO) {
        // 🔴 2026-10-17 P0（用户实测「立即同步出加载但像没同步」）：本类全部网络是 OkHttp execute()
        // 阻塞式、且此前零调度器切换 ⇒ 整段同步（本机 ~8s，弱网可到几十秒）跑在调用方协程上，
        // 而 AppGate.launchSync / SyncTicker / 下拉刷新全在 viewModelScope = **主线程** ⇒
        // 同步期间整个 UI 冻结（转圈僵死、窗口无响应），观感就是「没同步、无报错」。Android 端同样中招。
        // 修在源头：入口统一切 IO，所有调用方（UI 层 / ticker / 诊断探针）一并受益。
        if (!runMutex.tryLock()) return@withContext SyncOutcome.Throttled
        try {
            syncInternal(force, onCloudRestore)
        } finally {
            runMutex.unlock()
        }
    }

    /**
     * 手动刷新入口（T14）：强制全量本地同步 + **立即冲刷**刚排进 10min 合并窗口的云端上行。
     *
     * 🔴 背景（实测静默事故）：[UploadMerger.schedule] 是 debounce——每次 schedule 都重新计时，
     *    持续刷新 ⇒ 窗口永不关闸 ⇒ 「下拉刷新了但云端一直没传」；且 [UploadMerger.flushNow]
     *    此前在生产代码零调用方。本方法把「用户显式动作」与「事件驱动」分流：
     *    事件驱动路径**保留** debounce 合并不变（防请求风暴），只有手动路径走这里立即上行。
     * 🔴 接线位置在 AppGate（不归本改动）：主代理把 `launchSync(force = true)` 的手动路径换成调本方法。
     */
    suspend fun syncNow(
        onCloudRestore: ((restored: Int, total: Int) -> Unit)? = null,
    ): SyncOutcome {
        val outcome = sync(force = true, onCloudRestore)
        // 本轮 runOnce 若开了备份，上行闭包刚被排进窗口 ⇒ 立即执行（无 pending 则空操作）。
        // 放在 sync 返回之后 ⇒ 失败回执（CloudResultStore）在本方法返回前就已落盘，UI 刷新即可见。
        UploadMerger.flushNow()
        return outcome
    }

    /**
     * 清掉「上一次上行失败」的留痕 —— 前提是**云通道此刻确实是通的**。
     *
     * 🔴 2026-10-22（T22）新增调用点：[syncInternal] 的 `UpToDate` 提前返回分支。
     *    原实现只在 [runOnce] 的上行闭包里清，而那条路径要被 `force=true` 才走得到；
     *    切号（`force=false` + 探测判无变化 ⇒ `UpToDate`）**永远走不到**，
     *    于是失败记录钉死在 UI 上，用户看到的就是「切账号这行字就会出现」。
     * 🔴 **必须先证明通道可用**：[cloudChannelAvailable] 复用切号时那次探测，
     *    JWT 命中缓存时零请求；探测不过 ⇒ 直接保留（真故障不许被抹成正常）。
     * 🔴 `skipped_never` / `skipped_not_due` 是「按设置没走云端」，不是失败，保持原样。
     */
    private suspend fun clearStaleCloudFailureIfChannelOk(gameUid: String) {
        if (!settings.cloudBackupEnabled(gameUid).first()) return
        val snapshot = cloudResults.snapshot(gameUid) ?: return
        val isStaleFailure = !snapshot.ok &&
            snapshot.message != CloudResultStore.MSG_SKIPPED_NEVER &&
            snapshot.message != CloudResultStore.MSG_SKIPPED_NOT_DUE
        if (!isStaleFailure) return
        if (!cloudChannelAvailable()) {
            ArcoLog.i(TAG, "陈旧云失败保留：通道探测未通过")
            return
        }
        cloudResults.record(gameUid, ok = true, snapshot.uploadedMatches, message = null)
        ArcoLog.i(TAG, "陈旧云失败已清除：通道可用")
    }

    private suspend fun syncInternal(
        force: Boolean,
        onCloudRestore: ((restored: Int, total: Int) -> Unit)? = null,
    ): SyncOutcome {
        val levelId = ArcoConstants.LEVEL_ID
        val mapping = LEVEL_FIELD_MAPPINGS[levelId]
            ?: return SyncOutcome.DataFormatFailure("No mapping for level $levelId")
        val startedMs = System.currentTimeMillis()
        val nowSec = startedMs / 1000

        val accountKey = auth.activeAccountKey() ?: return SyncOutcome.ReloginRequired
        val credential = auth.loadCredential(accountKey)
        val gameUid = credential?.gameUid
        if (gameUid.isNullOrBlank()) return SyncOutcome.ReloginRequired

        // F1 串号自愈：本账号若整体是另一登录账号的副本（同 playAt+rawKv、写入更晚），
        // 清掉重拉。清理后本轮强制走全量，立刻用正确凭据补回真数据。
        var forceNow = force
        if (repairReplicaMatches(gameUid)) forceNow = true
        // 🔴 2026-10-19：本机一局都没有 ⇒ 强制走全量，别被「无变化就跳过」的探测路径挡掉。
        //    语义 = 重装 / 换机 / 本地数据被清理；此时用户最需要的就是把历史拉回来，
        //    而探测只会看到「官方没有新对局」⇒ 跳过 ⇒ 页面一直空白（实测事故）。
        if (!forceNow && local.countMatches(gameUid) == 0) {
            ArcoLog.i(TAG, "本机无战绩 ⇒ 强制全量同步（绕过探测/冷却）")
            forceNow = true
        }

        if (!forceNow) {
            // ── 两段式同步 P1：廉价探测 + 纯决策（数据文档 §10.2 / §10.5.2）──
            // 成本如实记：探测需 ugc_token；token 过期时由 GatewayClient 自愈（作废+重发，
            // +2 请求、实测 ~0.4s）。判「无变化」跳过全量，省下的是 S1–S7（约 6–8 个请求，含上云写）。
            // 🔴 不是「只发 1 个请求」：token 过期与全量兜底都可能放大请求数。
            val syncState = local.getSyncState(gameUid)
            val cachedProbe = local.getPlayProbe(gameUid)

            // 「今天」复用既有时间设施：Asia/Shanghai 当前自然日 [00:00:00, 23:59:59] epoch 秒。
            val (dayStartSec, dayEndSec) = dayBoundsEpoch(LocalDate.now(ArcoConstants.ZONE), 0)
            val covered = local.seasonCoversToday(dayStartSec, dayEndSec)

            val current: ProbeSnapshot =
                if (cachedProbe != null &&
                    startedMs - cachedProbe.probedAtMs < ArcoConstants.PROBE_MIN_INTERVAL_MS
                ) {
                    // 90s 内不重复发探测请求（防前后台切来切去）；
                    // SEASON_GAP / FORCED_12H 等强制条件仍会被本地判据抓到。
                    cachedProbe.toSnapshot()
                } else {
                    val probeEntry = try {
                        records.playTime(listOf(levelId.toLong()))
                            .find { it.levelId.toString() == levelId }
                    } catch (e: GatewayClient.GatewayException) {
                        // 探测失败走 UI 既有失败态；token 失效已由 GatewayClient 自愈，本层不重复处理。
                        return SyncOutcome.RetryableFailure(
                            e.message ?: "probe gateway failure", null,
                        )
                    } catch (e: IOException) {
                        return SyncOutcome.RetryableFailure(
                            e.message ?: "probe network failure", null,
                        )
                    }
                    local.upsertPlayProbe(
                        PlayProbeEntity(
                            gameUid = gameUid,
                            lastPlayAtSec = probeEntry?.lastPlayAtUnixSec,
                            totalPlaySeconds = probeEntry?.totalPlaySeconds,
                            probedAtMs = startedMs,
                        )
                    )
                    ProbeSnapshot(
                        probeEntry?.lastPlayAtUnixSec,
                        probeEntry?.totalPlaySeconds,
                        startedMs,
                    )
                }

            val decision = decideFullSync(
                current,
                cachedProbe?.toSnapshot(),
                syncState?.lastSuccessAt,
                startedMs,
                covered,
                ArcoConstants.SYNC_MIN_INTERVAL_MS,
            )
            if (!decision.runFull) {
                // 🔴 2026-10-22（T22，用户实测「切账号这行字就会出现」）：本路径**提前 return**，
                //    到不了 [runOnce] 里「清陈旧失败」的那段代码 —— 于是一次瞬时上行失败会被
                //    **永久**钉在 UI 上：切号只负责 reveal 它，手动强制刷新（force=true 才会进
                //    runOnce + flushNow）才清得掉。这正是用户说的「刷新后才会正常」的机械解释。
                //    修法：无变化也照样清，但**先证明云通道是通的**再清 —— [cloudChannelAvailable]
                //    复用切号时那次探测（JWT 命中缓存时零请求）；证不明就不清，
                //    绝不把真故障抹成正常。
                clearStaleCloudFailureIfChannelOk(gameUid)
                return SyncOutcome.UpToDate
            }
            ArcoLog.i(TAG, "probe requests full sync: ${decision.reason}")
        }

        var l1Attempt = 0
        var l2RetryUsed = false
        while (l1Attempt <= 2) {
            try {
                return runOnce(gameUid, levelId, mapping, startedMs, nowSec, onCloudRestore)
            } catch (e: GatewayClient.GatewayException) {
                val msg = e.message ?: ""
                // 🔴 必须匹配完整信号名：前缀匹配会误伤含 UGC_ERROR_ 的用户自撰关卡名（GIMW 实测坑）。
                if (msg.contains("UGC_ERROR_UGC_TOKEN_INVALID")) {
                    if (l2RetryUsed) {
                        return recordAuthFailure(gameUid, levelId, mapping, startedMs, nowSec,
                            "UGC token still invalid after one renewal")
                    }
                    l2RetryUsed = true
                    auth.invalidateUgcToken()
                    val freshToken = auth.ensureFreshToken()
                    if (freshToken == null) {
                        return recordAuthFailure(gameUid, levelId, mapping, startedMs, nowSec,
                            "Token renewal failed after invalidation")
                    }
                    continue
                }
                if (l1Attempt < 2) {
                    l1Attempt++
                    delay(1000L * l1Attempt * l1Attempt + Random.nextLong(500))
                    continue
                }
                return handleFailure(gameUid, levelId, mapping, startedMs, nowSec, e.message, null)
            } catch (e: IOException) {
                if (l1Attempt < 2) {
                    l1Attempt++
                    delay(1000L * l1Attempt * l1Attempt + Random.nextLong(500))
                    continue
                }
                return handleFailure(gameUid, levelId, mapping, startedMs, nowSec, e.message, null)
            } catch (e: IllegalStateException) {
                return handleFailure(gameUid, levelId, mapping, startedMs, nowSec, e.message, null, isDataFormat = true)
            } catch (e: IllegalArgumentException) {
                return handleFailure(gameUid, levelId, mapping, startedMs, nowSec, e.message, null, isDataFormat = true)
            } catch (e: ProtoCodec.MalformedProtoException) {
                return handleFailure(gameUid, levelId, mapping, startedMs, nowSec, e.message, null, isDataFormat = true)
            } catch (e: JSONException) {
                return handleFailure(gameUid, levelId, mapping, startedMs, nowSec, e.message, null, isDataFormat = true)
            } catch (e: Exception) {
                if (l1Attempt < 2) {
                    l1Attempt++
                    delay(1000L * l1Attempt * l1Attempt + Random.nextLong(500))
                    continue
                }
                return handleFailure(gameUid, levelId, mapping, startedMs, nowSec, e.message, null)
            }
        }
        return SyncOutcome.RetryableFailure("Max retries exceeded", null)
    }

    private fun PlayProbeEntity.toSnapshot(): ProbeSnapshot =
        ProbeSnapshot(lastPlayAtSec, totalPlaySeconds, probedAtMs)

    /**
     * F1 串号副本自愈（检测 + 清理同判据收敛，幂等可重入）：
     * 本账号逐局行**全部**按 (playAt, rawKv) 命中另一「本机有凭据账号」的行集，
     * 且本账号最早 syncedAt 更晚 ⇒ 判定为串号写入的副本，整账号清除，等待重拉。
     * 混有真数据（存在不冲突自有行）时**不修**——宁可留待人工，绝不误删真局。
     */
    private suspend fun repairReplicaMatches(gameUid: String): Boolean {
        val selfRows = local.listMatchesForGame(gameUid)
        if (selfRows.isEmpty()) return false
        for (other in otherLoggedInUids(gameUid)) {
            val otherRows = local.listMatchesForGame(other)
            if (ReplicaMatchRepairPolicy.isReplicaCopy(selfRows, otherRows)) {
                val deleted = local.deleteMatches(gameUid)
                ArcoLog.w(
                    TAG,
                    "串号副本自愈：当前账号 $deleted 行全部命中另一登录账号指纹且写入更晚 ⇒ 已清除，本轮强制重拉",
                )
                return true
            }
        }
        return false
    }

    /** 除 [exclude] 外、本机有凭据的账号 gameUid；peer（从未在本机登录）一律排除，防误删真实同玩数据。 */
    private suspend fun otherLoggedInUids(exclude: String): List<String> =
        auth.savedAccountKeys()
            .mapNotNull { auth.loadCredential(it)?.gameUid }
            .filter { it != exclude }
            .distinct()

    /** 当前活跃凭据对应的 gameUid；无凭据 / 解密失败返回 null。串号护栏专用。 */
    private suspend fun activeGameUidOrNull(): String? =
        auth.activeAccountKey()?.let { auth.loadCredential(it)?.gameUid }

    private suspend fun runOnce(
        gameUid: String,
        levelId: String,
        mapping: LevelFieldMapping,
        startedMs: Long,
        nowSec: Long,
        onCloudRestore: ((restored: Int, total: Int) -> Unit)? = null,
    ): SyncOutcome {
        // 幻演赛季人工补录（§5.3.1/§6.3）：runOnce 开头、S6 之前。廉价主键查询，幂等；
        // S6 抓当前赛季、seed 补前赛季，随后 recompute 两赛季都在。best-effort：异常只 ArcoLog.w。
        try {
            ManualSeasonSeed.ensureHuanYan(local)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ArcoLog.w(TAG, "Manual season seed failed", e)
        }

        // 🔴 F1 护栏：拉取凭据与落库 uid 必须同源。凭据经 ugcCallCredential 一次取齐
        // （token + uid + region 同一份 currentRecord），身份与本轮落库 uid 不符 ⇒ 拒写整轮。
        val callCredential = try {
            auth.ugcCallCredential()
        } catch (e: UgcCredentialUnavailableException) {
            null
        }
        if (callCredential == null) {
            val accountKey = auth.activeAccountKey()
            if (accountKey == null) return SyncOutcome.ReloginRequired
            val cred = auth.loadCredential(accountKey)
            // 🔴 2026-10-19 修：判活口径必须与鉴权层一致 —— `stokenCookie ?: cookieString`。
            //    此前只认 `cookieString`，而扫码登录的账号**只有 stokenCookie、没有完整 cookie 串**
            //    （`AuthManager.login` 的 cookieString 参数可空，注释明写 stokenCookie 才是换取链路唯一可用凭据）
            //    ⇒ 这种账号只要**换票失败一次（含纯 DNS/断网）**就会被打成 ReloginRequired，
            //      App 直接落到扫码墙，而凭据其实完好。这正是「莫名要重新扫码」的真因。
            val usable = !(cred?.stokenCookie.isNullOrBlank() && cred?.cookieString.isNullOrBlank())
            if (!usable || cred?.gameUid.isNullOrBlank()) {
                return SyncOutcome.ReloginRequired
            }
            throw IOException("Token refresh failed")
        }
        if (callCredential.uid != gameUid) {
            ArcoLog.e(
                TAG,
                "串号护栏拦截：凭据 uid=${StoredCredential.maskUid(callCredential.uid)} " +
                    "落库 uid=${StoredCredential.maskUid(gameUid)} 不一致，本轮拒写",
            )
            return SyncOutcome.RetryableFailure("credential identity mismatch; write refused", null)
        }

        val playTimeEntries = records.playTime(listOf(levelId.toLong()))
        val entry = playTimeEntries.find { it.levelId.toString() == levelId }

        val favorites = records.collectionTinyInfo()
        val isFavorited = favorites.any { it.levelId.toString() == levelId }

        if (isFavorited) {
            // S2b：本期 officialTotalMatches 字段号未实测 ⇒ 保持 null、禁止猜字段。
            // 调用仅为验证收藏明细链路；🔴 网关失败不许内部吞——异常上抛后按 L1/L2 分级。
            records.collectionList()
        }

        // 🔴🔴 云端恢复水位必须在**抓取/落库之前**取（2026-10-18 修复，规格 §5.6）。
        //
        // 踩过的坑：原先这个水位是在 restoreFromCloud() 内部现算的，而本方法里
        // 「抓逐局(↓) → 落库(↓)」排在「云端恢复(↓↓)」**之前**，于是刚抓到的 300 局已经把
        // `local.maxPlayAt` 顶到了最新 ⇒ 水位永远非空 ⇒ restoreFromCloud 注释里那句
        // 「本机无数据（换机/新账号）⇒ since=null 走全量」**永远不成立**。
        //
        // 后果是重装/换机后只补回最近 1 天的云端行，云端更早的历史再也回不来，
        // 而分数是本地 matches 的派生值 ⇒ 重装一次分数就掉一次（实测 7740 → 5740）。
        // 规格 §5.6 R3/R4 要求「查该 gameUid 的 arco_matches → 只追加不覆盖」，
        // 正文更明写「换机后自动下行**全量**游玩历史到本地」⇒ 必须让全量分支真正可达。
        //
        // 注意：这里只是**快照**，不改日常增量语义——本机已有数据时依旧走
        // 「最新对局 − 1 天重叠」（用户 2026-10-17 裁决保持不变），只有「本机当时为空」才走全量。
        val restoreWatermarkBeforeFetch = local.maxPlayAt(gameUid)

        // 🔴🔴 2026-10-19 串号护栏（补强）——**这是云端数据污染的真因**。
        //    上面那次 `callCredential.uid != gameUid` 校验发生在 `playTime` / `collectionTinyInfo` /
        //    `collectionList` 这些网络调用**之前**；若期间用户切了账号，`records.gameRecords()` 会改用
        //    **新账号的凭据**取数据，而落库仍按旧的 `gameUid` 打标签 ⇒
        //    **一个账号的战绩被记到另一个账号名下**（实测把 A 的 300 局写进了 B）。
        //    ⇒ 抓取前必须再校验一次身份。
        if (activeGameUidOrNull() != gameUid) {
            ArcoLog.e(TAG, "串号护栏（抓取前）拦截：活跃账号已切换，本轮放弃，不抓不写")
            return SyncOutcome.RetryableFailure("account switched before fetch; aborted", null)
        }

        val gameRecordPage = records.gameRecords(levelId)
        val gameRecords = gameRecordPage.records

        // full/info（§5.1）：best-effort。client 自身失败已返 null，这里再兜底防意外抛出。
        val fullInfo = try {
            fullInfoClient.fetch(gameUid)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ArcoLog.w(TAG, "level full/info threw", e)
            null
        }

        var profile: ProfileEntity? = null
        try {
            val homeInfo = records.creatorHomeInfo(gameUid.toLong())
            profile = ProfileEntity(
                gameUid = gameUid,
                nickname = homeInfo.nickname,
                avatarType = homeInfo.avatarType,
                avatarFullKey = homeInfo.avatarFullKey,
                avatarThumbKey = homeInfo.avatarThumbKey,
                fetchedAt = startedMs,
            )
            local.upsertProfile(profile)
        } catch (e: Exception) {
            ArcoLog.w(TAG, "creatorHomeInfo failed", e)
        }

        // 注意：公开资料上报在下方 `cloudBackupEnabled` 与 `profile` 都就绪后执行
        //（与天梯分数上报并列，同属「社交发布」，共用同一个总闸）。

        val before = local.countMatches(gameUid)
        val entities = gameRecords.mapNotNull { r ->
            val playAt = r.playAtUnixSec ?: return@mapNotNull null
            MatchEntity(
                gameUid = gameUid,
                playAt = playAt,
                kill = matchSemanticValue(r.kv.map { it.key to it.value }, mapping.killKeys),
                death = matchSemanticValue(r.kv.map { it.key to it.value }, mapping.deathKeys),
                assist = matchSemanticValue(r.kv.map { it.key to it.value }, mapping.assistKeys),
                result = mapResult(r.resultRaw, mapping),
                resultRaw = r.resultRaw,
                rawKv = r.rawKvJson.ifEmpty { "[]" },
                schemaVersion = mapping.schemaVersion,
                syncedAt = startedMs,
                cloudSynced = false,
            )
        }
        // 🔴 串号护栏（落库前）：抓取本身可能耗时数秒，期间仍可能切号 ⇒ 写本地前再校验一次。
        //    不一致就把这批数据**整批丢弃**（宁可这轮不同步，也不能把别人的战绩写进我的库）。
        if (activeGameUidOrNull() != gameUid) {
            ArcoLog.e(TAG, "串号护栏（落库前）拦截：抓取期间账号已切换，丢弃 ${entities.size} 条")
            return SyncOutcome.RetryableFailure("account switched during fetch; data discarded", null)
        }
        // IGNORE 冲突行返回 rowId=-1；增量用 count 前后差值（inserted），上行改由 cloudSynced 标记驱动。
        local.appendMatches(entities)
        val after = local.countMatches(gameUid)
        val inserted = after - before
        val fetched = gameRecords.size

        val prevStat = local.latestLevelStat(gameUid)
        val currentTotalSeconds = entry?.totalPlaySeconds
        // LevelStatEntity 迁入 :shared 后 totalPlaySeconds 成为跨模块 public 属性 ⇒ 提取本地量供比较
        val prevTotalSeconds = prevStat?.totalPlaySeconds
        if (prevTotalSeconds != null && currentTotalSeconds != null &&
            currentTotalSeconds > prevTotalSeconds && inserted == 0) {
            ArcoLog.w(TAG, "Play time increased but no new matches inserted: possible miss")
        }

        val levelStat = LevelStatEntity(
            gameUid = gameUid,
            capturedAt = startedMs,
            totalPlaySeconds = entry?.totalPlaySeconds,
            lastPlayAt = entry?.lastPlayAtUnixSec,
            officialTotalMatches = null,
            isFavorited = isFavorited,
            officialPlayedCnt = fullInfo?.playedCnt,
            seasonLeftSeconds = fullInfo?.seasonLeftSeconds,
        )
        local.upsertLevelStat(levelStat)

        // S6 赛季捕获（规格 §7.3）：best-effort——任一步失败只记日志，保留既有赛季、不影响本次同步成功（§7.4）。
        // 🔴 不给它加重试、不阻塞主链路：主数据已经落库，这里挂了也没资格把 SyncOutcome 拖成失败。
        try {
            val capture = SeasonCapture(OkHttpAnnouncementHttp(), local::upsertSeason)
                .capture(gameUid)
            if (capture is SeasonCaptureResult.Failed) {
                ArcoLog.w(TAG, "Season capture skipped: ${capture.reason}")
            }
        } catch (e: Exception) {
            ArcoLog.w(TAG, "Season capture threw", e)
        }

        // ── 云端闸门（spec §1：全自动同步策略）──
        // 🔴 总闸从「1/3/7/永不 四档」换成「云端备份 开/关」：关闭 ⇒ 上行/下行**一个请求都不发**。
        //    下行额外受 12h 节流（首启/换号必做一次）；上行改为 10min 合并窗口（UploadMerger）。
        // 🔴 2026-10-19：备份开关按账号独立 ⇒ 必须带 gameUid 读。
        val cloudBackupEnabled = settings.cloudBackupEnabled(gameUid).first()
        if (!cloudBackupEnabled) {
            ArcoLog.i(TAG, "Cloud skipped: ${CloudResultStore.MSG_SKIPPED_NEVER}")
            cloudResults.recordSkipped(gameUid, CloudResultStore.MSG_SKIPPED_NEVER)
        }

        val restoreOutcome = if (!cloudBackupEnabled) {
            // 占位值：跳过分支前面已 recordSkipped，不再重复 record。
            CloudRestoreOutcome.Skipped(CloudResultStore.MSG_SKIPPED_NEVER)
        } else {
            val lastRestoreAtMs = settings.lastCloudRestoreAtMs(gameUid).first()
            // 🔴 2026-10-19：**本机一局都没有 ⇒ 必须全量恢复，不能被 12h 节流挡住**。
            //    语义上「本机无数据」= 重装 / 换机 / 新账号，此时节流毫无意义，只会让用户看到空页面。
            //    （实测事故：本地清理后该账号数据为 0，而恢复计时刚被写过 ⇒ 12h 内都不会补回来，
            //      游玩页/段位页一直显示「—」。）
            val localEmpty = restoreWatermarkBeforeFetch == null
            if (localEmpty || shouldRestoreFromCloud(true, lastRestoreAtMs, startedMs)) {
                // 🔴 水位用「抓取前的快照」算，不用当下的 local.maxPlayAt（见方法开头注释）。
                //    快照为 null ⇒ 本次同步开始时本机一局都没有（重装/换机/新账号）⇒ 全量恢复。
                val restoreSince = restoreSinceOf(restoreWatermarkBeforeFetch, CLOUD_RESTORE_OVERLAP_SEC)
                ArcoLog.i(
                    TAG,
                    "Cloud restore mode=" + if (restoreSince == null) "FULL(本机无数据)" else "INCREMENTAL",
                )
                val outcome = restoreFromCloud(gameUid, startedMs, onCloudRestore, restoreSince)
                // 只在真跑通（或本就无可恢复）时推进恢复计时；失败不推进 ⇒ 下轮尽快重试。
                if (outcome !is CloudRestoreOutcome.Failed) {
                    settings.setLastCloudRestoreAtMs(gameUid, startedMs)
                }
                outcome
            } else {
                ArcoLog.i(TAG, "Cloud restore throttled: ${CloudResultStore.MSG_SKIPPED_NOT_DUE}")
                CloudRestoreOutcome.Skipped(CloudResultStore.MSG_SKIPPED_NOT_DUE)
            }
        }

        // 段位重算（§10.5.2 补丁 5）：必须在云恢复之后（云恢复也会补 matches/seasons）、
        // upsertSyncState 之前。派生数据，异常只 ArcoLog.w、不改变 SyncOutcome。
        recomputeRanks(gameUid, startedMs)

        // ── 端外天梯上报（方案 §2.2，2026-10-18 改挂点）──
        // 🔴 **必须留在同步主链路、不得再放回 UploadMerger 闭包内**。原因（实测事故）：
        //    UploadMerger 是 **debounce 不是 throttle**——每次 schedule 都 cancel 重启 delay，
        //    窗口内进程一死（用户切走/杀后台）即静默丢弃，且（当时）生产代码里 flushNow 零调用方、无重试。
        //    （2026-10-22 T14 后手动路径已由 [syncNow] 接上 flushNow 立即冲刷；事件驱动仍走窗口。）
        //    结果「天梯分永远上不去」：代码上线当天线上 arco_ladder_scores 恒为 0 行。
        // 🔴 **不再以「合并上行成功」为前提**（原注释纪律①「备份失败就不上榜」**已作废**）：
        //    分数是**本地 matches 的确定性派生值**，与「战绩是否已推到云」是两件独立的事；
        //    把两者绑死会让一个弱网/大包失败连带把榜单一起冻住。取「能保证上榜」优先。
        //    仍然保留 `cloudBackupEnabled` 总闸（= 用户在「我的」页的云端备份开关），
        //    它与上榜开关共同构成用户可见的隐私边界，语义是「不出端就不出榜」。
        // 三条不变纪律：
        //   ① 失败只 ArcoLog.w，**绝不写 cloudResults**（UI 云状态行只代表战绩备份）；
        //   ② 绝不抛异常、不改变本轮 SyncOutcome（榜单是社交功能，不该搅浑备份判定）；
        //   ③ 全部有分赛季逐行报，服务端 arco_submit_ladder_score 是幂等 upsert。
        if (cloudBackupEnabled) {
            reportLadderScores(gameUid)        }

        // 上行：所有 cloudSynced=0 的局（本次新增 + PG 通道上线前的存量回填，不只推 newEntities）。
        // 🔴 spec §1.2：上行不再内联在同步里，而是排进 10min 合并窗口——本机跑完立刻返回，
        //    窗口内后续产生的新数据会不断把窗口往后推，最终只发一次批量上行。
        if (cloudBackupEnabled) {
            UploadMerger.schedule {
                val pendingMatches = try {
                    local.pendingCloudMatches(gameUid)
                } catch (e: Exception) {
                    ArcoLog.w(TAG, "pendingCloud query failed", e)
                    emptyList()
                }
                val seasons = try {
                    local.listSeasons()
                } catch (e: Exception) {
                    ArcoLog.w(TAG, "listSeasons failed", e)
                    emptyList()
                }
                val cloudResult = cloud.uploadNew(pendingMatches, levelStat, profile, seasons)
                if (cloudResult.ok) {
                    // R6 上行口径：确认落云后回写本地标记，避免下次同步重复推送。
                    for (chunk in pendingMatches.map { it.playAt }.chunked(500)) {
                        local.markMatchesCloudSynced(gameUid, chunk)
                    }
                    // 🔴 2026-10-20 多账号事故：失败留痕是**持久化**的（SharedPreferences），而这里原本
                    //    只在「真发了上行」时才覆盖它。于是「某账号失败过一次 → 之后一直没有新数据要传
                    //    → NOTHING_TO_UPLOAD 被跳过 → 那条失败永远钉在 UI 上」，用户切到该账号就看到
                    //    「云登录凭据无效」，读成登录失效，反复切号反复复现。
                    //    实测：21:32（13:32 UTC）该用户连换 4 个账号，`arco-auth` 4 次全 200、零 401。
                    //    ⇒ 只要本轮上行没有失败，就必须把**陈旧失败**覆盖掉。
                    //    `skipped_never` / `skipped_not_due` 是「按设置没走云端」，不是失败，保持原样。
                    val staleFailure = cloudResults.snapshot(gameUid)?.let { last ->
                        !last.ok &&
                            last.message != CloudResultStore.MSG_SKIPPED_NEVER &&
                            last.message != CloudResultStore.MSG_SKIPPED_NOT_DUE
                    } == true
                    if (cloudResult.message != CloudBaseGateway.MESSAGE_NOTHING_TO_UPLOAD || staleFailure) {
                        cloudResults.record(gameUid, ok = true, cloudResult.uploadedMatches, message = null)
                    }
                    // 只有真跑通才推进「上次云端同步」计时起点；失败不推进，下次仍按到期处理。
                    // 下行失败 ⇒ 不推进计时：下轮尽快重试恢复（上行已 ok，不会丢数据）。
                    if (restoreOutcome !is CloudRestoreOutcome.Failed) {
                        settings.setLastCloudSyncAtMs(gameUid, System.currentTimeMillis())
                    }
                    // 🔴 2026-10-24（Task 1-B）：战绩落云后**补报一次**天梯分。
                    //    根因：服务端 `arco_submit_ladder_score` 会把分数钳到
                    //    `v_base + 80 * greatest(服务端已知该赛季局数, 天数*60)`，
                    //    而主链路那次上报发生在**本闭包之前**（战绩还没传）⇒ 服务端局数偏旧
                    //    ⇒ 上限偏低 ⇒ 云端分被压低 ⇒ 段位页（本地现算）与排行榜（读云）不一致。
                    //    用户实测场景：先刷排行榜再刷主页，分数就对不上。
                    //    战绩落地后服务端局数已更新 ⇒ 再报一次即消除钳位（RPC 是幂等 upsert）。
                    //    🔴 主链路那次照发不误——2026-10-18 事故纪律「分数必须能在同步主链路报上去」
                    //       （当时把它挪进本闭包，因 UploadMerger 是 debounce、进程一死即静默丢弃，
                    //        导致 arco_ladder_scores 恒为 0 行）。这里只是**补报**，不是替代。
                    reportLadderScores(gameUid)
                } else if (cloudResult.message != CloudBaseGateway.MESSAGE_DISABLED) {
                    // 🔴 云失败独立留痕：UI 不得只显「同步成功」（best-effort 保留，但绝不谎报）。
                    // T11-a：回执照旧落 CloudResultStore；原因分类不另存字段——message 即固定文案，
                    // 读取侧用 CloudResultStore.classifyFailure 反推（单一事实源，见 LastUpload.failReason）。
                    ArcoLog.w(
                        TAG,
                        "Cloud upload failed: reason=" +
                            CloudResultStore.classifyFailure(cloudResult.message) +
                            " msg=${cloudResult.message}",
                    )
                    cloudResults.record(gameUid, ok = false, cloudResult.uploadedMatches, cloudResult.message, code = cloudResult.code)
                } else {
                    // 🔴 Disabled（未登录/未启用）**不算失败**：不写回执、不分类，维持原样。
                    ArcoLog.w(TAG, "Cloud upload disabled")
                }
            }
        }

        val oldestPlayAt = gameRecords.mapNotNull { it.playAtUnixSec }.minOrNull()
        val oldestAgeDays = oldestPlayAt?.let { (nowSec - it) / 86400.0 }

        local.upsertSyncState(
            SyncStateEntity(
                gameUid = gameUid,
                lastSuccessAt = startedMs,
                lastAttemptAt = startedMs,
                lastRetcode = 0,
                lastErrorMsg = null,
                oldestAgeDays = oldestAgeDays,
                rowsLastSync = fetched,
            )
        )
        local.appendSyncLog(
            SyncLogEntity(
                id = "$gameUid-$nowSec",
                gameUid = gameUid,
                levelId = levelId,
                startedAt = nowSec,
                durationMs = System.currentTimeMillis() - startedMs,
                rowsFetched = fetched,
                rowsInserted = inserted,
                oldestAgeDays = oldestAgeDays,
                retcode = 0,
                ok = true,
                schemaVersion = mapping.schemaVersion,
            )
        )

        return SyncOutcome.Success(fetched, inserted, oldestAgeDays, startedMs)
    }

    /**
     * 端外天梯分数上报（方案 §2.2，best-effort，**不改变 SyncOutcome**）。
     *
     * 🔴 调用点 = [recomputeRanks] **之后**、[UploadMerger] **之外**的同步主链路，每轮同步一次
     *    （2026-10-18 从合并上行闭包内上移；原挂点导致线上 `arco_ladder_scores` 恒为 0 行）。
     *    调用点已确认云端备份为开 ⇒ 这里只剩上榜开关一判。
     * 🔴 **不以「合并上行成功」为前提**：分数是本地 matches 的确定性派生值，
     *    与「战绩是否已推到云」正交。绑死会让一次上行失败连带冻住榜单。
     *    失败一律吞成一条 `ArcoLog.w`：榜单是社交功能，绝不该把战绩备份的成功/失败判定搅浑。
     *
     * 逐行报全部有分赛季（正常 1-2 行）：服务端 `arco_submit_ladder_score` 是幂等 upsert，
     * 重复上报同一 (game_uid, season_key) 只会覆盖成同值。
     *
     * 🔴 「有分赛季」的定义由 [com.gimw.arco.domain.rank.simulate] 保证：**零对局赛季不产出行**，
     *    因此这里天然不会把「一场没打却有 1100 分」的虚假条目推上天梯。
     */
    private suspend fun reportLadderScores(gameUid: String) {
        try {
            if (!settings.ladderVisible(gameUid).first()) return
            val rows = local.observeTierScores(gameUid).first()
            rows.forEach { row ->
                cloud.submitLadderScore(gameUid, row.seasonKey, row.endScore)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ArcoLog.w(TAG, "ladder submit failed", e)
        }
    }

    /**
     * 上榜开关的云侧落点（方案 §2.5 可见性专线）：直调 RPC，**不受同步门控**——
     * 可见性与分数上报是两段式，用户拨开关时必须立刻生效，不等 10min 合并窗口。
     *
     * 🔴 本层保持 `Boolean` API（UI 语义就是开关），由这里**唯一**负责映射成云侧的 0/1：
     *   云侧列是 `smallint`、RPC 主版签名 `p_visible smallint`，`boolean` 兼容重载已删除
     *    （用户裁决：客户端还在内测，无需兼容）。映射只放这一处，避免 UI 层散落 `if (x) 1 else 0`。
     *
     * best-effort：失败只 [ArcoLog.w]，绝不抛给 UI（本地偏好已经改了，云侧补一次即可）。
     * 🔴 `CancellationException` 显式重抛（同 [reportLadderScores]：`runCatching` 会吞掉协程取消）。
     */
    suspend fun setLadderVisibility(gameUid: String, visible: Boolean) {
        // 🔴 串味闸：发布方必须**显式**告诉我是哪个账号的值。
        //    若此刻活跃账号已经切成别人，就直接丢弃这次发布——否则会把 A 的开关状态写到 B 头上。
        //    （切号是异步的：UI 侧的 flow 可能比 `auth` 慢一拍，这个窗口是真实存在的。）
        val activeUid = auth.activeAccountKey()?.let { auth.loadCredential(it)?.gameUid } ?: return
        if (activeUid != gameUid) {
            ArcoLog.i(TAG, "setLadderVisibility 丢弃：发布方 uid=$gameUid 已不是活跃账号")
            return
        }
        // 🔴 2026-10-19 用户指令：**发布控制状态之前，先比对目标状态与当前状态，相同则不发。**
        //    切号会重跑发布点（账号相关状态一起变），不加比对就会每次都发一次 RPC 并触发一轮状态回流，
        //    用户感知为「开关被重新选中 / 页面重载」。
        // 🔴 只缓存**发布成功**的值：失败（例如凭据 401）不进缓存 ⇒ 下次仍会重试，
        //    否则会把「云端卡在 visible=0 再也不写回 1」那个老 bug 重新引进来。
        if (lastPublishedLadderVisible[gameUid] == visible) return
        try {
            val ok = cloud.setLadderVisibility(
                gameUid,
                if (visible) LADDER_VISIBLE_LISTED else LADDER_VISIBLE_UNLISTED,
            )
            if (ok) lastPublishedLadderVisible[gameUid] = visible
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ArcoLog.w(TAG, "setLadderVisibility failed", e)
        }
    }

    /**
     * 跨端一致性：把**云端**的当前赛季可见性回读并写回本地偏好（云端为准）。
     *
     * 🔴 修「永不同步」：本地开关只是缓存，A 端改完 B 端不知道、B 端还会用旧值覆盖。
     *    进入「我的」页时先对账一次，两端最终一致。
     * 🔴 回读成功且与本地不同 ⇒ 写本地，并同步更新 [lastPublishedLadderVisible]，
     *    避免「刚对完账又被当成用户变更再发一次」。
     * 🔴 失败 / 无行 ⇒ 保持本地值不动（不把用户的选择抹成默认）。
     */
    suspend fun reconcileLadderVisibility(gameUid: String) {
        try {
            // 🔴 2026-10-20 用户真机复测（Windows，回归）：进页面回读云端再写回本地时，
            //    若用户正好在这段网络等待期间拨了开关，回读完成后会用**云端旧值**把用户的选择覆盖掉
            //    ⇒ 表现为「点击后选中状态不变，像开关坏了」。第一次对账过后不再覆盖，
            //    于是「切一次账号就正常了」——正是用户描述的现象。
            //    修法：读前存快照，网络回来后**再读一次**；值变了说明用户刚拨过 ⇒ 以用户为准，直接放弃覆盖。
            val localBefore = settings.ladderVisible(gameUid).first()
            val remote = cloud.fetchLadderVisibility(gameUid) ?: return
            val local = settings.ladderVisible(gameUid).first()
            if (local != localBefore) {
                ArcoLog.i(TAG, "可见性对账放弃：等待回读期间用户已手动拨动（$localBefore → $local）")
                return
            }
            if (local != remote.second) {
                ArcoLog.i(TAG, "可见性对账：云端=${remote.second} 本地=$local ⇒ 以云端为准")
                settings.setLadderVisible(gameUid, remote.second)
                lastPublishedLadderVisible[gameUid] = remote.second
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ArcoLog.w(TAG, "reconcileLadderVisibility failed", e)
        }
    }

    /** `gameUid → 最近一次**成功**发布的上榜可见性`；见 [setLadderVisibility] 的比对闸。 */
    private val lastPublishedLadderVisible =
        java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /**
     * 段位派生重算（§4.4 递推 / §10.5.2 补丁 5）：
     * 读全 seasons + 该账号全部 matches → 映射 SeasonInput/MatchInput →
     * [com.gimw.arco.domain.rank.simulate] 逐局模拟 → upsert tier_scores（computedAtMs=本次起始时刻）。
     * 🔴 UpToDate 路径不进 runOnce，天然不重算；任一步异常只 ArcoLog.w，不改 Outcome。
     */
    /**
     * 按需补齐段位分：本地 `tier_scores` 为空但已有战绩时，立即重算一次。
     *
     * 🔴 为什么需要：`recomputeRanks` 原先**只挂在同步链路上**，而同步有 10 分钟事件冷却、
     *    云端恢复还有 12h 节流 ⇒ 冷却期内打开 App，`tier_scores` 可能是空的，
     *    表现为「游玩页顶部段位显示 —、段位页当前赛季空白」。段位是**本地战绩的确定性派生值**，
     *    不该依赖「同步恰好跑过」。页面初始化时调一次即可（纯本地计算，几百行量级，开销可忽略）。
     */
    suspend fun ensureRanksComputed(gameUid: String) {
        try {
            val rows = local.listTierScores(gameUid)
            // 🔴 2026-10-20 真机/桌面复测（Windows 1.0.1）：早退条件必须排除「旧键残留」。
            //    原来只要表里有行就 return，而清理旧键的代码在 recomputeRanks 里面
            //    ⇒ 旧键行永远清不掉，段位页「历届赛季」出现两行查不到名字的「—」。
            //    修法：存在含 `-` 的旧键行时**强制重算一次**（重算开头会先删旧键再按新键重建）。
            val hasLegacyKey = rows.any { it.seasonKey.contains('-') }
            if (rows.isNotEmpty() && !hasLegacyKey) return
            recomputeRanks(gameUid, System.currentTimeMillis())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ArcoLog.w(TAG, "ensureRanksComputed failed", e)
        }
    }

    private suspend fun recomputeRanks(gameUid: String, computedAtMs: Long) {
        try {
            // 🔴 一次性收尾（2026-10-19）：season_key 从 `7.1-霄练赛季` 改为 `7.1` 后，
            //    本地 seasons / tier_scores 可能还留着旧键 ⇒ 当前赛季查不到段位
            //    （游玩页顶部「—」、段位页当前赛季空白）。
            //    🔴 必须在这里清、并且**紧接着就重算**：若只在恢复路径清、重算又要等下一轮同步，
            //       就会出现「键已删、新行还没写」的空窗，用户看到的就是段位消失。
            //    两条 DELETE 都是幂等的（旧键不存在时删 0 行）。
            local.deleteLegacySeasonKeys()
            local.deleteLegacyTierScoreKeys()
            val seasons = local.listSeasons()
            val matches = local.listMatchesForGame(gameUid)
            val seasonInputs = seasons.map {
                // 🔴 必须传 whole 区间：对局归属按「准备期起 ~ 展示期止」判定，不是游玩期。
                //    赛季无缝衔接（7.0.wholeEnd == 7.1.wholeStart），按游玩期取数会把
                //    展示期/准备期的对局丢进无主区间（线上实测 456 局丢 60 局）。
                SeasonInput(
                    seasonKey = it.seasonKey,
                    playStartSec = it.playStart,
                    playEndSec = it.playEnd,
                    wholeStartSec = it.wholeStart,
                    wholeEndSec = it.wholeEnd,
                )
            }
            val matchInputs = matches.map { MatchInput(it.playAt, it.result) }
            val results = simulate(seasonInputs, matchInputs)
            val rows = results.map { r ->
                TierScoreEntity(
                    gameUid = gameUid,
                    seasonKey = r.seasonKey,
                    startScore = r.startScore,
                    delta = r.delta,
                    endScore = r.endScore,
                    computedAtMs = computedAtMs,
                )
            }
            local.upsertTierScores(rows)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ArcoLog.w(TAG, "recomputeRanks failed", e)
        }
    }

    /**
     * 云端下行恢复（规格 §5.6）。
     *
     * @param since 由**调用方**决定的下行水位（epoch 秒），语义：
     *   - `null` ⇒ **全量**：拉该 gameUid 的全部 arco_matches（`downloadCloudData` 不分页截断，会翻页取全）。
     *   - 非 `null` ⇒ 增量：只拉 `play_at >= since` 的行。
     *
     * 🔴 **水位绝不能在函数内部用 `local.maxPlayAt()` 现算**（2026-10-18 修复的根因）：
     *    同步主链路里「抓逐局 → 落库」排在恢复之前，现算会把水位顶到最新，
     *    使「本机无数据 ⇒ 全量」分支永远不可达。由调用方在**任何本地写入之前**快照后传入。
     *
     * 合并方向恒为「只补不删」（§5.6 铁律 1）：本地没有的云行追加，本地有的一律保留。
     */
    private suspend fun restoreFromCloud(
        gameUid: String,
        nowMs: Long,
        onProgress: ((restored: Int, total: Int) -> Unit)?,
        since: Long?,
    ): CloudRestoreOutcome {
        return try {
            // 增量水位 = 调用方传入；null ⇒ 全量。
            // 🔴 重叠 1 天（由调用方在算 since 时减去）是为了容忍「另一台设备补传了略早的对局」这类边界。
            // ⚠️ 已知取舍（用户 2026-10-17 裁决「先改下行增量再开 1 天档」）：本机已有数据时，
            //    **不再回补比水位更早的云端行**。单设备场景下本机是云端的超集，无影响。
            //    ⚠️ 但该前提只在「单次抓取能拿全」时成立；抓取有 300 条上限 ⇒ 本机可能是云端的**子集**，
            //    此时靠「手动触发一次全量恢复」修正（[restoreFromCloudManually] 恒走全量）。
            val snap = cloud.downloadCloudData(gameUid, sincePlayAtSec = since)
            if (snap.message == CloudBaseGateway.MESSAGE_DISABLED) {
                return CloudRestoreOutcome.Skipped()
            }
            if (!snap.ok) {
                return CloudRestoreOutcome.Failed(snap.message ?: "download_failed")
            }

            val restoredRaw = CloudDataMapper.matches(snap, gameUid, nowMs)
            // F1 防回灌：与「另一登录账号本地行」同 (playAt,rawKv) 的云行是串号上行的产物，
            // 直接丢弃（本账号真数据照常米哈游拉取 + 上行）；同玩队友同秒不同 kv 的行指纹不同，不受影响。
            val pollutedFingerprints = otherLoggedInUids(gameUid)
                .flatMap { local.listMatchesForGame(it) }
                .map(ReplicaMatchRepairPolicy::fingerprint)
                .toSet()
            val typedMatches = ReplicaMatchRepairPolicy.filterPolluted(restoredRaw, pollutedFingerprints)
            if (typedMatches.size < restoredRaw.size) {
                ArcoLog.w(
                    TAG,
                    "云恢复剔除 ${restoredRaw.size - typedMatches.size} 条与其它登录账号冲突的行（串号防回灌）",
                )
            }
            val typedLevelStats = CloudDataMapper.levelStats(snap, gameUid, nowMs)
            val typedSeasons = CloudDataMapper.seasons(snap, nowMs)

            var restoredMatches = 0
            val totalMatches = snap.matches.size
            for (batch in typedMatches.chunked(100)) {
                val rowIds = local.appendMatches(batch)
                restoredMatches += rowIds.count { it >= 0L }
                onProgress?.invoke(restoredMatches, totalMatches)
            }

            val allPlayAts = typedMatches.map { it.playAt }
            for (chunk in allPlayAts.chunked(500)) {
                local.markMatchesCloudSynced(gameUid, chunk)
            }

            var restoredLevelStats = 0
            for (stat in typedLevelStats) {
                local.upsertLevelStat(stat)
                restoredLevelStats++
            }

            // 🔴 一次性收尾（2026-10-19）：season_key 改存版本号后，旧格式 `7.1-霄练赛季` 会与新 `7.1`
            //    在本地并存（云恢复只 upsert 不删行）⇒ 赛季选择器出现重复赛季。先清旧键再落新键。
            // 🔴 旧格式键的清理由 `recomputeRanks` 统一负责（见该函数开头），
            //    放在那里可以保证「清完立即重算」，不会出现「键清了、段位分还没生成」的空窗。
            for (season in typedSeasons) {
                local.upsertSeason(season)
            }

            CloudRestoreOutcome.Merged(restoredMatches, restoredLevelStats, typedSeasons.size)
        } catch (e: Exception) {
            ArcoLog.w(TAG, "Cloud restore failed", e)
            CloudRestoreOutcome.Failed(e.message ?: "unknown")
        }
    }

    /**
     * 手动「从云端恢复」（规格 §5.6 / §8.5.2 的手动触发入口）。
     *
     * 🔴 **恒走全量**（`since = null`）：这是用户显式要求「把我的历史从云端补回来」的语义，
     *    也是修复「抓取上限 300 条导致本机是云端子集」的正规手段 —— 只有全量能把更早的行补回。
     *    合并仍为「只补不删」（§5.6 铁律 1），不会重置或覆盖本地数据（铁律 2 不被违反）。
     *    代价：数据量大的账号点一次会下载较多行，进度经 [onProgress] 上报（R7 的「正在从云端恢复…」）。
     */
    suspend fun restoreFromCloudManually(
        onProgress: ((restored: Int, total: Int) -> Unit)? = null,
    ): CloudRestoreOutcome = withContext(Dispatchers.IO) {
        // 与 sync() 同理：本函数体内是阻塞 DPAPI + OkHttp，必须在 IO 上（见 sync() 注释）。
        // 下行同样受「云端备份」总闸控制：接口当前无 UI 消费者，先把闸设上，
        // 防止日后接上按钮就绕过用户裁决。
        val accountKey = auth.activeAccountKey()
            ?: return@withContext CloudRestoreOutcome.Failed("relogin_required")
        val cred = auth.loadCredential(accountKey)
        val gameUid = cred?.gameUid
            ?: return@withContext CloudRestoreOutcome.Failed("relogin_required")
        // 🔴 备份开关按账号独立 ⇒ 必须先解析出 gameUid 再判闸（顺序已从「先判闸」调整为「先取账号」）。
        if (!settings.cloudBackupEnabled(gameUid).first()) {
            return@withContext CloudRestoreOutcome.Skipped(CloudResultStore.MSG_SKIPPED_NEVER)
        }
        restoreFromCloud(gameUid, System.currentTimeMillis(), onProgress, since = null)
    }

    private suspend fun handleFailure(
        gameUid: String,
        levelId: String,
        mapping: LevelFieldMapping,
        startedMs: Long,
        nowSec: Long,
        message: String?,
        retcode: Long?,
        isDataFormat: Boolean = false,
    ): SyncOutcome {
        val prevSyncState = local.getSyncState(gameUid)
        val sanitizedMsg = message?.take(100) ?: "Unknown error"

        local.upsertSyncState(
            SyncStateEntity(
                gameUid = gameUid,
                lastSuccessAt = prevSyncState?.lastSuccessAt,
                lastAttemptAt = startedMs,
                lastRetcode = retcode,
                lastErrorMsg = sanitizedMsg,
                oldestAgeDays = prevSyncState?.oldestAgeDays,
                rowsLastSync = prevSyncState?.rowsLastSync,
            )
        )
        local.appendSyncLog(
            SyncLogEntity(
                id = "$gameUid-${nowSec}-fail",
                gameUid = gameUid,
                levelId = levelId,
                startedAt = nowSec,
                durationMs = System.currentTimeMillis() - startedMs,
                rowsFetched = 0,
                rowsInserted = 0,
                oldestAgeDays = prevSyncState?.oldestAgeDays,
                retcode = retcode,
                ok = false,
                schemaVersion = mapping.schemaVersion,
            )
        )

        return if (isDataFormat) {
            SyncOutcome.DataFormatFailure(sanitizedMsg)
        } else {
            SyncOutcome.RetryableFailure(sanitizedMsg, retcode)
        }
    }

    /**
     * L2 终态落盘：凭据失效且自动恢复失败 ⇒ sync_state.lastRetcode 记有符号 -1000433，
     * sync_log 追加 ok=false 一条；保留上次成功时刻与本地全部战绩，然后要求回登录墙。
     */
    private suspend fun recordAuthFailure(
        gameUid: String,
        levelId: String,
        mapping: LevelFieldMapping,
        startedMs: Long,
        nowSec: Long,
        message: String,
    ): SyncOutcome {
        val prevSyncState = local.getSyncState(gameUid)
        val shortMsg = message.take(100)
        local.upsertSyncState(
            SyncStateEntity(
                gameUid = gameUid,
                lastSuccessAt = prevSyncState?.lastSuccessAt,
                lastAttemptAt = startedMs,
                lastRetcode = -1000433L,
                lastErrorMsg = shortMsg,
                oldestAgeDays = prevSyncState?.oldestAgeDays,
                rowsLastSync = prevSyncState?.rowsLastSync,
            )
        )
        local.appendSyncLog(
            SyncLogEntity(
                id = "$gameUid-${nowSec}-authfail",
                gameUid = gameUid,
                levelId = levelId,
                startedAt = nowSec,
                durationMs = System.currentTimeMillis() - startedMs,
                rowsFetched = 0,
                rowsInserted = 0,
                oldestAgeDays = prevSyncState?.oldestAgeDays,
                retcode = -1000433L,
                ok = false,
                schemaVersion = mapping.schemaVersion,
            )
        )
        return SyncOutcome.ReloginRequired
    }
}

/**
 * 平台差异只剩「用哪个 Context 工厂装配组件 + 单例挂在哪个进程」。同步决策/落库/云上行/错误分级/重试
 * 策略全部留在本类的共享体里，actual 仅负责装配（照 `ArcoDatabase` 的 Context 穿线范式）：
 *  • androidMain actual = 原 `create(app: Context)` 体逐行照搬（双检锁单例 + applicationContext）；
 *  • desktopMain actual = 最小可编译占位（W7 才实装桌面同步编排器）。
 */
expect fun createSyncOrchestrator(context: Any?): SyncOrchestrator
