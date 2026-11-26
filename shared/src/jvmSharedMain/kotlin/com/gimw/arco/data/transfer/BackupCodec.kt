package com.gimw.arco.data.transfer

import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * `.arco` 备份容器编解码（R4 §6.2）：纯 JCA + kotlinx.serialization，无 Room/UI/网络。
 *
 * 容器布局（字节）：
 * ```
 * 0   8   magic "ARCOBK01"（后两位=容器版本）
 * 8   12  AES-GCM nonce（SecureRandom 每次随机）
 * 20  4   ciphertext 长度 N（big-endian）
 * 24  N   AES-256-GCM(payloadJson)，JCE 输出尾部含 16B tag
 * ```
 *
 * 🔴 安全档位自评（照 R4 §6.2，防后人误读为军用级加密）：
 * - ✅ 人类不可读：payload 全程密文。
 * - ✅ 机器不可分析：无结构明文标签可改——改动任一字节 ⇒ GCM tag 校验失败 ⇒ 拒绝导入。
 * - ✅ 防篡改后同步污染数据库：tag 失败即整文件拒绝，不存在半合法样本入库。
 * - ❌ 不防持有逆向能力者的定向构造：口令/KDF salt 均可从 APK 逆向恢复，
 *   与 CloudBase 盐同档——匹配 200 人小圈子威胁模型与「中等程度安全」要求。
 */
object BackupCodec {

    /** 容器 magic，后两位为容器格式版本。 */
    val MAGIC: ByteArray = "ARCOBK01".toByteArray(Charsets.US_ASCII)

    const val NONCE_LEN = 12
    const val LEN_FIELD_LEN = 4
    private const val GCM_TAG_BITS = 128
    private const val GCM_TAG_BYTES = 16

    /** 最小合法容器 = magic + nonce + len + 空明文时的 tag。 */
    const val MIN_BYTES = 8 + 12 + 4 + 16

    // 口令拆片拼接：仅编码层 obfuscation，提高取钥成本，不改变上文的安全档位。
    private val PASSPHRASE_PARTS = listOf("arco", "-backup-", "b6f2", "d41e", "8c07", "9a")
    private val KDF_SALT = "arco-backup-kdf-salt-v1".toByteArray(Charsets.UTF_8)
    private const val KDF_ITERATIONS = 100_000
    private const val KDF_KEY_BITS = 256

    // encodeDefaults=true：schema 字段与 MatchEntity 的 source/fetchedByUid 必须显式落盘，
    // 不能依赖 decode 侧默认值（v1 旧备份曾省略 schema，靠默认 1 兜底）。
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val secureRandom = SecureRandom()

    sealed class BackupException(message: String) : Exception(message)

    /** magic 不匹配：不是本应用导出的容器。 */
    class BadMagicException : BackupException("文件头不匹配，非本应用导出文件")

    /** schema 版本闸拒绝：过新（需升级应用）或过旧（格式已废弃）。 */
    class UnsupportedVersionException(val schema: Int) :
        BackupException("备份数据版本 $schema 不支持（当前支持版本 $SCHEMA_CURRENT）")

    /** GCM tag / 长度自洽 / JSON 解析任一失败：密文被篡改，或并非本容器。 */
    class TamperedOrNotOursException :
        BackupException("文件损坏或非法：解密校验未通过")

    fun encode(payload: BackupPayload): ByteArray =
        encodePlaintext(json.encodeToString(BackupPayload.serializer(), payload))

    /** 同模块测试/迁移工具：把任意明文 JSON 封进 v1 容器（用于构造旧版样本）。 */
    internal fun encodePlaintext(plaintext: String): ByteArray {
        val bytes = plaintext.toByteArray(Charsets.UTF_8)
        val nonce = ByteArray(NONCE_LEN).also(secureRandom::nextBytes)
        val ciphertext = aesGcm(Cipher.ENCRYPT_MODE, nonce).doFinal(bytes)

        val out = ByteBuffer.allocate(MAGIC.size + nonce.size + LEN_FIELD_LEN + ciphertext.size)
        out.put(MAGIC).put(nonce).putInt(ciphertext.size).put(ciphertext)
        return out.array()
    }

    /**
     * 校验链（R4 §6.2）：长度 → magic → 长度自洽 → GCM 解密 → JSON → schema 版本闸。
     * 任何一条不过即抛 [BackupException]，且失败原因不外泄原文。
     */
    fun decode(bytes: ByteArray): BackupPayload {
        if (bytes.size < MIN_BYTES) throw TamperedOrNotOursException()

        // 🔴 不用 ByteBuffer.put 链：Kotlin 会把 dst.put(src) 解析到 ByteArray 扩展拷贝，静默改写源数组。
        val magic = bytes.copyOfRange(0, MAGIC.size)
        if (!magic.contentEquals(MAGIC)) throw BadMagicException()
        val nonce = bytes.copyOfRange(MAGIC.size, MAGIC.size + NONCE_LEN)

        val len = ByteBuffer.wrap(bytes, MAGIC.size + NONCE_LEN, LEN_FIELD_LEN).int
        if (len < GCM_TAG_BYTES || MAGIC.size + NONCE_LEN + LEN_FIELD_LEN + len.toLong() != bytes.size.toLong()) {
            throw TamperedOrNotOursException()
        }

        val ciphertext = bytes.copyOfRange(MAGIC.size + NONCE_LEN + LEN_FIELD_LEN, bytes.size)
        val plaintext = try {
            aesGcm(Cipher.DECRYPT_MODE, nonce).doFinal(ciphertext)
        } catch (e: Exception) {
            throw TamperedOrNotOursException()
        }

        val root = try {
            json.parseToJsonElement(String(plaintext, Charsets.UTF_8)) as? JsonObject
                ?: throw TamperedOrNotOursException()
        } catch (e: TamperedOrNotOursException) {
            throw e
        } catch (e: Exception) {
            throw TamperedOrNotOursException()
        }
        // 🔴 旧 App 的 Json 未开 encodeDefaults ⇒ 历史备份可能**没有 schema 字段**；
        //    按 v1 兼容模型解析（旧备份本来就是 v1）。
        val schema = root["schema"]?.jsonPrimitive?.intOrNull ?: 1
        val payload = try {
            when (schema) {
                // v1 旧备份：匹配 rawKv 兼容模型，导入时一次性还原 source。
                1 -> json.decodeFromJsonElement(LegacyBackupPayloadV1.serializer(), root).toPayload()
                SCHEMA_CURRENT -> json.decodeFromJsonElement(BackupPayload.serializer(), root)
                else -> throw UnsupportedVersionException(schema ?: -1)
            }
        } catch (e: UnsupportedVersionException) {
            throw e
        } catch (e: Exception) {
            throw TamperedOrNotOursException()
        }

        if (payload.schema != SCHEMA_CURRENT) throw UnsupportedVersionException(payload.schema)
        return payload
    }

    private fun aesGcm(mode: Int, nonce: ByteArray): Cipher {
        val key = deriveKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(mode, key, GCMParameterSpec(GCM_TAG_BITS, nonce))
        return cipher
    }

    private fun deriveKey(): SecretKeySpec {
        val spec = PBEKeySpec(PASSPHRASE_PARTS.joinToString("").toCharArray(), KDF_SALT, KDF_ITERATIONS, KDF_KEY_BITS)
        val encoded = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(encoded, "AES")
    }
}
