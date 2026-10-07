package com.gimw.arco.data.cloud

import com.gimw.arco.BuildConfig
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 云身份派生（规格 §4.2，D-03 已裁决）：用户名 + 密码都由 `gameUid` 确定性算出，
 * 所以**新设备不做任何用户操作就能登录同一个云账号**（§5.6 R2）。
 *
 * 🔴 这是**账号隔离**，不是强安全边界：知道 `gameUid` 的人理论上能算出密码 ⇒
 * 云端只存战绩类低敏感数据，凭据一律不上云（§4.2.1）。安全等级必须如实写进「关于」页（D-15）。
 *
 * 🔴 零 Android 依赖，纯 JVM 可单测。盐与派生出的密码**绝不进任何日志/异常消息/toString**。
 */

/** 云用户名：`u<gameUid>`，例 `u261958214`。 */
fun cloudUsername(gameUid: String): String = "u$gameUid"

/**
 * 云密码 = `base32(HmacSHA256(salt, gameUid)).take(32)`（RFC 4648 字母表、无 padding、大写）。
 *
 * @param salt 来自 [SaltProvider]；空白时直接拒绝——空盐会让派生密码退化成「只由 gameUid 决定」，
 *   而且 JDK 的 [SecretKeySpec] 本身就拒绝空 key material。宁可在源头抛，也不产出一个看着正常的弱密码。
 */
fun cloudPassword(salt: String, gameUid: String): String {
    require(salt.isNotBlank()) { "云密码派生被拒：盐未配置" }
    require(gameUid.isNotBlank()) { "云密码派生被拒：gameUid 为空" }
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(salt.toByteArray(Charsets.UTF_8), "HmacSHA256"))
    val raw = mac.doFinal(gameUid.toByteArray(Charsets.UTF_8))
    return base32Encode(raw).take(PASSWORD_LENGTH)
}

private const val PASSWORD_LENGTH = 32

// ------------------------------------------------------------------ Base32（RFC 4648，自带实现）

private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

/**
 * RFC 4648 Base32，**无 padding**、大写 A–Z2–7。
 *
 * 约 20 行、零依赖：引 commons-codec 之类只为编码 32 字节 HMAC，会白白给 APK 加一层依赖面，
 * 且三方实现的 padding / 大小写默认值各异，单测断言反而要跟着它们的配置走。自己写就能把
 * 「无 padding、大写」这两条钉死在代码里，向量测试直接对着 RFC 4648 的表跑。
 */
fun base32Encode(src: ByteArray): String {
    val sb = StringBuilder((src.size * 8 + 4) / 5)
    var buffer = 0
    var bitsLeft = 0
    for (byte in src) {
        buffer = (buffer shl 8) or (byte.toInt() and 0xFF)
        bitsLeft += 8
        while (bitsLeft >= 5) {
            sb.append(BASE32_ALPHABET[(buffer shr (bitsLeft - 5)) and 0x1F])
            bitsLeft -= 5
            // 只保留尚未输出的低位余数，buffer 才不会随输入长度无限左移而丢掉高位有效位。
            buffer = buffer and ((1 shl bitsLeft) - 1)
        }
    }
    if (bitsLeft > 0) {
        // 末尾不足 5 bit：左对齐补零（padding 字符本身按约定不输出）。
        sb.append(BASE32_ALPHABET[(buffer shl (5 - bitsLeft)) and 0x1F])
    }
    return sb.toString()
}

// ------------------------------------------------------------------ 盐来源

/** 盐提供者：抽象出来才能在没有云凭据的环境里跑单测（🔴 单测一律注入 fake，不碰外网）。 */
interface SaltProvider {
    fun salt(): String
    fun available(): Boolean = salt().isNotBlank()
}

/** 生产实现：盐只来自构建期环境变量 `ARCO_CLOUD_SALT`（未配置 ⇒ 空串 ⇒ 云功能 disabled）。 */
class BuildConfigSaltProvider : SaltProvider {
    override fun salt(): String = BuildConfig.ARCO_CLOUD_SALT
}
