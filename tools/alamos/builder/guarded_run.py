#!/usr/bin/env python3
"""Run a local build command with a host disk reserve and a persistent log."""
import argparse
import json
import os
import signal
from pathlib import Path
import shutil
import subprocess
import time


def memory_peaks():
    membership = Path('/proc/self/cgroup')
    if not membership.is_file():
        return {}
    relative = membership.read_text().strip().split('::', 1)[-1]
    group = Path('/sys/fs/cgroup') / relative.lstrip('/')
    peaks = {}
    for key, name in (('memory_peak_bytes', 'memory.peak'), ('swap_peak_bytes', 'memory.swap.peak')):
        if (group / name).is_file():
            peaks[key] = int((group / name).read_text())
    return peaks


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--log', type=Path, required=True)
    parser.add_argument('--reserve-gib', type=float, default=20)
    parser.add_argument('--watch', type=Path, action='append',
                        help='directory on a filesystem to monitor; repeat as needed (default: the log directory)')
    parser.add_argument('command', nargs=argparse.REMAINDER)
    args = parser.parse_args()
    command = args.command[1:] if args.command[:1] == ['--'] else args.command
    if not command:
        parser.error('a command is required after --')
    args.log.parent.mkdir(parents=True, exist_ok=True)
    watched = args.watch or [args.log.parent]

    def free_bytes():
        return min(shutil.disk_usage(path).free for path in watched)

    reserve = args.reserve_gib * 1024 ** 3
    if free_bytes() < reserve:
        raise SystemExit('Disk reserve would be violated; command was not started.')
    status = args.log.with_suffix(args.log.suffix + '.status.json')
    started = time.time()
    with args.log.open('a') as log:
        process = subprocess.Popen(command, stdout=log, stderr=subprocess.STDOUT,
                                   start_new_session=True)
        reason = None
        try:
            while process.poll() is None:
                free = free_bytes()
                status.write_text(json.dumps({'pid': process.pid, 'started': started,
                                             'free_bytes': free, 'state': 'running'}) + '\n')
                if free < reserve:
                    reason = 'host-disk-reserve'
                    os.killpg(process.pid, signal.SIGTERM)
                    break
                time.sleep(3)
            try:
                code = process.wait(timeout=30)
            except subprocess.TimeoutExpired:
                os.killpg(process.pid, signal.SIGKILL)
                code = process.wait()
        except BaseException:
            os.killpg(process.pid, signal.SIGTERM)
            raise
        status.write_text(json.dumps({'started': started, 'finished': time.time(),
                                     'exit_code': code, 'reason': reason,
                                     'free_bytes': free_bytes(),
                                     **memory_peaks(),
                                     'state': 'stopped' if reason else 'finished'}) + '\n')
    if reason == 'host-disk-reserve':
        raise SystemExit('Stopped owned build processes to preserve host disk reserve.')
    raise SystemExit(code)


if __name__ == '__main__':
    main()
