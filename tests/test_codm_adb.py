import importlib.util
import pathlib
import subprocess
import unittest
from unittest.mock import patch


ROOT = pathlib.Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("codm_adb", ROOT / "tools/codm_adb.py")
codm_adb = importlib.util.module_from_spec(spec)
spec.loader.exec_module(codm_adb)


class CodmAdbTests(unittest.TestCase):
    @patch.object(codm_adb.uuid, "uuid4")
    @patch.object(codm_adb.subprocess, "run")
    def test_enable_uses_selected_device_and_validated_package(self, run, random_id):
        random_id.return_value.hex = "abc123"
        run.return_value = subprocess.CompletedProcess([], 0)
        self.assertEqual(codm_adb.main(["--serial", "device-1", "--region", "garena", "enable"]), 0)
        calls = [call.args[0] for call in run.call_args_list]
        self.assertTrue(all(call[:3] == ["adb", "-s", "device-1"] for call in calls))
        self.assertEqual(calls[0][3:], ["shell", "mkdir", "-p", codm_adb.REMOTE_DIR + "/system/bin"])
        self.assertEqual(calls[1][3], "push")
        self.assertEqual(calls[1][-1], codm_adb.REMOTE_BIN + ".abc123")
        self.assertEqual(calls[2][3:], ["shell", "mv", codm_adb.REMOTE_BIN + ".abc123", codm_adb.REMOTE_BIN])
        self.assertEqual(calls[3][3:], ["shell", "sh", codm_adb.REMOTE_BIN, "enable", codm_adb.PACKAGES["garena"]])

    @patch.object(codm_adb.subprocess, "run")
    def test_failed_deployment_never_runs_game_command(self, run):
        run.side_effect = [subprocess.CompletedProcess([], 0), subprocess.CompletedProcess([], 1)]
        self.assertEqual(codm_adb.main(["enable"]), 1)
        self.assertEqual(run.call_count, 2)

    @patch.object(codm_adb.subprocess, "run")
    def test_remote_restore_failure_propagates(self, run):
        run.side_effect = [subprocess.CompletedProcess([], 0)] * 3 + [subprocess.CompletedProcess([], 7)]
        self.assertEqual(codm_adb.main(["restore"]), 7)
        self.assertEqual(run.call_args.args[0][-2:], ["restore", codm_adb.PACKAGES["global"]])

    @patch.object(codm_adb.subprocess, "run")
    def test_display_has_no_package_argument(self, run):
        run.return_value = subprocess.CompletedProcess([], 0)
        self.assertEqual(codm_adb.main(["display"]), 0)
        self.assertEqual(run.call_args.args[0][-1], "display")

    @patch.object(codm_adb.subprocess, "run", side_effect=FileNotFoundError("missing adb"))
    def test_missing_adb_returns_error(self, run):
        self.assertEqual(codm_adb.main(["status"]), 1)

    @patch.object(codm_adb.subprocess, "run")
    def test_unknown_package_is_rejected_before_any_adb_call(self, run):
        with self.assertRaises(SystemExit):
            codm_adb.main(["--region", "untrusted;command", "enable"])
        run.assert_not_called()


if __name__ == "__main__":
    unittest.main()
