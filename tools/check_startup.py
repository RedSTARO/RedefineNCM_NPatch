"""Cold-start the installed integrated APK, not the official player. No installs or data resets."""

import argparse
import json
import re
import shlex
import subprocess
import time

from integrate import CODE, HOST, RELEASE, TARGET, VERSION, require


def main_exits(history, package=TARGET):
    """Identify individual exits even when Android reuses a PID or drops old entries."""
    records = {}
    for block in re.split(r'ApplicationExitInfo #\d+:', history)[1:]:
        stamp = re.search(r'timestamp=(.*?)\s+pid=(\d+)\b', block)
        detail = re.search(r'process=' + re.escape(package) + r'\s+reason=([^\n]+)', block)
        if stamp and detail:
            records[stamp.groups()] = detail[1].strip()
    return records


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('-s', '--serial', required=True, help='ADB device serial')
    parser.add_argument('--original-package', action='store_true', help=f'Check the integrated APK using {HOST}')
    args = parser.parse_args()
    package = HOST if args.original_package else TARGET

    def shell(*cmd, allow_missing=False):
        result = subprocess.run(['adb', '-s', args.serial, 'shell', shlex.join(cmd)], capture_output=True,
                                text=True, errors='replace', timeout=60)
        if not (allow_missing and result.returncode == 1 and not result.stderr):
            require(result.returncode == 0, result.stderr.strip() or f'{cmd[0]} failed')
        return result.stdout.strip()

    def pid():
        return shell('pidof', package, allow_missing=True)

    def exits():
        return main_exits(shell('dumpsys', 'activity', 'exit-info', package), package)

    def exited():
        for (stamp, old_pid), detail in exits().items():
            if (stamp, old_pid) not in previous and (not process or process == old_pid):
                raise SystemExit(f'Integrated process exited: pid={old_pid} at {stamp} reason={detail}')
        raise SystemExit('Integrated process stopped or restarted. No new matching exit record.')

    if args.original_package:
        paths = shell('pm', 'path', package).splitlines()
        require(len(paths) == 1 and paths[0].startswith('package:'), 'No integrated base APK installed')
        try:
            config = json.loads(shell('unzip', '-p', paths[0].removeprefix('package:'), 'assets/npatch/config.json'))
        except (SystemExit, ValueError):
            config = None
        require(isinstance(config, dict) and config.get('newPackage') == package,
                'Installed APK is not the original-package NPatch build; no app was stopped')

    intent = ['-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.LAUNCHER']
    launcher = shell('cmd', 'package', 'resolve-activity', '--brief', *intent, package)
    component = launcher.splitlines()[-1] if launcher else ''
    require(re.fullmatch(re.escape(package) + r'/[\w.]+', component), 'No integrated launcher installed')
    # Stop only the integrated package. A successful ActivityManager reply can precede process death.
    shell('am', 'force-stop', package)
    previous = exits()
    since = shell('date', '+%s')
    launch = shell('am', 'start', '-W', *intent, '-n', component)
    require('Status: ok' in launch, 'ActivityManager did not start the integrated activity')
    process = pid()
    if not process:
        exited()
    require(process.isdecimal(), 'Expected a single main process')
    for _ in range(10):
        time.sleep(1)
        if pid() != process:
            exited()
    focus = shell('dumpsys', 'window')
    require(any('mCurrentFocus=' in line and f' {package}/' in line for line in focus.splitlines()),
            'Integrated window not focused. Check the lock screen and any system dialogs.')
    logs = shell('logcat', '-d', '-T', since + '.000', '--pid=' + process, '-s', 'RedefineNCM:I')
    marker = f'module={RELEASE} host={VERSION}/{CODE} '
    require(any(marker in line and 'framework=NPatch/' in line for line in logs.splitlines()),
            'No successful RedefineNCM application callback for this launch')
    print(f'PASS: {package} pid={process}, foreground after 10s, NPatch module initialized')


if __name__ == '__main__':
    try:
        main()
    except (OSError, subprocess.TimeoutExpired) as error:
        raise SystemExit(str(error)) from None
