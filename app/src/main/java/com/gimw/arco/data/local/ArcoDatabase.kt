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
import com.gimw.arco.data.local.entity.AppVersionEntity
import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.PlayProbeEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.data.local.entity.SyncLogEntity
import com.gimw.arco.data.local.entity.SyncStateEntity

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
    ],
    version = 3,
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

        fun getInstance(context: Context): ArcoDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ArcoDatabase::class.java,
                    "arco.db",
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build().also { INSTANCE = it }
            }
        }
    }
}
