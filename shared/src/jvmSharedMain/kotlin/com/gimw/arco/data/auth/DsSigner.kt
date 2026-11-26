package com.gimw.arco.data.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

/**
 * 米游社官方客户端请求签名（`DS` 头）。
 *
 * 为什么必须有它：本工程换取 ugc_token 的**唯一已验证可用**链路，是官方 App 侧的
 * 「App 版扫码 → stoken → genAuthKey → ugc_token」；其中 App 版扫码（`/app/createQRLogin`）
 * 与 `genAuthKey` / `ugc_token` 三处，实测可用样本都带了 `DS` 头。
 * 网页版扫码链路（`/web/createQRLogin`）虽然不需要 DS，但它**不下发 stoken**
 * （实测样本 10 条 Set-Cookie 里 `stoken` 缺席），拿不到 stoken 就换不出 ugc_token ——
 * 这正是「扫码一直显示登录失败：服务返回错误码 -100」的根因。
 *
 * 算法（与官方客户端一致，取自本工程已实测可用的换票脚本）：
 * - DS1：`"<t>,<r>,<md5hex("salt=<salt>&t=<t>&r=<r>")>"`，`t` 为秒级时间戳，`r` 为 6 位随机字母数字。
 * - DS2：`"<t>,<r>,<md5hex("salt=<salt>&t=<t>&r=<r>&b=<body>&q=<query>")>"`，
 *   `r` 为 `100001..200000` 的随机整数，`b` 为请求体原文，`q` 为查询串。
 *
 * ⚠️ 未经实测的部分：`<salt>` 与客户端版本号绑定。这里固定为**实测可用样本**所用的那一组
 * （App `2.71.1` 的 `ct=2` salt + 跨版本不变的 `ct=5` salt）。若某天官方轮换 salt，
 * 表现为 `genAuthKey` / `ugc_token` 返回签名类错误码，届时需按新版本重新取值 ——
 * 本类只做如实失败，绝不伪造成功。
 *
 * 安全边界：`DS` 是请求签名，不是凭据；本类不接收、不产出、不记录任何凭据值。
 */
internal object DsSigner {

    /** App 端 `ct=2` 的 salt（实测可用样本：App 版本 2.71.1）。 */
    const val SALT_APP_CT2 = "rtvTthKxEyreVXQCnhluFgLXPOFKPHlA"

    /** `ct=5` 的 salt，官方长期未变（实测可用样本）。 */
    const val SALT_CT5 = "xV8v4Qu54lUKrEYFZkJhB8cuOh9Asafs"

    /**
     * 米游社 2.118.1 passport SDK 的 DS salt（从安装包反汇编取值 + 真机请求实测通过）。
     *
     * 用途只有一个：`passport-api.mihoyo.com/account/ma-cn-session/app/exchange`
     * （stoken → V1 `cookie_token`）。与上面两组盐**不可混用**：那两组属于 QR/UGC 链路，
     * 换 token 端点校验的是 passport SDK 这一组（错盐会被服务端拒答）。
     */
    const val SALT_PASSPORT_SDK = "JwYDpKvLj6MrMqqYU6jTKF17KNO2PXoS"

    private const val ALNUM = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
    private const val RANDOM_LEN = 6
    private const val RANDOM_INT_MIN = 100_001
    private const val RANDOM_INT_MAX = 200_000

    private val random = SecureRandom()

    /** DS1：用于无 body 或 body 不参与签名的端点（App 版扫码、genAuthKey）。 */
    fun ds1(salt: String, nowSec: Long = System.currentTimeMillis() / 1000L): String {
        val r = randomAlnum()
        return "$nowSec,$r,${md5Hex("salt=$salt&t=$nowSec&r=$r")}"
    }

    /**
     * DS2：用于查询串参与签名的端点（ugc_token）。
     * [query] 必须与**实际发出的查询串逐字符相同**，否则服务端签名校验会失败。
     */
    fun ds2(
        salt: String,
        body: String = "",
        query: String = "",
        nowSec: Long = System.currentTimeMillis() / 1000L,
    ): String {
        val r = RANDOM_INT_MIN + random.nextInt(RANDOM_INT_MAX - RANDOM_INT_MIN + 1)
        return "$nowSec,$r,${md5Hex("salt=$salt&t=$nowSec&r=$r&b=$body&q=$query")}"
    }

    /**
     * passport SDK 的 DS2 变体：`r` 是 6 位字母数字（DS1 形态），摘要仍覆盖 body 且 `q` 固定为空。
     *
     * 与 [ds2] 的差别**只有 `r` 的形态**：UGC/QR 链路的 DS2 用 100001..200000 的整数，
     * passport SDK 反汇编实现用的是 6 位字母数字。该端点实测只接受后者形态的签名输入，
     * 因此另开一个函数而不是给 [ds2] 加开关，避免调用方误用错盐/错随机形态。
     *
     * [body] 必须是**实际发出的那段 JSON 原文**（本工程由 [buildCookieTokenExchangeBody] 生成），
     * 逐字符一致，否则签名校验失败。
     */
    fun ds2Passport(
        body: String,
        nowSec: Long = System.currentTimeMillis() / 1000L,
        r: String = randomAlnum(),
    ): String = "$nowSec,$r,${md5Hex("salt=$SALT_PASSPORT_SDK&t=$nowSec&r=$r&b=$body&q=")}"

    private fun randomAlnum(): String {
        val sb = StringBuilder(RANDOM_LEN)
        repeat(RANDOM_LEN) { sb.append(ALNUM[random.nextInt(ALNUM.length)]) }
        return sb.toString()
    }

    private fun md5Hex(text: String): String =
        MessageDigest.getInstance("MD5")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { String.format(Locale.US, "%02x", it.toInt() and 0xFF) }
}
