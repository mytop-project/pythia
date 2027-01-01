"""Pythia's release lanes (docs/SPEC.md, decision 13), the way droidtop has them (droidtop
build-scripts/release_channel.py): Unstable is every green main build, one permanent pre-release each;
Testing and Stable are fixed tags a person moves to a build already published. Run by CI.

  stamp COMMIT
      Writes pythia/_build.py with this build's number and commit, before anything is built, so the
      installed Pythia knows which build it is (pythia.updater). The number is the count of commits
      reachable from COMMIT: it only grows while main is never rewritten, and a rebuild of the same
      commit gets the same number. Counted through the GitHub API, since CI checks out one commit.

  info ARTIFACTS OUT
      Gathers the installers the platform jobs uploaded (ARTIFACTS, as actions/download-artifact lays
      them out) into OUT under their lane names, and writes OUT/release-info.json: the updater's one
      probe. Its field names and the asset names are a contract with every installed Pythia. The
      Windows and Linux installers are required; the macOS disk images are listed when they are there
      ("macOS later, never blocking"), and a Pythia whose installer is not listed has no update yet.

  attach-build ARTIFACTS OUT
      Adds the optional installers found under ARTIFACTS (the macOS disk images, built after the
      pre-release went out) to this build's published pre-release, release-info.json last.

  publish-build OUT
      Publishes OUT to a new pre-release tagged v<version>-dev.<build>: the Unstable lane. A rebuild of
      the same commit replaces its own release, never another.

  publish CHANNEL OUT
      Publishes OUT to the CHANNEL release (testing or stable), a moving tag: the new files are uploaded
      under a staged name while the old ones keep serving, then each is swapped in, release-info.json
      last, so an interrupted publish never leaves the lane empty.
"""

import glob
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile

REPO = os.environ.get("GITHUB_REPOSITORY", "mytop-project/pythia")
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CHANNELS = ("testing", "stable")
STAGED_PREFIX = "next."
INFO = "release-info.json"

# Lane asset name -> (kind the updater asks for, glob under ARTIFACTS). release-info.json is written last.
ASSETS = [
    ("pythia-windows-setup.exe", "windows-installer", "*/Pythia-*-windows-x86_64-setup.exe"),
    ("pythia-macos-arm64.dmg", "macos-dmg-arm64", "*/Pythia-*-macos-arm64.dmg"),
    ("pythia-macos-x86_64.dmg", "macos-dmg-x86_64", "*/Pythia-*-macos-x86_64.dmg"),
    ("pythia-linux-amd64.deb", "linux-deb", "*/pythia_*_amd64.deb"),
    ("pythia-linux-x86_64.rpm", "linux-rpm", "*/pythia-*.x86_64.rpm"),
    # The shared libraries the Linux packages depend on (mytop-project/tracker#1035, #1041), published beside them so
    # an update installs them together (pythia.updater.LIBRARY_ASSETS). libonii-windowcast keeps the kinds it had
    # from 0.5.23-dev.1153 on, which older updaters fetch; libonii-sync and libonii-net come from the build after
    # 0.5.23-dev.1154. Builds before 1153 carried none.
    ("libonii-windowcast-linux-amd64.deb", "linux-lib-deb", "*/libonii-windowcast*_amd64.deb"),
    ("libonii-windowcast-linux-x86_64.rpm", "linux-lib-rpm", "*/libonii-windowcast*.x86_64.rpm"),
    ("libonii-sync-linux-amd64.deb", "linux-lib-sync-deb", "*/libonii-sync*_amd64.deb"),
    ("libonii-sync-linux-x86_64.rpm", "linux-lib-sync-rpm", "*/libonii-sync*.x86_64.rpm"),
    ("libonii-net-linux-amd64.deb", "linux-lib-net-deb", "*/libonii-net*_amd64.deb"),
    ("libonii-net-linux-x86_64.rpm", "linux-lib-net-rpm", "*/libonii-net*.x86_64.rpm"),
]
# The library packages, in the order the notes name them: (deb kind, rpm kind, deb name, rpm name).
LIBRARY_PACKAGES = [
    ("linux-lib-deb", "linux-lib-rpm", "libonii-windowcast-linux-amd64.deb", "libonii-windowcast-linux-x86_64.rpm"),
    ("linux-lib-sync-deb", "linux-lib-sync-rpm", "libonii-sync-linux-amd64.deb", "libonii-sync-linux-x86_64.rpm"),
    ("linux-lib-net-deb", "linux-lib-net-rpm", "libonii-net-linux-amd64.deb", "libonii-net-linux-x86_64.rpm"),
]
# Every build carries these; the others (macOS) are added when they are built and never hold a build back.
REQUIRED = frozenset({"windows-installer", "linux-deb", "linux-rpm"})

BUILD_TAG_RE = re.compile(r"^v[0-9][0-9.]*-dev\.(\d+)$")


def gh(*args, check=True):
    result = subprocess.run(["gh", *args], capture_output=True, text=True)
    if check and result.returncode != 0:
        sys.exit(f"gh {' '.join(args)} failed:\n{result.stderr}")
    return result


def gh_json(*args):
    return json.loads(gh("api", *args).stdout)


def sha256(path):
    digest = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest().upper()


def build_number(commit):
    # With one commit per page, the "last" page number is the commit count.
    out = gh("api", "--include", f"repos/{REPO}/commits?sha={commit}&per_page=1").stdout
    headers = out.split("\r\n\r\n" if "\r\n\r\n" in out else "\n\n", 1)[0]
    last = re.search(r'[?&]page=(\d+)>; rel="last"', headers)
    if last:
        return int(last.group(1))
    body = json.loads(out[len(headers) :].strip())
    if len(body) != 1:
        sys.exit(f"Could not count the commits reachable from {commit}")
    return 1


def base_version():
    import tomllib

    with open(os.path.join(ROOT, "pyproject.toml"), "rb") as f:
        return tomllib.load(f)["project"]["version"]


def stamp(commit):
    code = build_number(commit)
    with open(os.path.join(ROOT, "pythia", "_build.py"), "w", encoding="utf-8", newline="\n") as f:
        f.write(
            '"""Which build this is: written by CI before it builds (packaging/release_channel.py stamp)."""\n\n'
            f"CODE = {code}\n"
            f'COMMIT = "{commit}"\n'
        )
    print(code)


def info(artifacts, out, code_and_commit=None):
    os.makedirs(out, exist_ok=True)
    code, commit = stamped()
    assets = gather(artifacts, out, required=REQUIRED)
    version = base_version()
    document = {
        "formatVersion": 1,
        "versionCode": code,
        "versionName": f"{version}-dev.{code}",
        "version": version,
        "commit": commit,
        "assets": assets,
    }
    with open(os.path.join(out, INFO), "w", encoding="utf-8") as f:
        json.dump(document, f, indent=2)
    print(json.dumps(document, indent=2))


def gather(artifacts, out, required):
    """Copies each installer found under ARTIFACTS into OUT under its lane name; the kinds in [required]
    must be there, the others are skipped when absent. Returns release-info.json's assets for them."""
    assets = {}
    for name, kind, pattern in ASSETS:
        found = glob.glob(os.path.join(artifacts, pattern))
        if not found and kind not in required:
            continue
        if len(found) != 1:
            sys.exit(f"Expected one {pattern} under {artifacts}, found {found}")
        source = found[0]
        if not os.path.isfile(source) or os.path.getsize(source) == 0:
            sys.exit(f"Installer is missing or empty: {source}")
        destination = os.path.join(out, name)
        shutil.copyfile(source, destination)
        assets[kind] = {"name": name, "sha256": sha256(destination), "size": os.path.getsize(destination)}
    return assets


def read_info(out):
    with open(os.path.join(out, INFO), encoding="utf-8") as f:
        document = json.load(f)
    assets = document.get("assets")
    known = {kind for _, kind, _ in ASSETS}
    if not isinstance(assets, dict) or not REQUIRED <= set(assets) or not set(assets) <= known:
        sys.exit(f"{INFO} must list the Windows and Linux installers and no unknown one; refusing to publish")
    for name, kind, _ in ASSETS:
        if kind not in assets:
            continue
        asset = assets[kind]
        path = os.path.join(out, name)
        if not isinstance(asset, dict) or asset.get("name") != name:
            sys.exit(f"{INFO} must name {name} for {kind}; refusing to publish")
        if (
            not os.path.isfile(path)
            or os.path.getsize(path) != asset.get("size")
            or sha256(path) != asset.get("sha256")
        ):
            sys.exit(f"{name} does not match {INFO}; refusing to publish")
    return document


def files_of(document):
    return [asset["name"] for asset in document["assets"].values()] + [INFO]


def notes_for(document, lane):
    assets = document["assets"]
    macs = [
        f"{name} ({chip})"
        for name, kind, chip in (
            ("pythia-macos-arm64.dmg", "macos-dmg-arm64", "Apple silicon"),
            ("pythia-macos-x86_64.dmg", "macos-dmg-x86_64", "Intel"),
        )
        if kind in assets
    ]
    macos = f"- macOS: {' or '.join(macs)}\n" if macs else "- macOS: not built for this build yet\n"
    debs = [deb for deb_kind, _, deb, _ in LIBRARY_PACKAGES if deb_kind in assets]
    rpms = [rpm for _, rpm_kind, _, rpm in LIBRARY_PACKAGES if rpm_kind in assets]
    if len(debs) + len(rpms) > 2:
        library = (
            f"  Install the shared libraries it needs in the same command: {', '.join(debs)} with the deb, "
            f"or {', '.join(rpms)} with the rpm.\n"
        )
    elif debs or rpms:
        library = f"  Install {' or '.join(debs + rpms)} with it, the shared library it needs (in the same command).\n"
    else:
        library = ""
    return (
        f"Pythia {document['versionName']} ({lane}), built from commit {document['commit']}. "
        "Standalone installers, each with its own Python runtime and desktop frontend:\n\n"
        "- Windows: pythia-windows-setup.exe\n"
        f"{macos}"
        "- Linux: pythia-linux-amd64.deb (Debian, Ubuntu) or pythia-linux-x86_64.rpm (Fedora and others)\n"
        f"{library}\n"
        "An installed Pythia updates itself on the lane chosen in its settings, except the rpm: on Fedora, Pythia and "
        "its libraries come from the Onii Rainbow repository and dnf updates them."
    )


def release_or_none(tag):
    result = gh("api", f"repos/{REPO}/releases/tags/{tag}", check=False)
    if result.returncode == 0:
        return json.loads(result.stdout)
    if "HTTP 404" in result.stderr:
        return None
    sys.exit(f"Could not read the {tag} release:\n{result.stderr}")


def publish_build(out):
    document = read_info(out)
    tag = f"v{document['versionName']}"
    if release_or_none(tag) is not None:
        gh("release", "delete", tag, "--yes", "--cleanup-tag")
    paths = [os.path.join(out, name) for name in files_of(document)]
    gh(
        "release",
        "create",
        tag,
        *paths,
        "--target",
        document["commit"],
        "--prerelease",
        "--title",
        f"Pythia {tag}",
        "--notes",
        notes_for(document, "unstable"),
    )
    print(f"Published {tag} at {document['commit']}")


def stamped():
    text = open(os.path.join(ROOT, "pythia", "_build.py"), encoding="utf-8").read()
    code = int(re.search(r"^CODE = (\d+)$", text, re.M).group(1))
    commit = re.search(r'^COMMIT = "([0-9a-f]*)"$', text, re.M).group(1)
    if not code or not commit:
        sys.exit("pythia/_build.py is not stamped; run stamp first")
    return code, commit


def attach_build(artifacts, out):
    code, commit = stamped()
    tag = f"v{base_version()}-dev.{code}"
    release = release_or_none(tag)
    if release is None:
        sys.exit(f"No {tag} pre-release to add to")
    os.makedirs(out, exist_ok=True)
    gh("release", "download", tag, "--pattern", INFO, "--dir", out, "--clobber")
    with open(os.path.join(out, INFO), encoding="utf-8") as f:
        document = json.load(f)
    if document.get("commit") != commit or document.get("versionCode") != code:
        sys.exit(f"The {tag} pre-release is another build ({document.get('commit')}), not {commit}; leaving it")
    added = gather(artifacts, out, required=frozenset())
    added = {kind: asset for kind, asset in added.items() if kind not in REQUIRED}
    if not added:
        print(f"No optional installers under {artifacts}; {tag} is left as it is")
        return
    document["assets"] = {**document["assets"], **added}
    with open(os.path.join(out, INFO), "w", encoding="utf-8") as f:
        json.dump(document, f, indent=2)
    gh("release", "upload", tag, *[os.path.join(out, a["name"]) for a in added.values()], "--clobber")
    # release-info.json last, staged and swapped in, so the pre-release never goes without one.
    staged = os.path.join(out, STAGED_PREFIX + INFO)
    shutil.copyfile(os.path.join(out, INFO), staged)
    gh("release", "upload", tag, staged, "--clobber")
    assets = {a["name"]: a["id"] for a in gh_json(f"repos/{REPO}/releases/{release['id']}/assets?per_page=100")}
    if STAGED_PREFIX + INFO not in assets:
        sys.exit(f"Staged {INFO} is missing from {tag}")
    if INFO in assets:
        gh("api", "-X", "DELETE", f"repos/{REPO}/releases/assets/{assets[INFO]}")
    gh("api", "-X", "PATCH", f"repos/{REPO}/releases/assets/{assets[STAGED_PREFIX + INFO]}", "-f", f"name={INFO}")
    gh("api", "-X", "PATCH", f"repos/{REPO}/releases/{release['id']}", "-f", f"body={notes_for(document, 'unstable')}")
    print(f"Added {', '.join(sorted(added))} to {tag}")


def point_tag(channel, commit):
    exists = gh("api", f"repos/{REPO}/git/ref/tags/{channel}", check=False).returncode == 0
    if exists:
        gh("api", "-X", "PATCH", f"repos/{REPO}/git/refs/tags/{channel}", "-f", f"sha={commit}", "-F", "force=true")
    else:
        gh("api", "-X", "POST", f"repos/{REPO}/git/refs", "-f", f"ref=refs/tags/{channel}", "-f", f"sha={commit}")


def verify_channel_source(channel, commit):
    """Refuse to publish bytes from any source other than the matching lane."""
    ref = f"refs/heads/{channel}"
    if os.environ.get("GITHUB_REF") != ref:
        sys.exit(f"Select {ref} when running the release workflow.")
    if not isinstance(commit, str) or not re.fullmatch(r"[0-9a-f]{40}", commit):
        sys.exit("Release metadata must identify an exact full commit SHA.")
    current = gh_json(f"repos/{REPO}/git/ref/heads/{channel}")["object"]["sha"]
    if commit != os.environ.get("GITHUB_SHA") or commit != current:
        sys.exit(f"Release commit does not match the current {channel} branch; refusing to publish.")


def publish(channel, out):
    if channel not in CHANNELS:
        sys.exit(f"The lane is one of {', '.join(CHANNELS)}, not {channel}")
    document = read_info(out)
    verify_channel_source(channel, document.get("commit"))
    names = files_of(document)
    title = f"Pythia {channel}"
    notes = notes_for(document, channel)
    release = release_or_none(channel)
    if release is None:
        point_tag(channel, document["commit"])
        flags = ["--prerelease"] if channel == "testing" else []
        gh(
            "release",
            "create",
            channel,
            *[os.path.join(out, n) for n in names],
            "--verify-tag",
            "--title",
            title,
            "--notes",
            notes,
            *flags,
        )
        print(f"Created the {channel} release at {document['commit']}")
        return
    for asset in release["assets"]:
        if asset["name"].startswith(STAGED_PREFIX):
            gh("api", "-X", "DELETE", f"repos/{REPO}/releases/assets/{asset['id']}")
    with tempfile.TemporaryDirectory() as stage:
        staged = []
        for name in names:
            path = os.path.join(stage, STAGED_PREFIX + name)
            shutil.copyfile(os.path.join(out, name), path)
            staged.append(path)
        gh("release", "upload", channel, *staged)
    assets = {a["name"]: a["id"] for a in gh_json(f"repos/{REPO}/releases/{release['id']}/assets?per_page=100")}
    missing = [name for name in names if STAGED_PREFIX + name not in assets]
    if missing:
        sys.exit(f"Staged release assets are missing: {', '.join(missing)}")
    # release-info.json is in names last: the updater acts on nothing until it is swapped in.
    for name in names:
        if name in assets:
            gh("api", "-X", "DELETE", f"repos/{REPO}/releases/assets/{assets[name]}")
        gh("api", "-X", "PATCH", f"repos/{REPO}/releases/assets/{assets[STAGED_PREFIX + name]}", "-f", f"name={name}")
    # An asset a newer build no longer has (a renamed installer) goes too, so the lane lists only this build.
    for name, asset_id in assets.items():
        if not name.startswith(STAGED_PREFIX) and name not in names:
            gh("api", "-X", "DELETE", f"repos/{REPO}/releases/assets/{asset_id}")
    gh("api", "-X", "PATCH", f"repos/{REPO}/releases/{release['id']}", "-f", f"name={title}", "-f", f"body={notes}")
    point_tag(channel, document["commit"])
    print(f"Updated the {channel} release to {document['commit']}")


def main(argv):
    if len(argv) == 2 and argv[0] == "stamp":
        stamp(argv[1])
    elif len(argv) == 3 and argv[0] == "info":
        info(argv[1], argv[2])
    elif len(argv) == 3 and argv[0] == "attach-build":
        attach_build(argv[1], argv[2])
    elif len(argv) == 2 and argv[0] == "publish-build":
        publish_build(argv[1])
    elif len(argv) == 3 and argv[0] == "publish":
        publish(argv[1], argv[2])
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv[1:])
