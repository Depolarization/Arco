package com.gimw.arco.data.local

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.io.File
import kotlinx.coroutines.Dispatchers

private const val DB_NAME = "arco.db"

@Volatile
private var instance: ArcoDatabase? = null

/** 桌面端库文件默认位置（W7 接 PlatformEnv 后由它给目录，这里先落 ~/.arco）。 */
private fun defaultDatabaseFile(): File =
    File(File(System.getProperty("user.home"), ".arco"), DB_NAME).also {
        it.parentFile?.mkdirs()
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
