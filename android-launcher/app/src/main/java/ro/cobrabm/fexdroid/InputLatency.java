package ro.cobrabm.fexdroid;

/** UI-thread only. Both timestamps use Android uptime in milliseconds.
 * This ends at publication to the runtime, before game polling or rendering.
 * No per-input allocations, cross-process reads or frame timing estimates.
 */
final class InputLatency {
    private static final long EXPIRE_MS = 3000;
    private boolean enabled;
    private long lastPublication;
    private int delay;

    boolean enabled() { return enabled; }
    void setEnabled(boolean on) {
        enabled = on;
        if (!on) clear();
    }
    void clear() { lastPublication = 0; }

    void record(long eventUptime, long publishedUptime) {
        if (!enabled || eventUptime <= 0 || publishedUptime < eventUptime ||
                publishedUptime - eventUptime >= EXPIRE_MS) return;
        lastPublication = publishedUptime;
        delay = (int)(publishedUptime - eventUptime);
    }

    String reading(long nowUptime) {
        if (lastPublication == 0 || nowUptime < lastPublication ||
                nowUptime - lastPublication >= EXPIRE_MS) return "—";
        return delay == 0 ? "<1 ms" : delay + " ms";
    }
}
