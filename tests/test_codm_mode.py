import os
import shutil
import subprocess
import tempfile
import time
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PLUGIN = ROOT / 'plugins/codm_performance'
PACKAGE = 'com.activision.callofduty.shooter'


class GameModeTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.plugin = self.root / 'plugin'
        shutil.copytree(PLUGIN, self.plugin)
        self.bin = self.root / 'bin'
        self.bin.mkdir()
        self.mode = self.root / 'mode'
        self.mode.write_text('standard')
        self.commands = self.root / 'commands'
        self.display_dump = self.root / 'display-dump'
        self.write_command('pm', '''#!/bin/sh
[ "${MOCK_SWITCH_ON_PM:-0}" != 1 ] || echo 10 > "$MOCK_USERFILE"
[ "$1" = path ] && [ "$2" = --user ] && [ "$4" = com.activision.callofduty.shooter ]
''')
        self.write_command('getprop', '''#!/bin/sh
case "$1" in ro.product.manufacturer) echo Samsung ;; ro.product.model) echo TestDevice ;; ro.build.version.release) echo 16 ;; esac
''')
        self.write_command('id', '''#!/bin/sh
[ "$1" = -u ] || exit 1
[ "${MOCK_UID_FAIL:-0}" != 1 ] || exit 1
echo "${MOCK_UID:-2000}"
''')
        self.write_command('dumpsys', '''#!/bin/sh
if [ "$*" = '-t 5 display' ]; then cat "$MOCK_DISPLAY_DUMP"; exit $?; fi
[ "$1" = package ] && [ "$2" = com.activision.callofduty.shooter ] || exit 1
[ "${MOCK_DUMP_FAIL:-0}" != 1 ] || exit 1
echo '  versionCode=321 minSdk=21 targetSdk=35'
echo '  versionName=1.0.52'
echo 'unrelated-private-package-data'
[ "${MOCK_DUMP_SWITCH_USER:-0}" != 1 ] || echo 10 > "$MOCK_USERFILE"
''')
        self.write_command('pidof', '''#!/bin/sh
[ "${MOCK_RUNNING:-0}" = 1 ] || [ -f "$MOCK_STARTED" ] || { [ "${MOCK_RUNNING_AFTER:-0}" = 1 ] && [ "$(cat "$MOCK_MODE")" = performance ]; }
''')
        self.write_command('am', '''#!/bin/sh
echo "launch $*" >> "$MOCK_COMMANDS"
[ "${MOCK_AM_STARTED:-0}" != 1 ] || touch "$MOCK_STARTED"
[ "${MOCK_AM_SWITCH_USER:-0}" != 1 ] || echo 10 > "$MOCK_USERFILE"
[ "${MOCK_AM_EXIT_FAIL:-0}" != 1 ] || { echo 'Activity command failed'; exit 1; }
[ "${MOCK_AM_FAIL:-0}" != 1 ] || { echo 'Error: activity not started'; exit 0; }
echo 'Starting: Intent'
''')
        self.write_command('cmd', '''#!/bin/sh
if [ "$1 $2" = 'activity get-current-user' ]; then
  if [ -f "$MOCK_USERFILE" ]; then cat "$MOCK_USERFILE"; else echo "${MOCK_USER:-0}"; fi
  exit 0
fi
if [ "$1 $2" = 'game list-modes' ]; then
  [ "${MOCK_LIST_FAIL:-0}" != 1 ] || { echo 'query failed'; exit 1; }
  printf '%s current mode: %s, available game modes: [%s]\\n' "$3" "$(cat "$MOCK_MODE")" "$MOCK_AVAILABLE"
  [ "${MOCK_SWITCH_ON_QUERY:-0}" != 1 ] || echo 10 > "$MOCK_USERFILE"
  exit 0
fi
if [ "$1 $2" = 'game list-configs' ]; then
  [ "${MOCK_CONFIG_FAIL:-0}" != 1 ] || { echo 'config query failed'; exit 1; }
  printf '%s interventions: %s\\n' "$3" "${MOCK_CONFIG:-No interventions}"
  exit 0
fi
if [ "$1 $2" = 'game mode' ]; then
  [ "$3" = --user ] || { echo 'missing user'; exit 1; }
  echo "$5 $6 user=$4" >> "$MOCK_COMMANDS"
  [ "${MOCK_SET_FAIL:-0}" != 1 ] || { echo 'set failed'; exit 1; }
  [ "${MOCK_RESTORE_FAIL:-0}" != 1 ] || [ "$5" = performance ] || { echo 'restore failed'; exit 1; }
  printf '%s' "$5" > "$MOCK_MODE"
  [ "${MOCK_SWITCH_ON_SET:-0}" != 1 ] || echo 10 > "$MOCK_USERFILE"
  exit 0
fi
exit 1
''')
        self.env = dict(os.environ, PATH=f'{self.bin}:/usr/bin:/bin', MOCK_MODE=str(self.mode),
                        AXERONDIR=str(self.root),
                        MOCK_STARTED=str(self.root / 'running'),
                        MOCK_USERFILE=str(self.root / 'current_user'),
                        MOCK_DISPLAY_DUMP=str(self.display_dump),
                        MOCK_COMMANDS=str(self.commands), MOCK_AVAILABLE='standard,performance,battery,custom')

    def write_command(self, name, body):
        path = self.bin / name
        path.write_text(body)
        path.chmod(0o755)

    def run_mode(self, action, package=PACKAGE):
        return subprocess.run(['/bin/sh', str(self.plugin / 'system/bin/codm-mode'), action, package],
                              env=self.env, text=True, capture_output=True)

    def test_enable_idempotent_and_restore(self):
        r = self.run_mode('enable')
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(self.mode.read_text(), 'performance')
        self.assertEqual((self.root / 'codm_performance_state/0' / (PACKAGE + '.mode')).read_text(), 'standard\n')
        self.assertEqual(self.run_mode('enable').returncode, 0)
        self.assertEqual(self.commands.read_text().count('performance'), 1)
        self.assertEqual(self.run_mode('restore').returncode, 0)
        self.assertEqual(self.mode.read_text(), 'standard')
        self.assertFalse((self.root / 'codm_performance_state/0' / (PACKAGE + '.mode')).exists())

    def test_unsupported_and_uninstalled_make_no_change(self):
        self.env['MOCK_AVAILABLE'] = 'standard,battery'
        self.assertNotEqual(self.run_mode('enable').returncode, 0)
        self.assertFalse(self.commands.exists())
        self.assertNotEqual(self.run_mode('enable', 'com.garena.game.codm').returncode, 0)
        self.assertFalse(self.commands.exists())

    def test_failure_keeps_saved_mode_and_external_change_is_not_overwritten(self):
        self.env['MOCK_SET_FAIL'] = '1'
        self.assertNotEqual(self.run_mode('enable').returncode, 0)
        self.assertTrue((self.root / 'codm_performance_state/0' / (PACKAGE + '.mode')).exists())
        del self.env['MOCK_SET_FAIL']
        self.mode.write_text('battery')
        self.assertNotEqual(self.run_mode('restore').returncode, 0)
        self.assertEqual(self.mode.read_text(), 'battery')

    def test_rejects_arbitrary_package_and_unknown_current_mode(self):
        self.assertNotEqual(self.run_mode('enable', 'com.example;touch injected').returncode, 0)
        self.mode.write_text('unknown')
        self.assertNotEqual(self.run_mode('enable').returncode, 0)
        self.assertFalse(self.commands.exists())

    def test_config_reports_actual_modes_and_interventions_without_changes(self):
        self.env['MOCK_CONFIG'] = 'mode=performance,fps=60,scaling=0.8'
        result = self.run_mode('config')
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn('Current: standard', result.stdout)
        self.assertIn('mode=performance,fps=60,scaling=0.8', result.stdout)
        self.assertEqual(self.mode.read_text(), 'standard')
        self.assertFalse(self.commands.exists())

    def test_display_ignores_other_displays_and_hz_outside_supported_modes(self):
        self.display_dump.write_text(
            ' mBaseDisplayInfo=DisplayInfo{"External", displayId 2, supportedModes [{id=5, fps=240.0}]}\n'
            ' mBaseDisplayInfo=DisplayInfo{"Built-in Screen", displayId 0, renderFrameRate 60.0, '
            'supportedModes [{id=1, width=1080, height=2340, fps=60.0, vsync=60.0, '
            'alternativeRefreshRates=[], supportedHdrTypes=[1, 2]}, '
            '{id=2, width=1080, height=2340, fps=120.0, vsync=120.0}], '
            'appsSupportedModes [{id=3, fps=144.0}]}\n'
        )
        result = self.run_mode('display', '')
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn('up to 120 Hz', result.stdout)
        self.assertNotIn('240', result.stdout)
        self.assertNotIn('144', result.stdout)
        self.assertFalse(self.commands.exists())

    def test_display_fails_cleanly_without_primary_modes_or_read_permission(self):
        result = self.run_mode('display', '')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('unavailable', result.stdout)
        self.display_dump.write_text(
            ' mBaseDisplayInfo=DisplayInfo{"Built-in", displayId 0, supportedModes [{id=1, fps=60.0},\n'
        )
        result = self.run_mode('display', '')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('could not be read', result.stdout)
        self.assertFalse(self.commands.exists())

    def test_diagnose_reports_conditions_without_changing_settings(self):
        self.write_command('settings', """#!/bin/sh
[ "$*" = 'get global low_power' ] || { echo settings-write >> "$MOCK_COMMANDS"; exit 1; }
echo 1
""")
        self.write_command('dumpsys', """#!/bin/sh
case "$*" in
  '-t 5 thermalservice')
    printf '%s\\n' 'IsStatusOverride: false' 'Thermal Status: 3' 'HAL Ready: true'
    echo 'private sensor detail' ;;
  '-t 5 display') cat "$MOCK_DISPLAY_DUMP" ;;
  *) exit 1 ;;
esac
""")
        self.display_dump.write_text(
            ' mBaseDisplayInfo=DisplayInfo{"Built-in", displayId 0, supportedModes [{id=1, fps=120.0}]}\n'
        )
        result = self.run_mode('diagnose')
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn('حالت بازی اندروید: standard', result.stdout)
        self.assertIn('ذخیرهٔ باتری: روشن', result.stdout)
        self.assertIn('فشار گرمایی شدید', result.stdout)
        self.assertIn('up to 120 Hz', result.stdout)
        self.assertIn('FPS واقعی بازی را اندازه نمی‌گیرد', result.stdout)
        self.assertNotIn('private sensor detail', result.stdout)
        self.assertFalse(self.commands.exists())
        self.assertFalse((self.root / 'codm_performance_state').exists())

    def test_diagnose_does_not_treat_missing_or_overridden_data_as_normal(self):
        self.write_command('settings', '#!/bin/sh\necho null\n')
        self.write_command('dumpsys', """#!/bin/sh
[ "$*" = '-t 5 thermalservice' ] || exit 1
printf '%s\\n' "IsStatusOverride: ${MOCK_OVERRIDE:-true}" 'Thermal Status: 0' "HAL Ready: ${MOCK_READY:-true}"
exit "${MOCK_THERMAL_EXIT:-0}"
""")
        for overrides in ({}, {'MOCK_OVERRIDE': 'false', 'MOCK_READY': 'false'},
                          {'MOCK_OVERRIDE': 'false', 'MOCK_THERMAL_EXIT': '1'}):
            with self.subTest(overrides=overrides):
                self.env.update(overrides)
                result = self.run_mode('diagnose')
                self.assertEqual(result.returncode, 1)
                self.assertIn('حالت بازی اندروید: standard', result.stdout)
                self.assertIn('ذخیرهٔ باتری: وضعیت نامشخص', result.stdout)
                self.assertIn('گرما: وضعیت نامشخص', result.stdout)
                for key in overrides:
                    del self.env[key]

    def test_status_reports_actual_execution_identity(self):
        for uid, label in [('0', 'root'), ('2000', 'Android shell; not root'), ('10342', 'not root or Android shell')]:
            with self.subTest(uid=uid):
                self.env['MOCK_UID'] = uid
                result = self.run_mode('status')
                self.assertEqual(result.returncode, 0)
                self.assertIn(f'Execution UID: {uid} ({label})', result.stdout)
        self.env['MOCK_UID_FAIL'] = '1'
        self.assertIn('Execution UID: unknown', self.run_mode('status').stdout)

    def test_status_reports_game_version_without_full_package_dump(self):
        result = self.run_mode('status')
        self.assertEqual(result.returncode, 0)
        self.assertIn('Game version: 1.0.52 (code: 321)', result.stdout)
        self.assertIn('Device: Samsung TestDevice', result.stdout)
        self.assertIn('Android: 16', result.stdout)
        self.assertNotIn('unrelated-private-package-data', result.stdout)
        self.assertFalse(self.commands.exists())

    def test_status_still_works_when_game_version_cannot_be_read(self):
        self.env['MOCK_DUMP_FAIL'] = '1'
        result = self.run_mode('status')
        self.assertEqual(result.returncode, 0)
        self.assertIn('Game version: unavailable', result.stdout)
        self.assertIn('Current: standard', result.stdout)

    def test_status_detects_user_switch_during_package_query(self):
        self.env['MOCK_DUMP_SWITCH_USER'] = '1'
        result = self.run_mode('status')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('Android user changed', result.stdout)
        self.assertNotIn('Game version: 1.0.52', result.stdout)

    def test_config_reports_query_error_without_changing_mode(self):
        self.env['MOCK_CONFIG_FAIL'] = '1'
        result = self.run_mode('config')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('config query failed', result.stdout)
        self.assertEqual(self.mode.read_text(), 'standard')
        self.assertFalse(self.commands.exists())

    def test_global_status_fails_when_installed_game_cannot_be_queried(self):
        self.env['MOCK_LIST_FAIL'] = '1'
        result = self.run_mode('status', '')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('query failed', result.stdout)
        self.assertEqual(self.mode.read_text(), 'standard')

    def test_restore_reports_failure_when_already_restored_state_cannot_be_removed(self):
        self.assertEqual(self.run_mode('enable').returncode, 0)
        saved = self.root / 'codm_performance_state/0' / (PACKAGE + '.mode')
        self.mode.write_text('standard')
        self.write_command('rm', '#!/bin/sh\nexit 1\n')
        result = self.run_mode('restore')
        self.assertNotEqual(result.returncode, 0)
        self.assertTrue(saved.exists())
        self.assertIn('could not be removed', result.stdout)

    def test_500_invalid_package_variants_do_not_change_mode(self):
        marker = self.root / 'injected'
        patterns = (
            lambda i: f'{PACKAGE}.{i}',
            lambda i: f'{PACKAGE} {i}',
            lambda i: f'{PACKAGE};touch {marker}{i}',
            lambda i: f'{PACKAGE}$(touch {marker}{i})',
            lambda i: f'{PACKAGE}\n{i}',
            lambda i: f'{PACKAGE}\t{i}',
            lambda i: f'{PACKAGE}#{i}',
            lambda i: f'{PACKAGE}/../{i}',
            lambda i: f'{PACKAGE}%00{i}',
            lambda i: f'{PACKAGE}|{i}',
        )
        values = [pattern(i) for i in range(50) for pattern in patterns]
        self.assertEqual(len(set(values)), 500)
        for action in ('enable', 'config', 'restore', 'launch', 'session'):
            for value in values:
                result = self.run_mode(action, value)
                self.assertNotEqual(result.returncode, 0, (action, value))
        self.assertEqual(self.mode.read_text(), 'standard')
        self.assertFalse(self.commands.exists())
        self.assertEqual(list(self.root.glob('injected*')), [])

    def test_saved_mode_is_separate_per_android_user(self):
        self.assertEqual(self.run_mode('enable').returncode, 0)
        self.env['MOCK_USER'] = '10'
        self.assertNotEqual(self.run_mode('restore').returncode, 0)
        self.assertEqual(self.mode.read_text(), 'performance')

    def test_user_switch_during_mode_query_does_not_save_or_change_mode(self):
        self.env['MOCK_SWITCH_ON_QUERY'] = '1'
        result = self.run_mode('enable')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('Android user changed', result.stdout)
        self.assertEqual(self.mode.read_text(), 'standard')
        self.assertFalse(self.commands.exists())
        self.assertFalse((self.root / 'codm_performance_state/0' / (PACKAGE + '.mode')).exists())

    def test_user_switch_during_launch_does_not_modify_another_user(self):
        self.env['MOCK_SWITCH_ON_PM'] = '1'
        result = self.run_mode('launch')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('Android user changed', result.stdout)
        self.assertEqual(self.mode.read_text(), 'standard')
        self.assertFalse(self.commands.exists())

    def test_user_switch_during_set_keeps_original_user_backup(self):
        self.env['MOCK_SWITCH_ON_SET'] = '1'
        result = self.run_mode('enable')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('Android user changed', result.stdout)
        self.assertEqual(self.commands.read_text().strip(), f'performance {PACKAGE} user=0')
        self.assertTrue((self.root / 'codm_performance_state/0' / (PACKAGE + '.mode')).exists())

    def test_uninstall_restores_current_user(self):
        self.assertEqual(self.run_mode('enable').returncode, 0)
        result = subprocess.run(['/bin/sh', str(self.plugin / 'uninstall.sh')],
                                env=self.env, text=True, capture_output=True)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual(self.mode.read_text(), 'standard')

    def test_launch_only_after_performance_mode_is_confirmed(self):
        result = self.run_mode('launch')
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        commands = self.commands.read_text().splitlines()
        self.assertEqual(commands[0], f'performance {PACKAGE} user=0')
        self.assertEqual(commands[1], 'launch start --user 0 -a android.intent.action.MAIN '
                         f'-c android.intent.category.LAUNCHER -p {PACKAGE}')

    def test_session_launch_failure_restores_and_clears_session(self):
        self.env['MOCK_AM_FAIL'] = '1'
        result = self.run_mode('session')
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.mode.read_text(), 'standard')
        self.assertFalse((self.root / 'codm_performance_state/0' / (PACKAGE + '.mode')).exists())
        self.assertFalse((self.root / 'codm_performance_state/0' / (PACKAGE + '.session')).exists())

    def test_session_launch_starts_detached_monitor_and_restores(self):
        self.env['MOCK_AM_STARTED'] = '1'
        self.write_command('sleep', '#!/bin/sh\nrm -f "$MOCK_STARTED"\n')
        result = self.run_mode('session')
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn('monitoring requested', result.stdout)
        session = self.root / 'codm_performance_state/0' / (PACKAGE + '.session')
        deadline = time.monotonic() + 5
        while (session.exists() or self.mode.read_text() != 'standard') and time.monotonic() < deadline:
            time.sleep(0.01)
        self.assertEqual(self.mode.read_text(), 'standard')
        self.assertFalse(session.exists())
        self.assertFalse((self.root / 'codm_performance_state/0' / (PACKAGE + '.mode')).exists())

    def test_session_monitors_when_game_starts_during_launch_race(self):
        self.write_command('pidof', '''#!/bin/sh
[ -f "$MOCK_STARTED" ] && exit 0
if [ "$(cat "$MOCK_MODE")" = performance ] && [ ! -f "$AXERONDIR/handoff" ]; then
  touch "$MOCK_STARTED" "$AXERONDIR/handoff"
  exit 0
fi
exit 1
''')
        self.check_interrupted_session_monitor()
        self.assertNotIn('launch ', self.commands.read_text())

    def test_session_monitors_when_launch_reports_error_but_game_is_running(self):
        self.env.update(MOCK_AM_FAIL='1', MOCK_AM_STARTED='1')
        self.check_interrupted_session_monitor()

    def check_interrupted_session_monitor(self):
        self.addCleanup((self.root / 'release').touch)
        self.write_command('sleep', '''#!/bin/sh
touch "$AXERONDIR/watching"
while [ ! -f "$AXERONDIR/release" ]; do /bin/sleep 0.01; done
rm -f "$MOCK_STARTED"
''')
        result = self.run_mode('session')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('monitoring requested', result.stdout)
        session = self.root / 'codm_performance_state/0' / (PACKAGE + '.session')
        deadline = time.monotonic() + 5
        while not (self.root / 'watching').exists() and time.monotonic() < deadline:
            time.sleep(0.01)
        self.assertTrue((self.root / 'watching').exists())
        self.assertTrue(session.exists())
        self.assertEqual(self.mode.read_text(), 'performance')
        (self.root / 'release').touch()
        deadline = time.monotonic() + 5
        while (session.exists() or self.mode.read_text() != 'standard') and time.monotonic() < deadline:
            time.sleep(0.01)
        self.assertEqual(self.mode.read_text(), 'standard')
        self.assertFalse(session.exists())

    def test_session_does_not_change_an_existing_performance_mode(self):
        self.mode.write_text('performance')
        result = self.run_mode('session')
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn('no automatic restoration was scheduled', result.stdout)
        self.assertFalse((self.root / 'codm_performance_state/0' / (PACKAGE + '.session')).exists())
        self.assertNotIn('performance ', self.commands.read_text())

    def test_watch_restores_after_process_was_seen_and_then_ended(self):
        self.assertEqual(self.run_mode('enable').returncode, 0)
        session = self.root / 'codm_performance_state/0' / (PACKAGE + '.session')
        session.write_text('12-34\n')
        (self.root / 'running').touch()
        self.write_command('sleep', '#!/bin/sh\nrm -f "$MOCK_STARTED"\n')
        result = subprocess.run(['/bin/sh', str(self.plugin / 'system/bin/codm-mode'),
                                 'watch', PACKAGE, '0', '12-34'], env=self.env,
                                text=True, capture_output=True, timeout=5)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn('Previous mode restored.', result.stdout)
        self.assertEqual(self.mode.read_text(), 'standard')
        self.assertFalse(session.exists())
        self.assertFalse((self.root / 'codm_performance_state/0' / (PACKAGE + '.mode')).exists())

    def test_watch_never_observing_process_keeps_recovery_data(self):
        self.assertEqual(self.run_mode('enable').returncode, 0)
        session = self.root / 'codm_performance_state/0' / (PACKAGE + '.session')
        session.write_text('12-34\n')
        self.write_command('sleep', '#!/bin/sh\nexit 0\n')
        result = subprocess.run(['/bin/sh', str(self.plugin / 'system/bin/codm-mode'),
                                 'watch', PACKAGE, '0', '12-34'], env=self.env,
                                text=True, capture_output=True, timeout=5)
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.mode.read_text(), 'performance')
        self.assertTrue(session.exists())
        self.assertTrue((self.root / 'codm_performance_state/0' / (PACKAGE + '.mode')).exists())
        self.assertEqual(self.run_mode('restore').returncode, 0)
        self.assertFalse(session.exists())

    def test_watch_retains_performance_across_a_short_process_gap(self):
        self.assertEqual(self.run_mode('enable').returncode, 0)
        session = self.root / 'codm_performance_state/0' / (PACKAGE + '.session')
        session.write_text('12-34\n')
        (self.root / 'running').touch()
        self.env['MOCK_SLEEP_COUNT'] = str(self.root / 'sleep-count')
        self.env['MOCK_OBSERVED_MODES'] = str(self.root / 'observed-modes')
        self.write_command('sleep', '''#!/bin/sh
count=0
if [ -f "$MOCK_SLEEP_COUNT" ]; then count=$(cat "$MOCK_SLEEP_COUNT"); fi
count=$((count + 1))
echo "$count" > "$MOCK_SLEEP_COUNT"
cat "$MOCK_MODE" >> "$MOCK_OBSERVED_MODES"
echo >> "$MOCK_OBSERVED_MODES"
case "$count" in
  1|4) rm -f "$MOCK_STARTED" ;;
  3) touch "$MOCK_STARTED" ;;
esac
''')
        result = subprocess.run(['/bin/sh', str(self.plugin / 'system/bin/codm-mode'),
                                 'watch', PACKAGE, '0', '12-34'], env=self.env,
                                text=True, capture_output=True, timeout=5)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual((self.root / 'observed-modes').read_text().splitlines(),
                         ['performance'] * 6)
        self.assertEqual(self.mode.read_text(), 'standard')
        self.assertFalse(session.exists())

    def test_stale_watcher_cannot_restore_a_new_session(self):
        self.assertEqual(self.run_mode('enable').returncode, 0)
        session = self.root / 'codm_performance_state/0' / (PACKAGE + '.session')
        session.write_text('12-34\n')
        self.assertEqual(self.run_mode('restore').returncode, 0)
        self.assertEqual(self.run_mode('enable').returncode, 0)
        session.write_text('56-78\n')
        result = subprocess.run(['/bin/sh', str(self.plugin / 'system/bin/codm-mode'),
                                 'restore', PACKAGE, '0', '12-34'], env=self.env,
                                text=True, capture_output=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.mode.read_text(), 'performance')
        self.assertEqual(session.read_text(), '56-78\n')

    def test_pending_session_blocks_another_enable_until_manual_restore(self):
        self.assertEqual(self.run_mode('enable').returncode, 0)
        session = self.root / 'codm_performance_state/0' / (PACKAGE + '.session')
        session.write_text('12-34\n')
        result = self.run_mode('enable')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('previous session is pending', result.stdout)
        self.assertEqual(self.run_mode('restore').returncode, 0)
        self.assertFalse(session.exists())
        self.assertEqual(self.run_mode('enable').returncode, 0)

    def test_watch_does_not_override_a_change_made_elsewhere(self):
        self.assertEqual(self.run_mode('enable').returncode, 0)
        session = self.root / 'codm_performance_state/0' / (PACKAGE + '.session')
        session.write_text('12-34\n')
        self.mode.write_text('battery')
        (self.root / 'running').touch()
        self.write_command('sleep', '#!/bin/sh\nrm -f "$MOCK_STARTED"\n')
        result = subprocess.run(['/bin/sh', str(self.plugin / 'system/bin/codm-mode'),
                                 'watch', PACKAGE, '0', '12-34'], env=self.env,
                                text=True, capture_output=True, timeout=5)
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.mode.read_text(), 'battery')
        self.assertTrue(session.exists())

    def test_restore_with_session_token_waits_for_running_game(self):
        self.assertEqual(self.run_mode('enable').returncode, 0)
        session = self.root / 'codm_performance_state/0' / (PACKAGE + '.session')
        session.write_text('12-34\n')
        (self.root / 'running').touch()
        result = subprocess.run(['/bin/sh', str(self.plugin / 'system/bin/codm-mode'),
                                 'restore', PACKAGE, '0', '12-34'], env=self.env,
                                text=True, capture_output=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.mode.read_text(), 'performance')
        self.assertTrue(session.exists())

    def test_launch_rejects_unsupported_mode_and_running_game(self):
        self.env['MOCK_AVAILABLE'] = 'standard,battery'
        self.assertNotEqual(self.run_mode('launch').returncode, 0)
        self.assertFalse(self.commands.exists())
        self.env['MOCK_AVAILABLE'] = 'standard,performance'
        self.env['MOCK_RUNNING'] = '1'
        self.assertNotEqual(self.run_mode('launch').returncode, 0)
        self.assertFalse(self.commands.exists())

    def test_launch_reports_activity_failure_and_race(self):
        self.env['MOCK_AM_FAIL'] = '1'
        self.assertNotEqual(self.run_mode('launch').returncode, 0)
        self.assertEqual(self.mode.read_text(), 'standard')
        self.assertFalse((self.root / 'codm_performance_state/0' / (PACKAGE + '.mode')).exists())
        self.commands.unlink()
        self.env['MOCK_RUNNING_AFTER'] = '1'
        self.assertNotEqual(self.run_mode('launch').returncode, 0)
        self.assertNotIn('launch ', self.commands.read_text())

    def test_launch_command_failure_restores_newly_changed_mode(self):
        self.env['MOCK_AM_EXIT_FAIL'] = '1'
        result = self.run_mode('launch')
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.mode.read_text(), 'standard')
        self.assertIn('Previous mode restored.', result.stdout)

    def test_failed_launch_preserves_mode_when_game_started(self):
        self.env.update(MOCK_AM_FAIL='1', MOCK_AM_STARTED='1')
        result = self.run_mode('launch')
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.mode.read_text(), 'performance')
        self.assertTrue((self.root / 'codm_performance_state/0' / (PACKAGE + '.mode')).exists())
        self.assertIn('Game is running', result.stdout)

    def test_failed_launch_preserves_existing_user_selection(self):
        self.assertEqual(self.run_mode('enable').returncode, 0)
        self.env['MOCK_AM_FAIL'] = '1'
        self.assertNotEqual(self.run_mode('launch').returncode, 0)
        self.assertEqual(self.mode.read_text(), 'performance')
        self.assertTrue((self.root / 'codm_performance_state/0' / (PACKAGE + '.mode')).exists())

    def test_failed_launch_does_not_restore_on_another_android_user(self):
        self.env.update(MOCK_AM_FAIL='1', MOCK_AM_SWITCH_USER='1')
        result = self.run_mode('launch')
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.mode.read_text(), 'performance')
        self.assertTrue((self.root / 'codm_performance_state/0' / (PACKAGE + '.mode')).exists())
        self.assertIn('Android user changed', result.stdout)

    def test_failed_launch_retains_backup_if_restoration_fails(self):
        self.env.update(MOCK_AM_FAIL='1', MOCK_RESTORE_FAIL='1')
        result = self.run_mode('launch')
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.mode.read_text(), 'performance')
        self.assertTrue((self.root / 'codm_performance_state/0' / (PACKAGE + '.mode')).exists())
        self.assertIn('Automatic restoration failed', result.stdout)


if __name__ == '__main__':
    unittest.main()
