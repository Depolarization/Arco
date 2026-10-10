package com.gimw.arco.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.gimw.arco.data.local.dao.AppVersionDao
import com.gimw.arco.data.local.dao.LevelStatDao
import com.gimw.arco.data.local.dao.MatchDao
import com.gimw.arco.data.local.dao.PlayProbeDao
import com.gimw.arco.data.local.dao.ProfileDao
import com.gimw.arco.data.local.dao.SeasonDao
import com.gimw.arco.data.local.dao.SyncLogDao
import com.gimw.arco.data.local.dao.SyncStateDao
import com.gimw.arco.data.local.dao.TierScoreDao
import com.gimw.arco.data.local.entity.AppVersionEntity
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
    ],
    version = 4,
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

    companion object {
        @Volatile
        private var INSTANCE: ArcoDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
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
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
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
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `tier_scores` (
                      `gameUid` TEXT NOT NULL,
                      `seasonKey` TEXT NOT NULL,
                      `startScore` INTEGER NOT NULL,
                      `delta` INTEGER NOT NULL,
                      `endScore` INTEGER NOT NULL,
                      `computedAtMs` INTEGER NOT NULL,
                      PRIMARY KEY(`gameUid`, `seasonKey`))"""
                )
                db.execSQL("ALTER TABLE level_stats ADD COLUMN officialPlayedCnt INTEGER")
                db.execSQL("ALTER TABLE level_stats ADD COLUMN seasonLeftSeconds INTEGER")
            }
        }

        fun getInstance(context: Context): ArcoDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ArcoDatabase::class.java,
                    "arco.db",
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build().also { INSTANCE = it }
            }
        }
    }
}
