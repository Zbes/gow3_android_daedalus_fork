// SPDX-License-Identifier: GPL-3.0-or-later
package ro.cobrabm.fexdroid;

import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;

/** Explicit user request only. No arbitrary URLs, redirected requests or APK downloads. */
public final class PortQnnFetch {
    private PortQnnFetch() {}
    private static final String PATH = "/com/qualcomm/qti/qnn-runtime/2.52.0/qnn-runtime-2.52.0.aar";
    private static final String[] REPOS = {
        "https://repo.maven.apache.org/maven2",
        "https://maven-central.storage-download.googleapis.com/maven2"
    };
    private static final long LIMIT = 512L << 20;
    public interface Progress {
        void update(long received, long total) throws InterruptedIOException;
    }
    interface Connector {
        HttpsURLConnection open(URL url) throws IOException;
    }

    public static int download(File root, InputStream manifest, PortLitePack.Assets assets,
                               Progress progress) throws IOException {
        if (PortLitePack.ready(root)) return 0;
        if (PortLitePack.hasPendingQnn(root)) return PortLitePack.resumeQnn(root, manifest, assets);
        return fetch(root, manifest, u -> (HttpsURLConnection)u.openConnection(), progress, assets);
    }

    static int fetch(File root, InputStream manifest, Connector connector,
                     Progress progress) throws IOException {
        return fetch(root, manifest, connector, progress, null);
    }

    static int fetch(File root, InputStream manifest, Connector connector, Progress progress,
                     PortLitePack.Assets assets) throws IOException {
        for (String base : REPOS) {
            HttpsURLConnection conn = null;
            try {
                int code;
                try {
                    conn = connector.open(new URL(base + PATH));
                    conn.setInstanceFollowRedirects(false);
                    conn.setUseCaches(false);
                    conn.setConnectTimeout(12000);
                    conn.setReadTimeout(30000);
                    conn.setRequestProperty("Accept-Encoding", "identity");
                    code = conn.getResponseCode();
                } catch (InterruptedIOException stop) { throw stop; }
                catch (IOException unavailable) { continue; }
                if (code == 429 || code >= 500) continue;
                if (code != 200) throw new IOException("Unexpected QNN HTTP status " + code);
                long size = conn.getContentLengthLong();
                if (size == 0 || size > LIMIT) throw new IOException("Invalid QNN length");
                progress.update(0, size);
                try (InputStream data = new FilterInputStream(conn.getInputStream()) {
                    private long received;
                    @Override public int read(byte[] bytes, int offset, int length) throws IOException {
                        int n = super.read(bytes, offset, length);
                        if (n < 0) {
                            if (size >= 0 && received != size) throw new IOException("Truncated QNN");
                        } else {
                            received += n;
                            if (received > LIMIT || (size >= 0 && received > size))
                                throw new IOException("Oversized QNN");
                            progress.update(received, size);
                        }
                        return n;
                    }
                }) {
                    return PortLitePack.acceptQnn(root, data, manifest, assets);
                }
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        throw new IOException("QNN mirrors unavailable");
    }
}
