package com.gimw.arco.data.auth

/**
 * 桌面端凭据工厂 actual（W5b）：占位保证 desktop 可编译，DPAPI/文件存储留 W7 实装
 * （照 `SyncOrchestrator.desktop` 的 NotImplementedError 范式，绝不静默返回「未登录」假象）。
 */
actual fun CredentialStore(context: Any?): CredentialStore =
    throw NotImplementedError("W7: 桌面端凭据存储")
