#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
cd /data/blue-build
test "$(findmnt -n -o SOURCE /data)" = /dev/sda2
job=${ALAMOS_JOB:-mi9}
source "$here/job.sh"
if ! read_job "$job"; then
  echo "Unknown build job: $job" >&2
  exit 1
fi
exec 9>build.lock
if ! flock -n 9; then
  echo "Another build launcher holds /data/blue-build/build.lock" >&2
  exit 1
fi
active=$(systemctl --user list-units --plain --no-legend \
  --state=active,activating,deactivating,reloading 'blue-*.service' | awk '{print $1}')
if test -n "$active"; then
  echo "Build service already active: $active" >&2
  exit 1
fi
test "${1:-}" != --idle || exit 0
release_date=${ALAMOS_RELEASE_DATE:-}
if [[ -n "$release_date" && ! "$release_date" =~ ^[0-9]{8}$ ]]; then
  echo "ALAMOS_RELEASE_DATE must have the format YYYYMMDD: $release_date" >&2
  exit 1
fi
unit="blue-$job-$(date -u +%Y%m%dT%H%M%S)"
log="/data/blue-build/logs/$unit.log"
printf '%s.service\n' "$unit" > "$job_record"
mode=(--wait --collect --quiet)
if test -n "${ALAMOS_DETACH:-}"; then
  mode=(--quiet)
else
  echo "log: $log"
fi
status=0
systemd-run --user --unit="$unit" "${mode[@]}" \
  --working-directory=/data/blue-build \
  -p MemoryAccounting=yes -p MemoryHigh=24G -p MemoryMax=28G \
  -p MemorySwapMax=40G -p OOMPolicy=stop \
  -p CPUWeight=10000 -p IOWeight=10000 \
  --setenv="ALAMOS_BUILD_JOBS=${ALAMOS_BUILD_JOBS:-8}" \
  --setenv="ALAMOS_LUNCH=$job_lunch" \
  --setenv="ALAMOS_OUT_DIR=$job_out" \
  --setenv="ALAMOS_OUT_TARGET=$job_out_target" \
  --setenv="ALAMOS_RELEASE_DATE=$release_date" \
  python3 "$here/guarded_run.py" --reserve-gib "$job_reserve" \
  --watch "$job_watch" --log "$log" -- bash "$here/$job_script" "$@" || status=$?
if test -n "${ALAMOS_DETACH:-}"; then
  echo "started: $unit.service"
  echo "log: $log"
  exit "$status"
fi
tail -n 40 "$log"
echo "log: $log"
if test "$status" -eq 0 && ! python3 "$here/build_result.py" "$log.status.json"; then
  echo "The build unit $unit stopped before the build ended." >&2
  status=1
fi
exit "$status"
