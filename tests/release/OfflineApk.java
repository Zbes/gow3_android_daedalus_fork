import com.android.apksig.ApkSigner;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.*;

/**
 * Use Android SDK apksig on a builder with only the public certificate.
 * The release owner signs the SDK's specific v3 signing request offline.
 * Neither the release key nor any credential belongs in Actions or Git.
 */
public final class OfflineApk {
    private static X509Certificate cert;
    private static byte[] request, reply;
    private static final String ALGORITHM = "SHA256withRSA";
    public static final class Handle implements PrivateKey {
        public String getAlgorithm() { return "RSA"; }
        public String getFormat() { return null; }
        public byte[] getEncoded() { return null; }
    }
    public static final class SigningProvider extends Provider {
        SigningProvider() {
            super("OfflineRelease", "1.0", "Offline APK signature exchange");
            put("Signature." + ALGORITHM, OfflineSignature.class.getName());
            put("Signature." + ALGORITHM + " SupportedKeyClasses", Handle.class.getName());
        }
    }
    public static final class OfflineSignature extends SignatureSpi {
        private final ByteArrayOutputStream data = new ByteArrayOutputStream();
        protected void engineInitSign(PrivateKey handle) throws InvalidKeyException {
            if (!(handle instanceof Handle)) throw new InvalidKeyException();
            data.reset();
        }
        protected void engineUpdate(byte b) { data.write(b); }
        protected void engineUpdate(byte[] b,int off,int len) { data.write(b,off,len); }
        protected byte[] engineSign() throws SignatureException {
            if (request != null) throw new SignatureException("Expected a single Android v3 signer");
            request = data.toByteArray();
            if (reply == null) throw new SignatureException("Offline approval pending");
            try {
                Signature verify = Signature.getInstance(ALGORITHM, "SunRsaSign");
                verify.initVerify(cert);
                verify.update(request);
                if (!verify.verify(reply)) throw new SignatureException("Certificate or request mismatch");
                return reply.clone();
            } catch (GeneralSecurityException e) {
                throw new SignatureException(e);
            }
        }
        protected void engineInitVerify(PublicKey k) throws InvalidKeyException { throw new InvalidKeyException(); }
        protected boolean engineVerify(byte[] b) throws SignatureException { throw new SignatureException(); }
        protected Object engineGetParameter(String p) { throw new UnsupportedOperationException(); }
        protected void engineSetParameter(String p, Object v) { throw new UnsupportedOperationException(); }
    }
    public static void main(String[] args) throws Exception {
        if (args.length != 3 && args.length != 4) throw new IllegalArgumentException("certificate inputAPK outputAPK [signature]");
        try (InputStream in=Files.newInputStream(Path.of(args[0]))) {
            cert=(X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(in);
        }
        cert.checkValidity();
        if (args.length==4) reply = Base64.getDecoder().decode(Files.readString(Path.of(args[3])).trim());
        Security.insertProviderAt(new SigningProvider(), 1);
        try {
            ApkSigner.SignerConfig cfg = new ApkSigner.SignerConfig.Builder("release",new Handle(),List.of(cert)).build();
            ApkSigner signer = new ApkSigner.Builder(List.of(cfg))
                .setInputApk(new File(args[1])).setOutputApk(new File(args[2]))
                .setMinSdkVersion(30).setV1SigningEnabled(false).setV2SigningEnabled(false)
                .setV3SigningEnabled(true).setV4SigningEnabled(false)
                .setOtherSignersSignaturesPreserved(false).build();
            signer.sign();
            if (reply==null || request==null) throw new IllegalStateException("Offline signing not performed");
            System.out.println("PASS: Android SDK accepted the release signature");
        } catch (Exception error) {
            if (request==null || reply!=null) throw error;
            System.out.println("ANDROID_V3_SHA256_RSA=" + Base64.getEncoder().encodeToString(request));
            Files.deleteIfExists(Path.of(args[2]));
        } finally {
            Security.removeProvider("OfflineRelease");
        }
    }
}
