// 备份/迁移 ViewModel（规格 §8.5.2 / §5.6 铁律2）。派单 §三 的「逐条调既有 upsert」在现状里落不了地：
// MatchDao/LevelStatDao 只有 OnConflictStrategy.IGNORE、且无按 uid 的全表查询，DAO 又禁改 ⇒
// seasons/profiles 复用既有 REPLACE 仓储（observeSeasons/listProfiles/upsertSeason/upsertProfile），
// matches/level_stats 走 Room 的 SupportSQLiteDatabase：读 SELECT、写 insert(CONFLICT_REPLACE) 逐条。
// 🔴 语义：同主键以文件覆盖、不删文件中没有的本地行、绝不重置数据库（导入是唯一「以文件为准」的路径）。
package com.gimw.arco.ui.screens.my.backup

import android.app.Application
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.sqlite.db.SupportSQLiteDatabase
import com.gimw.arco.data.backup.BackupCodec
import com.gimw.arco.data.backup.BackupFile
import com.gimw.arco.data.backup.BackupRepository
import com.gimw.arco.data.local.ArcoDatabase
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** 一次性结果文案的类别（英文异常/reason 绝不进 UI，由 MyScreen 映射成固定中文串，派单 §四）。 */
sealed class BackupMessage {
    data class Exported(val matches: Int, val levelStats: Int, val seasons: Int, val profiles: Int) : BackupMessage()
    data class Imported(val matches: Int, val levelStats: Int, val seasons: Int, val profiles: Int) : BackupMessage()
    object ExportIoFailed : BackupMessage()
    object ImportReadFailed : BackupMessage()
    object ImportBadJson : BackupMessage()
    object ImportUnsupportedVersion : BackupMessage()
    object ImportWriteFailed : BackupMessage()
}

data class BackupUiState(
    val busy: Boolean = false,
    val message: BackupMessage? = null,
    /** 解析 + 版本门禁通过后暂存，驱动二次确认对话框；确认或取消即清空。 */
    val pendingImport: BackupFile? = null,
)

class BackupViewModel(
    app: Application,
    private val gameUid: String,
) : AndroidViewModel(app) {

    private val db = ArcoDatabase.getInstance(app)
    private val localRepo = LocalRepository(app)
    private val repo = BackupRepository(app)

    private val _ui = MutableStateFlow(BackupUiState())
    val ui: StateFlow<BackupUiState> = _ui.asStateFlow()

    fun onExportUri(uri: Uri) {
        if (_ui.value.busy) return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(busy = true, message = null)
            val state = io {
                try {
                    val file = snapshot()
                    repo.write(uri, BackupCodec.encode(file))
                    BackupUiState(message = BackupMessage.Exported(file.matches.size, file.levelStats.size, file.seasons.size, file.profiles.size))
                } catch (e: IOException) {
                    BackupUiState(message = BackupMessage.ExportIoFailed)
                }
            }
            _ui.value = state.getOrDefault(BackupUiState(message = BackupMessage.ExportIoFailed))
        }
    }

    fun onImportUri(uri: Uri) {
        if (_ui.value.busy) return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(busy = true, message = null)
            val state = io {
                try {
                    val file = BackupCodec.decode(repo.read(uri))
                    if (file.format != BackupCodec.FORMAT || file.schemaVersion != BackupCodec.SUPPORTED_SCHEMA_VERSION) {
                        BackupUiState(message = BackupMessage.ImportUnsupportedVersion)
                    } else {
                        BackupUiState(pendingImport = file)
                    }
                } catch (e: IOException) {
                    BackupUiState(message = BackupMessage.ImportReadFailed)
                } catch (e: IllegalArgumentException) {
                    BackupUiState(message = BackupMessage.ImportBadJson)
                }
            }
            _ui.value = state.getOrDefault(BackupUiState(message = BackupMessage.ImportReadFailed))
        }
    }

    fun confirmImport() {
        val file = _ui.value.pendingImport ?: return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(busy = true, pendingImport = null, message = null)
            val state = io {
                try {
                    importIntoLocal(file)
                    BackupUiState(message = BackupMessage.Imported(file.matches.size, file.levelStats.size, file.seasons.size, file.profiles.size))
                } catch (e: Exception) {
                    BackupUiState(message = BackupMessage.ImportWriteFailed)
                }
            }
            _ui.value = state.getOrDefault(BackupUiState(message = BackupMessage.ImportWriteFailed))
        }
    }

    fun dismissImport() {
        _ui.value = _ui.value.copy(pendingImport = null)
    }

    // ── 取数：全量 4 表快照（matches/level_stats 按当前 uid 裸查；seasons/profiles 复用仓储） ──

    private suspend fun snapshot(): BackupFile {
        val readable = db.openHelper.readableDatabase
        return BackupFile(
            exportedAt = System.currentTimeMillis(),
            gameUid = gameUid,
            matches = readable.backupQueryMatches(),
            levelStats = readable.backupQueryLevelStats(),
            seasons = localRepo.observeSeasons().first(),
            profiles = listOfNotNull(localRepo.getProfile(gameUid)),
        )
    }

    // ── 落库：matches/level_stats 逐条 INSERT OR REPLACE；seasons/profiles 走既有 REPLACE upsert ──

    private suspend fun importIntoLocal(file: BackupFile) {
        val writable = db.openHelper.writableDatabase
        writable.beginTransaction()
        try {
            file.matches.forEach { writable.insert("matches", SQLiteDatabase.CONFLICT_REPLACE, it.toValues()) }
            file.levelStats.forEach { writable.insert("level_stats", SQLiteDatabase.CONFLICT_REPLACE, it.toValues()) }
            writable.setTransactionSuccessful()
        } finally {
            writable.endTransaction()
        }
        // 复用既有 @Insert(REPLACE)：逐条覆盖同主键、不动其余、不重置
        file.seasons.forEach { localRepo.upsertSeason(it) }
        file.profiles.forEach { localRepo.upsertProfile(it) }
    }

    /** matches 全表（按 uid）：游标推断类型消费，Room KMP 下不 import androidx Cursor。 */
    private fun SupportSQLiteDatabase.backupQueryMatches(): List<MatchEntity> {
        val c = query("SELECT * FROM matches WHERE gameUid = ?", arrayOf<Any?>(gameUid))
        try {
            val iLevel = c.getColumnIndexOrThrow("levelId")
            val iPlayAt = c.getColumnIndexOrThrow("playAt")
            val iKill = c.getColumnIndexOrThrow("kill")
            val iDeath = c.getColumnIndexOrThrow("death")
            val iAssist = c.getColumnIndexOrThrow("assist")
            val iResult = c.getColumnIndexOrThrow("result")
            val iResultRaw = c.getColumnIndexOrThrow("resultRaw")
            val iRawKv = c.getColumnIndexOrThrow("rawKv")
            val iSchema = c.getColumnIndexOrThrow("schemaVersion")
            val iSynced = c.getColumnIndexOrThrow("syncedAt")
            val iCloud = c.getColumnIndexOrThrow("cloudSynced")
            val out = ArrayList<MatchEntity>()
            c.moveToFirst()
            while (!c.isAfterLast) {
                out.add(
                    MatchEntity(
                        gameUid = c.getString(c.getColumnIndexOrThrow("gameUid")) ?: "",
                        levelId = c.getString(iLevel) ?: "",
                        playAt = c.getLong(iPlayAt),
                        kill = if (c.isNull(iKill)) null else c.getInt(iKill),
                        death = if (c.isNull(iDeath)) null else c.getInt(iDeath),
                        assist = if (c.isNull(iAssist)) null else c.getInt(iAssist),
                        result = if (c.isNull(iResult)) null else c.getString(iResult),
                        resultRaw = if (c.isNull(iResultRaw)) null else c.getInt(iResultRaw),
                        rawKv = c.getString(iRawKv) ?: "",
                        schemaVersion = c.getInt(iSchema),
                        syncedAt = c.getLong(iSynced),
                        cloudSynced = c.getInt(iCloud) != 0,
                    ),
                )
                c.moveToNext()
            }
            return out
        } finally {
            c.close()
        }
    }

    /** level_stats 全表（按 uid）。 */
    private fun SupportSQLiteDatabase.backupQueryLevelStats(): List<LevelStatEntity> {
        val c = query("SELECT * FROM level_stats WHERE gameUid = ?", arrayOf<Any?>(gameUid))
        try {
            val iLevel = c.getColumnIndexOrThrow("levelId")
            val iCaptured = c.getColumnIndexOrThrow("capturedAt")
            val iTotal = c.getColumnIndexOrThrow("totalPlaySeconds")
            val iLast = c.getColumnIndexOrThrow("lastPlayAt")
            val iOfficial = c.getColumnIndexOrThrow("officialTotalMatches")
            val iFav = c.getColumnIndexOrThrow("isFavorited")
            val out = ArrayList<LevelStatEntity>()
            c.moveToFirst()
            while (!c.isAfterLast) {
                out.add(
                    LevelStatEntity(
                        gameUid = c.getString(c.getColumnIndexOrThrow("gameUid")) ?: "",
                        levelId = c.getString(iLevel) ?: "",
                        capturedAt = c.getLong(iCaptured),
                        totalPlaySeconds = if (c.isNull(iTotal)) null else c.getLong(iTotal),
                        lastPlayAt = if (c.isNull(iLast)) null else c.getLong(iLast),
                        officialTotalMatches = if (c.isNull(iOfficial)) null else c.getLong(iOfficial),
                        isFavorited = if (c.isNull(iFav)) null else c.getInt(iFav) != 0,
                    ),
                )
                c.moveToNext()
            }
            return out
        } finally {
            c.close()
        }
    }

    private fun MatchEntity.toValues() = ContentValues().apply {
        put("gameUid", gameUid)
        put("levelId", levelId)
        put("playAt", playAt)
        kill?.let { put("kill", it) }
        death?.let { put("death", it) }
        assist?.let { put("assist", it) }
        result?.let { put("result", it) }
        resultRaw?.let { put("resultRaw", it) }
        put("rawKv", rawKv)
        put("schemaVersion", schemaVersion)
        put("syncedAt", syncedAt)
        put("cloudSynced", cloudSynced)
    }

    private fun LevelStatEntity.toValues() = ContentValues().apply {
        put("gameUid", gameUid)
        put("levelId", levelId)
        put("capturedAt", capturedAt)
        totalPlaySeconds?.let { put("totalPlaySeconds", it) }
        lastPlayAt?.let { put("lastPlayAt", it) }
        officialTotalMatches?.let { put("officialTotalMatches", it) }
        isFavorited?.let { put("isFavorited", it) }
    }

    /** 阻塞段统一放 Dispatchers.IO，并吞非取消异常成 Result.failure（保留 CancellationException 语义）。 */
    private suspend inline fun <T> io(crossinline block: suspend () -> T): Result<T> =
        try {
            Result.success(withContext(Dispatchers.IO) { block() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    companion object {
        fun factory(app: Application, gameUid: String): ViewModelProvider.Factory =
            object : ViewModelProvider.AndroidViewModelFactory(app) {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    BackupViewModel(app, gameUid) as T
            }
    }
}
