// W5d：设备指纹工厂的桌面 actual 占位（照 W5b CredentialStore.desktop 范式，只求可编译、不假装能跑）。
// device_id 的语义红线是「首次生成后跨进程复用」，W7 用文件实现时必须是同一条。
package com.gimw.arco.data.auth

actual fun DeviceIdProvider(context: Any?): DeviceIdStore =
    throw NotImplementedError("W7: 桌面端设备指纹")
