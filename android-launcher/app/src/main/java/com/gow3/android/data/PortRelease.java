package com.gow3.android.data;

import java.net.URL;
import java.util.regex.Pattern;

/** Stable GitHub release naming, download scope and installation policy. */
public final class PortRelease {
    public static final String REPO = "Zbes/gow3_android_daedalus_fork";
    public static final String API = "https://api.github.com/repos/" + REPO + "/releases/latest";
    public static final String PACKAGE = "com.gow3.android.port";
    public static final long MAX_APK = 512L * 1024 * 1024;
    private static final Pattern VERSION = Pattern.compile("[0-9]{1,6}\\.[0-9]{1,6}(?:\\.[0-9]{1,6})?");

    public final String tag;
    public final String version;
    public final String name;
    public final long size;
    public final String sha256;
    public final String url;

    public static String normalize(String tag) {
        String v = tag.startsWith("v") ? tag.substring(1) : tag;
        if (!VERSION.matcher(v).matches()) throw new IllegalArgumentException("Invalid version");
        return v;
    }

    public static boolean newer(String offered, String installed) {
        String[] a = normalize(offered).split("\\.");
        String[] b = normalize(installed).split("\\.");
        for (int i=0; i<3; i++) {
            int x = i<a.length ? Integer.parseInt(a[i]) : 0;
            int y = i<b.length ? Integer.parseInt(b[i]) : 0;
            if (x != y) return x > y;
        }
        return false;
    }

    public static String fileName(String tag) {
        return "gow3-android-port-" + normalize(tag) + ".apk";
    }

    public PortRelease(String tag, String link, long size, String digest) {
        this.tag = tag;
        this.version = normalize(tag);
        this.name = fileName(tag);
        this.url = "https://github.com/" + REPO + "/releases/download/" + tag + "/" + name;
        if (!url.equals(link) || size < 1 || size > MAX_APK || !digest.matches("sha256:[0-9a-f]{64}"))
            throw new IllegalArgumentException("Invalid release asset");
        this.size = size;
        this.sha256 = digest.substring(7);
    }

    public static boolean trustedAssetLocation(URL url) {
        String host = url.getHost();
        return "https".equals(url.getProtocol()) && url.getUserInfo()==null &&
            (url.getPort()==-1 || url.getPort()==443) &&
            ("release-assets.githubusercontent.com".equals(host) ||
             "objects.githubusercontent.com".equals(host));
    }

    public boolean accepts(String pkg, String candidate, long code, String installed,
                           long currentCode, boolean sameSigner) {
        return sameSigner && PACKAGE.equals(pkg) && version.equals(candidate) &&
               code>currentCode && newer(version, installed);
    }
}
