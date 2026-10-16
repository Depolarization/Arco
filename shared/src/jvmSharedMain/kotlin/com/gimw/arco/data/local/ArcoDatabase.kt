package com.gimw.arco.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import com.gimw.arco.data.local.dao.AppVersionDao
import com.gimw.arco.data.local.dao.LevelHeatDao
import com.gimw.arco.data.local.dao.LevelStatDao
import com.gimw.arco.data.local.dao.MatchDao
import com.gimw.arco.data.local.dao.PlayProbeDao
import com.gimw.arco.data.local.dao.ProfileDao
import com.gimw.arco.data.local.dao.SeasonDao
import com.gimw.arco.data.local.dao.SyncLogDao
import com.gimw.arco.data.local.dao.SyncStateDao
import com.gimw.arco.data.local.dao.TierScoreDao
import com.gimw.arco.data.local.entity.AppVersionEntity
import com.gimw.arco.data.local.entity.LevelHeatEntity
import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.PlayProbeEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.data.local.entity.SyncLogEntity
import com.gimw.arco.data.local.entity.SyncStateEntity
import com.gimw.arco.data.local.entity.TierScoreEntity

@Database(
    entities = [
        MatchEntity::class,
        LevelStatEntity::class,
        SeasonEntity::class,
        ProfileEntity::class,
        SyncStateEntity::class,
        SyncLogEntity::class,
        AppVersionEntity::class,
        PlayProbeEntity::class,
        TierScoreEntity::class,
        LevelHeatEntity::class,
    ],
    version = 6,
    exportSchema = true,
)
abstract class ArcoDatabase : RoomDatabase() {
    abstract fun matchDao(): MatchDao
    abstract fun levelStatDao(): LevelStatDao
    abstract fun seasonDao(): SeasonDao
    abstract fun profileDao(): ProfileDao
    abstract fun syncStateDao(): SyncStateDao
    abstract fun syncLogDao(): SyncLogDao
    abstract fun appVersionDao(): AppVersionDao
    abstract fun playProbeDao(): PlayProbeDao
    abstract fun tierScoreDao(): TierScoreDao
    abstract fun levelHeatDao(): LevelHeatDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    """CREATE TABLE IF NOT EXISTS `app_version` (
                      `id` INTEGER NOT NULL PRIMARY KEY,
                      `currentVersionName` TEXT NOT NULL,
                      `currentVersionCode` INTEGER NOT NULL,
                      `latestVersionName` TEXT,
                      `latestVersionCode` INTEGER,
                      `releaseNotes` TEXT,
                      `linksJson` TEXT,
                      `checkedAtMs` INTEGER NOT NULL)"""
                )
            }
        }

        // v3：探测快照表（数据文档 §10.5.2 补丁 1）。DDL 与 Room 为 PlayProbeEntity 生成的逐字一致。
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    """CREATE TABLE IF NOT EXISTS `play_probe` (
                      `gameUid` TEXT NOT NULL,
                      `levelId` TEXT NOT NULL,
                      `lastPlayAtSec` INTEGER,
                      `totalPlaySeconds` INTEGER,
                      `probedAtMs` INTEGER NOT NULL,
                      PRIMARY KEY(`gameUid`, `levelId`))"""
                )
            }
        }

        // v4：段位派生表 tier_scores + level_stats 增 full/info 两列（数据文档 §5.1 / §5.4，T11c）。
        // 🔴 tier_scores DDL 与 Room 为 TierScoreEntity 生成的逐字一致；
        // 🔴 实体表名是 level_stats（派单正文简写 level_stat，以实体 tableName 为准）。
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    """CREATE TABLE IF NOT EXISTS `tier_scores` (
                      `gameUid` TEXT NOT NULL,
                      `seasonKey` TEXT NOT NULL,
                      `startScore` INTEGER NOT NULL,
                      `delta` INTEGER NOT NULL,
                      `endScore` INTEGER NOT NULL,
                      `computedAtMs` INTEGER NOT NULL,
                      PRIMARY KEY(`gameUid`, `seasonKey`))"""
                )
                connection.execSQL("ALTER TABLE level_stats ADD COLUMN officialPlayedCnt INTEGER")
                connection.execSQL("ALTER TABLE level_stats ADD COLUMN seasonLeftSeconds INTEGER")
            }
        }

        // v5：全库去 levelId（应用只做猛弓一关，level_id 恒定 ⇒ 纯冗余）。
        // 🔴 测试机 Android 10 的 SQLite < 3.35，不支持 ALTER TABLE DROP COLUMN，
        //    而本工程绝不启用 fallbackToDestructiveMigration（清了本地游玩历史就是事故）
        //    ⇒ 四张涉列表一律走「建新表（目标列）→ INSERT SELECT 拷贝 → DROP 旧表 → RENAME」。
        // 🔴 建表/建索引 DDL 必须与 Room 为 v5 实体生成的逐字一致（app/schemas/.../5.json），
        //    否则 migrate() 后的 schema 校验会抛 IllegalStateException 卡死打开。
        // INSERT OR IGNORE：万一历史里真存在「同主键、不同 levelId」的孪生行，宁可少拷一行，
        // 也不能让 UNIQUE 冲突把整条 Migration 抛出去（Migration 中途失败 = 版本仍是 4，下次重试）。
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(connection: SQLiteConnection) {
                // ── matches：主键 (gameUid, levelId, playAt) → (gameUid, playAt)，索引同步换名 ──
                connection.execSQL(
                    """CREATE TABLE IF NOT EXISTS `matches_new` (
                      `gameUid` TEXT NOT NULL,
                      `playAt` INTEGER NOT NULL,
                      `kill` INTEGER,
                      `death` INTEGER,
                      `assist` INTEGER,
                      `result` TEXT,
                      `resultRaw` INTEGER,
                      `rawKv` TEXT NOT NULL,
                      `schemaVersion` INTEGER NOT NULL,
                      `syncedAt` INTEGER NOT NULL,
                      `cloudSynced` INTEGER NOT NULL,
                      PRIMARY KEY(`gameUid`, `playAt`))"""
                )
                connection.execSQL(
                    """CREATE INDEX IF NOT EXISTS `index_matches_gameUid_playAt` ON `matches_new` (`gameUid`, `playAt`)"""
                )
                connection.execSQL(
                    """INSERT OR IGNORE INTO `matches_new`
                      (`gameUid`, `playAt`, `kill`, `death`, `assist`, `result`, `resultRaw`,
                       `rawKv`, `schemaVersion`, `syncedAt`, `cloudSynced`)
                      SELECT `gameUid`, `playAt`, `kill`, `death`, `assist`, `result`, `resultRaw`,
                       `rawKv`, `schemaVersion`, `syncedAt`, `cloudSynced`
                      FROM `matches` ORDER BY `playAt` ASC"""
                )
                connection.execSQL("DROP TABLE `matches`")
                connection.execSQL("ALTER TABLE `matches_new` RENAME TO `matches`")

                // ── level_stats：主键 (gameUid, levelId, capturedAt) → (gameUid, capturedAt) ──
                connection.execSQL(
                    """CREATE TABLE IF NOT EXISTS `level_stats_new` (
                      `gameUid` TEXT NOT NULL,
                      `capturedAt` INTEGER NOT NULL,
                      `totalPlaySeconds` INTEGER,
                      `lastPlayAt` INTEGER,
                      `officialTotalMatches` INTEGER,
                      `isFavorited` INTEGER,
                      `officialPlayedCnt` INTEGER,
                      `seasonLeftSeconds` INTEGER,
                      PRIMARY KEY(`gameUid`, `capturedAt`))"""
                )
                connection.execSQL(
                    """INSERT OR IGNORE INTO `level_stats_new`
                      (`gameUid`, `capturedAt`, `totalPlaySeconds`, `lastPlayAt`,
                       `officialTotalMatches`, `isFavorited`, `officialPlayedCnt`, `seasonLeftSeconds`)
                      SELECT `gameUid`, `capturedAt`, `totalPlaySeconds`, `lastPlayAt`,
                       `officialTotalMatches`, `isFavorited`, `officialPlayedCnt`, `seasonLeftSeconds`
                      FROM `level_stats` ORDER BY `capturedAt` ASC"""
                )
                connection.execSQL("DROP TABLE `level_stats`")
                connection.execSQL("ALTER TABLE `level_stats_new` RENAME TO `level_stats`")

                // ── play_probe：主键 (gameUid, levelId) → (gameUid)，同键取最近一次探测 ──
                connection.execSQL(
                    """CREATE TABLE IF NOT EXISTS `play_probe_new` (
                      `gameUid` TEXT NOT NULL,
                      `lastPlayAtSec` INTEGER,
                      `totalPlaySeconds` INTEGER,
                      `probedAtMs` INTEGER NOT NULL,
                      PRIMARY KEY(`gameUid`))"""
                )
                connection.execSQL(
                    """INSERT OR IGNORE INTO `play_probe_new`
                      (`gameUid`, `lastPlayAtSec`, `totalPlaySeconds`, `probedAtMs`)
                      SELECT `gameUid`, `lastPlayAtSec`, `totalPlaySeconds`, `probedAtMs`
                      FROM `play_probe` ORDER BY `probedAtMs` DESC"""
                )
                connection.execSQL("DROP TABLE `play_probe`")
                connection.execSQL("ALTER TABLE `play_probe_new` RENAME TO `play_probe`")

                // ── sync_state：主键 (gameUid, levelId) → (gameUid)，同键取最近一次尝试 ──
                connection.execSQL(
                    """CREATE TABLE IF NOT EXISTS `sync_state_new` (
                      `gameUid` TEXT NOT NULL,
                      `lastSuccessAt` INTEGER,
                      `lastAttemptAt` INTEGER,
                      `lastRetcode` INTEGER,
                      `lastErrorMsg` TEXT,
                      `oldestAgeDays` REAL,
                      `rowsLastSync` INTEGER,
                      PRIMARY KEY(`gameUid`))"""
                )
                connection.execSQL(
                    """INSERT OR IGNORE INTO `sync_state_new`
                      (`gameUid`, `lastSuccessAt`, `lastAttemptAt`, `lastRetcode`,
                       `lastErrorMsg`, `oldestAgeDays`, `rowsLastSync`)
                      SELECT `gameUid`, `lastSuccessAt`, `lastAttemptAt`, `lastRetcode`,
                       `lastErrorMsg`, `oldestAgeDays`, `rowsLastSync`
                      FROM `sync_state`
                      ORDER BY `lastAttemptAt` IS NULL, `lastAttemptAt` DESC"""
                )
                connection.execSQL("DROP TABLE `sync_state`")
                connection.execSQL("ALTER TABLE `sync_state_new` RENAME TO `sync_state`")
            }
        }

        // v6：热度本地缓存表 level_heat（T1-HEAT-DATA，数据层）。
        // 🔴 DDL 与 Room 为 v6 实体生成的逐字一致（app/schemas/.../6.json），否则 migrate() 后
        //    schema 校验抛 IllegalStateException 卡死打开。
        // 🔴 hotScore / goodRatePct 必须可空：官方 "--" ⇒ 存 NULL，禁止补 0。
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    """CREATE TABLE IF NOT EXISTS `level_heat` (
                      `levelId` TEXT NOT NULL,
                      `sampledDay` TEXT NOT NULL,
                      `hotScore` INTEGER,
                      `goodRatePct` REAL,
                      `updatedAt` INTEGER NOT NULL,
                      PRIMARY KEY(`levelId`, `sampledDay`))"""
                )
            }
        }

        // 🔴 迁移清单只在此声明一次：android / desktop 两个 actual builder 共用，杜绝「一侧漏加一条」。
        val ALL_MIGRATIONS = arrayOf(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
        )

        /**
         * 🔴 必须是伴生**成员**而非扩展函数：`:app` 的调用点（HeatRepository / PeerRepository /
         * AppVersionRepository / MyScreen / LocalRepository）跨模块时只 import 了 `ArcoDatabase`
         * 这个类名，扩展函数得另写 import 才可见 ⇒ 会逼改禁改文件。
         * 参数用 `Any?` 承载平台上下文（Android 传 Context、桌面端忽略），真实类型在各 actual 里校验。
         */
        fun getInstance(context: Any? = null): ArcoDatabase = arcoDatabaseInstance(context)
    }
}

/**
 * 平台差异只剩「库文件放哪 + 用哪个 SQLite 驱动 + 单例怎么持有」，DDL / DAO / 迁移完全共享。
 * android actual = Context 定位（框架驱动，沿用 minSdk 自带 SQLite）；
 * desktop actual = 文件路径 + BundledSQLiteDriver。
 */
expect fun arcoDatabaseBuilder(): RoomDatabase.Builder<ArcoDatabase>

expect fun arcoDatabaseInstance(context: Any?): ArcoDatabase
