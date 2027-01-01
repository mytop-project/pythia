#!/usr/bin/env bash
# Builds the three shared libraries pythia._native links (mytop-project/tracker#1035, dynamic linking with one C
# interface) and prints where they are:
#   - libonii-windowcast, at the windowcast commit native/Cargo.toml pins (packaging/stage-windowcast-lib.sh);
#   - libonii-sync, mytop-sync's shared library (#1041), at the mytop-sync commit droidtop-agent's crates use
#     (onii-sync-rs in native/Cargo.lock, so it is always the agent's);
#   - libonii-net, which libonii-sync links and the module calls for the Tailscale node, at the mytop-net commit that
#     mytop-sync pins (native/Cargo.toml pins onii-net-rs at the same one).
# Everything that builds or tests the module runs this first. CI only (local builds are not made); the same steps as
# droidtop-agent's scripts/stage-sync-lib.sh.
#
#   packaging/stage-sync-lib.sh [debug|release] [copy-to DIR]
#
# Prints three lines, "windowcast <folder>", "net <folder>" and "sync <folder>". With copy-to, also copies the files a
# program loads into DIR: onii_windowcast.dll, onii_sync.dll and onii_net.dll on Windows; libonii_windowcast.dylib,
# libonii_sync.dylib and libonii_net.dylib on macOS; libonii-*.so.<ABI> on Linux.
#
# In GitHub Actions it also sets ONII_WINDOWCAST_LIB_DIR, ONII_SYNC_LIB_DIR and ONII_NET_LIB_DIR (the -sys crates link
# from them), WINDOWCAST_SRC, SYNC_SRC and NET_SRC (the checkouts at those commits: the Windows secure-screen helper
# and the Linux library packages are made from them), and on Linux LD_LIBRARY_PATH, so tests and the linker find
# libonii-sync's own two libraries.
set -euo pipefail
here="$(cd "$(dirname "$0")/.." && pwd)"
profile="${1:-release}"
case "$profile" in debug | release) ;; *) echo "stage-sync-lib.sh: debug or release, not $profile" >&2; exit 2 ;; esac
copy_to=""
if [ $# -ge 2 ]; then
    [ "$2" = copy-to ] && [ $# -eq 3 ] || { echo "stage-sync-lib.sh: [debug|release] [copy-to DIR]" >&2; exit 2; }
    copy_to="$3"
fi
rev="$(awk '/^name = "onii-sync-rs"$/ {found=1} found && /^source = / {print; exit}' "$here/native/Cargo.lock" |
    sed -n 's/.*#\([0-9a-f]\{40\}\)".*/\1/p')"
[ -n "$rev" ] || { echo "stage-sync-lib.sh: no onii-sync-rs in native/Cargo.lock" >&2; exit 1; }
net_pin="$(sed -n 's/^onii-net-rs = .*rev = "\([0-9a-f]\{40\}\)".*/\1/p' "$here/native/Cargo.toml")"
tmp="${RUNNER_TEMP:-$here/native/target}"
src="${SYNC_SRC:-$tmp/sync-src}"
if [ "$(git -C "$src" rev-parse HEAD 2>/dev/null || true)" != "$rev" ]; then
    rm -rf "$src"
    mkdir -p "$src"
    git -C "$src" init -q
    git -C "$src" fetch -q --depth 1 https://github.com/mytop-project/mytop-sync "$rev"
    git -C "$src" -c advice.detachedHead=false checkout -q FETCH_HEAD
fi
net_rev="$(sed -n 's/^onii-net-rs = .*rev = "\([0-9a-f]\{40\}\)".*/\1/p' "$src/Cargo.toml")"
if [ "$net_rev" != "$net_pin" ]; then
    echo "stage-sync-lib.sh: native/Cargo.toml pins onii-net-rs at $net_pin, mytop-sync $rev at $net_rev; they must match" >&2
    exit 1
fi
# Their own target folders, never the one this build was told to use.
unset CARGO_TARGET_DIR
env_out() { if [ -n "${GITHUB_ENV:-}" ]; then echo "$1" >>"$GITHUB_ENV"; fi; }
win() { case "$(uname -s)" in MINGW* | MSYS* | CYGWIN*) cygpath -w "$1" ;; *) echo "$1" ;; esac; }
abi_of() { case $1 in 0.*) echo "0.$(echo "$1" | cut -d. -f2)" ;; *) echo "${1%%.*}" ;; esac; }
version_of() { sed -n '/^\[workspace.package\]/,/^\[/s/^version *= *"\(.*\)"/\1/p' "$1" | head -n1; }
flag=""
if [ "$profile" = release ]; then flag=--release; fi

wc="$(bash "$here/packaging/stage-windowcast-lib.sh" "$profile" | tail -n1)"
wc_src="${WINDOWCAST_SRC:-$tmp/windowcast-src}"
# What cargo and the -sys build scripts are given: a Windows path on Windows.
wc_w="$(win "$wc")"

# libonii-net: mytop-net at mytop-sync's pin (with its libsmb2 submodule, not needed on Windows).
net_src="${NET_SRC:-$tmp/net-src}"
if [ "$(git -C "$net_src" rev-parse HEAD 2>/dev/null || true)" != "$net_rev" ]; then
    rm -rf "$net_src"
    mkdir -p "$net_src"
    git -C "$net_src" init -q
    git -C "$net_src" fetch -q --depth 1 https://github.com/mytop-project/mytop-net "$net_rev"
    git -C "$net_src" -c advice.detachedHead=false checkout -q FETCH_HEAD
    case "$(uname -s)" in MINGW* | MSYS* | CYGWIN*) ;; *) git -C "$net_src" submodule update -q --init --depth 1 ;; esac
fi
(cd "$net_src" && cargo build $flag -p onii-net --lib >&2)
net_built="$net_src/target/$profile"
sync_built="$src/target/$profile"
case "$(uname -s)" in
MINGW* | MSYS* | CYGWIN*)
    net="$net_built"
    test -f "$net/onii_net.dll" && test -f "$net/onii_net.dll.lib"
    (cd "$src" && ONII_WINDOWCAST_LIB_DIR="$wc_w" ONII_NET_LIB_DIR="$(win "$net")" cargo build $flag -p onii-sync --lib >&2)
    out="$sync_built"
    test -f "$out/onii_sync.dll" && test -f "$out/onii_sync.dll.lib"
    runtime=("$wc/onii_windowcast.dll" "$net/onii_net.dll" "$out/onii_sync.dll")
    ;;
Darwin)
    net="$tmp/onii-lib-net-$profile"
    mkdir -p "$net"
    # rustc names the library @rpath/libonii_net.dylib; the binding links -lonii-net.
    cp "$net_built/libonii_net.dylib" "$net/libonii_net.dylib"
    ln -sf libonii_net.dylib "$net/libonii-net.dylib"
    (cd "$src" && ONII_WINDOWCAST_LIB_DIR="$wc" ONII_NET_LIB_DIR="$net" cargo build $flag -p onii-sync --lib >&2)
    out="$tmp/onii-lib-sync-$profile"
    mkdir -p "$out"
    cp "$sync_built/libonii_sync.dylib" "$out/libonii_sync.dylib"
    ln -sf libonii_sync.dylib "$out/libonii-sync.dylib"
    runtime=("$wc/libonii_windowcast.dylib" "$net/libonii_net.dylib" "$out/libonii_sync.dylib")
    env_out "DYLD_LIBRARY_PATH=$out:$net:$wc${DYLD_LIBRARY_PATH:+:$DYLD_LIBRARY_PATH}"
    ;;
*)
    net="$tmp/onii-lib-net-$profile"
    mkdir -p "$net"
    net_abi="$(abi_of "$(version_of "$net_src/Cargo.toml")")"
    cp "$net_built/libonii_net.so" "$net/libonii-net.so.$net_abi"
    ln -sf "libonii-net.so.$net_abi" "$net/libonii-net.so"
    (cd "$src" && ONII_WINDOWCAST_LIB_DIR="$wc" ONII_NET_LIB_DIR="$net" LD_LIBRARY_PATH="$net:$wc${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}" cargo build $flag -p onii-sync --lib >&2)
    out="$tmp/onii-lib-sync-$profile"
    mkdir -p "$out"
    sync_abi="$(abi_of "$(version_of "$src/Cargo.toml")")"
    cp "$sync_built/libonii_sync.so" "$out/libonii-sync.so.$sync_abi"
    ln -sf "libonii-sync.so.$sync_abi" "$out/libonii-sync.so"
    runtime=("$(ls "$wc"/libonii-windowcast.so.* | head -n1)" "$net/libonii-net.so.$net_abi" "$out/libonii-sync.so.$sync_abi")
    env_out "LD_LIBRARY_PATH=$out:$net:$wc${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
    ;;
esac
env_out "ONII_WINDOWCAST_LIB_DIR=$wc_w"
env_out "ONII_NET_LIB_DIR=$(win "$net")"
env_out "ONII_SYNC_LIB_DIR=$(win "$out")"
env_out "WINDOWCAST_SRC=$(win "$wc_src")"
env_out "NET_SRC=$(win "$net_src")"
env_out "SYNC_SRC=$(win "$src")"
if [ -n "$copy_to" ]; then
    mkdir -p "$copy_to"
    for f in "${runtime[@]}"; do
        test -f "$f" || { echo "stage-sync-lib.sh: $f was not built" >&2; exit 1; }
        cp -L "$f" "$copy_to/"
    done
fi
echo "windowcast $wc"
echo "net $net"
echo "sync $out"
