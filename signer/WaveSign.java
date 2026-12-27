import com.android.apksig.ApkSigner;
import com.android.apksig.ApkVerifier;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;

class WaveSign {
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Provide a PKCS12 store path");
        var store = KeyStore.getInstance("PKCS12");
        var console = System.console();
        char[] pass = console != null ? console.readPassword("Keystore password: ") :
            Objects.requireNonNull(System.getenv("WAVE_TEST_PASS"), "Start from a terminal").toCharArray();
        try {
            try (var input = Files.newInputStream(Path.of(args[0]))) {
                store.load(input, pass);
            }
            var key = (PrivateKey)store.getKey("wave", pass);
            var cert = (X509Certificate)store.getCertificate("wave");
            if (key == null || cert == null) throw new KeyStoreException("Expected key alias: wave");
            var signer = new ApkSigner.SignerConfig.Builder("wave", key, List.of(cert)).build();
            var out = Path.of("WaveMusic-release.apk");
            var tmp = Files.createTempFile(Path.of("."), "WaveMusic-", ".apk");
            try {
                new ApkSigner.Builder(List.of(signer)).setInputApk(new File("app-release-unsigned.apk"))
                    .setOutputApk(tmp.toFile()).setV1SigningEnabled(false).setV2SigningEnabled(true)
                    .setV3SigningEnabled(true).setV4SigningEnabled(false).build().sign();
                var report = new ApkVerifier.Builder(tmp.toFile()).build().verify();
                if (!report.isVerified() || !report.getSignerCertificates().contains(cert))
                    throw new SecurityException("APK verification failed: " + report.getErrors());
                Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING);
                var hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(cert.getEncoded()));
                System.out.println("Verified: " + out.toAbsolutePath());
                System.out.println("Certificate SHA-256: " + hash);
                var previous = Path.of("previous.txt");
                if (Files.isRegularFile(previous) && !Files.readString(previous).toLowerCase(Locale.ROOT).contains(hash))
                    System.out.println("Different key from 0.7. Back up your data before switching.");
            } finally {
                Files.deleteIfExists(tmp);
            }
        } finally {
            Arrays.fill(pass, '\0');
        }
    }
}
