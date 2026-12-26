"""Compile the three presentation shaders with the same flags as the Android build."""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest


class SpatialShaders(unittest.TestCase):
    def test_variants(self):
        source = (Path(__file__).resolve().parents[1] /
                  "gpu/shadps4/video_core/host_shaders/post_process.frag")
        compiler = shutil.which("glslangValidator") or shutil.which("glslang")
        self.assertIsNotNone(compiler, "glslangValidator or glslang required")
        with tempfile.TemporaryDirectory() as tmp:
            for mode in ("off", "fsr1", "sgsr1"):
                with self.subTest(mode=mode):
                    out = Path(tmp) / (mode + ".spv")
                    flags = [] if mode == "off" else ["-DPORT_" + mode.upper() + "=1"]
                    subprocess.run([compiler, "--target-env", "vulkan1.3", *flags,
                                    "-o", str(out), str(source)], check=True)
                    if shutil.which("spirv-val"):
                        subprocess.run(["spirv-val", "--target-env", "vulkan1.3", str(out)],
                                       check=True)
                    if shutil.which("spirv-dis"):
                        asm = subprocess.check_output(["spirv-dis", str(out)], text=True)
                        self.assertNotIn("OpCapability Float16", asm)
                        self.assertEqual("OpImageGather" in asm, mode != "off")
                        if mode == "fsr1":
                            self.assertRegex(asm, r"OpMemberDecorate %\S+ 3 Offset 12\b")
                            self.assertRegex(asm, r"OpMemberDecorate %\S+ 4 Offset 16\b")


if __name__ == "__main__":
    unittest.main()
