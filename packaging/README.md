# Packaging

Every Pythia release is a standalone installer on every system (docs/SPEC.md, decision 11). Each one
carries its own Python, desktop UI and droidtop agent, so nothing else needs installing first.
Windows and Linux carry the shared native UI. The macOS build bundles it when
both architecture-specific frontends are available. Otherwise the disk images
use the Qt frontend, and the workflow reports the fallback.

| System | What a release offers | Made by |
|---|---|---|
| Windows (x86-64) | `pythia-windows-setup.exe` | `windows/pythia.iss` (Inno Setup) |
| macOS (Apple silicon) | `pythia-macos-arm64.dmg` | `macos/make-dmg.sh` |
| macOS (Intel) | `pythia-macos-x86_64.dmg` | `macos/make-dmg.sh` |
| Linux (x86-64, glibc 2.35+) | `pythia-linux-amd64.deb`, `pythia-linux-x86_64.rpm` | `linux/nfpm.yaml` (nfpm) |

All of them wrap one standalone build, `pyinstaller/pythia.spec`, made from Pythia installed straight into
the build environment, which compiles `pythia._native` with Cargo, using
`freeze_requirements.py` to select dependencies. The freezer omits PyGObject and dbus-python and includes
the legacy Qt dependency for macOS by default. Windows and Linux default to the shared UI build.
Set `PYTHIA_QT_FREE=0` for both the dependency freezer and PyInstaller when making a legacy preview.
`.github/workflows/build.yml`
has one job per system (macOS twice, one per chip), each building, installing and starting what it makes,
on every push to `unstable`, `testing`, and `stable`, and by hand on a `ci/` branch. No wheels are built; one can still be built from the
repository by hand (`python -m build`).

For development, `pip install .` installs the backend without Qt. Set `PYTHIA_NATIVE_UI` to the absolute
path of an existing shared UI executable and run `pythia --ui native`. The legacy frontend needs the
optional dependency from `pip install ".[legacy-qt]"` in the checkout.

### Optional Linux streaming host

The default native module retains the lightweight library and Sync profile.
To build the Linux Windowcast host explicitly, use Meson
`-Dnative=enabled -Dnative_linux_host=true` or Cargo
`build --manifest-path native/Cargo.toml --locked --features linux-host`.
The opt-in requires Rust 1.94 or newer and the native PipeWire, PulseAudio,
Wayland, udev and PAM development libraries. This does not start a capture
session or change any sharing preferences.

Native capability and current service state are separate. Launch streaming
uses mapped game windows; whole-desktop watch additionally requires explicit
approval for the current individual pairing. A legacy broad window
preference is not that approval. Packages must qualify the selected profile,
desktop compositor, per-peer consent and revocation before advertising the
feature. Normal standalone Linux release packages keep the lightweight
Ubuntu 22.04/glibc 2.35 baseline.

The `ci/native-preview` Windows installer bundles the shared Compose frontend
in the `native-ui` directory. Launch Pythia from Start to open the frontend and
its local Python backend. Closing the window ends that foreground session.
For a background backend, start Pythia with `--tray`, then open the window
through the Start menu. The shared host runs in the background without a tray
icon. Use `pythia-cli.exe --quit` to stop the background instance.

The legacy-enabled preview also supports `Pythia.exe --ui web`. Quit the
running Pythia instance before switching frontends.

Download `pythia-windows-installer` from the preview branch's **Build** workflow
artifacts. Its Windows installer job packages the native front end built from
the same commit. The preview uses the regular Pythia installation location and
user data, so it replaces the installed Windows build when installed there.

**Release lanes** (docs/SPEC.md, decision 13), as droidtop has them:

- **Unstable**: every green build of `unstable` publishes itself as a pre-release tagged `v<version>-dev.<build>`
  (`release_channel.py publish-build`), where the build number is the count of commits up to it. Those
  releases are the build history and are never rewritten.
- **Testing** and **Stable**: pushes to these branches build installers and upload workflow artifacts.
  The public updater tags `testing` and `stable` are moved by hand in **Actions > Promote a build**
  (`release-promote.yml`). That workflow publishes the selected Unstable build's files after checking
  each against its `release-info.json`.
- **Develop**: receives development commits before promotion. It does not build installers.

Every release carries `release-info.json`: the build, its commit, and each installer's name, size and
SHA-256. It is the updater's one probe (`pythia/updater.py`), so its fields and the asset names above are a
contract with every installed Pythia. `release_channel.py stamp` writes the build number into
`pythia/_build.py` before anything is built; `version.py --display` and `--package` give the version with
it.

What each installs:

- **Windows**: Pythia in `%LOCALAPPDATA%\Programs\Pythia` (or Program Files, when installed for everyone),
  a Start menu entry, an optional desktop icon, the `pythia:` link handler, and an uninstaller in
  Settings > Apps. `Pythia.exe` opens the window; `pythia-cli.exe` is the command line.
- **macOS**: `Pythia.app`, dragged to Applications (the Apple silicon or the Intel image). It is not signed by Apple, so the first start is
  Control-click > Open.
- **Linux**: `/opt/pythia`, `pythia` on the path, the desktop entry, icons, metainfo and man page. The
  package is called `pythia`, as the Launchpad-built one is; installing one replaces the other.

Uninstalling never removes the person's library or settings.

## Shared native UI on Windows and Linux

On pushes to `unstable`, `testing`, and `stable`, the Build workflow bundles
the same commit's native frontend with the frozen host under `native-ui/`.
The Windows and Linux packages exclude
Qt dependencies, legacy UI modules and assets. The Linux
frontend is built on Ubuntu 22.04 and carries SDL3 with a relative library path;
Windows carries the complete native distribution, including its runtime DLLs.
The installers use the existing update asset names. Manual builds default to
`qt_free=true`, which builds the shared UI packages for Windows and Linux.
Select `native_macos` to also require shared UI disk images for Apple silicon
and Intel. A manual build with this option fails if the pinned Compose Native
repository cannot supply the macOS frontends. The package workflow skips `develop`.

CI checks the frozen and installed programs with `packaging/check_qt_free.py`:
no importable PySide/Qt binaries, a real native smoke window against the frozen
backend, then the installed `--ui native` launcher, authenticated IPC and quit.
These checks run in disposable data directories.

`packaging/stage_gaming_themes.py` stages the pinned Gaming Mode themes and sound pack
beside the native executable. The native frontend discovers assets there without
environment overrides. The Linux integration script exercises this layout.
The relocatable Linux assembly in `.github/workflows/ui-native.yml` stages these
assets before upload so the standalone folder and installers include them. Setting
`PYTHIA_REQUIRE_PACKAGED_THEMES=1` makes the frozen-host check require both bundled
themes and all interface cues beside the executable.

## Qualifying live develop without publishing

The existing Native front end workflow is dispatchable on a specific current
`develop` commit, without using a release branch or generating release tags.
Supply its full SHA and select the relevant native platforms, for example
`gh workflow run ui-native.yml --ref develop -f source_sha=<full-sha> -f platforms=linux`.
A moved or missing requested SHA fails the dispatch check and cannot start
the native builds. This workflow retains read-only repository permissions and
only creates qualification artifacts; the release workflows are unchanged.

## macOS shared UI dependency

The macOS jobs in `.github/workflows/ui-native.yml` build and run the IPC probe
on Apple silicon and Intel. The pinned patched Compose Native distribution lacks macOS desktop
artifacts, so that probe does not provide a window executable for the disk
image. The release job in `.github/workflows/build.yml` still freezes the Qt
frontend for both Apple silicon and Intel.

The [pinned mytop Compose Native release](https://github.com/mytop-project/compose-native/releases/tag/v1.13.0-beta01-mytop.1)
publishes its desktop dependencies for Linux x64, Linux ARM64 and Windows x64.
[Compose Desktop Native](https://github.com/bitsycore/compose-desktop-native)
publishes an Apple silicon desktop target under a different dependency and
window API. Its published target list has no Intel macOS target.

Switching the disk images requires a shared desktop frontend and its native
libraries for both architectures. When the pinned repository supplies them,
the native workflow archives an app for each architecture. The disk-image jobs
use those apps to build without Qt, then mount the images and exercise the
bundled window and authenticated IPC. A run that produces only one of the two
frontend artifacts fails packaging.

To include an existing matching frontend in a developer disk image, pass the
Compose Native app bundle to the disk-image script. The script verifies its
signature and executable architecture, then embeds it under
`Contents/Helpers/PythiaUI.app` so the frontend keeps its frameworks and
resources. The script also accepts a directory containing a standalone
`pythia-ui` and its companion files. It then ad hoc signs and verifies
the modified bundle. Before creating the disk image, it checks the backend executable architecture
and verifies the staged app and its nested code when a shared frontend is present.
For a shared-UI-only preview, set `PYTHIA_QT_FREE=1` when
running the dependency freezer, PyInstaller, and the disk-image script. The
disk-image script requires an executable frontend in the app or the supplied
distribution in this mode.

```sh
PYTHIA_QT_FREE=1 sh packaging/macos/make-dmg.sh <version> arm64 /absolute/path/to/Pythia.app
```

If the macOS app has no bundled native frontend, you can run a matching
frontend from outside the bundle. This works with a Qt-free host built for
development. Quit Pythia, then run the host from a terminal:

```sh
PYTHIA_NATIVE_UI=/absolute/path/to/pythia-ui /Applications/Pythia.app/Contents/MacOS/pythia --ui native
```

### Linux native streaming host qualification

The existing Linux host can be qualified without publishing from develop via
`build.yml` with `linux_host_qualification=true` and the exact `source_sha`.
This uses Ubuntu 24.04 (glibc 2.39, stock PipeWire 1.0.5 or newer). The
PipeWire 0.10.1 Rust bindings do not compile with Ubuntu 22.04's 0.3.48
headers: the SPA raw video structure and metadata helper interfaces differ.
An ordinary source install and the normal release package retain their
previous lightweight profile and Ubuntu 22.04/glibc 2.35 release baseline.
The host-enabled test artifact has its own explicit host profile dependencies;
it is not a published replacement for the ordinary package.

The actual compiled feature advertises remote play and desktop watch. It does
not grant desktop sharing, launch a streaming service, or capture audio simply
because the package is installed. The existing agent-mode and current-pairing
consent remain authoritative. The package checks the native capability in the
standalone build, installed Debian package and installed Fedora RPM.
