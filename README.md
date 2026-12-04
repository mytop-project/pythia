# Pythia

Pythia is a desktop game library manager for organizing games across drives,
machines, and storefronts. It builds on Lutris's runners, services, and
installers. Windows and Linux development builds use the Compose Gaming Mode
frontend from [Mytop UI][mytop-ui]. The Pythia backend manages the library,
launches games, and supplies running state to the frontend. Pythia can also
serve the computer's library and saves to a paired [OniiDroid][oniidroid]
handheld through the [droidtop-agent][agent] code it embeds.

> **Status as of December 3, 2026.** The latest listed public package is
> [v0.5.23-dev.237][release], a pre-release built from
> `05bb0daeea62224a5f38bfdc38b0b513289d9e27`. It uses the legacy Qt packaging
> route. The newer native Gaming Mode candidate awaits exact-revision CI,
> then attended keyboard, controller, and owned-game launch and exit checks.

## Packages and test coverage

The table describes the package targets and the available evidence. Installer
availability and CI smoke coverage are separate from play testing.

| Platform | Package target | Verified evidence |
| --- | --- | --- |
| Linux x86-64, glibc 2.35+ | DEB and RPM | Public packages from the [November 29 release-branch build][release-build]. The separate [November 27 Qt-free review build][native-build] passed Linux x64 native tests, real-backend integration, and packaging with a CI fixture. |
| Windows x86-64 | Setup executable | A public installer from the [release-branch build][release-build]. The [Qt-free review build][native-build] also produced a native installer. |
| macOS, Apple silicon and Intel | One disk image per architecture | Both public disk images came from the [release-branch build][release-build]. The shared native window on macOS depends on matching Compose Native bundles. Packages built without them use the Qt-hosted frontend. |
| Linux arm64 | Native CI target | The [Qt-free review build][native-build] produced a native executable. The public Linux packages listed above target x86-64. |

The Qt-free review run used Pythia commit
[`97fa710372f0d0f2c697a2a24d00f716a43ebb1a`][native-source] with the separately
pinned Mytop UI commit
[`967ae5617a2fcd25aa207fe002bbc38694015d7b`][native-pin].
The later [December 1 Unstable build][failed-build] failed its native Linux
build jobs and skipped Linux packaging. The [current Develop static
checks][static-ci] passed for
`6512e1a7d3ce6e7df7c8320e4fff15870b326390` for source validation. Native packaging and launch use separate jobs.

## Install and update

Download the installer for your platform from [Pythia Releases][releases].
Check the release label and match the installer name and SHA-256 to the
adjacent `release-info.json`. Open the installed app from the system menu,
or use the `pythia` command on Linux. With a matching native frontend
installed, `pythia --ui native` selects it explicitly. See [installation
instructions](INSTALL.rst) for package formats, frontend selection, and
source setup.

Unstable publishes successful release builds as pre-releases. Testing and
Stable builds produce CI artifacts. Their updater tags move through separate
promotion. Review builds are for development and may share an installed
build's data and package locations. Back up the library and settings before
switching channels or replacing an installation. On Linux, the data directory
defaults to `~/.local/share/pythia`.

## Build and report issues

For source work, start with `develop` and read the [Pythia specification](docs/SPEC.md),
the [native UI overview](docs/native-ui-surfaces.md), and the [packaging
guide](packaging/README.md). Initialize the Git submodules for the selected revision before building.
The native frontend resolves Mytop UI through the pinned submodule at `ui-native/vendor/mytop-ui`. Release packages use
[Build][build], native checks use [Pythia Native UI][native-workflow], and
backend checks use [Static Analysis][static-workflow]. When reviewing
changes, match the run's Pythia revision, UI pin, and artifact before using
its result as evidence.

Check [Actions][actions] for build status and use the
[MyTop tracker][tracker] for Pythia issues. Include the version or commit,
platform, package or install channel, and steps to reproduce.

## Attribution and licensing

Pythia is based on [Lutris][lutris]. See [AUTHORS](AUTHORS) for contributor
credits and the [original project README](README.rst) for its upstream
history. The repository ships the [GNU GPL v3 text](LICENSE), and the existing
[Debian copyright record](debian/copyright) identifies Pythia source as
GPL-3.0-or-later and its metainfo file as CC0-1.0. See the respective
upstream notices and terms for submodules, bundled dependencies, and assets.

[mytop-ui]: https://github.com/mytop-project/mytop-ui
[oniidroid]: https://github.com/mytop-project/oniidroid
[agent]: https://github.com/mytop-project/droidtop-agent
[lutris]: https://github.com/lutris/lutris
[releases]: https://github.com/mytop-project/pythia/releases
[release]: https://github.com/mytop-project/pythia/releases/tag/v0.5.23-dev.237
[release-build]: https://github.com/mytop-project/pythia/actions/runs/46348044065
[native-build]: https://github.com/mytop-project/pythia/actions/runs/46096585382
[native-source]: https://github.com/mytop-project/pythia/commit/97fa710372f0d0f2c697a2a24d00f716a43ebb1a
[native-pin]: https://github.com/mytop-project/mytop-ui/commit/967ae5617a2fcd25aa207fe002bbc38694015d7b
[failed-build]: https://github.com/mytop-project/pythia/actions/runs/46672545037
[static-ci]: https://github.com/mytop-project/pythia/actions/runs/46811599215
[actions]: https://github.com/mytop-project/pythia/actions
[build]: https://github.com/mytop-project/pythia/actions/workflows/build.yml
[native-workflow]: https://github.com/mytop-project/pythia/actions/workflows/ui-native.yml
[static-workflow]: https://github.com/mytop-project/pythia/actions/workflows/static.yml
[tracker]: https://github.com/mytop-project/tracker/issues
