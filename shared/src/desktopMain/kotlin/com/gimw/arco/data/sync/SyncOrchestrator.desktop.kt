package com.gimw.arco.data.sync

/**
 * 桌面端同步编排器：🔴 W7 才实装。此处仅占位保证 desktop 目标可编译，
 * 不接任何云/本地/凭据链路（PlatformEnv/桌面凭据 actual 亦在 W7 落地）。
 */
actual fun createSyncOrchestrator(context: Any?): SyncOrchestrator =
    throw NotImplementedError("W7: 桌面端同步编排器")
