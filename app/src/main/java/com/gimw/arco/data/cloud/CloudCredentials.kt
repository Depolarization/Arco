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
 * 云密码 = `"Aa1" + base32(HmacSHA256(salt, gameUid)).take(29)`（总长 32）。
 *
 * 🔴 现场实证（2026-10-08，§12.5.3）：CloudBase 控制台新建用户的密码策略要求
 * 「小写 / 大写 / 数字 / 特殊符」四类至少含三类、8–32 位、不得以特殊符开头。
 * 原规格公式 `base32(HMAC).take(32)` 只含大写+数字两类，无法创建用户
 * （用户已裁决加固定前缀）。前缀 `Aa1` 补齐小写+数字两类，其余 29 位仍取自
 * Base32 HMAC，确定性、跨设备可复现的性质完全不变。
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
    return PASSWORD_PREFIX + base32Encode(raw).take(SECRET_LENGTH)
}

// 🔴 前缀不是装饰：CloudBase 密码策略要求四类字符至少含三类（见上）。
private const val PASSWORD_PREFIX = "Aa1"
private const val SECRET_LENGTH = 29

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
