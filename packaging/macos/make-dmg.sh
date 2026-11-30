#!/bin/sh
# Pythia's macOS disk image, over the standalone build packaging/pyinstaller/pythia.spec makes
# (dist/standalone/Pythia.app): the app beside a link to Applications, to drag across.
# Built by .github/workflows/build.yml from the repository root:
#
#     packaging/macos/make-dmg.sh <version> <arch> [native-ui-directory]
set -eu
version=${1:?version}
arch=${2:?arch}
native_ui=${3:-}
app=dist/standalone/Pythia.app
[ -d "$app" ] || { echo "no $app: build the standalone app first" >&2; exit 1; }
if [ "${PYTHIA_QT_FREE:-0}" = 1 ] && [ -z "$native_ui" ] &&
    [ ! -x "$app/Contents/Helpers/PythiaUI.app/Contents/MacOS/pythia-ui" ] &&
    [ ! -x "$app/Contents/MacOS/native-ui/pythia-ui" ]; then
    echo "A Qt-free disk image needs a native frontend distribution. Pass its directory as the third argument." >&2
    exit 1
fi
if [ -n "$native_ui" ]; then
    frontend="$native_ui/Contents/MacOS/pythia-ui"
    if [ ! -x "$frontend" ]; then
        frontend="$native_ui/pythia-ui"
    fi
    [ -x "$frontend" ] || { echo "no executable pythia-ui under $native_ui" >&2; exit 1; }
    lipo -verify_arch "$arch" "$frontend"
fi
stage=$(mktemp -d)
cp -R "$app" "$stage/"
if [ -n "$native_ui" ]; then
    staged_app="$stage/Pythia.app"
    destination="$staged_app/Contents/MacOS/native-ui"
    helper="$staged_app/Contents/Helpers/PythiaUI.app"
    [ ! -e "$destination" ] && [ ! -e "$helper" ] || { echo "the app already contains a native UI" >&2; exit 1; }
    if [ "$frontend" = "$native_ui/Contents/MacOS/pythia-ui" ]; then
        codesign --verify --deep --strict "$native_ui"
        destination="$helper"
        mkdir -p "$staged_app/Contents/Helpers"
    fi
    cp -R "$native_ui" "$destination"
    # The added distribution changes the bundle seal created by PyInstaller.
    codesign --force --sign - "$staged_app"
    codesign --verify --strict "$staged_app"
fi
ln -s /Applications "$stage/Applications"
mkdir -p dist
image="dist/Pythia-$version-macos-$arch.dmg"
hdiutil create -volname "Pythia $version" -srcfolder "$stage" -ov -format UDZO "$image"
hdiutil verify "$image"
