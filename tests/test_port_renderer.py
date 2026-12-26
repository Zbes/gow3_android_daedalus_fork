"""Exercise the exact code inserted in the signed runtime with a fake Vulkan preflight."""
from pathlib import Path
import subprocess
import tempfile
import unittest


class RendererRoute(unittest.TestCase):
    def test_routes(self):
        launcher = Path('tools/android/bionic/run-bionic.sh').read_text()
        start = launcher.index('# BEGIN PORT RENDERER')
        end = launcher.index('# END PORT RENDERER')
        block = launcher[start:end]
        with tempfile.TemporaryDirectory() as tmp:
            gpu = Path(tmp)/'lib/sync2/libgow3gpu.so'
            gpu.parent.mkdir(parents=True)
            probe = Path(tmp)/'probe'
            probe.write_text("""#!/bin/sh
test "$1" = --vulkan-only || exit 7
echo "TEST path=$LD_LIBRARY_PATH"
test "$FAIL" != both && { test "$FAIL" != new || test "${GOW3_PORT_RENDERER:-}" != sync2; }
""")
            probe.chmod(0o755)
            script = """set -eu
runtime=$1
probe=$1/probe
mode=$2
export LD_LIBRARY_PATH=classic:python:custom
choice=$3
export FAIL=$4
effects=${5:-}
setting() {
  case "$1" in
    renderer_policy) echo "$choice";;
    vulkan_renderer) echo classic;;
    sync2_views) echo "$effects" | cut -c1;;
    sync2_ubo) echo "$effects" | cut -c2;;
    sync2_vrs) echo "$effects" | cut -c3;;
    sync2_defer) echo "$effects" | cut -c4;;
  esac
}
""" + block + """
echo "EFFECTS ${GOW3_PORT_VIEWS:-x}${GOW3_PORT_UBO:-x}${GOW3_PORT_VRS:-x}${GOW3_PORT_DEFER:-x}"
echo "RESULT ${GOW3_PORT_RENDERER:-classic} $LD_LIBRARY_PATH"
"""
            for mode, pick, exists, fail, active, calls in [
                    ('game','','no','none','classic',1),
                    ('game','sync2','no','none','classic',1),
                    ('game','classic','yes','none','classic',1),
                    ('game','../../other','yes','none','sync2',1),
                    ('game','','yes','none','sync2',1),
                    ('game','auto','yes','none','sync2',1),
                    ('game','auto','yes','new','classic',2),
                    ('aot-compile','sync2','yes','none','classic',0),
                    ('game','auto','yes','both','failure',2)]:
                if exists == 'yes': gpu.touch()
                p = subprocess.run(['sh','-c',script,'sh',tmp,mode,pick,fail],text=True,capture_output=True)
                self.assertEqual(p.stdout.count('TEST path='), calls, p)
                if active == 'failure':
                    self.assertEqual(p.returncode,4,p)
                    continue
                self.assertEqual(p.returncode,0,p)
                prefix = tmp+'/lib/sync2:' if active=='sync2' else ''
                self.assertIn('RESULT '+active+' '+prefix+'classic:python:custom',p.stdout,p)
                self.assertIn('EFFECTS '+('1101' if active=='sync2' else 'xxxx'),p.stdout,p)
            for flags in ['0111','1011','1101','1110','0000','1z1z','1111','11z1']:
                p = subprocess.run(['sh','-c',script,'sh',tmp,'game','auto','none',flags],
                                   text=True,capture_output=True,check=True)
                self.assertIn('EFFECTS '+''.join(('0' if i == 2 else '1') if v=='z' else v for i,v in enumerate(flags)),p.stdout,p)
            print('PASS: automatic renderer, migration and four independent effect controls')
            print('PASS: renderer selection, AOT isolation, missing library and safe preflight fallback')


if __name__ == '__main__':
    unittest.main()
