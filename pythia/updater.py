"""Pythia updates itself on a release lane (docs/SPEC.md, decision 13): Stable, Testing or Unstable, each
published by packaging/release_channel.py with the same file names and a release-info.json listing each
installer's build, size and SHA-256.

- The lane starts as the one this build was installed from (owner, 2026-11-21: "The updater should default to
  whatever stream is installed"). Promotion publishes a build without rebuilding it, so an installer cannot
  carry its lane: the first check asks which lane has this very build, Stable first, then Testing, else
  Unstable, and keeps the answer. The person can change it in shared Settings or from the legacy tray.
- Only a release build updates itself (a standalone build CI stamped, pythia._build.CODE above 0). A copy run
  from the repository, or Pythia from a distribution's or the Launchpad package, is updated the way it was
  installed, and the updater says so.
- The installer for this system is downloaded, checked against its SHA-256, and handed over: Windows runs it
  silently and it opens Pythia again (packaging/windows/pythia.iss, /RELAUNCH=1); on macOS the new app replaces
  this one once Pythia has quit, and opens; on Linux the deb or rpm goes in through the system's administrator
  prompt (pkexec), then Pythia starts again. Pythia quits so its files can be replaced. An rpm install is the
  exception: the Onii Rainbow repository carries Pythia and the shared libraries it depends on, so dnf updates it
  like the rest of the system and the updater says so (owner, 2027-01-01, mytop-project/tracker#1035).

Network and disk work run off the UI thread.
"""

import hashlib
import json
import os
import platform
import re
import shlex
import shutil
import subprocess
import sys
import tempfile
import threading
import urllib.error
import urllib.request

from pythia import _build
from pythia.util.log import LOG_FILENAME, logger

REPO = "mytop-project/pythia"
LANES = ("stable", "testing", "unstable")
LANE_NAMES = {"stable": "Stable", "testing": "Testing", "unstable": "Unstable"}
SETTING = "update_lane"
_lane_lock = threading.Lock()
BUILD_TAG = re.compile(r"^v[0-9][0-9.]*-dev\.(\d+)$")
INSTALLER_NAMES = {
    "windows-installer": "pythia-windows-setup.exe",
    "macos-dmg-arm64": "pythia-macos-arm64.dmg",
    "macos-dmg-x86_64": "pythia-macos-x86_64.dmg",
    "linux-deb": "pythia-linux-amd64.deb",
    "linux-rpm": "pythia-linux-x86_64.rpm",
}
# How an rpm install is updated: through the Onii Rainbow repository, which carries Pythia and its libraries.
RPM_UPDATES = (
    "Pythia is updated with your system's packages, from the Onii Rainbow repository "
    "(sudo dnf --enable-repo=onii-rainbow-unstable upgrade pythia)."
)
# The shared libraries Pythia's droidtop module links on Debian and Ubuntu (libonii-windowcast, libonii-sync and
# libonii-net, mytop-project/tracker#1035, #1041), each a package of its own published beside the Linux installers: an
# update installs every one the release carries with Pythia, in one step. Older releases carry fewer (1153 and 1154 only
# libonii-windowcast) or none.
LIBRARY_ASSETS = {
    "linux-deb": (
        ("linux-lib-deb", "libonii-windowcast-linux-amd64.deb"),
        ("linux-lib-sync-deb", "libonii-sync-linux-amd64.deb"),
        ("linux-lib-net-deb", "libonii-net-linux-amd64.deb"),
    ),
}
TIMEOUT = 30


def installed_build() -> int:
    return _build.CODE


def updatable() -> str | None:
    """None when this Pythia updates itself, else why it does not."""
    if not getattr(sys, "frozen", False) or installed_build() <= 0:
        return "This Pythia was not installed from a Pythia release, so it is updated the way it was installed"
    kind = asset_kind()
    if kind is None:
        return "No Pythia release is made for this system"
    if kind == "linux-rpm":
        return RPM_UPDATES
    return None


def asset_kind() -> str | None:
    """Which installer in release-info.json is this system's."""
    if sys.platform == "win32":
        return "windows-installer"
    if sys.platform == "darwin":
        return "macos-dmg-arm64" if platform.machine() == "arm64" else "macos-dmg-x86_64"
    if sys.platform.startswith("linux"):
        if platform.machine().lower() not in ("x86_64", "amd64"):
            return None
        if shutil.which("dpkg") and _quiet(["dpkg", "-s", "pythia"]):
            return "linux-deb"
        if shutil.which("rpm") and _quiet(["rpm", "-q", "pythia"]):
            return "linux-rpm"
    return None


def _quiet(command: list[str]) -> bool:
    try:
        return subprocess.run(command, capture_output=True, timeout=5, check=False).returncode == 0
    except (OSError, subprocess.TimeoutExpired):
        return False


def _get(url: str) -> bytes:
    request = urllib.request.Request(url, headers={"User-Agent": "Pythia-updater", "Accept": "application/json"})
    with urllib.request.urlopen(request, timeout=TIMEOUT) as response:  # noqa: S310 (https, fixed host)
        return response.read()


def release_info(lane: str) -> dict | None:
    """The newest release-info.json on [lane], or None when the lane has no release yet."""
    if lane in ("stable", "testing"):
        try:
            return json.loads(_get(f"https://github.com/{REPO}/releases/download/{lane}/release-info.json"))
        except urllib.error.HTTPError as error:
            if error.code == 404:
                return None
            raise
    releases = json.loads(_get(f"https://api.github.com/repos/{REPO}/releases?per_page=50"))
    builds = [(int(m.group(1)), r) for r in releases if (m := BUILD_TAG.match(r.get("tag_name", "")))]
    if not builds:
        return None
    _, newest = max(builds, key=lambda b: b[0])
    asset = next((a for a in newest.get("assets", []) if a.get("name") == "release-info.json"), None)
    return json.loads(_get(asset["browser_download_url"])) if asset else None


def lane() -> str | None:
    """The lane this Pythia follows: the person's choice, else the one its build was installed from."""
    from pythia import settings  # noqa: PLC0415

    chosen = settings.read_setting(SETTING)
    if chosen in LANES:
        return chosen
    found = installed_lane()
    with _lane_lock:
        chosen = settings.read_setting(SETTING)
        if chosen in LANES:
            return chosen
        if found is not None:
            settings.write_setting(SETTING, found)
    return found


def installed_lane() -> str | None:
    """The lane that has this very build, Stable first; Unstable when neither does; None when it cannot ask."""
    build = installed_build()
    try:
        for candidate in ("stable", "testing"):
            info = release_info(candidate)
            if info is not None and _release_build(info) == build:
                return candidate
    except (OSError, ValueError) as error:
        logger.info("Could not tell which lane this build came from: %s", error)
        return None
    return "unstable"


def set_lane(value: str) -> None:
    from pythia import settings  # noqa: PLC0415

    if value not in LANES:
        raise ValueError(f"no lane {value}")
    with _lane_lock:
        settings.write_setting(SETTING, value)


def _release_build(info: object) -> int:
    if isinstance(info, dict):
        code = info.get("versionCode")
        tag = BUILD_TAG.fullmatch(f"v{info.get('versionName', '')}")
        if type(code) is int and code > 0 and tag and int(tag.group(1)) == code:
            return code
    raise ValueError("The release has invalid version information.")


def check() -> dict:
    """What the lane offers: ``state`` is ``newer`` (with ``info``), ``current``, ``none`` (the lane has no
    release yet), ``unavailable`` (this Pythia does not update itself) or ``error``, with ``line`` in words."""
    reason = updatable()
    if reason:
        return {"state": "unavailable", "line": reason}
    current = lane()
    if current is None:
        return {
            "state": "error",
            "line": "Could not detect your update channel. Try again or choose a channel in Settings.",
        }
    try:
        info = release_info(current)
        build = _release_build(info) if info is not None else None
    except (OSError, ValueError) as error:
        return {"state": "error", "line": f"Couldn't check for updates: {error}", "channel": current}
    if info is None or build is None:
        return {"state": "none", "line": f"Nothing is published on {LANE_NAMES[current]} yet", "channel": current}
    if build <= installed_build():
        return {
            "state": "current",
            "line": f"Pythia is up to date ({LANE_NAMES[current]})",
            "info": info,
            "channel": current,
        }
    kind = asset_kind()
    assets = info.get("assets")
    if kind and not (isinstance(assets, dict) and isinstance(assets.get(kind), dict)):
        # Windows and Linux publish a build without waiting for macOS ("macOS later, never blocking"): until this
        # system's installer is added, there is nothing to update to here.
        return {
            "state": "current",
            "line": f"Pythia {info.get('versionName')} has no installer for this system yet",
            "channel": current,
        }
    return {
        "state": "newer",
        "line": f"Pythia {info.get('versionName')} is available",
        "info": info,
        "channel": current,
    }


class UpdateCancelled(Exception):
    """The user stopped the download before installer handoff."""


def _checked(asset: object, name: str | None) -> tuple[str, int | None]:
    """The sha256 and size of a release-info.json asset named [name], or ValueError when it is not one."""
    checksum = asset.get("sha256") if isinstance(asset, dict) else None
    size = asset.get("size") if isinstance(asset, dict) else None
    if (
        not isinstance(asset, dict)
        or name is None
        or asset.get("name") != name
        or not isinstance(checksum, str)
        or not re.fullmatch(r"[0-9a-fA-F]{64}", checksum)
        or (size is not None and (type(size) is not int or size <= 0))
    ):
        raise ValueError("The release has invalid installer information. Check for updates again.")
    return checksum, size


def _fetch(tag: str, name: str, checksum: str, size: int | None, path: str, progress, cancelled, bytes_progress):
    url = f"https://github.com/{REPO}/releases/download/{tag}/{name}"
    request = urllib.request.Request(url, headers={"User-Agent": "Pythia-updater"})
    digest = hashlib.sha256()
    with urllib.request.urlopen(request, timeout=TIMEOUT) as response, open(path, "wb") as out:  # noqa: S310
        total = size or int(response.headers.get("Content-Length") or 0)
        done = 0
        for block in iter(lambda: response.read(1 << 20), b""):
            if cancelled is not None and cancelled():
                raise UpdateCancelled
            done += len(block)
            if size is not None and done > size:
                raise ValueError("The download exceeds its release size; nothing was installed")
            out.write(block)
            digest.update(block)
            if bytes_progress:
                bytes_progress(done, total)
            if progress and total > 0 and done <= total:
                progress(done / total)
    if cancelled is not None and cancelled():
        raise UpdateCancelled
    if (size is not None and done != size) or digest.hexdigest() != checksum.lower():
        raise ValueError("The download does not match its release; nothing was installed")


def download(info: dict, progress=None, *, cancelled=None, bytes_progress=None) -> str:
    """Downloads this system's installer from [info] and checks it; returns its path. On Linux, the shared
    library packages the release carries beside it are downloaded and checked too, into the same folder, and
    [apply] installs them together."""
    kind = asset_kind()
    assets = info.get("assets")
    asset = assets.get(kind or "") if isinstance(assets, dict) else None
    if not isinstance(asset, dict) or not asset:
        raise ValueError("This release has no installer for this system")
    tag = f"v{info.get('versionName', '')}"
    if not BUILD_TAG.fullmatch(tag):
        raise ValueError("The release has invalid installer information. Check for updates again.")
    name = INSTALLER_NAMES.get(kind or "")
    checksum, size = _checked(asset, name)
    libraries = [
        (library_name, *_checked(assets[library_kind], library_name))
        for library_kind, library_name in LIBRARY_ASSETS.get(kind or "", ())
        if isinstance(assets, dict) and library_kind in assets
    ]
    folder = tempfile.mkdtemp(prefix="pythia-update-")
    try:
        for library_name, library_checksum, library_size in libraries:
            _fetch(
                tag,
                library_name,
                library_checksum,
                library_size,
                os.path.join(folder, library_name),
                None,
                cancelled,
                None,
            )
        path = os.path.join(folder, name or "")
        _fetch(tag, name or "", checksum, size, path, progress, cancelled, bytes_progress)
    except BaseException:
        shutil.rmtree(folder, ignore_errors=True)
        raise
    return path


def apply(path: str) -> None:
    """Hands the checked installer over. Pythia quits right after, so its files can be replaced."""
    kind = asset_kind()
    if kind == "windows-installer":
        here = os.path.dirname(sys.executable)
        mode = "/CURRENTUSER" if here.lower().startswith(os.environ.get("LOCALAPPDATA", "~").lower()) else "/ALLUSERS"
        subprocess.Popen(  # noqa: S603 (our own checked installer)
            [path, "/SILENT", "/SUPPRESSMSGBOXES", "/NORESTART", "/CLOSEAPPLICATIONS", mode, "/RELAUNCH=1"],
            creationflags=getattr(subprocess, "DETACHED_PROCESS", 0)
            | getattr(subprocess, "CREATE_NEW_PROCESS_GROUP", 0),
            close_fds=True,
        )
        return
    if kind and kind.startswith("macos-dmg"):
        bundle = os.path.abspath(os.path.join(os.path.dirname(sys.executable), "..", ".."))
        current = shlex.quote(bundle)
        stage_template = shlex.quote(os.path.join(os.path.dirname(bundle), ".pythia-update.XXXXXX"))
        _after_quit(
            "set -e\n"
            "mnt=$(mktemp -d)\n"
            'trap \'hdiutil detach "$mnt" >/dev/null 2>&1 || true; rmdir "$mnt" 2>/dev/null || true\' EXIT\n'
            f'if ! hdiutil attach -nobrowse -readonly -mountpoint "$mnt" {shlex.quote(path)} >/dev/null; then\n'
            f"    open {current}\n"
            "    exit 1\n"
            "fi\n"
            f"if ! stage=$(mktemp -d {stage_template}); then\n"
            f"    open {current}\n"
            "    exit 1\n"
            "fi\n"
            'if ! ditto "$mnt/Pythia.app" "$stage/Pythia.app" || '
            '[ ! -x "$stage/Pythia.app/Contents/MacOS/pythia" ]; then\n'
            '    rm -rf "$stage"\n'
            f"    open {current}\n"
            "    exit 1\n"
            "fi\n"
            f'if ! mv {current} "$stage/previous.app"; then\n'
            '    rm -rf "$stage"\n'
            f"    open {current}\n"
            "    exit 1\n"
            "fi\n"
            f'if ! mv "$stage/Pythia.app" {current}; then\n'
            f'    mv "$stage/previous.app" {current}\n'
            '    rm -rf "$stage"\n'
            f"    open {current}\n"
            "    exit 1\n"
            "fi\n"
            'rm -rf "$stage"\n'
            f"open {current}\n"
        )
        return
    if kind == "linux-rpm":
        raise ValueError(RPM_UPDATES)
    if kind == "linux-deb":
        pkexec = shutil.which("pkexec")
        if pkexec is None or shutil.which("apt-get") is None:
            raise ValueError("Pythia needs pkexec and apt-get to install this update.")
        options = ["install", "-y", "--allow-downgrades"]
        libraries = [os.path.join(os.path.dirname(path), name) for _, name in LIBRARY_ASSETS[kind]]
        packages = [library for library in libraries if os.path.isfile(library)] + [path]
        install = shlex.join([pkexec, "apt-get", *options, *packages])
        _after_quit(
            f'{install} || printf "Pythia update installer exited with status %s\\n" "$?" >&2\n'
            "pythia >/dev/null 2>&1 &\n"
        )
        return
    raise ValueError("No Pythia release is made for this system")


def _after_quit(script: str) -> None:
    """Runs [script] once this process has ended, detached from it."""
    from pythia.util.desktop_open import desktop_process_environment

    wrapper = f"while kill -0 {os.getpid()} 2>/dev/null; do sleep 0.5; done\n{script}"
    with open(LOG_FILENAME, "ab") as log:
        subprocess.Popen(  # noqa: S603
            ["/bin/sh", "-c", wrapper],
            env=desktop_process_environment(),
            stdout=log,
            stderr=subprocess.STDOUT,
            start_new_session=True,
            close_fds=True,
        )
