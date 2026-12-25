package ro.cobrabm.fexdroid;

import java.util.HashSet;
import java.util.Set;

public final class PadLayoutTest {
    public static void main(String[] args) {
        PadLayout initial=PadLayout.DEFAULT;
        assert initial.encode().length()==14;
        for(int i=0;i<PadLayout.BUTTONS.length;i++) {
            String key=PadLayout.BUTTONS[i];
            assert key.equals(initial.map(key));
            for(int j=0;j<PadLayout.BUTTONS.length;j++) {
                PadLayout edited=initial.assign(i,j);
                PadLayout restored=PadLayout.decode(edited.encode());
                assert restored.target(i)==j;
                assert restored.target(j)==i;
                assert PadLayout.BUTTONS[j].equals(restored.map(key));
                assert restored.assign(i,i)==initial;
                Set<String> output=new HashSet<>();
                for(String input:PadLayout.BUTTONS) assert output.add(restored.map(input));
                assert restored.swapFaces().swapFaces().encode().equals(restored.encode());
                assert "l2".equals(restored.map("l2")) && "r2".equals(restored.map("r2"));
            }
        }
        for(String invalid:new String[]{null,"","ABC","ABCDEFGHIJKLMO","ABCDEFGHIJKLMM"})
            assert initial==PadLayout.decode(invalid);
        PadLayout first=initial.assign(0,10).assign(3,8);
        PadLayout other=initial.swapFaces();
        assert first.map("cross").equals("up") && first.map("up").equals("cross");
        assert first.map("triangle").equals("options") && first.map("options").equals("triangle");
        assert other.map("square").equals("triangle") && other.map("cross").equals("cross");
        assert first.swapFaces().map("square").equals("options");
        assert first.map("square").equals("square");
        System.out.println("PASS: 196 digital button assignments, serialization, held-key independence, reset, swap and trigger isolation");
    }
}
