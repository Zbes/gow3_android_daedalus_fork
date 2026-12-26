import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
JAVA = ROOT/'android-launcher/app/src/main/java'
FEX = JAVA/'ro/cobrabm/fexdroid'

class DualRelease(unittest.TestCase):
    def test_runtime_and_presenter_same_fixed_route(self):
        manager=(FEX/'GpuDriverManager.java').read_text()
        installer=(FEX/'RuntimeInstaller.java').read_text()
        presenter=(FEX/'Gow3Present.java').read_text()
        game=(FEX/'GameActivity.java').read_text()
        prep=(FEX/'Arm64Preparation.java').read_text()
        self.assertIn('maliRuntime=!adrenoCandidate() && maliCandidate()',manager)
        self.assertIn('if (!isUb2(context)) return false;',manager)
        self.assertIn('"com.gow3.android.port".equals(name)',manager)
        for suffix in ('', '.rumble', '.rumble.usb'):
            self.assertIn('"com.gow3.android.bionic.ub2'+suffix+'".equals(name)',manager)
        self.assertIn('mali ? "runtime.mali" : "runtime"',installer)
        self.assertIn('context.getAssets().open(asset+".payload")',installer)
        self.assertIn('GpuDriverManager.useMaliRuntime(context)',installer)
        self.assertIn('GpuDriverManager.useMaliRuntime(context)',presenter)
        self.assertIn('"gow3present_mali" : "gow3present"',presenter)
        self.assertIn('Gow3Present.initialize(this);',game)
        self.assertLess(game.index('Gow3Present.initialize(this);'),game.index('Gow3Present.start(holder'))
        self.assertIn('if (GpuDriverManager.useMaliRuntime(context))',prep)
    def test_kishi_power_metadata_is_passive(self):
        source=(FEX/'KishiHaptics.java').read_text()
        meta=source.split('static String powerTag(Context context) {',1)[1].split('private final Context context;',1)[0]
        lookup=source.split('private static UsbDevice findDevice(UsbManager manager) {',1)[1].split('return null;',1)[0]
        for key in ('kishiUsb=', 'kishiReports=', 'findDevice(manager)'):
            self.assertIn(key,meta)
        for op in ('requestPermission(', 'openDevice(', 'getSerialNumber(', 'getDeviceName(', 'transfer('):
            self.assertNotIn(op,meta+lookup)
        self.assertIn('if (value!=0 && testResult==null) reports.incrementAndGet();',source)
        self.assertLess(source.index('transfer(reader,rx);'), source.index('reports.incrementAndGet();'))
        game=(FEX/'GameActivity.java').read_text().split('private void logSensors()',1)[1].split('private void logFrameGeneration()',1)[0]
        self.assertLess(game.index('sensors.due('), game.index('worker.execute('))
        self.assertLess(game.index('worker.execute('), game.index('KishiHaptics.powerTag('))

    def test_release_and_top_hud(self):
        g=(ROOT/'android-launcher/app/build.gradle.kts').read_text()
        hud=(FEX/'PerfHudOverlay.java').read_text()
        self.assertIn('applicationId = "com.gow3.android.bionic.ub2"',g)
        self.assertIn('versionCode = 2010839',g)
        self.assertIn('applicationId = "com.gow3.android.port"',g)
        self.assertIn('versionName = "0.62"',g)
        self.assertIn('versionCode = 62',g)
        self.assertIn('localeFilters += listOf("en", "ko")',g)
        self.assertIn('versionName = "3.0.0 - Bionic"',g)
        self.assertNotIn('Daedalus UB2 Test',g)
        self.assertIn('vertical == 0 ? 0f',hud)
        self.assertIn('hudY = Math.max(0f, Math.min(y, maxY))',hud)
        self.assertIn('cutout.getBoundingRects()',hud)
    def test_packaging_has_exact_byte_comparison(self):
        stage=(ROOT/'tools/android/bionic/stage_dual_release.py').read_text()
        self.assertIn('Snapdragon asset or native binary replaced',stage)
        self.assertIn('unexpected runtime component changed',stage)
        self.assertIn('Shared packaged compiler differs',stage)
        self.assertIn('libgow3present_mali.so',stage)
if __name__=='__main__': unittest.main()
