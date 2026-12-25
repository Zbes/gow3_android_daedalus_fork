package ro.cobrabm.fexdroid;

/** Once-per-second presentation observations. No inference about the cause. */
final class FrameWatch {
    private long previous=-1,lastChange,lastPoll;
    private boolean reported;

    void reset() { previous=-1; }

    String sample(long now,long frames) {
        String event=null;
        if (previous<0 || frames<previous || now<lastPoll || frames==0) {
            reported=false;
            lastChange=now;
        } else {
            if (now-lastPoll>=4000) event="poll-gap ms="+(now-lastPoll)+" frames="+(frames-previous);
            if (frames!=previous) {
                if (reported) event="frames-resumed ms="+(now-lastChange);
                reported=false;
                lastChange=now;
            } else if (!reported && now-lastChange>=4000) {
                reported=true;
                event="unchanged-frames ms="+(now-lastChange);
            }
        }
        previous=frames;
        lastPoll=now;
        return event;
    }
}
