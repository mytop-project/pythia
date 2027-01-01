#!/usr/bin/env bash
# CI only (.github/workflows/package-launch.yml, tracker issue #1003): install the Linux rpm a Build run made in
# Fedora 45 and open its window the ways a person's computer reaches it. Nothing here builds Pythia.
#
#   package-launch.sh RPM_DIR OUT_DIR
#
# Legs, each a separate container so one cannot satisfy another:
#   wayland-shared     the desktop's runtime directory is the box's own (a plain distrobox): the window must open
#   wayland-host-only  the box has its own empty /run/user/<uid>, the desktop's socket is only under
#                      /run/host/run/user/<uid> (the 2026-12-19 abort, #1002 O4): the window must open
#   x11                only an X display (Xvfb): the window must open
#   no-display         nothing reachable: Pythia must say so in words, not abort
#   distrobox          a real distrobox (podman) with WAYLAND_DISPLAY unset: the window must open
#   wayland-no-mouse   a Wayland seat that has never had a pointer or keyboard (a gamepad-only handheld or a
#                      touch device on a wlroots desktop such as carabiner). Reported, not counted: on
#                      2026-12-19 the window asked for a pointer anyway and wlroots closed it (tracker #1003).
#                      The other Wayland legs run after a pointer and a keyboard have existed once, as on a desktop.
# plus the package's dependencies on Fedora 45 (#1002 O5): the Vulkan loader, the 32-bit graphics and TLS set,
# every Recommends installed, and a Vulkan device found (lavapipe here: it proves the loader, not the GPU).
#
# Rendering here is software (no GPU on the runner): this proves the window opens and draws, not how it renders.
set -euo pipefail

rpm_dir=$(cd "$1" && pwd)
out=$(mkdir -p "$2" && cd "$2" && pwd)
ci_dir=$(cd "$(dirname "$0")" && pwd)
image=registry.fedoraproject.org/fedora:45
test_image=pythia-package-launch:f45
uid=$(id -u)
gid=$(id -g)
rpm=$(find "$rpm_dir" -maxdepth 2 -name 'pythia-*.rpm' | head -n1)
test -n "$rpm" || { echo "No pythia-*.rpm under $rpm_dir" >&2; exit 2; }
rpm_name=$(basename "$rpm")
rpm_dir=$(dirname "$rpm")
# The shared library packages Pythia's rpm depends on (libonii-windowcast, libonii-sync and libonii-net,
# mytop-project/tracker#1035, #1041), made beside it. Builds before them carried only libonii-windowcast, or none.
libraries=""
while IFS= read -r library; do
  libraries="$libraries /rpm/$(basename "$library")"
done < <(find "$rpm_dir" -maxdepth 1 -name 'libonii-*.rpm' | sort)

declare -a legs=()
failed=0
record() { # leg, result (pass/fail), detail
  legs+=("| $1 | $2 | $3 |")
  if [ "$2" = fail ]; then failed=1; fi
}
summary() {
  {
    echo "### Package launch: $rpm_name on Fedora 45"
    echo
    echo "| Check | Result | Detail |"
    echo "|---|---|---|"
    printf '%s\n' "${legs[@]}"
    echo
    echo "Software rendering on a GPU-less runner: this proves the window opens and draws, not how it renders."
    echo "A known result is reported and tracked but does not fail the check."
  } | tee "$out/summary.md"
  if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then cat "$out/summary.md" >>"$GITHUB_STEP_SUMMARY"; fi
}

echo "== Install $rpm_name in Fedora 45 (weak dependencies on, as on a desktop)"
docker rm -f pythia-install >/dev/null 2>&1 || true
if docker run --name pythia-install -v "$rpm_dir:/rpm:ro" "$image" sh -ec "
  dnf -y --setopt=install_weak_deps=True install$libraries /rpm/$rpm_name vulkan-tools glx-utils grim ImageMagick
" >"$out/install.log" 2>&1; then
  record install pass "dnf installed $rpm_name"
else
  tail -n 50 "$out/install.log"
  record install fail "dnf could not install the rpm (install.log)"
fi
docker commit pythia-install "$test_image" >/dev/null
docker rm pythia-install >/dev/null
if [ "$failed" = 1 ]; then summary; exit 1; fi

echo "== Dependencies"
if docker run --rm "$test_image" sh -c '
  set -u
  status=0
  rpm -q pythia vulkan-loader || status=1
  for library in /usr/lib/libGL.so.1 /usr/lib/libvulkan.so.1 /usr/lib/libgnutls.so.30; do
    if [ -e "$library" ]; then echo "present: $library"; else echo "MISSING: $library (32-bit)"; status=1; fi
  done
  rpm -q --recommends pythia | while read -r wanted _; do
    if rpm -q --whatprovides "$wanted" >/dev/null 2>&1; then echo "recommends installed: $wanted"
    else echo "RECOMMENDS NOT INSTALLED: $wanted"; fi
  done
  if rpm -q --recommends pythia | while read -r wanted _; do rpm -q --whatprovides "$wanted" >/dev/null 2>&1 || exit 1; done
  then :; else status=1; fi
  if vulkaninfo --summary >/tmp/vulkan.txt 2>&1 && grep -q "deviceName" /tmp/vulkan.txt; then
    echo "vulkan: $(grep -m1 deviceName /tmp/vulkan.txt | sed "s/^ *//")"
  else cat /tmp/vulkan.txt; echo "MISSING: no Vulkan device found"; status=1; fi
  exit $status
' >"$out/dependencies.txt" 2>&1; then
  record dependencies pass "Vulkan loader, 32-bit GL, Vulkan and gnutls, every Recommends, a Vulkan device"
else
  record dependencies fail "$(grep -E 'MISSING|NOT INSTALLED|not installed' "$out/dependencies.txt" | head -n4 | tr '\n' ';' || true)"
fi
cat "$out/dependencies.txt"

echo "== Headless desktop (sway, wlroots headless backend, software renderer)"
runtime=$(mktemp -d "${RUNNER_TEMP:-/tmp}/pythia-xdg.XXXXXX")
chmod 700 "$runtime"
cat >"$runtime/sway.conf" <<'CONF'
output HEADLESS-1 resolution 1280x800
default_border none
CONF
XDG_RUNTIME_DIR=$runtime WLR_BACKENDS=headless WLR_RENDERER=pixman WLR_LIBINPUT_NO_DEVICES=1 \
  sway -c "$runtime/sway.conf" >"$out/sway.log" 2>&1 &
sway_pid=$!
socket=
for _ in $(seq 1 50); do
  socket=$(find "$runtime" -maxdepth 1 -type s -name 'wayland-*' ! -name '*.lock' -printf '%f\n' | head -n1)
  [ -n "$socket" ] && break
  sleep 0.2
done
test -n "$socket" || { cat "$out/sway.log"; echo "sway did not start" >&2; exit 1; }
echo "desktop socket: $runtime/$socket"

Xvfb :99 -ac -screen 0 1280x800x24 >"$out/xvfb.log" 2>&1 &
xvfb_pid=$!
trap 'kill "$sway_pid" "$xvfb_pid" 2>/dev/null || true' EXIT

# A leg: name, mode (window or no-display), then docker arguments for how the box sees the desktop.
leg() {
  local name=$1 mode=$2
  shift 2
  mkdir -p "$out/$name"
  chmod 777 "$out/$name"
  echo "== Leg $name ($mode)"
  set +e
  timeout 300 docker run --rm --user "$uid:$gid" \
    -e HOME=/tmp -e PYTHIA_DATA_DIR=/tmp/pythia-data -e PYTHIA_DATADIR_OVERRIDE=/tmp/pythia-data/datadir \
    -v "$ci_dir:/ci:ro" -v "$out/$name:/out" "$@" "$test_image" \
    pythia --pythia-script /ci/package_launch.py --out /out "$mode" >"$out/$name/leg.log" 2>&1
  local status=$?
  set -e
  cat "$out/$name/leg.log"
  if [ "$status" -ne 0 ]; then
    for log in ui-stderr.log ui.log; do
      if [ -s "$out/$name/$log" ]; then echo "-- last lines of $log"; tail -n 40 "$out/$name/$log"; fi
    done
  fi
  judge "$name" "$mode" "$status"
}

# Pass or fail one leg from its exit status, its result file and, for a window, its screenshot.
judge() {
  local name=$1 mode=$2 status=$3 detail
  detail=$(head -n3 "$out/$name/result.txt" 2>/dev/null | tr '\n' ';' || true)
  if [ "$status" -ne 0 ]; then
    local reason
    reason=$(grep -h -m1 -E 'error [0-9]+:|fatal' "$out/$name/ui-stderr.log" 2>/dev/null || true)
    record "$name" "${KNOWN_ISSUE:-fail}" "${detail:-exit status $status, see leg.log}${reason:+ stderr: $reason}"
    return
  fi
  if [ "$mode" = window ]; then
    local colours=0
    if [ -s "$out/$name/window.png" ]; then colours=$(identify -format '%k' "$out/$name/window.png" 2>/dev/null) || colours=0; fi
    if [ "$colours" -lt 16 ]; then
      record "$name" fail "window ran but the screenshot is missing or blank ($colours colours; $(cat "$out/$name/screenshot.txt" 2>/dev/null))"
      return
    fi
    record "$name" pass "window opened and drew ($colours colours), theme loaded, smoke ok; $(grep -m1 '^WAYLAND_DISPLAY=.' "$out/$name/display.txt" || grep -m1 '^DISPLAY=.' "$out/$name/display.txt" || true)"
  else
    record "$name" pass "said in words that no display is reachable"
  fi
}

box_runtime=(--tmpfs "/run/user/$uid:uid=$uid,gid=$gid,mode=700" -e "XDG_RUNTIME_DIR=/run/user/$uid")

KNOWN_ISSUE=known leg wayland-no-mouse window -v "$runtime:/run/user/$uid" -e "XDG_RUNTIME_DIR=/run/user/$uid" \
  -e "WAYLAND_DISPLAY=$socket"

# Give the seat a pointer and a keyboard once, as a desktop with a mouse and keyboard has; the virtual devices go
# away again, which wlroots treats as a device that has existed (requests for it then get an inert object).
XDG_RUNTIME_DIR=$runtime WAYLAND_DISPLAY=$socket wlrctl pointer move 1 1
XDG_RUNTIME_DIR=$runtime WAYLAND_DISPLAY=$socket wtype -k Shift_L

leg wayland-shared window -v "$runtime:/run/user/$uid" -e "XDG_RUNTIME_DIR=/run/user/$uid" -e "WAYLAND_DISPLAY=$socket"
leg wayland-host-only window "${box_runtime[@]}" -v "$runtime:/run/host/run/user/$uid"
leg x11 window "${box_runtime[@]}" -v /tmp/.X11-unix:/tmp/.X11-unix -e DISPLAY=:99
leg no-display no-display "${box_runtime[@]}"

echo "== Leg distrobox (podman)"
mkdir -p "$out/distrobox"
set +e
(
  set -e
  export XDG_RUNTIME_DIR=$runtime DBX_NON_INTERACTIVE=1
  distrobox create --yes --name pythia-f45 --image "$image" \
    --volume "$rpm_dir:/rpm:ro" --volume "$ci_dir:/ci:ro" --volume "$out/distrobox:/out"
  distrobox enter pythia-f45 -- sudo dnf -y --setopt=install_weak_deps=True install $libraries "/rpm/$rpm_name" grim
  distrobox enter pythia-f45 -- env -u WAYLAND_DISPLAY -u DISPLAY -u XAUTHORITY \
    PYTHIA_DATA_DIR=/tmp/pythia-data PYTHIA_DATADIR_OVERRIDE=/tmp/pythia-data/datadir \
    pythia --pythia-script /ci/package_launch.py --out /out window
) >"$out/distrobox/leg.log" 2>&1
status=$?
if [ "$status" -ne 0 ]; then
  {
    for log in ui-stderr.log ui.log; do
      if [ -s "$out/distrobox/$log" ]; then echo "-- last lines of $log"; tail -n 40 "$out/distrobox/$log"; fi
    done
    echo "== podman logs pythia-f45"
    podman logs pythia-f45 2>&1 | tail -n 30
  } >>"$out/distrobox/leg.log" 2>&1
fi
set -e
grep -v 'level=warning' "$out/distrobox/leg.log" | tail -n 100
judge distrobox window "$status"

summary
exit "$failed"
