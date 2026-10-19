import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/**
 * 给 arco-update.json 生成**分离签名** arco-update.json.sig。
 *
 * <p>为什么用 JDK 单文件源码启动（{@code java SignUpdateManifest.java ...}）而不是 PowerShell：
 * Windows 自带的 PowerShell 5.1 跑在 .NET Framework 上，没有 {@code ECDsa.ImportFromPem}
 * （.NET 5+ 才有），要读 PEM 得自己拆 ASN.1。JDK 11+ 的单文件源码启动零依赖、本机现成可用。
 *
 * <p>🔴 签名对象必须是**要发布的那份字节**。四镜像（jsDelivr / gh-proxy / ghfast.top / ghproxy.net）
 * 会各自缓存/改写，所以：先签本地文件 → 再把**同一份文件原样**上传到四个位置 →
 * 用 {@code verify-update-manifest} 对每个镜像的实际字节复验一次。
 *
 * <p>用法：
 * <pre>
 *   set JAVA_HOME=C:/Users/oscur/.jdks/ms-21.0.12.1
 *   "%JAVA_HOME%/bin/java" .agent_work/SignUpdateManifest.java arco-update.json <私钥 PKCS#8 PEM>
 * </pre>
 */
public final class SignUpdateManifest {

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("用法: java SignUpdateManifest.java <清单文件> <私钥 PKCS#8 PEM>");
            System.exit(2);
        }
        Path manifest = Path.of(args[0]);
        byte[] data = Files.readAllBytes(manifest);

        String pem = Files.readString(Path.of(args[1]));
        String body = pem
                .replaceAll("-----BEGIN [A-Z ]+-----", "")
                .replaceAll("-----END [A-Z ]+-----", "")
                .replaceAll("\\s", "");
        byte[] pkcs8 = Base64.getDecoder().decode(body);

        KeyFactory keyFactory = KeyFactory.getInstance("EC");
        PrivateKey privateKey = keyFactory.generatePrivate(new PKCS8EncodedKeySpec(pkcs8));

        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(privateKey);
        signer.update(data);
        byte[] signature = signer.sign();

        Path out = Path.of(manifest.toString() + ".sig");
        // 单行 base64：客户端用 Base64.getMimeDecoder() 读，带换行也吃，但保持单行最省事。
        Files.writeString(out, Base64.getEncoder().encodeToString(signature));
        System.out.println("清单字节数 = " + data.length);
        System.out.println("已写出签名 = " + out.toAbsolutePath());
        System.out.println("🔴 记得把 signature 的单行 base64 附在 Release 说明里做留档，便于事后复核");
    }
}
