import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * 独立复验 arco-update.json + .sig：用**与 App 内置完全相同的公钥**和算法
 * （ECDSA P-256 / SHA256withECDSA，DER）、对**文件的原始字节**验签。
 *
 * <p>只看「签名程序说签好了」不算数——签名与验签是两段独立实现，必须交叉验证。
 * 用法：java VerifyUpdateManifest.java &lt;清单&gt; &lt;签名&gt;
 */
public final class VerifyUpdateManifest {
    // 与 ArcoConstants.UPDATE_PUBKEYS["k1"] 逐字一致
    private static final String PUB_K1 =
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEaxO78ObBUpRsgbJs74P7+KKu/4bQ7Tfr38UixcHx/FmviuBGQ9DMBHeRNnR6PYM0t4FuD5kfDMDKEob7Z0LZwg==";

    public static void main(String[] args) throws Exception {
        byte[] manifest = Files.readAllBytes(Path.of(args[0]));
        byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest(manifest);
        StringBuilder sb = new StringBuilder();
        for (byte b : hash) sb.append(String.format("%02x", b));

        byte[] sig = Base64.getMimeDecoder().decode(Files.readString(Path.of(args[1])).trim());
        byte[] spki = Base64.getDecoder().decode(PUB_K1);
        PublicKey key = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(spki));

        Signature v = Signature.getInstance("SHA256withECDSA");
        v.initVerify(key);
        v.update(manifest);
        boolean ok = v.verify(sig);

        System.out.println("清单字节数 = " + manifest.length);
        System.out.println("清单 SHA-256 = " + sb);
        System.out.println("签名 base64 = " + Files.readString(Path.of(args[1])).trim());
        System.out.println(ok ? "验签结果 = PASS" : "验签结果 = FAIL");
        if (!ok) System.exit(1);
    }
}
