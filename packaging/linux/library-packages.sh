#!/usr/bin/env bash
# The packages of the three shared libraries pythia._native links (mytop-project/tracker#1035, #1041), which Pythia's
# deb and rpm depend on: libonii-windowcast0.41, libonii-sync0.6 and libonii-net0.2, as .deb and .rpm for x86_64.
# Made by mytop-sync's own packaging script (packaging/linux/build.sh at the commit Pythia's droidtop-agent uses), from
# each library's own package description, header and licence, so they are the same packages mytop-sync, windowcast
# and mytop-net publish. All at release 0, as droidtop-agent carries them: any package a library publishes of the same
# version replaces them. CI only, after packaging/stage-sync-lib.sh release:
#
#   packaging/linux/library-packages.sh <out folder> windowcast <folder> net <folder> sync <folder>
#
# (the folders are the lines packaging/stage-sync-lib.sh prints). Takes the checkouts from SYNC_SRC, WINDOWCAST_SRC
# and NET_SRC, or where that script puts them by default (GitHub Actions only hands its settings to later steps).
set -euo pipefail
out="$1"
shift
declare -A dir=()
while [ $# -ge 2 ]; do
    dir[$1]="$2"
    shift 2
done
for name in windowcast net sync; do
    [ -n "${dir[$name]:-}" ] || { echo "library-packages.sh: no $name folder" >&2; exit 2; }
done
tmp="${RUNNER_TEMP:-$(cd "$(dirname "$0")/../.." && pwd)/native/target}"
sync_src="${SYNC_SRC:-$tmp/sync-src}"
wc_src="${WINDOWCAST_SRC:-$tmp/windowcast-src}"
net_src="${NET_SRC:-$tmp/net-src}"
for d in "$sync_src" "$wc_src" "$net_src"; do
    [ -d "$d/.git" ] || { echo "library-packages.sh: no checkout at $d; run packaging/stage-sync-lib.sh first" >&2; exit 1; }
done
one() { find "$1" -maxdepth 1 -name "$2" | sort | head -n1; }
sync_lib=$(one "${dir[sync]}" 'libonii-sync.so.*')
wc_lib=$(one "${dir[windowcast]}" 'libonii-windowcast.so.*')
net_lib=$(one "${dir[net]}" 'libonii-net.so.*')
for f in "$sync_lib" "$wc_lib" "$net_lib"; do
    [ -n "$f" ] && [ -f "$f" ] || { echo "library-packages.sh: a staged library is missing" >&2; exit 1; }
done
mkdir -p "$out"
PKG_RELEASE=0 sh "$sync_src/packaging/linux/build.sh" x86_64 "$sync_lib" "$wc_src" "$wc_lib" "$out" "$net_src" "$net_lib"
ls -l "$out"/libonii-*
