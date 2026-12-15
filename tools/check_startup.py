"""Cold-start the installed integrated APK, not the official player. No installs or data resets."""

import argparse
import re
import subprocess
import time

from integrate import CODE, RELEASE, TARGET, VERSION, require


def main_exits(history):
    """Identify individual exits even when Android reuses a PID or drops old entries."""
    records = {}
    for block in re.split(r'ApplicationExitInfo #\d+:', history)[1:]:
        stamp = re.search(r'timestamp=(.*?)\s+pid=(\d+)\b', block)
        detail = re.search(r'process=' + re.escape(TARGET) + r'\s+reason=([^\n]+)', block)
        if stamp and detail:
            records[stamp.groups()] = detail[1].strip()
    return records


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('-s', '--serial', required=True, help='ADB device serial')
    args = parser.parse_args()

    def shell(*cmd, allow_missing=False):
        result = subprocess.run(['adb', '-s', args.serial, 'shell', *cmd], capture_output=True,
                                text=True, errors='replace', timeout=60)
        if not (allow_missing and result.returncode == 1 and not result.stderr):
            require(result.returncode == 0, result.stderr.strip() or f'{cmd[0]} failed')
        return result.stdout.strip()

    def pid():
        return shell('pidof', TARGET, allow_missing=True)

    def exits():
        return main_exits(shell('dumpsys', 'activity', 'exit-info', TARGET))

    def exited():
        for (stamp, old_pid), detail in exits().items():
            if (stamp, old_pid) not in previous and (not process or process == old_pid):
                raise SystemExit(f'Integrated process exited: pid={old_pid} at {stamp} reason={detail}')
        raise SystemExit('Integrated process stopped or restarted. No new matching exit record.')

    intent = ['-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.LAUNCHER']
    launcher = shell('cmd', 'package', 'resolve-activity', '--brief', *intent, TARGET)
    component = launcher.splitlines()[-1] if launcher else ''
    require(re.fullmatch(re.escape(TARGET) + r'/[\w.]+', component), 'No integrated launcher installed')
    # Stop only the integrated package. A successful ActivityManager reply can precede process death.
    shell('am', 'force-stop', TARGET)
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
    require(any('mCurrentFocus=' in line and f' {TARGET}/' in line for line in focus.splitlines()),
            'Integrated window not focused. Check the lock screen and any system dialogs.')
    logs = shell('logcat', '-d', '-T', since + '.000', '--pid=' + process, '-s', 'RedefineNCM:I')
    marker = f'module={RELEASE} host={VERSION}/{CODE} '
    require(any(marker in line and 'framework=NPatch/' in line for line in logs.splitlines()),
            'No successful RedefineNCM application callback for this launch')
    print(f'PASS: {TARGET} pid={process}, foreground after 10s, NPatch module initialized')


if __name__ == '__main__':
    try:
        main()
    except (OSError, subprocess.TimeoutExpired) as error:
        raise SystemExit(str(error)) from None
