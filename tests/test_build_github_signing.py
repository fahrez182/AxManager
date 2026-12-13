#!/usr/bin/env python3
"""Exercise signing choices with disposable JKS keys and a stub Android build."""
import base64
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]


class BuildSigningTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory(prefix='ax-sign-test-')
        cls.root = Path(cls.tmp.name)
        (cls.root / 'tools').mkdir()
        for name in ('build-github-apk.sh', 'verify_apk_native.py'):
            shutil.copy(ROOT / 'tools' / name, cls.root / 'tools')
        tools = cls.root / 'sdk/build-tools/36.0.0'
        tools.mkdir(parents=True)
        (tools / 'apksigner').write_text('#!/bin/sh\nexit 0\n')
        (tools / 'aapt').write_text("#!/bin/sh\nprintf \"package: name='frb.axeron.manager'\\nlaunchable-activity: name='example'\\nnative-code: 'arm64-v8a'\\n\"\n")
        for executable in ('apksigner', 'aapt'):
            (tools / executable).chmod(0o755)
        (cls.root / 'gradlew').write_text('''#!/usr/bin/env bash
set -euo pipefail
for name in AXMANAGER_SIGNING_KEY_BASE64 AXMANAGER_DEBUG_SIGNING_KEY_BASE64 AXMANAGER_DEBUG_STORE_PASSWORD AXMANAGER_DEBUG_KEY_ALIAS AXMANAGER_DEBUG_KEY_PASSWORD; do
    [[ ! -v "$name" ]] || { echo 'Signing secrets leaked to Gradle' >&2; exit 1; }
done
variant=debug
if [[ "$*" == *assembleRelease* ]]; then variant=release; fi
mkdir -p "manager/build/outputs/apk/$variant"
python3 - "$variant" <<'EOF'
import json, pathlib, struct, sys, zipfile
variant = sys.argv[1]
folder = pathlib.Path('manager/build/outputs/apk') / variant
# A synthetic AArch64 ELF shared object with one file-backed load segment.
elf = struct.pack('<16sHHIQQQIHHHHHH', bytes.fromhex('7f454c46020101'),
                  3, 183, 1, 0, 64, 0, 0, 64, 56, 1, 0, 0, 0)
elf += struct.pack('<IIQQQQQQ', 1, 4, 0, 0, 0, 120, 120, 4096)
with zipfile.ZipFile(folder / 'fixture.apk', 'w') as apk:
    for name in ('libcodm_assist.so', 'libax_offline.so', 'libAres.so',
                 'libAres4.so', 'libV3XXLIGH.so'):
        apk.writestr('lib/arm64-v8a/' + name, elf)
filters = [] if variant == 'debug' else [{'filterType': 'ABI', 'value': 'arm64-v8a'}]
(folder / 'output-metadata.json').write_text(json.dumps({'variantName':variant,'applicationId':'frb.axeron.manager','elements':[{'outputFile':'fixture.apk','filters':filters}]}))
EOF
jarsigner -keystore "$AXMANAGER_SIGNING_FILE" -storepass:env AXMANAGER_STORE_PASSWORD -keypass:env AXMANAGER_KEY_PASSWORD "manager/build/outputs/apk/$variant/fixture.apk" "$AXMANAGER_KEY_ALIAS" >/dev/null
''')
        (cls.root / 'gradlew').chmod(0o755)
        cls.keystore = cls.root / 'fixture.jks'
        subprocess.run(['keytool', '-genkeypair', '-keystore', str(cls.keystore), '-storetype', 'JKS',
                        '-alias', 'fixture', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10',
                        '-storepass', 'testpass', '-keypass', 'testpass', '-dname', 'CN=fixture'],
                       check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        cls.encoded = base64.b64encode(cls.keystore.read_bytes()).decode('ascii')

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def build(self, variant, extra=None, expect=0):
        env = {k: v for k, v in os.environ.items() if not k.startswith('AXMANAGER_')}
        env.update({'ANDROID_HOME': str(self.root / 'sdk')})
        env.update(extra or {})
        result = subprocess.run(['bash', 'tools/build-github-apk.sh', variant, str(self.root / 'out')],
                                cwd=self.root, env=env, text=True, capture_output=True)
        if expect == 0:
            self.assertEqual(result.returncode, 0, result.stderr)
        else:
            self.assertNotEqual(result.returncode, 0)
            return result
        apk = self.root / 'out' / ('AxManager-' + variant + '.apk')
        cert = subprocess.check_output(['keytool', '-printcert', '-jarfile', str(apk)], text=True)
        return re.search(r'SHA256: ([0-9A-F:]+)', cert).group(1)

    def test_default_debug_creates_a_new_certificate(self):
        self.assertNotEqual(self.build('debug'), self.build('debug'))

    def test_configured_debug_key_is_stable(self):
        config = {'AXMANAGER_DEBUG_SIGNING_KEY_BASE64': self.encoded,
                  'AXMANAGER_DEBUG_STORE_PASSWORD': 'testpass',
                  'AXMANAGER_DEBUG_KEY_ALIAS': 'fixture',
                  'AXMANAGER_DEBUG_KEY_PASSWORD': 'testpass'}
        first = self.build('debug', config)
        self.assertEqual(first, self.build('debug', config))
        self.assertEqual(first, self.build('release', {
            'AXMANAGER_SIGNING_KEY_BASE64': self.encoded, 'AXMANAGER_STORE_PASSWORD': 'testpass',
            'AXMANAGER_KEY_ALIAS': 'fixture', 'AXMANAGER_KEY_PASSWORD': 'testpass',
            'AXMANAGER_DEBUG_SIGNING_KEY_BASE64': 'invalid-debug-key'}))

    def test_partial_debug_configuration_fails_closed(self):
        result = self.build('debug', {'AXMANAGER_DEBUG_KEY_ALIAS': 'fixture'}, expect=1)
        self.assertIn('Set all four debug signing secrets', result.stderr)

    def test_invalid_debug_keystore_fails_closed(self):
        self.build('debug', {'AXMANAGER_DEBUG_SIGNING_KEY_BASE64': 'not-base64!',
                             'AXMANAGER_DEBUG_STORE_PASSWORD': 'testpass',
                             'AXMANAGER_DEBUG_KEY_ALIAS': 'fixture',
                             'AXMANAGER_DEBUG_KEY_PASSWORD': 'testpass'}, expect=1)


if __name__ == '__main__':
    unittest.main()
