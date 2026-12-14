#!/usr/bin/env bash
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
third_party="$root/os/vendor/alamos/third_party"
engine="$root/os/vendor/alamos/native/alamos_wake/third_party/ha_microwakeword"
kissfft_dir="$third_party/kissfft"
flatbuffers_dir="$third_party/flatbuffers"
tflm_dir="$third_party/tflite-micro"
onnxruntime_dir="$third_party/onnxruntime"
replace_flag=--replace
replaced=("$kissfft_dir" "$flatbuffers_dir" "$tflm_dir" "$onnxruntime_dir" "$engine")
if [[ $# -ne 1 || $1 != "$replace_flag" ]]; then
  echo "Usage: tools/alamos/vendor-third-party.sh $replace_flag" >&2
  echo "The script deletes these directories and downloads them again:" >&2
  printf '  %s\n' "${replaced[@]}" >&2
  echo "Give $replace_flag to confirm the delete." >&2
  exit 2
fi
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

fetch() {
  curl -fsSL -o "$3" "$1"
  echo "$2  $3" | shasum -a 256 -c - >/dev/null
}

kissfft_rev=7bce4153c6bc8aba2db0e889e576f9d00505cbe1
tflm_rev=2747abd5c82a95fb1624106a946fc671c31f16e8
flatbuffers_rev=0100f6a5779831fa7a651e4b67ef389a8752bd9b
ha_rev=a3977600880047566d1f8f497ab99e29f3b56423
onnxruntime_version=1.28.0

fetch "https://github.com/mborgerding/kissfft/archive/$kissfft_rev.tar.gz" \
  7ad1124648a46977b16ddde03bf243bcd52fc452516c57016584ab4b4f2baadc "$work/kissfft.tar.gz"
fetch "https://github.com/tensorflow/tflite-micro/archive/$tflm_rev.tar.gz" \
  6ac0c8ef35f267cf3baf05dc094d4fd158864d4cc830d490b752994e58add8c8 "$work/tflm.tar.gz"
fetch "https://github.com/google/flatbuffers/archive/$flatbuffers_rev.tar.gz" \
  85db3520acc4010b21984e2fb5ead3ec0d2c48df8009b614cb73562a82846554 "$work/flatbuffers.tar.gz"
for archive in kissfft tflm flatbuffers; do
  mkdir "$work/$archive"
  tar -xzf "$work/$archive.tar.gz" -C "$work/$archive" --strip-components=1
done

rm -rf "$kissfft_dir"
mkdir -p "$kissfft_dir/tools"
cp "$work/kissfft/"{kiss_fft.c,kiss_fft.h,_kiss_fft_guts.h,kiss_fft_log.h,COPYING} "$kissfft_dir/"
cp -R "$work/kissfft/LICENSES" "$kissfft_dir/"
cp "$work/kissfft/"{kiss_fftr.c,kiss_fftr.h} "$kissfft_dir/tools/"

rm -rf "$flatbuffers_dir"
mkdir -p "$flatbuffers_dir"
cp -R "$work/flatbuffers/include" "$flatbuffers_dir/"
cp "$work/flatbuffers/LICENSE" "$flatbuffers_dir/"

rm -rf "$tflm_dir"
mkdir -p "$tflm_dir"
(cd "$work/tflm" && find \
    tensorflow/lite/c tensorflow/lite/core tensorflow/lite/kernels \
    tensorflow/lite/micro tensorflow/lite/schema \
    tensorflow/lite/experimental/microfrontend/lib \
    tensorflow/compiler/mlir/lite \
    tensorflow/lite -maxdepth 99 \( -name '*.h' -o -name '*.c' -o -name '*.cc' \) \
  | grep -v -E '_test\.cc$|/(examples|tools|python|testing|benchmarks|integration_tests|models|testdata|docs)/' \
  | grep -v -E '/micro/(arc_custom|arc_emsdp|bluepill|ceva|chre|cortex_m_corstone_300|cortex_m_generic|hexagon|riscv32_generic|xtensa|kernels/(arc_mli|ceva|cmsis_nn|ethos_u|xtensa|xtensa_hifi))/' \
  | grep -v -E '^tensorflow/lite/(signal|experimental/microfrontend/(ops|python))/' \
  | sort -u | while read -r file; do
      mkdir -p "$tflm_dir/$(dirname "$file")"
      cp "$file" "$tflm_dir/$file"
    done)
mkdir -p "$tflm_dir/signal/micro/kernels"
cp "$work/tflm/signal/micro/kernels/"{rfft.h,irfft.h} "$tflm_dir/signal/micro/kernels/"
cp "$work/tflm/LICENSE" "$tflm_dir/"

fetch "https://api.nuget.org/v3-flatcontainer/microsoft.ml.onnxruntime/$onnxruntime_version/microsoft.ml.onnxruntime.$onnxruntime_version.nupkg" \
  769d1d3ea8ab6cd69f737c9dd4d4462aa4ad0ccfa106eaf506efc40d7bead5db "$work/onnxruntime.zip"
rm -rf "$onnxruntime_dir"
mkdir -p "$onnxruntime_dir/include"
for header in onnxruntime_c_api.h onnxruntime_error_code.h onnxruntime_ep_c_api.h; do
  unzip -p "$work/onnxruntime.zip" "build/native/include/$header" > "$onnxruntime_dir/include/$header"
done
unzip -p "$work/onnxruntime.zip" LICENSE > "$onnxruntime_dir/LICENSE"

rm -rf "$engine"
mkdir -p "$engine"
ha="https://raw.githubusercontent.com/home-assistant/android/$ha_rev"
while read -r sha file; do
  fetch "$ha/microwakeword/src/main/cpp/$file" "$sha" "$engine/$file"
done <<'ENGINE'
c523a255435a990412c66de99e443b8567d701338091d123f4a6bdbac1f4f769 MicroWakeWordEngine.cpp
337593bd01f1103b1afde39419b6647e6f4eebaf70ad2416dbf70640543ce1eb MicroWakeWordEngine.h
32f761aacc11f99ef67b33e4e2ebfef6e81d815618745cf07495d1ae53a00a81 MicroFrontendWrapper.cpp
856d6e9c38a9ff4d8ec1a3d23d3f156c65bafb9a0cf35e7251c563a03e70bdeb MicroFrontendWrapper.h
a919e0935f1b6dc1db8465a4b653e21c0492a9d484213e2478f8bc535962b4bc Logging.h
ENGINE
fetch "$ha/LICENSE.md" c71d239df91726fc519c6eb72d318ec65820627232b2f796219e87dcf35d0ab4 "$engine/LICENSE"
patch -s -p1 -d "$engine" < "$engine-alamos.patch"
