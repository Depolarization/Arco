package com.gimw.arco.data.local

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import com.gimw.arco.platform.appContextOf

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
    // 🔴 2026-10-18 装机实测：W5b 把 AppVersionRepository 搬进 jvmSharedMain 后存在无参调用
    //    （GateViewModel 的 `AppVersionRepository()` → getInstance(null)），原来这里
    //    require(context is Context) 是第二颗启动崩溃雷（第一颗 SyncOrchestrator 同天已修）。
    //    对齐 CredentialStore 等同仁的 appContextOf 容错：传了用传入的，没传用 ArcoApp 装的
    //    applicationContext（壳没装才 fail-fast，而 ArcoApp 保证一定装）。
    val app = appContextOf(context)
    appContext = app
    return instance ?: synchronized(ArcoDatabase) {
        instance ?: arcoDatabaseBuilder().build().also { instance = it }
    }
}
