// SPDX-License-Identifier: GPL-3.0-or-later
package ro.cobrabm.fexdroid;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.Locale;
import java.util.stream.Stream;

public final class PortLitePackTest {
    private static final byte[] BAD = "not an archive".getBytes(StandardCharsets.US_ASCII);

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }

    private static int select(File root, Path file, String manifest) throws IOException {
        try (InputStream in = file == null ? new ByteArrayInputStream(BAD) : Files.newInputStream(file);
             InputStream spec = new ByteArrayInputStream(manifest.getBytes(StandardCharsets.US_ASCII))) {
            return PortLitePack.accept(root, in, spec);
        }
    }

    private static void reject(File root, Path file, String manifest, String reason) throws IOException {
        try {
            select(root, file, manifest);
            throw new AssertionError("Unexpected import success");
        } catch (IOException e) {
            if (!e.getMessage().contains(reason)) throw e;
        }
    }

    private static String sha(Path path) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[65536];
        try (InputStream in = Files.newInputStream(path)) {
            int n;
            while ((n = in.read(buf)) != -1) md.update(buf, 0, n);
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : md.digest()) hex.append(String.format(Locale.ROOT, "%02x", b & 255));
        return hex.toString();
    }

    private static void verify(File root, String manifest) throws Exception {
        check(PortLitePack.ready(root));
        Path live = root.toPath().resolve("ready");
        int count = 0;
        for (String line : manifest.split("\n")) {
            if (line.trim().isEmpty()) continue;
            String[] f = line.trim().split("\\s+");
            Path p = live.resolve(f[0]);
            check(Files.isRegularFile(p) && !Files.isSymbolicLink(p));
            check(Files.size(p) == Long.parseLong(f[2]) && sha(p).equals(f[1]));
            ++count;
        }
        check(count == 36);
        try (Stream<Path> files = Files.walk(root.toPath())) {
            check(files.filter(Files::isRegularFile).count() == 37); // only payload and marker
        }
        check(Files.isRegularFile(live.resolve("fsr4/notices/qnn/LICENSE.pdf")));
        check(Files.isRegularFile(live.resolve("fsr4/notices/qnn/NOTICE.txt")));
    }

    public static void main(String[] args) throws Exception {
        for (String part : new String[]{"SM8750P", "QTI SM8750P", "Qualcomm Technologies, Inc SM8750-AB"})
            check(PortLitePack.supportsV79(part,"other","other",null,null,null));
        for (String part : new String[]{"SM8750PRO", "SM87501", "SM8650 / SM8750P", "SM8850"})
            check(!PortLitePack.supportsV79(part,"Lenovo","Lenovo","TB322FC","elden",null));
        check(PortLitePack.supportsV79("unknown","Lenovo","Lenovo","Y700",null,null,
                                      "TB322FC_CN_OPEN_USER_Q00041.1_A17_ZUXOS_2.5.10.031_ST_261126"));
        check(!PortLitePack.supportsV79("unknown","Lenovo","Lenovo","Y700",null,null,"TB322FCX_CN"));
        check(PortLitePack.supportsV79("SM8750-AB","other","other",null,null,null));
        check(PortLitePack.supportsV79("Qualcomm SM8750","other","other",null,null,null));
        check(PortLitePack.supportsV79("Snapdragon 8 Elite","LENOVO","Lenovo","Lenovo TB322FC","x","y"));
        check(PortLitePack.supportsV79(null,"Lenovo","Lenovo","Y700","elden","x"));
        check(PortLitePack.supportsV79("unknown","LENOVO","Lenovo","x","y","TB322FC_PRC"));
        check(!PortLitePack.supportsV79("SM8650","Lenovo","Lenovo","TB322FC","elden","y"));
        check(!PortLitePack.supportsV79("SM87501","x","x","x","x","x"));
        check(!PortLitePack.supportsV79("unknown","Lenovo","Lenovo","Y700","TB321FU","sun"));
        check(!PortLitePack.supportsV79("unknown","other","other","TB322FC","elden","sun"));
        System.out.println("PASS: Lite SM8750 and Lenovo TB322FC eligibility, other devices excluded");
        Path apk = Paths.get(args[0]), aar = Paths.get(args[1]);
        String m = new String(Files.readAllBytes(Paths.get(args[2])), StandardCharsets.US_ASCII);
        Path tmp = Files.createTempDirectory("v79-test-");
        try {
            // Bundled paths match exactly the APK asset tree, no companion installation.
            Path models = Paths.get(args[3]);
            PortLitePack.Assets source = name -> Files.newInputStream(models.resolve(name));
            File standalone = tmp.resolve("qnn-only").toFile();
            try (InputStream pkg = Files.newInputStream(aar); InputStream spec = Files.newInputStream(Paths.get(args[2]))) {
                check(PortLitePack.acceptQnn(standalone, pkg, spec, source) == 0);
            }
            verify(standalone, m);
            File migrate = tmp.resolve("previous").toFile();
            check(select(migrate, aar, m) == 1);
            try (InputStream in = Files.newInputStream(Paths.get(args[2]))) {
                check(PortQnnFetch.download(migrate, in, source, (r,t) -> {throw new AssertionError();}) == 0);
            }
            verify(migrate, m);
            File broken = tmp.resolve("missing-shaders").toFile();
            try (InputStream pkg = Files.newInputStream(aar); InputStream spec = Files.newInputStream(Paths.get(args[2]))) {
                PortLitePack.acceptQnn(broken, pkg, spec, n -> new ByteArrayInputStream(BAD));
                throw new AssertionError("corrupt model accepted");
            } catch (IOException expected) { check(!PortLitePack.ready(broken)); }
            System.out.println("PASS: QNN-only import, 0.52 pending migration, both model tiers, rejected corrupt shaders");
            File root = tmp.resolve("model-first").toFile();
            check(!PortLitePack.ready(root));
            reject(root, null, m, "SHA-256");
            reject(root, null, m + "\n" + m, "manifest");
            reject(root, null, m.replace("lib/libQnnHtp.so", "../outside.so"), "manifest");
            check(!Files.exists(tmp.resolve("outside.so")));
            String badPatch = m.replaceFirst("(720_0000\\.spv\\s+\\S+\\s+\\S+\\s+)\\S+", "$1-1:42");
            reject(root, null, badPatch, "word");
            check(select(root, apk, m) == 2 && !PortLitePack.ready(root));
            reject(root, null, m, "SHA-256");
            String wrong = m.replaceFirst("[a-f0-9]{64}", "0".repeat(64));
            reject(root, aar, wrong, "member checksum");
            check(!PortLitePack.ready(root));
            try (Stream<Path> files = Files.list(root.toPath())) { check(files.count() == 1); }
            check(select(root, aar, m) == 0);
            verify(root, m);

            // Reimport cannot touch a working runtime, including already mapped libraries.
            Path lib = root.toPath().resolve("ready/lib/libQnnHtp.so");
            Path prior = tmp.resolve("prior.so");
            Files.createLink(prior, lib);
            check(select(root, aar, m) == 0 && Files.isSameFile(prior, lib));
            Path unexpected = lib.resolveSibling("unknown.so");
            Files.write(unexpected, BAD);
            check(!PortLitePack.ready(root));
            reject(root, aar, m, "unsafe Lite installation");
            check(Files.isSameFile(prior, lib));
            Files.delete(unexpected);
            check(PortLitePack.ready(root));

            File second = tmp.resolve("runtime-first").toFile();
            check(select(second, aar, m) == 1 && !PortLitePack.ready(second));
            Path pending = second.toPath().resolve("qnn.pending");
            Files.delete(pending);
            Files.write(pending, BAD);
            reject(second, apk, m, "Pending Lite archive checksum");
            check(!PortLitePack.ready(second));
            check(select(second, aar, m) == 1 && select(second, apk, m) == 0);
            verify(second, m);
            System.out.println("PASS: verified 36 V79 assets, both import orders, late corruption, " +
                               "path and word guards, atomic promotion and no library overwrite");
        } finally {
            try (Stream<Path> paths = Files.walk(tmp)) {
                for (Path p : paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new))
                    Files.deleteIfExists(p);
            }
        }
    }
}
