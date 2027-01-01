"""pythia.updater: which lane a build is on, and what a lane offers (docs/SPEC.md decision 13)."""

import json
from unittest import TestCase, mock

from pythia import updater


def info(code, kinds=("windows-installer", "linux-deb", "linux-rpm", "macos-dmg-arm64", "macos-dmg-x86_64")):
    assets = {kind: {"name": updater.INSTALLER_NAMES[kind], "sha256": "0" * 64, "size": 1} for kind in kinds}
    return {"versionCode": code, "versionName": f"0.5.23-dev.{code}", "assets": assets}


class UpdaterTest(TestCase):
    def test_unstable_is_the_highest_build_tag(self):
        releases = [
            {"tag_name": "stable", "assets": []},
            {"tag_name": "v0.5.23-dev.170", "assets": [{"name": "release-info.json", "browser_download_url": "u170"}]},
            {"tag_name": "v0.5.23-dev.181", "assets": [{"name": "release-info.json", "browser_download_url": "u181"}]},
            {"tag_name": "v0.5.23", "assets": []},
        ]

        def get(url):
            if "api.github.com" in url:
                return json.dumps(releases).encode()
            return json.dumps(info(int(url[1:]))).encode()

        with mock.patch.object(updater, "_get", side_effect=get):
            self.assertEqual(181, updater.release_info("unstable")["versionCode"])

    def test_the_lane_is_the_one_that_has_this_build(self):
        lanes = {"stable": info(150), "testing": info(170)}
        with (
            mock.patch.object(updater, "installed_build", return_value=170),
            mock.patch.object(updater, "release_info", side_effect=lambda lane: lanes.get(lane)),
        ):
            self.assertEqual("testing", updater.installed_lane())
        with (
            mock.patch.object(updater, "installed_build", return_value=175),
            mock.patch.object(updater, "release_info", side_effect=lambda lane: lanes.get(lane)),
        ):
            self.assertEqual("unstable", updater.installed_lane())

    def test_an_rpm_install_is_updated_by_dnf_from_the_onii_rainbow_repository(self):
        with (
            mock.patch.object(updater.sys, "frozen", True, create=True),
            mock.patch.object(updater, "installed_build", return_value=1156),
            mock.patch.object(updater, "asset_kind", return_value="linux-rpm"),
        ):
            reason = updater.updatable()
            self.assertEqual(updater.RPM_UPDATES, reason)
            self.assertIn("dnf", reason)
            with self.assertRaisesRegex(ValueError, "Onii Rainbow repository"):
                updater.apply("/tmp/pythia-linux-x86_64.rpm")
        with (
            mock.patch.object(updater.sys, "frozen", True, create=True),
            mock.patch.object(updater, "installed_build", return_value=1156),
            mock.patch.object(updater, "asset_kind", return_value="linux-deb"),
        ):
            self.assertIsNone(updater.updatable())

    def test_a_lane_it_cannot_ask_decides_nothing(self):
        with mock.patch.object(updater, "release_info", side_effect=OSError("offline")):
            self.assertIsNone(updater.installed_lane())

    def test_check_says_newer_current_or_none(self):
        with (
            mock.patch.object(updater, "updatable", return_value=None),
            mock.patch.object(updater, "lane", return_value="unstable"),
            mock.patch.object(updater, "installed_build", return_value=170),
            mock.patch.object(updater, "asset_kind", return_value="linux-deb"),
        ):
            with mock.patch.object(updater, "release_info", return_value=info(181)):
                self.assertEqual("newer", updater.check()["state"])
            with mock.patch.object(updater, "release_info", return_value=info(170)):
                self.assertEqual("current", updater.check()["state"])
            with mock.patch.object(updater, "release_info", return_value=None):
                self.assertEqual("none", updater.check()["state"])

    def test_a_copy_from_the_repository_does_not_update_itself(self):
        with mock.patch.object(updater, "installed_build", return_value=0):
            self.assertEqual("unavailable", updater.check()["state"])

    def test_a_build_without_this_systems_installer_is_no_update_yet(self):
        # Windows and Linux publish without waiting for macOS; the disk images are added later, or not at all.
        without_macos = info(181, kinds=("windows-installer", "linux-deb", "linux-rpm"))
        with (
            mock.patch.object(updater, "updatable", return_value=None),
            mock.patch.object(updater, "lane", return_value="unstable"),
            mock.patch.object(updater, "installed_build", return_value=170),
            mock.patch.object(updater, "release_info", return_value=without_macos),
        ):
            with mock.patch.object(updater, "asset_kind", return_value="macos-dmg-arm64"):
                result = updater.check()
                self.assertEqual("current", result["state"])
                self.assertNotIn("info", result)
                self.assertIn("no installer for this system yet", result["line"])
            with mock.patch.object(updater, "asset_kind", return_value="linux-deb"):
                self.assertEqual("newer", updater.check()["state"])


class LinuxLibraryUpdateTest(TestCase):
    """A Linux update brings the shared library package the release carries (mytop-project/tracker#1035)."""

    def release(self, bodies):
        import hashlib

        assets = {
            kind: {"name": name, "sha256": hashlib.sha256(bodies[name]).hexdigest(), "size": len(bodies[name])}
            for kind, name in (
                ("linux-deb", updater.INSTALLER_NAMES["linux-deb"]),
                *updater.LIBRARY_ASSETS["linux-deb"],
            )
            if name in bodies
        }
        return {"versionCode": 190, "versionName": "0.5.23-dev.190", "assets": assets}

    def fake_urlopen(self, bodies):
        import io

        def urlopen(request, timeout=None):
            body = bodies[request.full_url.rsplit("/", 1)[1]]
            response = io.BytesIO(body)
            response.headers = {"Content-Length": str(len(body))}
            return mock.MagicMock(__enter__=lambda *_: response, __exit__=lambda *_: False)

        return urlopen

    def install_script(self, path):
        scripts = []
        with (
            mock.patch.object(updater, "asset_kind", return_value="linux-deb"),
            mock.patch.object(updater.shutil, "which", return_value="/usr/bin/x"),
            mock.patch.object(updater, "_after_quit", side_effect=scripts.append),
        ):
            updater.apply(path)
        return scripts[0]

    def test_the_libraries_are_downloaded_and_installed_with_pythia(self):
        import os
        import shutil

        names = [name for _, name in updater.LIBRARY_ASSETS["linux-deb"]]
        self.assertEqual(
            ["libonii-windowcast-linux-amd64.deb", "libonii-sync-linux-amd64.deb", "libonii-net-linux-amd64.deb"], names
        )
        bodies = {updater.INSTALLER_NAMES["linux-deb"]: b"pythia", **{name: name.encode() for name in names}}
        with (
            mock.patch.object(updater, "asset_kind", return_value="linux-deb"),
            mock.patch.object(updater.urllib.request, "urlopen", side_effect=self.fake_urlopen(bodies)),
        ):
            path = updater.download(self.release(bodies))
        self.addCleanup(shutil.rmtree, os.path.dirname(path), True)
        script = self.install_script(path)
        for name in names:
            library = os.path.join(os.path.dirname(path), name)
            with open(library, "rb") as f:
                self.assertEqual(name.encode(), f.read())
            self.assertLess(script.index(library), script.index(path))

    def test_a_release_with_only_the_windowcast_library_installs_that_one(self):
        import os
        import shutil

        windowcast = updater.LIBRARY_ASSETS["linux-deb"][0][1]
        bodies = {updater.INSTALLER_NAMES["linux-deb"]: b"pythia", windowcast: b"lib"}
        with (
            mock.patch.object(updater, "asset_kind", return_value="linux-deb"),
            mock.patch.object(updater.urllib.request, "urlopen", side_effect=self.fake_urlopen(bodies)),
        ):
            path = updater.download(self.release(bodies))
        self.addCleanup(shutil.rmtree, os.path.dirname(path), True)
        self.assertEqual(sorted(os.listdir(os.path.dirname(path))), sorted(bodies))
        script = self.install_script(path)
        self.assertIn(windowcast, script)
        self.assertNotIn("libonii-sync", script)

    def test_an_older_release_without_the_library_installs_pythia_alone(self):
        import os
        import shutil

        bodies = {updater.INSTALLER_NAMES["linux-deb"]: b"pythia"}
        with (
            mock.patch.object(updater, "asset_kind", return_value="linux-deb"),
            mock.patch.object(updater.urllib.request, "urlopen", side_effect=self.fake_urlopen(bodies)),
        ):
            path = updater.download(self.release(bodies))
        self.addCleanup(shutil.rmtree, os.path.dirname(path), True)
        self.assertEqual(os.listdir(os.path.dirname(path)), [updater.INSTALLER_NAMES["linux-deb"]])
        self.assertNotIn("libonii", self.install_script(path))

    def test_a_library_that_does_not_match_its_release_installs_nothing(self):
        bodies = {updater.INSTALLER_NAMES["linux-deb"]: b"pythia", updater.LIBRARY_ASSETS["linux-deb"][0][1]: b"lib"}
        release = self.release(bodies)
        bodies[updater.LIBRARY_ASSETS["linux-deb"][0][1]] = b"LIB"
        with (
            mock.patch.object(updater, "asset_kind", return_value="linux-deb"),
            mock.patch.object(updater.urllib.request, "urlopen", side_effect=self.fake_urlopen(bodies)),
            self.assertRaisesRegex(ValueError, "does not match"),
        ):
            updater.download(release)
