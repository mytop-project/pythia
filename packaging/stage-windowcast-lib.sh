#!/usr/bin/env bash
# Builds libonii-windowcast, the shared library windowcast's identity and pairing are called in
# (mytop-project/tracker#1035, dynamic linking with one C interface), at the windowcast commit native/Cargo.toml pins
# for onii-windowcast-rs, and prints the folder it is in. pythia._native links it, so everything that builds or tests
# the module stages it first. CI only (local builds are not made); the same steps as droidtop-agent's and
# mytop-sync's scripts of this name.
#
#   packaging/stage-windowcast-lib.sh [debug|release]
#
# In GitHub Actions it also sets ONII_WINDOWCAST_LIB_DIR for the steps after it (onii-windowcast-sys links from it)
# and WINDOWCAST_SRC, the windowcast checkout at that commit (the Windows secure-screen helper and the Linux library
# package are made from it). The folder holds libonii-windowcast.so.<ABI> with its link on Linux,
# libonii_windowcast.dylib on macOS, and onii_windowcast.dll with its import library on Windows.
set -euo pipefail
here="$(cd "$(dirname "$0")/.." && pwd)"
profile="${1:-release}"
case "$profile" in debug | release) ;; *) echo "stage-windowcast-lib.sh: debug or release, not $profile" >&2; exit 2 ;; esac
rev="$(sed -n 's/^onii-windowcast-rs = .*rev = "\([0-9a-f]\{40\}\)".*/\1/p' "$here/native/Cargo.toml")"
[ -n "$rev" ] || { echo "stage-windowcast-lib.sh: no onii-windowcast-rs rev in native/Cargo.toml" >&2; exit 1; }
src="${WINDOWCAST_SRC:-${RUNNER_TEMP:-$here/native/target}/windowcast-src}"
if [ "$(git -C "$src" rev-parse HEAD 2>/dev/null || true)" != "$rev" ]; then
    rm -rf "$src"
    mkdir -p "$src"
    git -C "$src" init -q
    git -C "$src" fetch -q --depth 1 https://github.com/mytop-project/windowcast "$rev"
    git -C "$src" -c advice.detachedHead=false checkout -q FETCH_HEAD
fi
# windowcast's own target folder, never the one this build was told to use.
unset CARGO_TARGET_DIR
env_out() { if [ -n "${GITHUB_ENV:-}" ]; then echo "$1" >>"$GITHUB_ENV"; fi; }

case "$(uname -s)" in
MINGW* | MSYS* | CYGWIN*)
    flag=""
    if [ "$profile" = release ]; then flag=--release; fi
    (cd "$src" && cargo build $flag -p onii-windowcast --lib >&2)
    out="$src/target/$profile"
    test -f "$out/onii_windowcast.dll" && test -f "$out/onii_windowcast.dll.lib"
    env_out "ONII_WINDOWCAST_LIB_DIR=$(cygpath -w "$out")"
    env_out "WINDOWCAST_SRC=$(cygpath -w "$src")"
    ;;
*)
    out="$(sh "$src/abi/stage-lib.sh" "$profile")"
    env_out "ONII_WINDOWCAST_LIB_DIR=$out"
    env_out "WINDOWCAST_SRC=$src"
    ;;
esac
echo "$out"
