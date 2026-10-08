package com.gimw.arco.data.sync

import android.content.Context
import android.util.Log
import com.gimw.arco.data.auth.AuthHttp
import com.gimw.arco.data.auth.AuthManager
import com.gimw.arco.data.auth.CredentialStore
import com.gimw.arco.data.auth.DeviceIdProvider
import com.gimw.arco.data.cloud.BuildConfigSaltProvider
import com.gimw.arco.data.cloud.CloudBaseGateway
import com.gimw.arco.data.cloud.CloudBaseHttpImpl
import com.gimw.arco.data.cloud.CloudDataMapper
import com.gimw.arco.data.cloud.CloudGateway
import com.gimw.arco.data.cloud.CloudSnapshot
import com.gimw.arco.data.cloud.NoopCloudGateway
import com.gimw.arco.data.gateway.GatewayClient
import com.gimw.arco.data.gateway.OwnRecordsClient
import com.gimw.arco.data.gateway.ProtoCodec
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.local.entity.SyncLogEntity
import com.gimw.arco.data.local.entity.SyncStateEntity
import com.gimw.arco.data.season.OkHttpAnnouncementHttp
import com.gimw.arco.data.season.SeasonCapture
import com.gimw.arco.data.season.SeasonCaptureResult
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.LevelFieldMapping
import com.gimw.arco.domain.model.LEVEL_FIELD_MAPPINGS
import com.gimw.arco.domain.model.mapResult
import com.gimw.arco.domain.model.matchSemanticValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import org.json.JSONException
import java.io.IOException
import kotlin.random.Random

class SyncOrchestrator private constructor(
    private val auth: AuthManager,
    private val records: OwnRecordsClient,
    private val local: LocalRepository,
    private val cloud: CloudGateway,
) {
    companion object {
        private const val TAG = "ArcoSync"
        @Volatile private var instance: SyncOrchestrator? = null
        fun get(context: Context): SyncOrchestrator = instance ?: synchronized(this) {
            instance ?: create(context.applicationContext).also { instance = it }
        }
        private fun create(app: Context): SyncOrchestrator {
            val deviceId = DeviceIdProvider(app)
            val auth = AuthManager(app, deviceId, CredentialStore(app), AuthHttp())
            val records = OwnRecordsClient(
                credentialProvider = { auth.ugcCallCredential() },
                deviceIdProvider = { deviceId.deviceId() },
            )
            val salt = BuildConfigSaltProvider()
            val cloud: CloudGateway =
                if (salt.available()) CloudBaseGateway(CloudBaseHttpImpl(), salt) else NoopCloudGateway()
            return SyncOrchestrator(auth, records, LocalRepository(app), cloud)
        }
    }

    private val runMutex = Mutex()

    suspend fun sync(
        force: Boolean,
        onCloudRestore: ((restored: Int, total: Int) -> Unit)? = null,
    ): SyncOutcome {
        if (!runMutex.tryLock()) return SyncOutcome.Throttled
        try {
            return syncInternal(force, onCloudRestore)
        } finally {
            runMutex.unlock()
        }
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

        if (!force) {
            val syncState = local.getSyncState(gameUid, levelId)
            val lastSuccess = syncState?.lastSuccessAt
            if (lastSuccess != null && (startedMs - lastSuccess) < ArcoConstants.SYNC_MIN_INTERVAL_MS) {
                return SyncOutcome.Throttled
            }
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

    private suspend fun runOnce(
        gameUid: String,
        levelId: String,
        mapping: LevelFieldMapping,
        startedMs: Long,
        nowSec: Long,
        onCloudRestore: ((restored: Int, total: Int) -> Unit)? = null,
    ): SyncOutcome {
        val token = auth.ensureFreshToken()
        if (token == null) {
            val accountKey = auth.activeAccountKey()
            if (accountKey == null) return SyncOutcome.ReloginRequired
            val cred = auth.loadCredential(accountKey)
            if (cred?.cookieString.isNullOrBlank() || cred?.gameUid.isNullOrBlank()) {
                return SyncOutcome.ReloginRequired
            }
            throw IOException("Token refresh failed")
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

        val gameRecordPage = records.gameRecords(levelId)
        val gameRecords = gameRecordPage.records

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
            Log.w(TAG, "creatorHomeInfo failed", e)
        }

        val before = local.countMatches(gameUid, levelId)
        val entities = gameRecords.mapNotNull { r ->
            val playAt = r.playAtUnixSec ?: return@mapNotNull null
            MatchEntity(
                gameUid = gameUid,
                levelId = levelId,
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
        // IGNORE 冲突行返回 rowId=-1 ⇒ 精确识别实际新增行（供 S5 只上行新增，避免重复推送）。
        val insertRowIds = local.appendMatches(entities)
        val newEntities = entities.filterIndexed { index, _ ->
            insertRowIds.getOrNull(index)?.let { it >= 0L } ?: false
        }
        val after = local.countMatches(gameUid, levelId)
        val inserted = after - before
        val fetched = gameRecords.size

        val prevStat = local.latestLevelStat(gameUid, levelId)
        val currentTotalSeconds = entry?.totalPlaySeconds
        if (prevStat?.totalPlaySeconds != null && currentTotalSeconds != null &&
            currentTotalSeconds > prevStat.totalPlaySeconds && inserted == 0) {
            Log.w(TAG, "Play time increased but no new matches inserted: possible miss")
        }

        val levelStat = LevelStatEntity(
            gameUid = gameUid,
            levelId = levelId,
            capturedAt = startedMs,
            totalPlaySeconds = entry?.totalPlaySeconds,
            lastPlayAt = entry?.lastPlayAtUnixSec,
            officialTotalMatches = null,
            isFavorited = isFavorited,
        )
        local.upsertLevelStat(levelStat)

        // S6 赛季捕获（规格 §7.3）：best-effort——任一步失败只记日志，保留既有赛季、不影响本次同步成功（§7.4）。
        // 🔴 不给它加重试、不阻塞主链路：主数据已经落库，这里挂了也没资格把 SyncOutcome 拖成失败。
        try {
            val capture = SeasonCapture(OkHttpAnnouncementHttp(), local::upsertSeason)
                .capture(gameUid)
            if (capture is SeasonCaptureResult.Failed) {
                Log.w(TAG, "Season capture skipped: ${capture.reason}")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Season capture threw", e)
        }

        restoreFromCloud(gameUid, levelId, startedMs, onCloudRestore)

        val seasons = try {
            local.listSeasons()
        } catch (e: Exception) {
            Log.w(TAG, "listSeasons failed", e)
            emptyList()
        }
        val cloudResult = cloud.uploadNew(newEntities, levelStat, profile, seasons)
        if (!cloudResult.ok) {
            Log.w(TAG, "Cloud upload failed: ${cloudResult.message}")
        }

        val oldestPlayAt = gameRecords.mapNotNull { it.playAtUnixSec }.minOrNull()
        val oldestAgeDays = oldestPlayAt?.let { (nowSec - it) / 86400.0 }

        local.upsertSyncState(
            SyncStateEntity(
                gameUid = gameUid,
                levelId = levelId,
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

    private suspend fun restoreFromCloud(
        gameUid: String,
        levelId: String,
        nowMs: Long,
        onProgress: ((restored: Int, total: Int) -> Unit)?,
    ): CloudRestoreOutcome {
        return try {
            val snap = cloud.downloadCloudData(gameUid)
            if (snap.message == CloudBaseGateway.MESSAGE_DISABLED) {
                return CloudRestoreOutcome.Skipped()
            }
            if (!snap.ok) {
                return CloudRestoreOutcome.Failed(snap.message ?: "download_failed")
            }

            val typedMatches = CloudDataMapper.matches(snap, gameUid, nowMs)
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
                local.markMatchesCloudSynced(gameUid, levelId, chunk)
            }

            var restoredLevelStats = 0
            for (stat in typedLevelStats) {
                local.upsertLevelStat(stat)
                restoredLevelStats++
            }

            for (season in typedSeasons) {
                local.upsertSeason(season)
            }

            CloudRestoreOutcome.Merged(restoredMatches, restoredLevelStats, typedSeasons.size)
        } catch (e: Exception) {
            Log.w(TAG, "Cloud restore failed", e)
            CloudRestoreOutcome.Failed(e.message ?: "unknown")
        }
    }

    suspend fun restoreFromCloudManually(
        onProgress: ((restored: Int, total: Int) -> Unit)? = null,
    ): CloudRestoreOutcome {
        val accountKey = auth.activeAccountKey()
            ?: return CloudRestoreOutcome.Failed("relogin_required")
        val cred = auth.loadCredential(accountKey)
        val gameUid = cred?.gameUid
            ?: return CloudRestoreOutcome.Failed("relogin_required")
        val levelId = ArcoConstants.LEVEL_ID
        return restoreFromCloud(gameUid, levelId, System.currentTimeMillis(), onProgress)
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
        val prevSyncState = local.getSyncState(gameUid, levelId)
        val sanitizedMsg = message?.take(100) ?: "Unknown error"

        local.upsertSyncState(
            SyncStateEntity(
                gameUid = gameUid,
                levelId = levelId,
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
        val prevSyncState = local.getSyncState(gameUid, levelId)
        val shortMsg = message.take(100)
        local.upsertSyncState(
            SyncStateEntity(
                gameUid = gameUid,
                levelId = levelId,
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
