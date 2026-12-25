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
setting() { test "$1" = vulkan_renderer && echo "$choice"; }
""" + block + """
echo "RESULT ${GOW3_PORT_RENDERER:-classic} $LD_LIBRARY_PATH"
"""
            for mode, pick, exists, fail, active, calls in [
                    ('game','','no','none','classic',1),
                    ('game','sync2','no','none','classic',1),
                    ('game','classic','yes','none','classic',1),
                    ('game','../../other','yes','none','classic',1),
                    ('game','sync2','yes','none','sync2',1),
                    ('game','sync2','yes','new','classic',2),
                    ('aot-compile','sync2','yes','none','classic',0),
                    ('game','sync2','yes','both','failure',2)]:
                if exists == 'yes': gpu.touch()
                p = subprocess.run(['sh','-c',script,'sh',tmp,mode,pick,fail],text=True,capture_output=True)
                self.assertEqual(p.stdout.count('TEST path='), calls, p)
                if active == 'failure':
                    self.assertEqual(p.returncode,4,p)
                    continue
                self.assertEqual(p.returncode,0,p)
                prefix = tmp+'/lib/sync2:' if active=='sync2' else ''
                self.assertIn('RESULT '+active+' '+prefix+'classic:python:custom',p.stdout,p)
            print('PASS: renderer selection, AOT isolation, missing library and safe preflight fallback')


if __name__ == '__main__':
    unittest.main()
