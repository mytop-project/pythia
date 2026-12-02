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
lipo -verify_arch "$arch" "$app/Contents/MacOS/pythia"
distribution=$native_ui
if [ -z "$distribution" ]; then
    bundled_helper="$app/Contents/Helpers/PythiaUI.app"
    bundled_flat="$app/Contents/MacOS/native-ui"
    if [ -e "$bundled_helper" ] || [ -L "$bundled_helper" ]; then
        [ -d "$bundled_helper/Contents" ] || { echo "invalid native UI helper: $bundled_helper" >&2; exit 1; }
        [ ! -e "$bundled_flat" ] && [ ! -L "$bundled_flat" ] ||
            { echo "the app contains two native UI distributions" >&2; exit 1; }
        distribution="$bundled_helper"
    elif [ -e "$bundled_flat" ] || [ -L "$bundled_flat" ]; then
        [ -d "$bundled_flat" ] || { echo "invalid native UI directory: $bundled_flat" >&2; exit 1; }
        distribution="$bundled_flat"
    elif [ "${PYTHIA_QT_FREE:-0}" = 1 ]; then
        echo "A Qt-free disk image needs a native frontend distribution. Pass its directory as the third argument." >&2
        exit 1
    fi
fi
if [ -n "$distribution" ]; then
    frontend="$distribution/pythia-ui"
    if [ -d "$distribution/Contents" ]; then
        frontend="$distribution/Contents/MacOS/pythia-ui"
        codesign --verify --deep --strict "$distribution"
    fi
    [ -x "$frontend" ] || { echo "no executable pythia-ui under $distribution" >&2; exit 1; }
    lipo -verify_arch "$arch" "$frontend"
fi
stage=$(mktemp -d)
trap 'rm -rf -- "$stage"' EXIT
cp -R "$app" "$stage/"
if [ -n "$native_ui" ]; then
    staged_app="$stage/Pythia.app"
    destination="$staged_app/Contents/MacOS/native-ui"
    helper="$staged_app/Contents/Helpers/PythiaUI.app"
    [ ! -e "$destination" ] && [ ! -L "$destination" ] && [ ! -e "$helper" ] && [ ! -L "$helper" ] ||
        { echo "the app already contains a native UI" >&2; exit 1; }
    if [ "$frontend" = "$native_ui/Contents/MacOS/pythia-ui" ]; then
        destination="$helper"
        mkdir -p "$staged_app/Contents/Helpers"
    fi
    cp -R "$native_ui" "$destination"
    # The added distribution changes the bundle seal created by PyInstaller.
    codesign --force --sign - "$staged_app"
fi
if [ -n "$distribution" ]; then
    staged_app="$stage/Pythia.app"
    if [ -d "$distribution/Contents" ]; then
        staged_frontend="$staged_app/Contents/Helpers/PythiaUI.app/Contents/MacOS/pythia-ui"
    else
        staged_frontend="$staged_app/Contents/MacOS/native-ui/pythia-ui"
    fi
    [ -f "$staged_frontend" ] && [ -x "$staged_frontend" ] ||
        { echo "the staged app does not contain an executable shared frontend" >&2; exit 1; }
    lipo -verify_arch "$arch" "$staged_frontend"
    codesign --verify --deep --strict "$staged_app"
fi
ln -s /Applications "$stage/Applications"
mkdir -p dist
image="dist/Pythia-$version-macos-$arch.dmg"
image_stage=$(mktemp -d "dist/.pythia-image.XXXXXX")
trap 'rm -rf -- "$stage" "$image_stage"' EXIT
candidate="$image_stage/Pythia.dmg"
hdiutil create -volname "Pythia $version" -srcfolder "$stage" -format UDZO "$candidate"
hdiutil verify "$candidate"
mv -f "$candidate" "$image"
if [ -z "$distribution" ]; then
    backend='Qt WebEngine'
elif [ "${PYTHIA_QT_FREE:-0}" = 1 ]; then
    backend='shared native UI (Qt-free backend build)'
else
    backend='shared native UI (Qt fallback included)'
fi
printf 'Packaged %s for %s with %s\n' "$image" "$arch" "$backend"
