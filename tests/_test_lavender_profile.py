"""The installed command must route Lavender to the person's existing Pythia."""

import os
import socket
import subprocess
import sys
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest import TestCase, skipUnless

ROOT = Path(__file__).resolve().parents[1]
KINDS = ("CONFIG", "DATA", "STATE", "CACHE")
RESIDENT = """
import sys
from pythia import instance
def request(operation):
    def handle(args, say):
        with (instance.key_path().parent / "requests.txt").open("a") as trace:
            trace.write(operation + "\\n")
        say("synthetic resident reached")
        return 0
    return handle
host = instance.Instance({op: request(op) for op in ("quit", "show_native", "check_native_frontend", "native_session")})
assert host.start()
print("ready", flush=True)
sys.stdin.read()
host.stop()
"""


@skipUnless(sys.platform.startswith("linux"), "Lavender session is Linux-only")
class LavenderProfileTest(TestCase):
    def environments(self, root):
        stock = dict(os.environ)
        for name in (
            "PYTHIA_DATA_DIR",
            "PYTHIA_DATADIR_OVERRIDE",
            "PYTHIA_NATIVE_UI",
            "LAVENDER_SESSION",
            "MYTOP_LAVENDER_NESTED",
            "WAYLAND_SOCKET",
            "PYTHONPATH",
        ):
            stock.pop(name, None)
        stock.update(HOME=str(root), PYTHONDONTWRITEBYTECODE="1", XDG_RUNTIME_DIR=str(root / "runtime"))
        for kind in KINDS:
            stock[f"XDG_{kind}_HOME"] = str(root / "host" / kind)
        lavender = dict(stock, LAVENDER_SESSION="1", WAYLAND_SOCKET="3")
        for kind in KINDS:
            var = f"XDG_{kind}_HOME"
            lavender["LAVENDER_RESTORE_" + var] = stock[var]
            lavender[var] = str(root / "lavender" / kind)
        return stock, lavender

    def invoke(self, environment, *args):
        return subprocess.run(
            [sys.executable, str(ROOT / "bin/pythia"), *(args or ("--quit",))],
            cwd=ROOT,
            env=environment,
            capture_output=True,
            text=True,
            timeout=15,
            check=False,
        )

    def test_stock_and_lavender_command_reach_same_authenticated_resident(self):
        with TemporaryDirectory(prefix="pythia-profile-") as directory, socket.socket(socket.AF_UNIX) as display:
            root = Path(directory)
            stock, lavender = self.environments(root)
            runtime = Path(lavender["XDG_RUNTIME_DIR"])
            runtime.mkdir()
            display.bind(str(runtime / "wayland-1"))
            display.listen(1)
            lavender["WAYLAND_DISPLAY"] = "wayland-1"
            with subprocess.Popen(
                [sys.executable, "-c", RESIDENT],
                cwd=ROOT,
                env=stock,
                stdin=subprocess.PIPE,
                stdout=subprocess.PIPE,
                text=True,
            ) as resident:
                try:
                    self.assertEqual(resident.stdout.readline().strip(), "ready")
                    key = root / "host" / "DATA" / "pythia" / "instance.key"
                    original_key = key.read_bytes()
                    for environment in (stock, lavender):
                        result = self.invoke(environment)
                        self.assertEqual(result.returncode, 0, result.stderr)
                        self.assertIn("synthetic resident reached", result.stderr)
                        for args in (("--ui", "native"), ("--ui", "native", "--tray")):
                            result = self.invoke(environment, *args)
                            self.assertEqual(result.returncode, 0, result.stderr)
                    self.assertEqual(
                        (key.parent / "requests.txt").read_text().splitlines(),
                        ["quit", "show_native", "check_native_frontend", "quit", "native_session", "native_session"],
                    )
                    self.assertEqual(key.read_bytes(), original_key)
                    self.assertFalse((root / "lavender").exists())
                finally:
                    resident.stdin.close()
                    resident.wait(timeout=5)

    def test_nested_preview_cannot_route_to_the_real_profile(self):
        with TemporaryDirectory(prefix="pythia-profile-") as directory:
            root = Path(directory)
            _, lavender = self.environments(root)
            lavender["MYTOP_LAVENDER_NESTED"] = "1"
            result = self.invoke(lavender)
            self.assertNotEqual(result.returncode, 0)
            self.assertIn("nested Lavender preview", result.stderr)
            self.assertFalse((root / "host").exists())
            self.assertFalse((root / "lavender").exists())

    def test_missing_or_relative_restore_does_not_start_another_profile(self):
        with TemporaryDirectory(prefix="pythia-profile-") as directory:
            root = Path(directory)
            _, lavender = self.environments(root)
            for invalid in ("", "relative"):
                lavender["LAVENDER_RESTORE_XDG_DATA_HOME"] = invalid
                result = self.invoke(lavender)
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("original Pythia profile", result.stderr)
                self.assertFalse((root / "host").exists())
                self.assertFalse((root / "lavender").exists())

    def test_older_resident_cannot_silently_open_on_an_unconfirmed_display(self):
        with TemporaryDirectory(prefix="pythia-profile-") as directory, socket.socket(socket.AF_UNIX) as display:
            root = Path(directory)
            stock, lavender = self.environments(root)
            runtime = Path(lavender["XDG_RUNTIME_DIR"])
            runtime.mkdir()
            display.bind(str(runtime / "wayland-1"))
            display.listen(1)
            lavender["WAYLAND_DISPLAY"] = "wayland-1"
            legacy = RESIDENT.replace(', "native_session"', "")
            with subprocess.Popen(
                [sys.executable, "-c", legacy],
                cwd=ROOT,
                env=stock,
                stdin=subprocess.PIPE,
                stdout=subprocess.PIPE,
                text=True,
            ) as resident:
                try:
                    self.assertEqual(resident.stdout.readline().strip(), "ready")
                    for args in (("--ui", "native"), ("--ui", "native", "--tray")):
                        result = self.invoke(lavender, *args)
                        self.assertNotEqual(result.returncode, 0)
                        self.assertIn("cannot confirm it uses the current desktop", result.stderr)
                    self.assertFalse((root / "host" / "DATA" / "pythia" / "requests.txt").exists())
                    self.assertFalse((root / "lavender").exists())
                finally:
                    resident.stdin.close()
                    resident.wait(timeout=5)

    def test_default_and_legacy_shortcuts_use_same_native_session_in_lavender(self):
        with TemporaryDirectory(prefix="pythia-profile-") as directory, socket.socket(socket.AF_UNIX) as display:
            root = Path(directory)
            stock, lavender = self.environments(root)
            runtime = Path(lavender["XDG_RUNTIME_DIR"])
            runtime.mkdir()
            display.bind(str(runtime / "wayland-1"))
            display.listen(1)
            lavender["WAYLAND_DISPLAY"] = "wayland-1"
            with subprocess.Popen(
                [sys.executable, "-c", RESIDENT],
                cwd=ROOT,
                env=stock,
                stdin=subprocess.PIPE,
                stdout=subprocess.PIPE,
                text=True,
            ) as resident:
                try:
                    self.assertEqual(resident.stdout.readline().strip(), "ready")
                    for args in ((), ("--tray",), ("--ui", "desktop"), ("--ui=bigpicture",)):
                        result = subprocess.run(
                            [sys.executable, str(ROOT / "bin/pythia"), *args],
                            cwd=ROOT,
                            env=lavender,
                            capture_output=True,
                            text=True,
                            timeout=15,
                        )
                        self.assertEqual(result.returncode, 0, result.stderr)
                    key = root / "host" / "DATA" / "pythia" / "instance.key"
                    self.assertEqual(
                        (key.parent / "requests.txt").read_text().splitlines(),
                        ["native_session"] * 4,
                    )
                    self.assertFalse((root / "lavender").exists())
                finally:
                    resident.stdin.close()
                    resident.wait(timeout=5)
