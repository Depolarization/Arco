package com.gimw.arco.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.gimw.arco.data.local.dao.LevelStatDao
import com.gimw.arco.data.local.dao.MatchDao
import com.gimw.arco.data.local.dao.ProfileDao
import com.gimw.arco.data.local.dao.SeasonDao
import com.gimw.arco.data.local.dao.SyncLogDao
import com.gimw.arco.data.local.dao.SyncStateDao
import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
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
    ],
    version = 1,
    exportSchema = true,
)
abstract class ArcoDatabase : RoomDatabase() {
    abstract fun matchDao(): MatchDao
    abstract fun levelStatDao(): LevelStatDao
    abstract fun seasonDao(): SeasonDao
    abstract fun profileDao(): ProfileDao
    abstract fun syncStateDao(): SyncStateDao
    abstract fun syncLogDao(): SyncLogDao

    companion object {
        @Volatile
        private var INSTANCE: ArcoDatabase? = null

        fun getInstance(context: Context): ArcoDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ArcoDatabase::class.java,
                    "arco.db",
                ).build().also { INSTANCE = it }
            }
        }
    }
}
