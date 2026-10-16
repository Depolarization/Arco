package com.gimw.arco.data.local

/** 桌面端 `Any?` 工厂 actual（W5b）：忽略参数，直接用桌面端 ArcoDatabase 单例（bundled SQLite）。 */
actual fun LocalRepository(context: Any?): LocalRepository =
    LocalRepository(arcoDatabaseInstance(null))
