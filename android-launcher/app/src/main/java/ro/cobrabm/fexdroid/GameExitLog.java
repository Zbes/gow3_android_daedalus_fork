package ro.cobrabm.fexdroid;

import java.io.PrintWriter;

/** Bounded diagnostics only. Never change a guest exit code or attempt to resume it. */
final class GameExitLog {
    static final int UNKNOWN=0, DEBUG=1, UNWIND=2;
    private final String[] tail=new String[64];
    private int next;
    private String stop;
    private String linkerError;
    private int cause;

    void add(String line) {
        String small=line.length()>1024 ? line.substring(0,1024) : line;
        tail[next]=small;
        next=(next+1)%tail.length;
        // Limit this to the AOT tools. Optional graphics probes can fail and recover.
        if (line.contains("CANNOT LINK EXECUTABLE") &&
                (line.contains("python3.13") || line.contains("libbbrecomp.so"))) linkerError=small;
        if (line.contains("STOP: guest raised debug exception")) { cause=DEBUG; stop=small; }
        else if (line.contains("STOP: guest C++ exception unwinding")) { cause=UNWIND; stop=small; }
    }
    int cause() { return cause; }
    boolean aotLinkerFailed() { return linkerError!=null; }
    void dump(PrintWriter out) {
        if (stop!=null) out.println(stop);
        if (linkerError!=null) out.println(linkerError);
        for(int i=0;i<tail.length;i++) {
            String s=tail[(next+i)%tail.length];
            if (s!=null && !s.equals(stop) && !s.equals(linkerError)) out.println(s);
        }
    }
}
