"""Exercise Android's shared HUD switches without an emulator or game files."""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
import xml.etree.ElementTree as ET

APP = Path(__file__).resolve().parents[1] / 'android-launcher/app/src/main'
JAVA = APP / 'java/ro/cobrabm/fexdroid'


class HudFieldTests(unittest.TestCase):
    def test_launcher_and_game_share_label_order(self):
        for folder in ('values', 'values-ko'):
            root = ET.parse(APP / 'res' / folder / 'strings.xml')
            items = root.findall("./string-array[@name='hud_fields']/item")
            self.assertEqual([item.text.split(' ')[0] for item in items],
                             ['FPS', 'FPS', 'CPU', 'GPU', 'RAM', 'BAT', 'PWR', 'INPUT'])
        launcher = APP / 'java/com/gow3/android/feature/settings/GeneralSettingsScreen.kt'
        for ui in (launcher, JAVA / 'HudControls.java'):
            source = ui.read_text(encoding='utf-8')
            self.assertIn('R.array.hud_fields', source)
            self.assertIn('HudFields.KEY', source)

    def test_selection(self):
        if not (shutil.which('javac') and shutil.which('java')):
            self.skipTest('JDK required')
        code = """import static ro.cobrabm.fexdroid.HudFields.*;
class CheckHud {
    public static void main(String[] args) {
        for (String s : new String[]{null, "", "0", "64", "-1", "256", "broken"})
            assert parse(s) == DEFAULT : "No valid cell";
        assert DEFAULT == 127 && !selected(DEFAULT, INPUT);
        assert parse("128") == INPUT && !editable(INPUT, INPUT);
        assert visible(INPUT, 6) && !visible(GRAPH, 6) && !graph(INPUT);
        int[] order = {FPS, GRAPH, CPU, GPU, RAM, TEMP, POWER, INPUT};
        for (int i=0; i<order.length; i++) assert control(i) == order[i];
        for (int mask=1; mask<=ALL; mask++) {
            if (mask == GRAPH) continue;
            assert parse(String.valueOf(mask)) == mask;
            for (int bit : order) {
                int changed = set(mask, bit, !selected(mask, bit));
                assert (changed & ~GRAPH) != 0 : "Empty strip";
                assert (changed ^ mask) == (editable(mask, bit) ? bit : 0);
            }
        }
        int m = DEFAULT;
        for (int bit : new int[]{CPU, GPU, RAM, POWER, GRAPH}) m = set(m, bit, false);
        assert m == (FPS | TEMP);
        for (int i=0; i<7; i++) assert visible(m, i) == (i==0 || i==4);
        assert !graph(m);
        m = set(m, GRAPH, true);
        m = set(m, FPS, false);
        assert !graph(m) && !editable(m, GRAPH);
        assert !editable(m, TEMP) && set(m, TEMP, false) == m;
        assert graph(set(m, FPS, true)) : "Graph preference lost";
    }
}"""
        with tempfile.TemporaryDirectory() as temp:
            file = Path(temp) / 'CheckHud.java'
            file.write_text(code, encoding='utf-8')
            subprocess.run(['javac', '-d', temp, str(JAVA / 'HudFields.java'), str(file)], check=True)
            subprocess.run(['java', '-ea', '-cp', temp, 'CheckHud'], check=True)


    def test_input_delivery_timing(self):
        if not (shutil.which('javac') and shutil.which('java')):
            self.skipTest('JDK required')
        code = """package ro.cobrabm.fexdroid;
import java.io.File;
import java.util.ArrayDeque;
class CheckPadTime {
    public static void main(String[] args) throws Exception {
        InputLatency t = new InputLatency();
        t.record(900, 902);
        assert "—".equals(t.reading(902)) : "Default off";
        t.setEnabled(true);
        t.record(1000, 1007);
        assert "7 ms".equals(t.reading(1200)) : "Use publication time, not HUD refresh";
        t.record(0, 1300);
        t.record(1700000000000L, 1400);
        t.record(1, 3300);
        assert "7 ms".equals(t.reading(4006)) : "Invalid samples must not replace a valid one";
        assert "—".equals(t.reading(4007)) : "Stale input must expire";
        t.record(5000, 5000);
        assert "<1 ms".equals(t.reading(5000));
        t.setEnabled(false);
        t.setEnabled(true);
        assert "—".equals(t.reading(5001)) : "No carry-over on reactivation";

        PadPage page = new PadPage(new File(args[0], "pad"));
        assert !page.publish(0,128,128,128,128,0,0) : "Unchanged state";
        ArrayDeque<Runnable> jobs = new ArrayDeque<>();
        WiredXbox.InputQueue queue = new WiredXbox.InputQueue((state,time) -> {
            if (page.publish(state[0],state[1],state[2],state[3],state[4],state[5],state[6]))
                t.record(time, 6020);
        }, jobs::add);
        int[] state = {0, 145, 128, 128, 128, 0, 0};
        queue.offer(state,6000);
        state[1] = 161;
        queue.offer(state,6011);
        assert jobs.size() == 1;
        jobs.remove().run();
        assert "9 ms".equals(t.reading(6030)) : "Coalesced report uses its own USB receipt time";
        queue.offer(state,6019);
        jobs.remove().run();
        assert "9 ms".equals(t.reading(6030)) : "Duplicate state must not refresh timing";
        state[0] = 4096;
        queue.offer(state,6018);
        jobs.remove().run();
        assert "2 ms".equals(t.reading(6030)) : "Button timestamp";
        t.clear();
        assert "—".equals(t.reading(6030)) : "Controller disconnect";
    }
}"""
        with tempfile.TemporaryDirectory() as temp:
            file = Path(temp) / 'CheckPadTime.java'
            file.write_text(code, encoding='utf-8')
            sources = [str(JAVA / (name + '.java')) for name in ('InputLatency', 'PadPage', 'WiredXbox')]
            subprocess.run(['javac', '-encoding', 'UTF-8', '-d', temp, *sources, str(file)], check=True)
            subprocess.run(['java', '-ea', '-cp', temp, 'ro.cobrabm.fexdroid.CheckPadTime', temp], check=True)


if __name__ == '__main__':
    unittest.main()
