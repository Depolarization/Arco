package com.gimw.arco.data.update

import com.gimw.arco.domain.ArcoConstants
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **线上真实字节**的验签回归（2026-10-19）。
 *
 * 为什么需要它：其它用例都是「用现生成的测试密钥对自签自验」，只能证明算法接对了，
 * **不能证明内置公钥与线上发布的那份签名是一对**。公钥写错一个字符、私钥换了没重签、
 * 清单被编辑器改过空白 —— 这三种事故都会让线上客户端永远「查不到更新」，而自签自验的用例**全绿**。
 *
 * 夹具来源：`arco-update.json`（673 B，`main` 上的原文）与其分离签名 `arco-update.json.sig`，
 * 由 `.agent_work/SignUpdateManifest.java` + K1 私钥生成，openssl 复验 `Verified OK`。
 *
 * 🔴 发布新清单后**必须同步更新这两个常量**，否则本用例会红 —— 这是故意的：
 *    它强制「改清单的人必须重新签一次」。
 */
class UpdateManifestLiveFixtureTest {

    /** `main` 分支 arco-update.json 的原文（base64，避免编辑器改空白/换行）。 */
    private val manifestB64 =
        "ewogICJ2ZXJzaW9uTmFtZSI6ICIxLjAuMCIsCiAgInZlcnNpb25Db2RlIjogMywKICAiZm9yY2UiOiBmYWxzZSwKICAiYm9keSI6ICIx" +
            "LjAuMCDmraPlvI/pppblj5HvvJrmuLjnjqnnu5/orqEgwrcg6YCQ5bGA6K6w5b2VIMK3IOauteS9jeaOqOeulyDCtyDkupHnq6/lpIfk" +
            "u73kuI7mjaLmnLrmgaLlpI0gwrcg5pWw5o2u5a+85Ye65a+85YWlIMK3IOWQjOeOqeiAheafpeivouOAgua1i+ivleeJiOaVsOaNruW3" +
            "sua4heaho++8jOacrOWcsOaVsOaNruiHquWKqOe7p+aJv++8m+WmguaJk+S4jeW8gOS4i+i9vemTvuaOpeivt+iBlOezu+WIhuWPkeiA" +
            "heOAgiIsCiAgImxpbmtzIjogWwogICAgeyJwbGF0Zm9ybSI6ICJhbmRyb2lkIiwgImxhYmVsIjogIuWuieWNk+eJiOS4i+i9ve+8iOmV" +
            "nOWDj++8iSIsICJ1cmwiOiAiaHR0cHM6Ly9naHByb3h5Lm5ldC9odHRwczovL2dpdGh1Yi5jb20vRGVwb2xhcml6YXRpb24vQXJjby9y" +
            "ZWxlYXNlcy9kb3dubG9hZC92MS4wLjAvQXJjby0xLjAuMC5hcGsifSwKICAgIHsicGxhdGZvcm0iOiAiYW5kcm9pZCIsICJsYWJlbCI6" +
            "ICLlronljZPniYjkuIvovb3vvIjlrpjmlrnvvIkiLCAidXJsIjogImh0dHBzOi8vZ2l0aHViLmNvbS9EZXBvbGFyaXphdGlvbi9BcmNv" +
            "L3JlbGVhc2VzL2Rvd25sb2FkL3YxLjAuMC9BcmNvLTEuMC4wLmFwayJ9CiAgXQp9Cg=="

    /** 对应的分离签名（base64 的 DER）。 */
    private val signatureB64 =
        "MEQCIB5f3H1kjUhvIIB3Cnq7utOpsqy/BbMReuTc7NlHaFenAiAX71jCHG8acHySIjpO2kTIm4s5P62P9ocBJbTbfZTO4Q=="

    @Test
    fun `live manifest verifies against the built-in k1 public key`() {
        val raw = Base64.getDecoder().decode(manifestB64)
        val signature = Base64.getDecoder().decode(signatureB64)

        assertEquals("夹具必须是 main 上那份 673 字节的原文", 673, raw.size)

        var matched: String? = null
        for ((keyId, pubB64) in ArcoConstants.UPDATE_PUBKEYS) {
            val publicKey = KeyFactory.getInstance("EC")
                .generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(pubB64)))
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(publicKey)
            verifier.update(raw)
            if (verifier.verify(signature)) {
                matched = keyId
                break
            }
        }

        assertEquals("线上签名必须能被内置公钥验过（keyId 命中）", ArcoConstants.UPDATE_DEFAULT_KEY_ID, matched)
    }

    /** 反例：清单被改一个字节就必须验不过（证明这条回归真的有鉴别力，不是恒真）。 */
    @Test
    fun `tampered manifest fails verification`() {
        val raw = Base64.getDecoder().decode(manifestB64).copyOf()
        raw[raw.size - 2] = (raw[raw.size - 2].toInt() xor 0x01).toByte() // 改最后一个字节的一个 bit
        val signature = Base64.getDecoder().decode(signatureB64)

        val publicKey = KeyFactory.getInstance("EC")
            .generatePublic(
                X509EncodedKeySpec(
                    Base64.getDecoder().decode(ArcoConstants.UPDATE_PUBKEYS.getValue(ArcoConstants.UPDATE_DEFAULT_KEY_ID)),
                ),
            )
        val verifier = Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(publicKey)
        verifier.update(raw)
        assertTrue("篡改后必须验签失败", !verifier.verify(signature))
    }
}
