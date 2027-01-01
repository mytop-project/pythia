#!/usr/bin/env bash
# The libonii-windowcast0.41 deb and rpm Pythia's Linux packages depend on (mytop-project/tracker#1035), made from
# windowcast's own package description (packaging/linux/nfpm-libonii-windowcast.yaml) at the commit
# native/Cargo.toml pins, so they are the same package windowcast and droidtop-agent publish. CI only, after
# packaging/stage-windowcast-lib.sh release:
#
#   packaging/linux/libonii-windowcast-packages.sh <nfpm> <out folder>
#
# Needs ONII_WINDOWCAST_LIB_DIR and WINDOWCAST_SRC as that script sets them.
set -euo pipefail
nfpm="$1"
out="$2"
lib_dir="${ONII_WINDOWCAST_LIB_DIR:?run packaging/stage-windowcast-lib.sh first}"
wc="${WINDOWCAST_SRC:?run packaging/stage-windowcast-lib.sh first}"
desc="$wc/packaging/linux/nfpm-libonii-windowcast.yaml"
[ -f "$desc" ] || { echo "no $desc" >&2; exit 1; }
version=$(sed -n '/^\[workspace.package\]/,/^\[/{s/^version *= *"\(.*\)"/\1/p}' "$wc/Cargo.toml" | head -n1)
case $version in 0.*) abi=0.$(echo "$version" | cut -d. -f2) ;; *) abi=${version%%.*} ;; esac
lib="libonii-windowcast.so.$abi"
test -f "$lib_dir/$lib"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/stage/lib" "$work/stage/include" "$work/files" "$out"
install -m 755 "$lib_dir/$lib" "$work/stage/lib/$lib"
install -m 644 "$wc/abi/onii-windowcast.h" "$work/stage/include/onii-windowcast.h"
install -m 644 "$wc/LICENSE" "$work/stage/LICENSE"
printf '#!/bin/sh\nldconfig 2>/dev/null || true\n' >"$work/files/ldconfig.sh"
chmod 755 "$work/files/ldconfig.sh"
glibc=$(grep -aoE 'GLIBC_[0-9]+\.[0-9]+(\.[0-9]+)?' "$work/stage/lib/$lib" | sed 's/GLIBC_//' | sort -Vu | tail -n1)
declare -A values=(
    [NFPM_ARCH]=amd64 [PKG_VERSION]="$version" [PKG_RELEASE]=0 [STAGE]="$work/stage" [PKGFILES]="$work/files"
    [ABI]="$abi" [DEB_MULTIARCH]=x86_64-linux-gnu [LIB_GLIBC_MIN]="${glibc:-2.17}"
)
cp "$desc" "$work/nfpm.yaml"
for name in "${!values[@]}"; do
    sed -i "s|\${$name}|${values[$name]}|g" "$work/nfpm.yaml"
done
if grep -q '\${' "$work/nfpm.yaml"; then
    echo "windowcast's package description has a variable this script does not fill" >&2
    exit 1
fi
"$nfpm" package --config "$work/nfpm.yaml" --packager deb --target "$out/libonii-windowcast${abi}_${version}-0_amd64.deb"
"$nfpm" package --config "$work/nfpm.yaml" --packager rpm --target "$out/libonii-windowcast${abi}-${version}-0.x86_64.rpm"
ls -l "$out"/libonii-windowcast*
