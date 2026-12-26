// SPDX-License-Identifier: GPL-3.0-or-later
package ro.cobrabm.fexdroid;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

/** Offline SM8750 import. The host supplies a private directory and a manifest
 * from the signed launcher. Neither archive is installed or loaded as code. */
public final class PortLitePack {
    // Some Lenovo firmware exposes only a marketing name or "unknown" as
    // SOC_MODEL. Match the exact Y700 Gen 4 product, never the entire Y700 line.
    // An import still requires the manifest and a successful runtime HTP probe.
    static boolean supportsV79(String soc, String manufacturer, String brand,
                               String model, String device, String product) {
        return supportsV79(soc, manufacturer, brand, model, device, product, null);
    }

    static boolean supportsV79(String soc, String manufacturer, String brand,
                               String model, String device, String product, String display) {
        String chip = soc == null ? "" : soc.trim().toUpperCase(Locale.ROOT);
        // Accept qualified firmware strings such as "QTI SM8750P". A conflicting
        // or longer part number always wins over marketing names and build IDs.
        java.util.regex.Matcher ids = java.util.regex.Pattern
                .compile("(?<![A-Z0-9])SM[0-9]{4,}[A-Z0-9]*").matcher(chip);
        boolean found = false;
        while (ids.find()) {
            if (!ids.group().equals("SM8750") && !ids.group().equals("SM8750P")) return false;
            found = true;
        }
        if (found) return true;
        if (!("lenovo".equalsIgnoreCase(manufacturer) || "lenovo".equalsIgnoreCase(brand)))
            return false;
        for (String value : new String[]{model, device, product, display}) {
            if (value != null && value.trim().toUpperCase(Locale.ROOT)
                    .matches("(?:LENOVO[ _-]*)?(?:TB322FC|ELDEN)(?:[ _-](?:PRC|ROW|CN|WIFI)(?:[ _-][A-Z0-9._-]+)?)?"))
                return true;
        }
        return false;
    }
    private PortLitePack() {}

    // Same inputs and output digests as tools/android/bionic/stage_lite.py.
    private static final String MODEL = "85d43fd29b74858023ba9391edc9242235b97c7ef220498aaf0577079b17c96d";
    private static final String QNN = "02fb79bc70368e86a27c4d26f54cb030f51575f18ee1cc9bd5f2fdf195b30f6c";
    private static final String FULL = "8b5a74ef6d12cc28a7607e79c9302e5655e70cb1bfd846c863d0eac7eed09a7b";
    private static final String SMALL = "bbc15e3da4f53acb467e13469447fdc75a57eef220149caf40fc6430eb797485";
    private static final String TIER = "fsr4/fsr412_lite/";
    private static final byte[] MARKER = (MODEL + "\n" + QNN + "\n").getBytes(StandardCharsets.US_ASCII);
    private static final int MAX_FILE = 128 << 20;
    private static final int MAX_TOTAL = 512 << 20;
    private static final int BLOCK = 65536;

    // Only these constants may select a destination or source, never a ZIP path
    // or an arbitrary manifest name. Open the original again for the small tier.
    private static Map<String,String> entries() {
        Map<String,String> map = new TreeMap<>();
        for (String prefix : new String[]{"", "720_"}) {
            for (int n = 0; n <= 13; n++) {
                if (n == 11 || n == 12) continue;
                String name = String.format(Locale.ROOT, "%04d.spv", n);
                map.put(TIER + prefix + name, "assets/" + TIER + name);
            }
            for (String name : new String[]{"fsr412_lite_zc_i8.wpack", "fsr412_lite_zc_s8.wpack"})
                map.put(TIER + prefix + name, "assets/" + TIER + name);
        }
        map.put(TIER + "weights.bin", "assets/" + TIER + "weights.bin");
        for (String name : new String[]{"libQnnHtp.so", "libQnnSystem.so", "libQnnHtpPrepare.so",
                                         "libQnnHtpV79Stub.so", "libQnnHtpV79Skel.so"}) {
            map.put((name.endsWith("Skel.so") ? "fsr4/adsp/" : "lib/") + name, "jni/arm64-v8a/" + name);
        }
        for (String name : new String[]{"LICENSE.pdf", "NOTICE.txt"})
            map.put("fsr4/notices/qnn/" + name, name);
        return map;
    }
    private static final Map<String,String> ENTRIES = entries();

    private static void require(boolean ok, String reason) throws IOException {
        if (!ok) throw new IOException(reason);
    }

    private static MessageDigest sha() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    private static String hex(MessageDigest sha) {
        StringBuilder s = new StringBuilder(64);
        for (byte b : sha.digest()) {
            s.append(Character.forDigit((b >>> 4) & 15, 16));
            s.append(Character.forDigit(b & 15, 16));
        }
        return s.toString();
    }

    private static String copy(InputStream in, OutputStream out, long limit) throws IOException {
        MessageDigest hash = sha();
        byte[] buf = new byte[BLOCK];
        long total = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            total += n;
            require(n > 0 && total <= limit, "Invalid Lite input size");
            hash.update(buf, 0, n);
            if (out != null) out.write(buf, 0, n);
        }
        require(total > 0, "Empty Lite input");
        return hex(hash);
    }

    private static final class Member {
        final String digest;
        final int size;
        final TreeMap<Integer,Integer> changes = new TreeMap<>();

        Member(String[] fields) throws IOException {
            digest = fields[1];
            size = Integer.parseInt(fields[2]);
            require(digest.matches("[a-f0-9]{64}") && size > 0 && size <= MAX_FILE, "Invalid Lite entry");
            if (!fields[3].equals("-")) {
                require(fields[0].startsWith(TIER + "720_"), "Unexpected patch target");
                for (String pair : fields[3].split(",", -1)) {
                    String[] parts = pair.split(":", -1);
                    require(parts.length == 2, "Invalid Lite patch");
                    int pos = Integer.parseInt(parts[0]);
                    long word = Long.parseLong(parts[1]);
                    require(pos >= 0 && (pos & 3) == 0 && pos <= size - 4 &&
                            word >= 0 && word <= 0xffff_ffffL && changes.put(pos, (int)word) == null,
                            "Invalid Lite word");
                }
            }
        }
    }

    private static Map<String,Member> parse(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        copy(in, out, 256 << 10);
        Map<String,Member> files = new HashMap<>();
        long total = 0;
        try {
            for (String line : out.toString("US-ASCII").split("\n")) {
                if (line.trim().isEmpty()) continue;
                String[] f = line.trim().split("\\s+");
                require(f.length == 4 && ENTRIES.containsKey(f[0]) && !files.containsKey(f[0]),
                        "Invalid Lite manifest");
                Member member = new Member(f);
                total += member.size;
                require(total <= MAX_TOTAL, "Lite pack too large");
                files.put(f[0], member);
            }
        } catch (NumberFormatException bad) {
            throw new IOException("Invalid Lite manifest number", bad);
        }
        require(files.size() == 36 && files.keySet().equals(ENTRIES.keySet()), "Incomplete Lite manifest");
        return files;
    }

    public interface Assets {
        InputStream open(String name) throws IOException;
    }

    private static void extract(ZipFile archive, String name, Path path, Member member,
                                MessageDigest tier) throws IOException {
        ZipEntry entry = archive.getEntry(name);
        require(entry != null && !entry.isDirectory() && entry.getSize() == member.size,
                "Missing or unexpected Lite member");
        writeMember(archive.getInputStream(entry), path, member, tier);
    }

    private static void writeMember(InputStream input, Path path, Member member,
                                    MessageDigest tier) throws IOException {
        try (DataInputStream in = new DataInputStream(input)) {
            Files.createDirectories(path.getParent());
            MessageDigest hash = sha();
            byte[] block = new byte[BLOCK];
            ByteBuffer words = ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN);
            try (OutputStream out = Files.newOutputStream(path, CREATE_NEW)) {
                // Keep only this writer's open descriptor. The promoted libraries
                // must never be writable, even on first load.
                require(path.toFile().setReadOnly(), "Cannot protect Lite member");
                for (int offset = 0; offset < member.size; offset += BLOCK) {
                    int n = Math.min(BLOCK, member.size - offset);
                    in.readFully(block, 0, n);
                    for (Map.Entry<Integer,Integer> m : member.changes.subMap(offset, offset + n).entrySet())
                        words.putInt(m.getKey() - offset, m.getValue());
                    hash.update(block, 0, n);
                    if (tier != null) tier.update(block, 0, n);
                    out.write(block, 0, n);
                }
                require(in.read() == -1 && hex(hash).equals(member.digest), "Lite member checksum mismatch");
            }
        }
    }

    private static void unpack(Path model, Path runtime, Path stage, Assets assets,
                               Map<String,Member> files) throws IOException {
        MessageDigest full = sha(), small = sha();
        try (ZipFile apk = assets == null ? new ZipFile(model.toFile()) : null; ZipFile aar = new ZipFile(runtime.toFile())) {
            for (Map.Entry<String,String> item : ENTRIES.entrySet()) {
                String dest = item.getKey();
                boolean asset = dest.startsWith(TIER);
                MessageDigest tier = !asset ? null : dest.startsWith(TIER + "720_") ? small : full;
                if (asset && assets != null)
                    writeMember(assets.open(item.getValue().substring("assets/".length())),
                            stage.resolve(dest), files.get(dest), tier);
                else
                    extract(asset ? apk : aar, item.getValue(), stage.resolve(dest), files.get(dest), tier);
            }
        }
        require(hex(full).equals(FULL) && hex(small).equals(SMALL), "Unexpected Lite tiers");
        Files.write(stage.resolve("complete"), MARKER, CREATE_NEW);
    }

    /** Quick availability check. Archives are hashed on import, not on the UI thread. */
    public static boolean ready(File root) {
        Path dir = root.toPath().resolve("ready");
        try {
            if (!Files.isDirectory(root.toPath(), NOFOLLOW_LINKS) ||
                !Files.isDirectory(dir, NOFOLLOW_LINKS)) return false;
            Path marker = dir.resolve("complete");
            if (!Files.isRegularFile(marker, NOFOLLOW_LINKS) || Files.size(marker) != MARKER.length ||
                !Arrays.equals(Files.readAllBytes(marker), MARKER)) return false;
            for (String folder : new String[]{"lib","fsr4","fsr4/fsr412_lite","fsr4/adsp",
                                               "fsr4/notices","fsr4/notices/qnn"})
                if (!Files.isDirectory(dir.resolve(folder), NOFOLLOW_LINKS)) return false;
            // Do not add a directory with extra shared libraries to the loader search path.
            for (String folder : new String[]{"lib","fsr4/adsp"}) {
                String[] members = dir.resolve(folder).toFile().list();
                if (members == null) return false;
                for (String name : members)
                    if (!ENTRIES.containsKey(folder + "/" + name)) return false;
            }
            for (String name : ENTRIES.keySet()) {
                Path p = dir.resolve(name);
                if (!Files.isRegularFile(p, NOFOLLOW_LINKS) || Files.size(p) == 0) return false;
            }
            return true;
        } catch (IOException | SecurityException inaccessible) {
            return false;
        }
    }

    private static void removeStage(Path stage) throws IOException {
        Files.walkFileTree(stage, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult visitFile(Path path, BasicFileAttributes attrs)
                    throws IOException {
                Files.delete(path);
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path dir, IOException error)
                    throws IOException {
                if (error != null) throw error;
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    static boolean hasPendingQnn(File root) {
        return Files.isRegularFile(root.toPath().resolve("qnn.pending"), NOFOLLOW_LINKS);
    }

    /** Complete an offline QNN-first import from a previous version. */
    static synchronized int resumeQnn(File root, InputStream manifest, Assets assets) throws IOException {
        Path dir = root.toPath(), pending = dir.resolve("qnn.pending");
        require(assets != null && Files.isDirectory(dir, NOFOLLOW_LINKS)
                && hasPendingQnn(root), "Missing QNN");
        try (InputStream in = Files.newInputStream(pending)) {
            if (!copy(in, null, 1L << 30).equals(QNN)) {
                Files.delete(pending);
                throw new IOException("Pending Lite archive checksum mismatch");
            }
        }
        if (!ready(root)) installBundled(dir, pending, manifest, assets);
        Files.deleteIfExists(pending);
        return 0;
    }

    private static void installBundled(Path dir, Path runtime, InputStream manifest,
                                       Assets assets) throws IOException {
        Map<String,Member> files = parse(manifest);
        Path live = dir.resolve("ready");
        require(!Files.exists(live, NOFOLLOW_LINKS), "Incomplete or unsafe Lite installation");
        Path stage = Files.createTempDirectory(dir, "install-");
        try {
            unpack(null, runtime, stage, assets, files);
            Files.move(stage, live, ATOMIC_MOVE);
        } finally {
            if (Files.exists(stage, NOFOLLOW_LINKS)) removeStage(stage);
        }
        // Inputs selected on earlier versions belong to the app's staging directory.
        Files.deleteIfExists(dir.resolve("model.pending"));
        Files.deleteIfExists(dir.resolve("qnn.pending"));
    }

    public static synchronized int acceptQnn(File root, InputStream input, InputStream manifest,
                                             Assets assets) throws IOException {
        return acceptInternal(root, input, manifest, assets, true);
    }

    /** Call from an I/O worker. Caller owns both streams. Returns 1 for missing
     * model APK, 2 for missing QNN AAR, 0 after the atomic promotion. */
    public static synchronized int accept(File root, InputStream input, InputStream manifest)
            throws IOException {
        return acceptInternal(root, input, manifest, null, false);
    }

    private static int acceptInternal(File root, InputStream input, InputStream manifest,
                                      Assets assets, boolean qnnOnly) throws IOException {
        Path dir = root.toPath();
        Files.createDirectories(dir);
        require(Files.isDirectory(dir, NOFOLLOW_LINKS), "Unsafe Lite directory");
        Map<String,Member> files = assets == null ? parse(manifest) : null;
        Path live = dir.resolve("ready");
        Path incoming = Files.createTempFile(dir, "lite-", ".part");
        try {
            String digest;
            try (OutputStream out = Files.newOutputStream(incoming)) {
                require(incoming.toFile().setReadOnly(), "Cannot protect local archive");
                digest = copy(input, out, 1L << 30);
            }
            boolean model = MODEL.equals(digest);
            require((!qnnOnly && model) || QNN.equals(digest), "Unknown Lite file SHA-256");
            if (ready(root)) return 0;
            if (assets != null) {
                installBundled(dir, incoming, manifest, assets);
                return 0;
            }
            require(!Files.exists(live, NOFOLLOW_LINKS), "Incomplete or unsafe Lite installation");
            Path pending = dir.resolve(model ? "qnn.pending" : "model.pending");
            if (!Files.exists(pending, NOFOLLOW_LINKS)) {
                // Re-selecting the same input can replace only its private
                // pending archive. No files in a promoted pack change here.
                Files.move(incoming, dir.resolve(model ? "model.pending" : "qnn.pending"), ATOMIC_MOVE);
                return model ? 2 : 1;
            }
            require(Files.isRegularFile(pending, NOFOLLOW_LINKS), "Unsafe pending archive");
            // Revalidate the earlier selection before either ZIP is opened.
            try (InputStream saved = Files.newInputStream(pending)) {
                if (!copy(saved, null, 1L << 30).equals(model ? QNN : MODEL)) {
                    Files.delete(pending);
                    throw new IOException("Pending Lite archive checksum mismatch");
                }
            }
            Path stage = Files.createTempDirectory(dir, "install-");
            try {
                unpack(model ? incoming : pending, model ? pending : incoming, stage, null, files);
                Files.move(stage, live, ATOMIC_MOVE);
            } finally {
                if (Files.exists(stage, NOFOLLOW_LINKS)) removeStage(stage);
            }
            Files.deleteIfExists(pending);
            return 0;
        } finally {
            Files.deleteIfExists(incoming);
        }
    }
}
