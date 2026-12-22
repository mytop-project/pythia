#!/usr/bin/env bash
set -euo pipefail
mapfile -t packages < <(find packages -name 'pythia-*.rpm')
[[ ${#packages[@]} == 1 ]]
sha256sum "${packages[0]}" | tee evidence/rpm.sha256
docker run --name install -v "$PWD/${packages[0]}:/package.rpm:ro" registry.fedoraproject.org/fedora:45 \
  sh -ec 'dnf -y install /package.rpm vulkan-tools glx-utils grim ImageMagick gdb
          rpm -q pythia SDL3 libdecor || :
          rpm -qa | sort' | tee evidence/install.log
docker commit install seat-test
sway --version | tee evidence/sway-version

run_case() (
  mode=$1
  out=$PWD/evidence/$mode
  mkdir "$out"
  export XDG_RUNTIME_DIR
  XDG_RUNTIME_DIR=$(mktemp -d)
  export WLR_BACKENDS=headless WLR_RENDERER=pixman WLR_LIBINPUT_NO_DEVICES=1
  echo 'output HEADLESS-1 resolution 1280x800' > "$XDG_RUNTIME_DIR/config"
  sway -c "$XDG_RUNTIME_DIR/config" > "$out/sway.log" 2>&1 &
  pid=$!
  trap 'kill "$pid" 2>/dev/null || true' EXIT
  export WAYLAND_DISPLAY
  for i in {1..100}; do
    socket=$(find "$XDG_RUNTIME_DIR" -type s -name 'wayland-*' -printf '%f' -quit)
    if [[ -n $socket ]]; then WAYLAND_DISPLAY=$socket; break; fi
    sleep .1
  done
  [[ -n $socket ]] || exit 1
  uid=$(id -u)
  options=()
  if [[ $mode == stack ]]; then options+=(--cap-add=SYS_PTRACE); fi
  timeout 240 docker run --rm --network none "${options[@]}" --user "$uid:$(id -g)" \
    -e HOME=/tmp -e CASE="$mode" -e WAYLAND_DISPLAY -e XDG_RUNTIME_DIR="/run/user/$uid" \
    -e PYTHIA_DATA_DIR=/tmp/pythia-data -e PYTHIA_DATADIR_OVERRIDE=/tmp/pythia-data/datadir \
    -v "$XDG_RUNTIME_DIR:/run/user/$uid" -v "$PWD/ci/seat:/seat:ro" \
    -v "$PWD/packaging/ci:/ci:ro" -v "$out:/out" seat-test \
    pythia --pythia-script /seat/window.py --out /out window > "$out/leg.log" 2>&1 &
  client=$!
  if [[ $mode == late ]]; then
    while kill -0 "$client" 2>/dev/null; do
      if grep -Eq 'wl_seat[@#][0-9]+\.capabilities\([0246]\)' "$out/ui-stderr.log" 2>/dev/null; then
        wlrctl pointer move 1 1
        break
      fi
      sleep .02
    done
  fi
  status=0
  wait "$client" || status=$?
  if [[ ! -s $out/ui-stderr.log ]]; then
    echo "$mode produced no window trace (container status $status)" >&2
    tail -n 50 "$out/leg.log" >&2
    exit 1
  fi
  grep -E 'wl_seat[@#]|wl_display[@#].*error|fatal' "$out/ui-stderr.log" | tee "$out/seat.log"
  if [[ $mode == stack ]]; then
    grep -A 16 'POINTER REQUEST' "$out/ui.log" || true
  fi
  python3 ci/seat/check.py "$mode" "$out/seat.log"
  [[ $status == 0 && $(identify -format '%k' "$out/window.png") -gt 1 ]]
)

failed=0
for mode in absent late stack; do
  echo "== $mode"
  # Separate shell keeps errexit active while collecting every case.
  if bash -euo pipefail -c "$(declare -f run_case); run_case $mode"; then
    echo "$mode passed"
  else
    echo "$mode failed"
    failed=1
  fi
done
exit "$failed"
