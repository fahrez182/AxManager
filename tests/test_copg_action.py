import os
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
ACTION = ROOT / 'plugins/COPG/action.sh'


class CopgActionTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.directory = Path(self.temp.name)
        shutil.copy(ACTION, self.directory / 'action.sh')
        self.bin = self.directory / 'bin'
        self.bin.mkdir()
        self.env = dict(os.environ, PATH=f'{self.bin}:/usr/bin:/bin', AXERONDIR='fixture')

    def run_action(self):
        return subprocess.run(['/bin/sh', str(self.directory / 'action.sh')],
                              env=self.env, capture_output=True, text=True)

    def fake_uid(self, uid):
        command = self.bin / 'id'
        command.write_text(f'#!/bin/sh\necho {uid}\n')
        command.chmod(0o755)

    def test_missing_controller_fails(self):
        self.fake_uid(2000)
        result = self.run_action()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('Android shell (UID 2000; not root)', result.stdout)
        self.assertIn('controller is missing or not executable', result.stdout)

    def test_non_executable_controller_fails(self):
        controller = self.directory / 'controller'
        controller.write_text('fixture')
        controller.chmod(0o644)
        result = self.run_action()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('controller is missing or not executable', result.stdout)

    def test_executable_controller_reports_only_file_presence(self):
        controller = self.directory / 'controller'
        controller.write_text('fixture')
        controller.chmod(0o755)
        self.fake_uid(0)
        result = self.run_action()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn('root (UID 0)', result.stdout)
        self.assertIn('does not verify that it runs', result.stdout)

    def test_unknown_uid_is_not_reported_as_root(self):
        self.fake_uid(12345)
        result = self.run_action()
        self.assertIn('UID: 12345 (not verified as root', result.stdout)


if __name__ == '__main__':
    unittest.main()
