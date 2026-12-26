// SPDX-License-Identifier: GPL-2.0-or-later
package ro.cobrabm.fexdroid;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import javax.net.ssl.HttpsURLConnection;

/** Exercises the production downloader without opening a network connection. */
public final class PortQnnFetchTest {
    private static final String ARTIFACT = "/maven2/com/qualcomm/qti/qnn-runtime/2.52.0/qnn-runtime-2.52.0.aar";
    private static final String PRIMARY = "https://repo.maven.apache.org" + ARTIFACT;
    private static final String MIRROR = "https://maven-central.storage-download.googleapis.com" + ARTIFACT;
    private static final long HUGE = (512L << 20) + 1;
    private static final PortQnnFetch.Progress IGNORE = (bytes, total) -> {};

    private static void check(boolean condition, String what) {
        if (!condition) throw new AssertionError(what);
    }

    private static final class Reply extends HttpsURLConnection {
        final int status;
        final Path body;
        final long length;
        boolean closed;

        Reply(URL url, int status, Path body, long length) {
            super(url);
            this.status = status;
            this.body = body;
            this.length = length;
        }

        @Override public int getResponseCode() {
            check(!getInstanceFollowRedirects(), "Automatic redirects enabled");
            return status;
        }

        @Override public String getHeaderField(String name) {
            if ("Location".equalsIgnoreCase(name)) return "https://untrusted.invalid/qnn.aar";
            if ("Content-Length".equalsIgnoreCase(name)) return Long.toString(length);
            return null;
        }

        @Override public long getContentLengthLong() { return length; }
        @Override public int getContentLength() { return (int) length; }
        @Override public InputStream getInputStream() throws IOException {
            check(status == 200 && length < HUGE, "Opened body before checking status and size");
            return body == null ? new ByteArrayInputStream(new byte[]{1,2,3}) : Files.newInputStream(body);
        }

        @Override public void disconnect() { closed = true; }
        @Override public void connect() {}
        @Override public boolean usingProxy() { return false; }
        @Override public String getCipherSuite() { return "fixture"; }
        @Override public Certificate[] getLocalCertificates() { return null; }
        @Override public Certificate[] getServerCertificates() { return null; }
    }

    private static final class Server implements PortQnnFetch.Connector {
        final List<Reply> replies = new ArrayList<>();
        final int status;
        final Path body;
        final long length;
        int calls;

        Server(int status, Path body, long length) {
            this.status = status;
            this.body = body;
            this.length = length;
        }

        @Override public HttpsURLConnection open(URL url) throws IOException {
            check(calls < 2, "Unbounded retries");
            check(url.toExternalForm().equals(calls++ == 0 ? PRIMARY : MIRROR), "Unexpected source " + url);
            if (status == -1) throw new IOException("Offline fixture");
            int code = (calls == 2 && status == 429) ? 200 : status;
            Reply r = new Reply(url, code, body, length);
            replies.add(r);
            return r;
        }
    }

    private static int fetch(File root, Path manifest, Server server, PortQnnFetch.Progress progress)
            throws IOException {
        try (InputStream in = Files.newInputStream(manifest)) {
            return PortQnnFetch.fetch(root, in, server, progress);
        } finally {
            check(server.calls > 0, "Did not try to fetch QNN");
            for (Reply r : server.replies) check(r.closed, "Leaked connection");
        }
    }

    private static void rejected(File root, Path manifest, Server server) throws IOException {
        try {
            fetch(root, manifest, server, IGNORE);
            throw new AssertionError("Accepted bad response " + server.status);
        } catch (IOException expected) {
            check(!PortLitePack.ready(root), "Bad data promoted");
            check(!new File(root, "qnn.pending").exists(), "Unverified QNN retained");
            check(!new File(root, "model.pending").exists(), "Downloaded a model through QNN");
            if (root.isDirectory()) {
                try (Stream<Path> paths = Files.list(root.toPath())) {
                    check(paths.noneMatch(p -> p.toString().endsWith(".part")), "Partial archive retained");
                }
            }
        }
    }

    private static int importModel(File root, Path model, Path manifest) throws IOException {
        try (InputStream apk = Files.newInputStream(model); InputStream list = Files.newInputStream(manifest)) {
            return PortLitePack.accept(root, apk, list);
        }
    }

    public static void main(String[] args) throws Exception {
        Path model = Path.of(args[0]), aar = Path.of(args[1]), manifest = Path.of(args[2]);
        long size = Files.size(aar);
        Path tmp = Files.createTempDirectory("qnn-fetch-");
        try {
            File bad = tmp.resolve("bad").toFile();
            rejected(bad, manifest, new Server(302, aar, size));
            rejected(bad, manifest, new Server(200, aar, HUGE));
            rejected(bad, manifest, new Server(-1, null, 0));
            rejected(bad, manifest, new Server(200, null, 3));
            rejected(bad, manifest, new Server(200, model, Files.size(model)));

            File root = tmp.resolve("qnn-first").toFile();
            Server cancelled = new Server(200, aar, size);
            try {
                fetch(root, manifest, cancelled, (read, total) -> {
                    if (read > 0) throw new InterruptedIOException("Cancelled by caller");
                });
                throw new AssertionError("Ignored cancellation");
            } catch (InterruptedIOException expected) {
                check(cancelled.calls == 1, "Retried a cancelled download");
                check(!PortLitePack.ready(root) && !new File(root,"qnn.pending").exists(), "Partial promotion");
            }

            Server retry = new Server(429, aar, size);
            long[] progress = {0};
            int left = fetch(root, manifest, retry, (read, total) -> {
                check(read >= progress[0] && read <= size, "Bad progress");
                progress[0] = read;
            });
            check(retry.calls == 2 && progress[0] > 0, "Missing fallback or progress");
            check(left == 1 && !PortLitePack.ready(root), "A model is still required");
            check(importModel(root, model, manifest) == 0 && PortLitePack.ready(root), "QNN first");

            File second = tmp.resolve("model-first").toFile();
            check(importModel(second, model, manifest) == 2, "Expected missing QNN");
            check(fetch(second, manifest, new Server(200, aar, size), IGNORE) == 0, "Model first");
            check(PortLitePack.ready(second), "Runtime unavailable after download");
            System.out.println("PASS: QNN HTTPS sources, redirects, size, offline, digest, wrong APK, " +
                               "cancellation, 429 fallback and both import orders");
        } finally {
            try (Stream<Path> paths = Files.walk(tmp)) {
                for (Path p : paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new))
                    Files.deleteIfExists(p);
            }
        }
    }
}
