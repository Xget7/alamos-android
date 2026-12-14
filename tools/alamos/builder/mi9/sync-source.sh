#!/usr/bin/env bash
set -eo pipefail
test "$(findmnt -n -o SOURCE /build)" = /dev/nvme0n1p1
export PATH="$HOME/.local/bin:$HOME/.local/opt/blue-build/usr/bin:$PATH"
cd /build/lineage
repo init -u https://github.com/LineageOS/android.git -b lineage-24.0 --repo-rev=v2.71 \
  --depth=1 --no-clone-bundle --platform=linux --git-lfs
mkdir -p .repo/local_manifests
cp /data/blue-build/lineage/cepheus.xml .repo/local_manifests/
sync_ok=0
for attempt in 1 2 3; do
  echo "Lineage sync attempt $attempt/3 $(date -u +%FT%TZ)"
  if repo sync --current-branch --no-tags --optimized-fetch --retry-fetches=3 \
      --detach --force-checkout -j8; then
    sync_ok=1
    break
  fi
done
test "$sync_ok" = 1
repo manifest -r -o /data/blue-build/lineage/resolved-manifest.xml
du -sh /build/lineage
echo "Lineage sync done $(date -u +%FT%TZ)"
touch /data/blue-build/lineage/source-ready
