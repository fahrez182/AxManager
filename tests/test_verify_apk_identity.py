import os
import io
import subprocess
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / 'tools/verify_apk_identity.py'
SDK = Path(os.environ.get('ANDROID_HOME', ''))
TOOLS = SDK / 'build-tools/36.0.0'
sys.path.insert(0, str(ROOT / 'tools'))
from sign_release_apk import sign_verified_apk
import sign_release_apk
from verify_apk_identity import VerificationError


class ApkIdentityIntegrationTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        required = [TOOLS / 'aapt', TOOLS / 'apksigner', SDK / 'platforms/android-36/android.jar']
        if not all(path.is_file() for path in required):
            raise unittest.SkipTest('Android build-tools 36 and platform 36 are required')
        cls.temp = tempfile.TemporaryDirectory(prefix="apk identity '")
        cls.root = Path(cls.temp.name)
        cls.addClassCleanup(cls.temp.cleanup)
        for name in ('first', 'second'):
            cls.run_ok(['keytool', '-genkeypair', '-keystore', str(cls.root / f'{name}.p12'),
                        '-storetype', 'PKCS12', '-storepass', 'syntheticpass', '-keypass', 'syntheticpass',
                        '-alias', 'test', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '2',
                        '-dname', f'CN={name}'])
        cls.reference = cls.build_apk('reference', 'test.example.app', 4, 'first')
        cls.match = cls.build_apk('match', 'test.example.app', 5, 'first')
        cls.other_key = cls.build_apk('other-key', 'test.example.app', 5, 'second')
        cls.other_package = cls.build_apk('other-package', 'test.other.app', 5, 'first')
        cls.older = cls.build_apk('older', 'test.example.app', 3, 'first')
        cls.invalid = cls.root / 'invalid.apk'
        cls.invalid.write_text('not an apk')

    @staticmethod
    def run_ok(args):
        result = subprocess.run([str(a) for a in args], text=True, capture_output=True)
        if result.returncode:
            raise AssertionError(f"Command failed: {args[0]}: {result.stderr}")

    @classmethod
    def build_apk(cls, name, package, version, key):
        manifest_dir = cls.root / name
        manifest_dir.mkdir()
        manifest = manifest_dir / 'AndroidManifest.xml'
        manifest.write_text(f'''<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{package}" android:versionCode="{version}" android:versionName="1"><uses-sdk android:minSdkVersion="26"/><application android:label="Test"/></manifest>''')
        unsigned = cls.root / f'{name}-unsigned.apk'
        result = cls.root / f'{name}.apk'
        cls.run_ok([TOOLS / 'aapt', 'package', '-f', '-M', manifest, '-I', SDK / 'platforms/android-36/android.jar', '-F', unsigned])
        cls.run_ok([TOOLS / 'apksigner', 'sign', '--ks', cls.root / f'{key}.p12', '--ks-key-alias', 'test',
                    '--ks-pass', 'pass:syntheticpass', '--key-pass', 'pass:syntheticpass', '--out', result, unsigned])
        return result

    def verify(self, candidate, reference=None):
        return subprocess.run([sys.executable, str(SCRIPT), str(candidate), str(reference or self.reference)],
                              text=True, capture_output=True)

    def test_same_identity_and_newer_version(self):
        result = self.verify(self.match)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn('verified signer certificates match', result.stdout)
        self.assertIn('not verified', result.stdout)

    def test_rejects_different_key(self):
        result = self.verify(self.other_key)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('Signing certificates differ', result.stderr)

    def test_rejects_different_package_and_downgrade(self):
        wrong_package = self.verify(self.other_package)
        self.assertNotEqual(wrong_package.returncode, 0)
        self.assertIn('Package names differ', wrong_package.stderr)
        older = self.verify(self.older)
        self.assertNotEqual(older.returncode, 0)
        self.assertIn('version code is lower', older.stderr)

    def test_rejects_invalid_apk(self):
        result = self.verify(self.invalid)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('could not verify', result.stderr)

    def test_device_checks_installed_base_without_installing_or_removing(self):
        adb = self.root / 'adb fixture'
        adb.write_text("""#!/usr/bin/env python3
import os, shutil, sys
args = sys.argv[1:]
assert args[:2] == ['-s', 'test-device']
args = args[2:]
if args == ['get-state']:
    print('device')
elif args == ['shell', 'pm', 'path', '--user', 'current', 'test.example.app']:
    if os.environ.get('TEST_INSTALLED') == '':
        sys.exit(1)
    print('package:/data/app/test/split_config.arm64_v8a.apk')
    print('package:/data/app/test/base.apk')
elif len(args) == 3 and args[:2] == ['pull', '/data/app/test/base.apk']:
    shutil.copyfile(os.environ['TEST_INSTALLED'], args[2])
else:
    raise AssertionError(args)
""", encoding='utf-8')
        adb.chmod(0o700)
        for apk, installed, expected in (
            (self.match, str(self.reference), 'verified signer certificates match'),
            (self.other_key, str(self.reference), 'Signing certificates differ'),
            (self.match, '', 'is not installed'),
        ):
            with self.subTest(apk=apk.name, installed=bool(installed)):
                result = subprocess.run(
                    [sys.executable, str(SCRIPT), str(apk), '--device', '--serial', 'test-device', '--adb', str(adb)],
                    env={**os.environ, 'TEST_INSTALLED': installed}, capture_output=True, text=True,
                )
                self.assertIn(expected, result.stdout + result.stderr)
                self.assertEqual(result.returncode, 0 if apk == self.match and installed else 1)

    def test_signs_with_matching_key_and_verifies(self):
        output = self.root / 'resigned.apk'
        sign_verified_apk(self.other_key, self.reference, self.root / 'first.p12', 'test', output,
                          'syntheticpass', 'syntheticpass', str(TOOLS / 'apksigner'), str(TOOLS / 'aapt'))
        self.assertEqual(self.verify(output).returncode, 0)

    def test_signing_rejects_wrong_key_password_and_existing_output(self):
        output = self.root / 'must-not-exist.apk'
        with self.assertRaisesRegex(VerificationError, 'Signing certificates differ'):
            sign_verified_apk(self.match, self.reference, self.root / 'second.p12', 'test', output,
                              'syntheticpass', 'syntheticpass', str(TOOLS / 'apksigner'), str(TOOLS / 'aapt'))
        self.assertFalse(output.exists())
        with self.assertRaisesRegex(VerificationError, 'Signing failed'):
            sign_verified_apk(self.match, self.reference, self.root / 'first.p12', 'test', output,
                              'wrong', 'wrong', str(TOOLS / 'apksigner'), str(TOOLS / 'aapt'))
        self.assertFalse(output.exists())
        output.write_bytes(b'keep')
        with self.assertRaisesRegex(VerificationError, 'Output already exists'):
            sign_verified_apk(self.match, self.reference, self.root / 'first.p12', 'test', output,
                              'syntheticpass', 'syntheticpass', str(TOOLS / 'apksigner'), str(TOOLS / 'aapt'))
        self.assertEqual(output.read_bytes(), b'keep')

    def test_signing_cli_prompts_and_writes_verified_output(self):
        output = self.root / 'cli-signed.apk'
        arguments = ['sign_release_apk.py', str(self.other_key), str(self.reference),
                     str(self.root / 'first.p12'), 'test', str(output)]
        with patch.object(sys, 'argv', arguments), \
             patch.object(sign_release_apk.getpass, 'getpass', side_effect=['syntheticpass', 'syntheticpass']) as prompt, \
             redirect_stdout(io.StringIO()):
            self.assertEqual(sign_release_apk.main(), 0)
        self.assertEqual(prompt.call_count, 2)
        self.assertEqual(self.verify(output).returncode, 0)


if __name__ == '__main__':
    unittest.main()
