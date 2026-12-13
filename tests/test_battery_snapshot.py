import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


PLUGIN = Path(__file__).resolve().parents[1] / "plugins/battery_snapshot"
DUMP = """Current Battery Service state:
  AC powered: false
  USB powered: true
  Wireless powered: false
  Dock powered: false
  status: 2
  present: true
  level: 39
  scale: 50
  temperature: 338
  technology: private-test-data
"""


class BatterySnapshotTest(unittest.TestCase):
    def read(self, data, exit_code=0):
        with tempfile.TemporaryDirectory() as folder:
            command = Path(folder) / "dumpsys"
            command.write_text(
                '#!/bin/sh\n[ "$*" = "-t 4 battery" ] || exit 99\nprintf "%s\\n" "$FIX_DUMP"\nexit "$FIX_EXIT"\n'
            )
            command.chmod(0o755)
            busybox = os.environ.get("FIX_BUSYBOX")
            shell = [busybox, "ash"] if busybox else ["/bin/sh"]
            return subprocess.run(
                [*shell, str(PLUGIN / "system/bin/ax-battery-snapshot")],
                text=True, capture_output=True, check=False, timeout=5,
                env=dict(os.environ, PATH=folder + ":" + os.environ["PATH"],
                         FIX_DUMP=data, FIX_EXIT=str(exit_code)),
            )

    def test_scales_level_and_reports_temperature_and_usb(self):
        result = self.read(DUMP)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(json.loads(result.stdout), {
            "percent": 78, "temperatureTenths": 338, "status": 2, "source": "usb",
        })

    def test_unknown_fields_do_not_turn_into_zero(self):
        result = self.read("level: 62\nscale: 100\ntemperature: -999\nUSB powered: false\nstatus: 1")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(json.loads(result.stdout), {
            "percent": 62, "temperatureTenths": None, "status": None, "source": None,
        })

    def test_unplugged_battery_and_negative_temperature(self):
        result = self.read(DUMP.replace("USB powered: true", "USB powered: false")
                           .replace("status: 2", "status: 3")
                           .replace("temperature: 338", "temperature: -15"))
        self.assertEqual(result.returncode, 0, result.stderr)
        reading = json.loads(result.stdout)
        self.assertEqual(reading["source"], "battery")
        self.assertEqual(reading["temperatureTenths"], -15)

    def test_unavailable_does_not_return_an_old_or_fake_value(self):
        for dump, exit_code in [(DUMP, 1), ("Permission denied", 0),
                                (DUMP.replace("present: true", "present: false"), 0)]:
            with self.subTest(dump=dump, exit_code=exit_code):
                result = self.read(dump, exit_code)
                self.assertEqual(result.returncode, 1)
                self.assertEqual(result.stdout, "")
                self.assertEqual(result.stderr.strip(), "battery_unavailable")

    def test_android_simulation_state_is_not_a_live_measurement(self):
        result = self.read("  (UPDATES STOPPED -- use 'reset' to restart)\n" + DUMP)
        self.assertEqual(result.returncode, 1)
        self.assertEqual(result.stdout, "")
        self.assertEqual(result.stderr.strip(), "battery_frozen")
