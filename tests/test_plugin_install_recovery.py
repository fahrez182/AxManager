import os
import subprocess
import tempfile
import time
import unittest
import zipfile
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
FUNCTIONS = ROOT / 'manager/src/main/assets/scripts/functions.sh'


class PluginInstallRecoveryTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.ax = self.root / 'axeron'
        self.temp_dir = self.root / 'cache'
        self.temp_dir.mkdir()
        (self.temp_dir / 'unrelated').write_text('keep')
        self.bin = self.root / 'bin'
        self.bin.mkdir()
        self.command('dos2unix', '#!/bin/sh\ncat\n')
        self.command('getprop', '''#!/bin/sh
case "$1" in ro.build.version.sdk) echo 36 ;; ro.product.cpu.abi) echo arm64-v8a ;; esac
''')
        self.env = dict(os.environ, PATH=f'{self.bin}:/usr/bin:/bin',
                        AXERONDIR=str(self.ax), TMPDIR=str(self.temp_dir),
                        AXERONVER='30000', FIX_FUNCTIONS=str(FUNCTIONS),
                        FIX_ZIP=str(self.root / 'module.zip'))
        self.shell = [self.env['FIX_BUSYBOX'], 'ash'] if 'FIX_BUSYBOX' in self.env else ['/bin/sh']

    def command(self, name, text):
        path = self.bin / name
        path.write_text(text)
        path.chmod(0o755)

    def archive(self, plugin_id='demo_plugin', customize=None):
        with zipfile.ZipFile(self.env['FIX_ZIP'], 'w') as zf:
            zf.writestr('module.prop', f'id={plugin_id}\nname=Demo\nauthor=Test\naxeronPlugin=30000\n')
            zf.writestr('payload.txt', 'new content')
            if customize is not None:
                zf.writestr('customize.sh', customize)

    def old_install(self):
        old = self.ax / 'plugins/demo_plugin'
        old.mkdir(parents=True)
        (old / 'saved-data').write_text('keep old data')
        update = self.ax / 'plugins_update/demo_plugin'
        update.mkdir(parents=True)
        (update / 'old-marker').write_text('keep old marker')
        return old, update

    def run_install(self, auto='true'):
        script = '. "$FIX_FUNCTIONS"\nset_perm_recursive() { :; }\nZIPFILE="$FIX_ZIP"\ninstall_plugin "$FIX_AUTO"\necho caller-continues\n'
        return subprocess.run(self.shell + ['-c', script], env=dict(self.env, FIX_AUTO=auto),
                              capture_output=True, text=True, timeout=10)

    def assert_old_preserved(self, old, update):
        self.assertEqual((old / 'saved-data').read_text(), 'keep old data')
        self.assertEqual((update / 'old-marker').read_text(), 'keep old marker')
        self.assertEqual((self.temp_dir / 'unrelated').read_text(), 'keep')

    def test_abort_restores_previous_plugin_and_update_state(self):
        old, update = self.old_install()
        self.archive(customize='abort "intentional failure"\n')
        result = self.run_install()
        self.assertNotEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn('intentional failure', result.stdout)
        self.assert_old_preserved(old, update)
        self.assertFalse((self.ax / 'plugin_install_transactions/demo_plugin').exists())

    def test_early_success_exit_is_rolled_back_and_reported_as_failure(self):
        old, update = self.old_install()
        self.archive(customize='exit 0\n')
        result = self.run_install()
        self.assertNotEqual(result.returncode, 0)
        self.assert_old_preserved(old, update)

    def test_failed_customization_is_reported_and_restored(self):
        old, update = self.old_install()
        self.archive(customize='false\n')
        result = self.run_install()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('Plugin customization failed', result.stdout)
        self.assert_old_preserved(old, update)

    def test_success_replaces_plugin_and_preserves_caller_cache(self):
        old, update = self.old_install()
        self.archive(customize='printf "customized" > "$MODPATH/custom-output"\n')
        result = self.run_install(auto='false')
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn('caller-continues', result.stdout)
        self.assertEqual((old / 'custom-output').read_text(), 'customized')
        self.assertEqual((old / 'payload.txt').read_text(), 'new content')
        self.assertTrue((old / 'disable').exists())
        self.assertTrue((old / 'update').exists())
        self.assertTrue((update / 'update_install').exists())
        self.assertFalse((old / 'saved-data').exists())
        self.assertFalse((self.ax / 'plugin_install_transactions/demo_plugin').exists())
        self.assertEqual((self.temp_dir / 'unrelated').read_text(), 'keep')

    def test_extraction_failure_restores_existing_plugin(self):
        old, update = self.old_install()
        self.archive()
        self.command('unzip', '''#!/bin/sh
case "$*" in *'-x META-INF/*'*) exit 1 ;; esac
exec /usr/bin/unzip "$@"
''')
        result = self.run_install()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('archive extraction failed', result.stdout)
        self.assert_old_preserved(old, update)

    def test_corrupt_archive_is_rejected_before_touching_existing_plugin(self):
        old, update = self.old_install()
        Path(self.env['FIX_ZIP']).write_bytes(b'not a zip')
        result = self.run_install()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('Invalid or corrupt plugin archive', result.stdout)
        self.assert_old_preserved(old, update)

    def test_failed_new_install_leaves_no_plugin(self):
        self.archive(customize='abort "bad install"\n')
        result = self.run_install()
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse((self.ax / 'plugins/demo_plugin').exists())

    def test_skip_unzip_keeps_the_documented_custom_install_path(self):
        self.archive(customize='''SKIPUNZIP=1
unzip -o "$ZIPFILE" module.prop -d "$MODPATH" >/dev/null || abort "missing prop"
unzip -p "$ZIPFILE" payload.txt > "$MODPATH/selected" || abort "missing payload"
''')
        result = self.run_install()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        plugin = self.ax / 'plugins/demo_plugin'
        self.assertEqual((plugin / 'selected').read_text(), 'new content')
        self.assertFalse((plugin / 'payload.txt').exists())

    def test_failed_restore_retains_original_in_recovery_directory(self):
        old, update = self.old_install()
        self.archive(customize='abort "failed"\n')
        self.command('mv', '''#!/bin/sh
case "$1" in */plugin_install_transactions/demo_plugin/previous) exit 1 ;; esac
exec /bin/mv "$@"
''')
        result = self.run_install()
        self.assertNotEqual(result.returncode, 0)
        recovery = self.ax / 'plugin_install_transactions/demo_plugin/previous'
        self.assertEqual((recovery / 'saved-data').read_text(), 'keep old data')
        self.assertFalse(old.exists())
        self.assertEqual((update / 'old-marker').read_text(), 'keep old marker')
        self.assertIn('Previous plugin retained at', result.stdout)

    def test_termination_restores_previous_plugin(self):
        old, update = self.old_install()
        self.env['FIX_READY'] = str(self.root / 'ready')
        self.archive(customize='touch "$FIX_READY"\nwhile :; do sleep 0.05; done\n')
        script = '. "$FIX_FUNCTIONS"\nset_perm_recursive() { :; }\nZIPFILE="$FIX_ZIP"\ninstall_plugin true\n'
        process = subprocess.Popen(self.shell + ['-c', script], env=self.env,
                                   stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
        try:
            deadline = time.monotonic() + 5
            while not (self.root / 'ready').exists() and process.poll() is None and time.monotonic() < deadline:
                time.sleep(0.01)
            self.assertTrue((self.root / 'ready').exists(), 'customize script did not start')
            process.terminate()
            stdout, stderr = process.communicate(timeout=5)
            self.assertNotEqual(process.returncode, 0, stdout + stderr)
            self.assert_old_preserved(old, update)
        finally:
            if process.poll() is None:
                process.kill()
                process.communicate(timeout=5)

    def test_existing_transaction_blocks_install_without_touching_it(self):
        old, update = self.old_install()
        transaction = self.ax / 'plugin_install_transactions/demo_plugin/previous'
        transaction.mkdir(parents=True)
        (transaction / 'recovery').write_text('do not delete')
        self.archive()
        result = self.run_install()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('recovery is required', result.stdout)
        self.assert_old_preserved(old, update)
        self.assertEqual((transaction / 'recovery').read_text(), 'do not delete')

    def test_invalid_plugin_id_is_rejected_before_files_are_changed(self):
        old, update = self.old_install()
        self.archive(plugin_id='../demo_plugin')
        result = self.run_install()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('Invalid plugin ID', result.stdout)
        self.assert_old_preserved(old, update)

    def test_empty_axeron_directory_is_rejected_before_installing(self):
        self.archive()
        self.env['AXERONDIR'] = ''
        result = self.run_install()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('Invalid AxManager directory', result.stdout)
        self.assertEqual((self.temp_dir / 'unrelated').read_text(), 'keep')


if __name__ == '__main__':
    unittest.main()
