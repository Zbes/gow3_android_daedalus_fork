package ro.cobrabm.fexdroid;
import java.io.*;
import java.nio.file.*;
import java.util.zip.ZipFile;
public class LiteDownloadCheck {
    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("qnn-test-").toFile();
        try (ZipFile apk = new ZipFile(args[0]);
             InputStream manifest = apk.getInputStream(apk.getEntry("assets/lite_manifest.txt"))) {
            long[] bytes = {0};
            int status = PortQnnFetch.download(dir,manifest,
                name -> apk.getInputStream(apk.getEntry("assets/"+name)),
                (n, total) -> bytes[0]=n);
            if (status!=0 || bytes[0]<=0 || !PortLitePack.ready(dir) ||
                    new File(dir,"model.pending").exists() || new File(dir,"qnn.pending").exists())
                throw new AssertionError("Incomplete install");
            System.out.println("PASS: live HTTPS QNN download and install from signed FSR assets, bytes="+bytes[0]);
        }
    }
}
