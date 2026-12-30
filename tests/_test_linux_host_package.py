"""Explicit native host qualification preserves the lightweight release baseline."""

import os
import runpy
import sys
from pathlib import Path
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
        self.assertEqual(
            jobs["linux"]["runs-on"],
            "${{ github.ref_name == 'develop' && inputs.linux_host_qualification "
            "&& 'ubuntu-24.04' || 'ubuntu-22.04' }}",
        )
        self.assertEqual(
            jobs["linux"]["env"]["PYTHIA_LINUX_HOST"],
            "${{ github.ref_name == 'develop' && inputs.linux_host_qualification && '1' || '0' }}",
        )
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
        config = yaml.safe_load((ROOT / "packaging/linux/nfpm.yaml").read_text())
        base = config["overrides"]
        self.assertIn("libc6 (>= 2.35)", base["deb"]["depends"])
        self.assertIn("glibc >= 2.35", base["rpm"]["depends"])
        self.assertFalse(any("pipewire" in item for item in base["deb"]["depends"]))
        self.assertFalse(any("pipewire" in item for item in base["rpm"]["depends"]))
        host_config = runpy.run_path(str(ROOT / "packaging/linux/host_nfpm.py"))["host_config"]
        host = host_config(config)
        dependencies = host["overrides"]
        self.assertIn("libc6 (>= 2.39)", dependencies["deb"]["depends"])
        self.assertIn("glibc >= 2.39", dependencies["rpm"]["depends"])
        self.assertIn("libpipewire-0.3-0t64 (>= 1.0.5) | libpipewire-0.3-0 (>= 1.0.5)", dependencies["deb"]["depends"])
        self.assertIn("libpulse0", dependencies["deb"]["depends"])
        self.assertIn("pipewire-libs >= 1.0.5", dependencies["rpm"]["depends"])
        self.assertIn("pulseaudio-libs", dependencies["rpm"]["depends"])
        self.assertEqual(host["contents"], config["contents"])
        self.assertIn("libc6 (>= 2.35)", config["overrides"]["deb"]["depends"])
        self.assertIn("glibc >= 2.35", config["overrides"]["rpm"]["depends"])
        self.assertIn("pkg-config --atleast-version=1.0.5", steps["Install build tools"])
        self.assertIn("host_nfpm.py", steps["deb and rpm"])
