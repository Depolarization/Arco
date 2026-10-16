package com.gimw.arco.data.local

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.gimw.arco.platform.ArcoRuntime
import com.gimw.arco.platform.DesktopPlatformEnv
import java.io.File
import kotlinx.coroutines.Dispatchers

private const val DB_NAME = "arco.db"

@Volatile
private var instance: ArcoDatabase? = null

/**
 * 🔴 W7a：库文件落在 `PlatformEnv.filesDirPath()`（Windows = `%APPDATA%\Arco`）下，
 * 取代此前 `~/.arco` 临时路径。桌面端此前无真实用户数据 ⇒ **不做迁移**（直接换目录，旧 ~/.arco 无人依赖）。
 * 取路径前确保 [ArcoRuntime] 已装 [DesktopPlatformEnv]（install 幂等，首个胜出）。
 */
private fun defaultDatabaseFile(): File {
    ArcoRuntime.install(DesktopPlatformEnv())
    val dir = File(ArcoRuntime.platform.filesDirPath())
    dir.mkdirs()
    return File(dir, DB_NAME)
}

internal fun arcoDatabaseBuilderAt(path: String): RoomDatabase.Builder<ArcoDatabase> =
    Room.databaseBuilder<ArcoDatabase>(name = path)
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .addMigrations(*ArcoDatabase.ALL_MIGRATIONS)

actual fun arcoDatabaseBuilder(): RoomDatabase.Builder<ArcoDatabase> =
    arcoDatabaseBuilderAt(defaultDatabaseFile().absolutePath)

/** 桌面端不需要平台上下文（`context` 一律忽略），库路径由 desktopMain 自己决定。 */
actual fun arcoDatabaseInstance(context: Any?): ArcoDatabase =
    instance ?: synchronized(ArcoDatabase) {
        instance ?: arcoDatabaseBuilder().build().also { instance = it }
    }
