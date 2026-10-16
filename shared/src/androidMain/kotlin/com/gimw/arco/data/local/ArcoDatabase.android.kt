package com.gimw.arco.data.local

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase

// 🔴 单例 + Context 引用属平台状态，只放 androidMain；jvmSharedMain 保持零 android import。
@Volatile
private var appContext: Context? = null

@Volatile
private var instance: ArcoDatabase? = null

private const val DB_NAME = "arco.db"

actual fun arcoDatabaseBuilder(): RoomDatabase.Builder<ArcoDatabase> {
    val context = requireNotNull(appContext) {
        "ArcoDatabase 尚未初始化：首次取库请走 ArcoDatabase.getInstance(context)"
    }
    return Room.databaseBuilder(context, ArcoDatabase::class.java, DB_NAME)
        .addMigrations(*ArcoDatabase.ALL_MIGRATIONS)
}

/** 与迁移前语义一致：applicationContext 建库 + 双检锁单例，绝不清库（无 destructive fallback）。 */
actual fun arcoDatabaseInstance(context: Any?): ArcoDatabase {
    require(context is Context) {
        "Android 侧取 ArcoDatabase 必须传 android.content.Context，实际=$context"
    }
    appContext = context.applicationContext
    return instance ?: synchronized(ArcoDatabase) {
        instance ?: arcoDatabaseBuilder().build().also { instance = it }
    }
}
