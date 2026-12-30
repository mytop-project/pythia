"""Linux release packages opt in to the existing native host; source builds remain lightweight."""

import os
from pathlib import Path
import runpy
import sys
from types import SimpleNamespace
from unittest import TestCase
from unittest.mock import Mock, patch

import yaml

ROOT = Path(__file__).resolve().parents[1]


class LinuxHostPackageTest(TestCase):
    def extension(self, platform, enabled):
        constructor = Mock(return_value="extension")
        setup = Mock()
        rust = SimpleNamespace(RustExtension=constructor, Binding=SimpleNamespace(PyO3="PyO3"))
        with (
            patch.dict(sys.modules, {"setuptools": SimpleNamespace(setup=setup), "setuptools_rust": rust}),
            patch.object(sys, "platform", platform),
            patch.dict(os.environ, {"PYTHIA_LINUX_HOST": enabled}),
        ):
            runpy.run_path(str(ROOT / "setup.py"))
        setup.assert_called_once_with(rust_extensions=["extension"])
        return constructor.call_args.kwargs

    def test_default_source_and_non_linux_stay_lightweight(self):
        for platform in ("linux", "win32", "darwin"):
            with self.subTest(platform=platform):
                spec = self.extension(platform, "")
                self.assertEqual(spec["features"], [])
                self.assertEqual(spec["args"], [])
                self.assertEqual(spec["target"], "pythia._native")
                self.assertEqual(spec["py_limited_api"], "cp310")

    def test_linux_package_uses_existing_feature_and_locked_dependencies(self):
        spec = self.extension("linux", "1")
        self.assertEqual(spec["features"], ["linux-host"])
        self.assertEqual(spec["args"], ["--locked"])
        self.assertEqual(spec["path"], "native/Cargo.toml")
        with self.assertRaises(RuntimeError):
            self.extension("darwin", "1")

    def test_package_qualification_cannot_publish_develop(self):
        build = yaml.load((ROOT / ".github/workflows/build.yml").read_text(), Loader=yaml.BaseLoader)
        jobs = build["jobs"]
        self.assertEqual(jobs["linux"]["runs-on"], "ubuntu-22.04")
        self.assertEqual(jobs["linux"]["env"]["PYTHIA_LINUX_HOST"], "1")
        self.assertIn("inputs.source_sha == github.sha", jobs["linux"]["if"])
        self.assertIn("needs.native-preview.result == 'success'", jobs["linux"]["if"])
        self.assertIn("inputs.linux_host_qualification", jobs["native-preview"]["if"])
        self.assertEqual(jobs["native-preview"]["with"]["source_sha"], "${{ inputs.source_sha || '' }}")
        for job in ("publish", "publish-macos"):
            self.assertIn("github.ref_name != 'develop'", jobs[job]["if"])
            self.assertIn("github.event_name == 'push'", jobs[job]["if"])
            self.assertIn("refs/heads/unstable", jobs[job]["if"])
        for job in ("windows", "native-macos", "macos"):
            self.assertIn("github.ref_name != 'develop'", jobs[job]["if"])

    def test_compiled_capability_checked_in_all_package_forms(self):
        build = yaml.load((ROOT / ".github/workflows/build.yml").read_text(), Loader=yaml.BaseLoader)
        steps = {step.get("name"): step.get("run", "") for step in build["jobs"]["linux"]["steps"]}
        for name in ("Run the standalone build", "Install the deb and run it", "Install the rpm on Fedora and run it"):
            self.assertIn("check_linux_host.py", steps[name])
        dependencies = yaml.load((ROOT / "packaging/linux/nfpm.yaml").read_text(), Loader=yaml.BaseLoader)["overrides"]
        self.assertTrue(any("libpipewire-0.3-0" in item for item in dependencies["deb"]["depends"]))
        self.assertIn("libpulse0", dependencies["deb"]["depends"])
        self.assertIn("pipewire-libs", dependencies["rpm"]["depends"])
        self.assertIn("pulseaudio-libs", dependencies["rpm"]["depends"])
