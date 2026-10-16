package com.gimw.arco.data.peers

/**
 * 桌面端同玩装配 actual（W5b）：占位保证 desktop 可编译，链路（凭据/云通道）W7 实装。
 * records 屏在桌面端仍可读本地 Room 流，只是同玩补源不可用。
 */
actual fun createPeerRepository(context: Any?): PeerRepository =
    throw NotImplementedError("W7: 桌面端同玩拉取")
