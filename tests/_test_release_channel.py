"""packaging/release_channel.py: the macOS disk images are optional, Windows and Linux are not ("macOS later, never
blocking"), in release-info.json and when a lane is published or promoted."""

import importlib.util
import json
import os
import tempfile
from unittest import TestCase, mock

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
_spec = importlib.util.spec_from_file_location("release_channel", os.path.join(ROOT, "packaging", "release_channel.py"))
assert _spec is not None and _spec.loader is not None
release_channel = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(release_channel)

REQUIRED_FILES = {
    "pythia-windows-installer/Pythia-0.5.23-windows-x86_64-setup.exe": "windows-installer",
    "pythia-linux-packages/pythia_0.5.23_amd64.deb": "linux-deb",
    "pythia-linux-packages/pythia-0.5.23-1.x86_64.rpm": "linux-rpm",
}
MACOS_FILES = {
    "pythia-macos-arm64/Pythia-0.5.23-macos-arm64.dmg": "macos-dmg-arm64",
    "pythia-macos-x86_64/Pythia-0.5.23-macos-x86_64.dmg": "macos-dmg-x86_64",
}


class ReleaseChannelTest(TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.addCleanup(self.folder.cleanup)
        self.artifacts = os.path.join(self.folder.name, "artifacts")
        self.out = os.path.join(self.folder.name, "out")
        for patch in (
            mock.patch.object(release_channel, "stamped", return_value=(181, "8bedd1f5")),
            mock.patch.object(release_channel, "base_version", return_value="0.5.23"),
        ):
            patch.start()
            self.addCleanup(patch.stop)

    def put(self, files):
        for relative in files:
            path = os.path.join(self.artifacts, *relative.split("/"))
            os.makedirs(os.path.dirname(path), exist_ok=True)
            with open(path, "wb") as f:
                f.write(relative.encode())

    def written(self):
        with open(os.path.join(self.out, release_channel.INFO), encoding="utf-8") as f:
            return json.load(f)

    def test_info_without_macos_lists_windows_and_linux(self):
        self.put(REQUIRED_FILES)
        release_channel.info(self.artifacts, self.out)
        document = self.written()
        self.assertEqual(set(REQUIRED_FILES.values()), set(document["assets"]))
        self.assertEqual("0.5.23-dev.181", document["versionName"])
        self.assertEqual(document, release_channel.read_info(self.out))
        self.assertIn("macOS: not built", release_channel.notes_for(document, "unstable"))

    def test_info_lists_the_macos_disk_images_when_they_are_there(self):
        self.put({**REQUIRED_FILES, **MACOS_FILES})
        release_channel.info(self.artifacts, self.out)
        document = self.written()
        self.assertEqual(set(REQUIRED_FILES.values()) | set(MACOS_FILES.values()), set(document["assets"]))
        self.assertEqual("pythia-macos-arm64.dmg", document["assets"]["macos-dmg-arm64"]["name"])
        self.assertEqual(document, release_channel.read_info(self.out))
        notes = release_channel.notes_for(document, "unstable")
        self.assertIn("pythia-macos-arm64.dmg (Apple silicon) or pythia-macos-x86_64.dmg (Intel)", notes)

    def test_info_lists_the_shared_library_packages_beside_the_linux_ones(self):
        library = {
            "pythia-linux-packages/libonii-windowcast0.41_0.41.0-0_amd64.deb": "linux-lib-deb",
            "pythia-linux-packages/libonii-windowcast0.41-0.41.0-0.x86_64.rpm": "linux-lib-rpm",
            "pythia-linux-packages/libonii-sync0.6_0.6.3-0_amd64.deb": "linux-lib-sync-deb",
            "pythia-linux-packages/libonii-sync0.6-0.6.3-0.x86_64.rpm": "linux-lib-sync-rpm",
            "pythia-linux-packages/libonii-net0.2_0.2.8-0_amd64.deb": "linux-lib-net-deb",
            "pythia-linux-packages/libonii-net0.2-0.2.8-0.x86_64.rpm": "linux-lib-net-rpm",
        }
        self.put({**REQUIRED_FILES, **library})
        release_channel.info(self.artifacts, self.out)
        document = self.written()
        self.assertEqual(set(REQUIRED_FILES.values()) | set(library.values()), set(document["assets"]))
        self.assertEqual("pythia-linux-amd64.deb", document["assets"]["linux-deb"]["name"])
        self.assertEqual("libonii-windowcast-linux-amd64.deb", document["assets"]["linux-lib-deb"]["name"])
        self.assertEqual(document, release_channel.read_info(self.out))
        self.assertEqual("libonii-sync-linux-x86_64.rpm", document["assets"]["linux-lib-sync-rpm"]["name"])
        self.assertEqual("libonii-net-linux-amd64.deb", document["assets"]["linux-lib-net-deb"]["name"])
        notes = release_channel.notes_for(document, "unstable")
        for name in ("libonii-windowcast", "libonii-sync", "libonii-net"):
            self.assertIn(f"{name}-linux-amd64.deb", notes)
            self.assertIn(f"{name}-linux-x86_64.rpm", notes)

    def test_info_still_needs_every_windows_and_linux_installer(self):
        self.put({k: v for k, v in REQUIRED_FILES.items() if v != "linux-rpm"} | MACOS_FILES)
        with self.assertRaises(SystemExit):
            release_channel.info(self.artifacts, self.out)

    def test_promotion_refuses_a_build_without_a_linux_package(self):
        self.put(REQUIRED_FILES)
        release_channel.info(self.artifacts, self.out)
        document = self.written()
        del document["assets"]["linux-deb"]
        with open(os.path.join(self.out, release_channel.INFO), "w", encoding="utf-8") as f:
            json.dump(document, f)
        with self.assertRaises(SystemExit):
            release_channel.read_info(self.out)

    def test_promotion_refuses_an_unknown_installer(self):
        self.put(REQUIRED_FILES)
        release_channel.info(self.artifacts, self.out)
        document = self.written()
        document["assets"]["haiku-package"] = {"name": "pythia.hpkg", "sha256": "0" * 64, "size": 1}
        with open(os.path.join(self.out, release_channel.INFO), "w", encoding="utf-8") as f:
            json.dump(document, f)
        with self.assertRaises(SystemExit):
            release_channel.read_info(self.out)

    def test_promotion_checks_a_listed_disk_image(self):
        self.put({**REQUIRED_FILES, **MACOS_FILES})
        release_channel.info(self.artifacts, self.out)
        with open(os.path.join(self.out, "pythia-macos-arm64.dmg"), "ab") as f:
            f.write(b"changed")
        with self.assertRaises(SystemExit):
            release_channel.read_info(self.out)


class ChannelSourceTest(TestCase):
    def test_exact_current_lane_required(self):
        sha = "a" * 40
        with (
            mock.patch.dict(os.environ, {"GITHUB_REF": "refs/heads/testing", "GITHUB_SHA": sha}),
            mock.patch.object(release_channel, "gh_json", return_value={"object": {"sha": sha}}),
        ):
            release_channel.verify_channel_source("testing", sha)
            with self.assertRaises(SystemExit):
                release_channel.verify_channel_source("stable", sha)
            with self.assertRaises(SystemExit):
                release_channel.verify_channel_source("testing", "b" * 40)

    def test_concurrent_lane_change_refuses_stale_artifact(self):
        sha = "a" * 40
        with (
            mock.patch.dict(os.environ, {"GITHUB_REF": "refs/heads/stable", "GITHUB_SHA": sha}),
            mock.patch.object(release_channel, "gh_json", return_value={"object": {"sha": "b" * 40}}),
        ):
            with self.assertRaises(SystemExit):
                release_channel.verify_channel_source("stable", sha)
