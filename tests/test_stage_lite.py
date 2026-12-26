"""Exercise the local Lite importer using only synthetic archives."""
import contextlib
import hashlib
import io
from pathlib import Path
import stat
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest import mock
import warnings
from zipfile import ZipFile, ZipInfo

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'tools/android/bionic'))
import stage_lite as lite


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def tier(files):
    return hashlib.sha256(b''.join(files[key] for key in sorted(files))).hexdigest()


class PrivateLite(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.apk = self.root / 'fixture.apk'
        self.aar = self.root / 'fixture.aar'
        self.out = self.root / 'staged'
        self.generator = self.root / 'generator.py'
        self.generator.write_text('raise SystemExit("fixture must never execute")')
        self.full = {name: name.encode() for name in lite.FULL}
        self.full['weights.bin'] = b'w' * 27392
        self.small = {name: name.encode() for name in lite.SMALL}
        with ZipFile(self.apk, 'w') as model:
            for member in lite.MODEL:
                model.writestr(member, self.full[member.split('/')[-1]])
            model.writestr('classes.dex', b'never install')
            model.writestr('lib/arm64-v8a/libQnnHtp.so', b'wrong runtime')
        with ZipFile(self.aar, 'w') as qnn:
            for member in lite.QNN:
                qnn.writestr(member, b'fixture')
            qnn.writestr(lite.JNI + 'libQnnHtpV81Stub.so', b'wrong architecture')
            qnn.writestr(lite.JNI + 'libcdsprpc.so', b'not a vendor library')

    def run_stage(self, **options):
        # Override pins only for the synthetic test fixtures. No CLI overrides.
        with mock.patch.multiple(lite, MODEL_SHA=sha(self.apk), QNN_SHA=sha(self.aar),
                                 FULL_SHA=tier(self.full), SMALL_SHA=tier(self.small)):
            lite.stage(self.apk, self.aar, self.out, private=True, **options)

    def test_requires_private_build_and_both_archive_pins(self):
        with self.assertRaisesRegex(ValueError, 'private'):
            lite.stage(self.apk, self.aar, self.out)
        with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
            lite.main([str(self.apk), str(self.aar), str(self.out)])
        with self.assertRaisesRegex(ValueError, 'SHA-256.*apk'):
            lite.stage(self.apk, self.aar, self.out, private=True)
        with mock.patch.object(lite, 'MODEL_SHA', sha(self.apk)):
            with self.assertRaisesRegex(ValueError, 'SHA-256.*aar'):
                lite.stage(self.apk, self.aar, self.out, private=True)
        self.assertFalse(self.out.exists())

    def test_v79_only(self):
        self.run_stage()
        paths = {p.relative_to(self.out).as_posix() for p in self.out.rglob('*') if p.is_file()}
        self.assertEqual(paths, lite.expected_files(False))
        self.assertEqual(len(paths), 22)
        self.assertTrue(all('V81' not in p and 'cdsprpc' not in p and 'classes.dex' not in p for p in paths))
        self.assertEqual((self.out / 'gow3port/arm64/lib/libQnnHtp.so').read_bytes(), b'fixture')
        self.assertIn('gow3port/arm64/fsr4/adsp/libQnnHtpV79Skel.so', paths)
        self.assertIn('gow3port/arm64/fsr4/notices/qnn/LICENSE.pdf', paths)
        self.assertIn('gow3port/arm64/fsr4/notices/qnn/NOTICE.txt', paths)
        with self.assertRaises(FileExistsError):
            self.run_stage()

    def test_unsafe_member_names_and_symlinks(self):
        with ZipFile(self.aar, 'a') as archive:
            archive.writestr('../escape', b'bad')
        with self.assertRaisesRegex(ValueError, 'Unsafe'):
            self.run_stage()
        self.assertFalse((self.root / 'escape').exists())
        info = ZipInfo(lite.JNI + lite.SKEL)
        info.create_system = 3
        info.external_attr = (stat.S_IFLNK | 0o777) << 16
        with ZipFile(self.aar, 'w') as archive:
            archive.writestr(info, b'/dev/null')
        with self.assertRaisesRegex(ValueError, 'Invalid'):
            self.run_stage()
        self.assertFalse(self.out.exists())

    def test_duplicate_missing_and_oversized(self):
        with mock.patch.object(lite, 'MAX_MEMBER', 128):
            with self.assertRaisesRegex(ValueError, 'Invalid'):
                self.run_stage()
        with warnings.catch_warnings(), ZipFile(self.aar, 'a') as archive:
            warnings.simplefilter('ignore', UserWarning)
            archive.writestr(lite.JNI + lite.SKEL, b'duplicate')
        with self.assertRaisesRegex(ValueError, 'duplicate'):
            self.run_stage()
        with ZipFile(self.aar, 'w') as archive:
            archive.writestr('unrelated', b'not enough')
        with self.assertRaisesRegex(ValueError, 'Missing'):
            self.run_stage()
        self.assertFalse(self.out.exists())

    def test_reject_unknown_generator_before_execution(self):
        with mock.patch.object(subprocess, 'run') as run:
            with self.assertRaisesRegex(ValueError, 'SHA-256.*generator'):
                self.run_stage(generator=self.generator)
            run.assert_not_called()
        self.assertFalse(self.out.exists())

    def test_generator_must_publish_complete_matching_tier(self):
        def fake_run(command, **kwargs):
            self.assertTrue(kwargs['check'])
            self.assertEqual(command[1:3], ['-I', '-S'])
            self.assertEqual(sha(Path(command[3])), sha(self.generator))
            target = Path(command[4])
            for name, data in self.small.items():
                (target / name).write_bytes(data)

        with mock.patch.object(lite, 'GENERATOR_SHA', sha(self.generator)), \
             mock.patch.object(lite.shutil, 'which', return_value='/tools/spirv-val'), \
             mock.patch.object(subprocess, 'run') as run:
            with self.assertRaisesRegex(ValueError, 'Invalid model asset'):
                self.run_stage(generator=self.generator)
            self.assertFalse(self.out.exists())
            run.side_effect = fake_run
            self.run_stage(generator=self.generator)
            paths = {p.relative_to(self.out).as_posix() for p in self.out.rglob('*') if p.is_file()}
            self.assertEqual(paths, lite.expected_files(True))
            self.assertEqual(len(paths), 36)


if __name__ == '__main__':
    unittest.main()
