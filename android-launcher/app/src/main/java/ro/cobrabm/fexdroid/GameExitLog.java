package ro.cobrabm.fexdroid;

import java.io.PrintWriter;

/** Bounded diagnostics only. Never change a guest exit code or attempt to resume it. */
final class GameExitLog {
    static final int UNKNOWN=0, DEBUG=1, UNWIND=2;
    private final String[] tail=new String[64];
    private int next;
    private String stop;
    private int cause;

    void add(String line) {
        String small=line.length()>1024 ? line.substring(0,1024) : line;
        tail[next]=small;
        next=(next+1)%tail.length;
        if (line.contains("STOP: guest raised debug exception")) { cause=DEBUG; stop=small; }
        else if (line.contains("STOP: guest C++ exception unwinding")) { cause=UNWIND; stop=small; }
    }
    int cause() { return cause; }
    void dump(PrintWriter out) {
        if (stop!=null) out.println(stop);
        for(int i=0;i<tail.length;i++) {
            String s=tail[(next+i)%tail.length];
            if (s!=null && !s.equals(stop)) out.println(s);
        }
    }
}
