package ro.cobrabm.fexdroid;

/** Digital SDL positions only. Analog triggers and virtual controls bypass the layout. */
final class PadLayout {
    static final int WEST=2, NORTH=3;
    static final String[] BUTTONS={"cross","circle","square","triangle",
        "l1","r1","l3","r3","options","touchpad","up","down","left","right"};
    private static final String IDENTITY="ABCDEFGHIJKLMN";
    static final PadLayout DEFAULT=new PadLayout(IDENTITY);
    private final String order;

    private PadLayout(String order) { this.order=order; }

    static PadLayout decode(String value) {
        if(value==null || value.length()!=IDENTITY.length()) return DEFAULT;
        int seen=0;
        for(int i=0;i<value.length();i++) {
            int slot=value.charAt(i)-'A';
            if(slot<0 || slot>=BUTTONS.length || (seen & (1<<slot))!=0) return DEFAULT;
            seen|=1<<slot;
        }
        return value.equals(IDENTITY) ? DEFAULT : new PadLayout(value);
    }

    String encode() { return order; }
    int target(int source) { return order.charAt(source)-'A'; }

    // Swap assignments so simultaneous buttons and key-up events always stay independent.
    PadLayout assign(int source,int destination) {
        if(source<0 || source>=BUTTONS.length || destination<0 || destination>=BUTTONS.length)
            throw new IllegalArgumentException("button");
        int other=order.indexOf('A'+destination);
        if(other==source) return this;
        char[] next=order.toCharArray();
        next[other]=next[source];
        next[source]=(char)('A'+destination);
        return decode(new String(next));
    }

    PadLayout swapFaces() { return assign(WEST,target(NORTH)); }

    String map(String button) {
        if(this!=DEFAULT && button!=null) {
            for(int i=0;i<BUTTONS.length;i++)
                if(BUTTONS[i].equals(button)) return BUTTONS[target(i)];
        }
        return button;
    }
}
