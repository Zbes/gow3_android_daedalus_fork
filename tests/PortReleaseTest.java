import com.gow3.android.data.PortRelease;
import java.net.URL;

public final class PortReleaseTest {
    static void rejects(Runnable action) {
        try { action.run(); throw new AssertionError("unexpected acceptance"); }
        catch (IllegalArgumentException expected) { }
    }
    public static void main(String[] args) throws Exception {
        String url="https://github.com/Zbes/gow3_android_daedalus_fork/releases/download/0.2/gow3-android-port-0.2.apk";
        String sha="sha256:"+"fe".repeat(32);
        assert PortRelease.fileName("v0.1").equals("gow3-android-port-0.1.apk");
        assert PortRelease.newer("0.10","0.9");
        assert PortRelease.newer("0.46","0.40") && !PortRelease.newer("0.40","0.46");
        PortRelease upgrade54 = new PortRelease("0.54",url.replace("0.2","0.54"),456,sha);
        assert upgrade54.accepts(PortRelease.PACKAGE,"0.54",54,"0.53",53,true);
        assert !upgrade54.accepts(PortRelease.PACKAGE,"0.54",54,"0.53",53,false);
        PortRelease upgrade53 = new PortRelease("0.53",url.replace("0.2","0.53"),456,sha);
        assert upgrade53.accepts(PortRelease.PACKAGE,"0.53",53,"0.52",52,true);
        assert !upgrade53.accepts(PortRelease.PACKAGE,"0.53",53,"0.52",52,false);
        PortRelease upgrade52 = new PortRelease("0.52",url.replace("0.2","0.52"),456,sha);
        assert upgrade52.accepts(PortRelease.PACKAGE,"0.52",52,"0.51",51,true);
        assert !upgrade52.accepts(PortRelease.PACKAGE,"0.52",52,"0.51",51,false);
        PortRelease upgrade51 = new PortRelease("0.51",url.replace("0.2","0.51"),456,sha);
        assert upgrade51.accepts(PortRelease.PACKAGE,"0.51",51,"0.50",50,true);
        assert !upgrade51.accepts(PortRelease.PACKAGE,"0.51",51,"0.50",50,false);
        PortRelease zero = new PortRelease("0.50",url.replace("0.2","0.50"),456,sha);
        assert zero.accepts(PortRelease.PACKAGE,"0.50",50,"0.46",46,true);
        assert !zero.accepts(PortRelease.PACKAGE,"0.50",50,"0.46",46,false);
        assert !PortRelease.newer("0.5","0.46");
        PortRelease update = new PortRelease("0.23",url.replace("0.2","0.23"),456,sha);
        assert update.accepts(PortRelease.PACKAGE,"0.23",23,"0.2",2,true);
        assert !update.accepts(PortRelease.PACKAGE,"0.23",23,"0.2",2,false);
        assert !PortRelease.newer("0.2","0.23");
        PortRelease usb = new PortRelease("0.24",url.replace("0.2","0.24"),456,sha);
        assert usb.accepts(PortRelease.PACKAGE,"0.24",24,"0.23",23,true);
        assert usb.accepts(PortRelease.PACKAGE,"0.24",24,"0.2",2,true);
        assert !usb.accepts(PortRelease.PACKAGE,"0.24",24,"0.23",23,false);
        assert !usb.accepts(PortRelease.PACKAGE,"0.24",23,"0.23",23,true);
        assert !usb.accepts(PortRelease.PACKAGE,"0.24",24,"0.24",24,true);
        assert !PortRelease.newer("0.23","0.24");
        PortRelease hud = new PortRelease("0.25",url.replace("0.2","0.25"),456,sha);
        assert hud.accepts(PortRelease.PACKAGE,"0.25",25,"0.24",24,true);
        assert !hud.accepts(PortRelease.PACKAGE,"0.25",25,"0.24",24,false);
        assert !hud.accepts(PortRelease.PACKAGE,"0.25",24,"0.24",24,true);
        assert !hud.accepts(PortRelease.PACKAGE,"0.25",25,"0.25",25,true);
        assert PortRelease.newer("0.25","0.24");
        PortRelease renderer = new PortRelease("0.26",url.replace("0.2","0.26"),456,sha);
        assert renderer.accepts(PortRelease.PACKAGE,"0.26",26,"0.25",25,true);
        assert !renderer.accepts(PortRelease.PACKAGE,"0.26",26,"0.25",25,false);
        assert !renderer.accepts(PortRelease.PACKAGE,"0.26",25,"0.25",25,true);
        assert !renderer.accepts(PortRelease.PACKAGE,"0.26",26,"0.26",26,true);
        assert PortRelease.newer("v1.0.1","1.0");
        assert !PortRelease.newer("v0.1.0","0.1");
        assert !PortRelease.newer("0.1","0.2");
        for (String bad : new String[]{"0.2-beta","../0.2","0.1/other","v1","1.0.2.0","1234567.4"})
            rejects(() -> PortRelease.normalize(bad));
        PortRelease next=new PortRelease("0.2",url,456,sha);
        assert next.accepts(PortRelease.PACKAGE,"0.2",2,"0.1",1,true);
        assert !next.accepts(PortRelease.PACKAGE,"0.2",2,"0.1",1,false);
        assert !next.accepts(PortRelease.PACKAGE,"0.2",1,"0.1",1,true);
        assert !next.accepts(PortRelease.PACKAGE,"0.3",2,"0.1",1,true);
        assert !next.accepts("com.other","0.2",2,"0.1",1,true);
        rejects(() -> new PortRelease("0.2",url,999,""));
        rejects(() -> new PortRelease("0.2",url,0,sha));
        rejects(() -> new PortRelease("0.2",url,PortRelease.MAX_APK+1,sha));
        rejects(() -> new PortRelease("0.2",url.replace("Zbes","Another"),456,sha));
        rejects(() -> new PortRelease("0.2",url+".zip",456,sha));
        assert PortRelease.trustedAssetLocation(new URL("https://release-assets.githubusercontent.com/a"));
        for (String link : new String[]{"http://release-assets.githubusercontent.com/a",
                "https://release-assets.githubusercontent.com.example.org/",
                "https://user@objects.githubusercontent.com/","https://objects.githubusercontent.com:1234/a"})
            assert !PortRelease.trustedAssetLocation(new URL(link));
        System.out.println("PASS: update versions, allowed hosts, digests, size, package and signer policy");
    }
}
