"""A Wine session holds its prefix until the server that writes it has exited.

Real Linux processes and kernel locks with an isolated synthetic prefix: a small
stand-in for ``wine`` starts a daemonized server the way Wine does (fork, the
first child exits, the server in a new session), takes Wine's server lock in the
layout Debian's and Ubuntu's Wine use (``$TMPDIR/wine-XXXXXX``, named by the
prefix's ``wineserver`` file), keeps the prefix directory open, notices its
clients' deaths through the kernel and writes the registry when it exits.
TMPDIR, the prefix and every file are in a temporary folder, never a real
prefix or save. When PYTHIA_TEST_WINE names a Wine loader, the same checks run
against the real Wine as well.
"""

import os
import shutil
import signal
import subprocess
import sys
import tempfile
import textwrap
import threading
import time
import unittest
from pathlib import Path
from unittest import mock

from pythia import folder_launch, running
from pythia.runner_owner import RunnerOwner, wine_prefix_servers

FAKE_WINE = textwrap.dedent(
    """\
    import ctypes, fcntl, glob, os, random, signal, string, sys, time

    prefix = os.environ["WINEPREFIX"]
    tmp = os.environ["TMPDIR"]
    flag = lambda name, default="1": os.environ.get("FAKE_" + name, default)
    name = "server-%x-%x" % (os.stat(prefix).st_dev, os.stat(prefix).st_ino)


    def server_dir():
        pointer = os.path.join(prefix, "wineserver")
        if not os.path.exists(pointer):
            base = "wine-" + "".join(random.choice(string.ascii_letters) for _ in range(6))
            os.mkdir(os.path.join(tmp, base), 0o700)
            with open(pointer, "w") as f:
                f.write(base)
        with open(pointer) as f:
            path = os.path.join(tmp, f.read().strip(), name)
        os.makedirs(path, 0o700, exist_ok=True)
        return path


    def clients_alive():
        alive = False
        for path in glob.glob(os.path.join(prefix, "client-*")):
            fd = os.open(path, os.O_RDONLY)
            try:
                fcntl.flock(fd, fcntl.LOCK_SH | fcntl.LOCK_NB)
                os.unlink(path)  # Its holder is gone: the kernel let go of its lock.
            except BlockingIOError:
                alive = True
            finally:
                os.close(fd)
        return alive


    def serve(ready):
        os.setsid()
        if flag("COMM") == "1":
            ctypes.CDLL(None).prctl(15, b"wineserver", 0, 0, 0)
        config_dir = os.open(prefix, os.O_RDONLY)  # As wineserver keeps its configuration directory.
        if flag("LOCK") == "1":
            lock = os.open(os.path.join(server_dir(), "lock"), os.O_CREAT | os.O_WRONLY, 0o600)
            try:
                fcntl.lockf(lock, fcntl.LOCK_EX | fcntl.LOCK_NB, 1, 0)
            except OSError:
                os.write(ready, b"2")
                os._exit(2)
        with open(os.path.join(prefix, "server.pid"), "w") as f:
            f.write(str(os.getpid()))
        os.write(ready, b"1")
        os.close(ready)
        time.sleep(0.2)
        while clients_alive():
            time.sleep(0.05)
        time.sleep(float(flag("PERSIST", "0.6")))
        if flag("SERVER_CRASH", "0") == "1":
            os.kill(os.getpid(), signal.SIGKILL)
        with open(os.path.join(prefix, "user.reg"), "w") as f:
            f.write("final")
        os._exit(0)


    def start_server(client=None):
        ready_r, ready_w = os.pipe()
        child = os.fork()
        if child == 0:
            os.close(ready_r)
            if client is not None:
                os.close(client)  # A forked copy of the client's lock would keep the client alive to the server.
            if os.fork():
                os._exit(0)
            serve(ready_w)
        os.close(ready_w)
        os.waitpid(child, 0)
        return os.read(ready_r, 1)


    if sys.argv[1:] == ["--serve"]:
        sys.exit(0 if start_server() == b"1" else 2)
    client = os.open(os.path.join(prefix, "client-%d" % os.getpid()), os.O_CREAT | os.O_RDWR, 0o600)
    fcntl.flock(client, fcntl.LOCK_EX)
    if flag("SERVER") == "1":
        start_server(client)  # b"2": another server already holds the prefix, and this one connects to it.
    with open(os.path.join(prefix, "started"), "w") as f:
        f.write(str(os.getpid()))
    wait = os.environ.get("FAKE_WAIT_FILE")
    while wait and not os.path.exists(wait):
        time.sleep(0.02)
    if flag("EXIT", "3") == "segv":
        os.kill(os.getpid(), signal.SIGSEGV)
    sys.exit(int(flag("EXIT", "3")))
    """
)


def _wait_for(predicate, seconds=5.0):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        if predicate():
            return True
        time.sleep(0.02)
    return predicate()


@unittest.skipUnless(sys.platform == "linux", "Linux subreaper and wineserver")
class WineSessionTest(unittest.TestCase):
    def setUp(self):
        root = tempfile.TemporaryDirectory()
        self.addCleanup(root.cleanup)
        self.root = Path(root.name)
        self.tmp = self.root / "tmp"
        self.tmp.mkdir()
        self.game = self.root / "game"
        self.game.mkdir()
        (self.game / "Game.exe").write_bytes(b"MZ")
        self.prefixes = self.root / "prefixes"
        self.prefix = self.prefixes / "exact"
        self.wine = self.root / "wine"
        self.wine.write_text(f"#!{sys.executable}\n" + FAKE_WINE)
        self.wine.chmod(0o755)
        self.env = {"TMPDIR": str(self.tmp)}
        self.foreign: list[subprocess.Popen] = []
        self.addCleanup(self._stop_foreign)
        for patch in (
            mock.patch.object(folder_launch, "wine", return_value=str(self.wine)),
            mock.patch.object(folder_launch, "prefix_for", side_effect=lambda game_id: self.prefixes / game_id),
        ):
            patch.start()
            self.addCleanup(patch.stop)
        self.tracker = running.Tracker()
        self.stopped = threading.Event()
        self.events = []

        def record(kind, info):
            self.events.append((kind, info))
            if kind == "stopped":
                self.stopped.set()

        self.tracker.subscribe(record)

    def _stop_foreign(self):
        for pid in wine_prefix_servers(str(self.prefix), self.env):
            if pid > 0:
                try:
                    os.kill(pid, signal.SIGKILL)
                except ProcessLookupError:
                    pass
        _wait_for(lambda: not wine_prefix_servers(str(self.prefix), self.env))

    def play(self, **fake):
        env = dict(self.env, **{f"FAKE_{k.upper()}": str(v) for k, v in fake.items()})
        with mock.patch.dict(os.environ, env):
            proc = folder_launch.start(str(self.game), {"via": "wine", "exe": "Game.exe"}, "exact")
        self.tracker.track("exact", proc, "folder")
        return proc

    def foreign_server(self, **fake):
        """A server for the same prefix that is no descendant of the session."""
        self.prefix.mkdir(parents=True, exist_ok=True)
        env = dict(os.environ, WINEPREFIX=str(self.prefix), **self.env, FAKE_PERSIST="60")
        env.update({f"FAKE_{k.upper()}": str(v) for k, v in fake.items()})
        subprocess.run([str(self.wine), "--serve"], env=env, check=True, timeout=10)  # noqa: S603
        pid = int((self.prefix / "server.pid").read_text())
        return pid

    def test_session_ends_after_its_server_has_written(self):
        self.play(persist="0.6")
        self.assertTrue(_wait_for(lambda: (self.prefix / "started").exists()))
        self.assertTrue(_wait_for(lambda: (self.prefix / "server.pid").exists()))
        server = int((self.prefix / "server.pid").read_text())
        self.assertIn(server, wine_prefix_servers(str(self.prefix), self.env))
        # The game has exited; its server is still serving and has not written yet.
        self.assertFalse(self.stopped.wait(0.4))
        self.assertTrue(self.tracker.is_running("exact"))
        self.assertTrue(self.stopped.wait(6))
        self.assertEqual((self.prefix / "user.reg").read_text(), "final")
        self.assertEqual(wine_prefix_servers(str(self.prefix), self.env), set())
        self.assertEqual(self.events[-1][1]["exit_code"], 3)

    def test_crashed_game_still_waits_for_the_server(self):
        self.play(exit="segv", persist="0.5")
        self.assertTrue(self.stopped.wait(6))
        self.assertEqual((self.prefix / "user.reg").read_text(), "final")
        self.assertEqual(self.events[-1][1]["exit_code"], -signal.SIGSEGV)

    def test_crashed_server_releases_the_session(self):
        self.play(server_crash="1", persist="0.2")
        self.assertTrue(self.stopped.wait(6))
        self.assertFalse((self.prefix / "user.reg").exists())
        self.assertEqual(wine_prefix_servers(str(self.prefix), self.env), set())

    def test_a_server_already_serving_the_prefix_refuses_the_start(self):
        pid = self.foreign_server()
        with self.assertRaisesRegex(RuntimeError, f"still in use by another Wine program \\(process {pid}\\)"):
            self.play()
        self.assertFalse((self.prefix / "started").exists())
        with self.tracker.reserve_folder_start("exact") as admitted:
            self.assertTrue(admitted)
        os.kill(pid, signal.SIGKILL)
        self.assertTrue(_wait_for(lambda: not wine_prefix_servers(str(self.prefix), self.env)))
        self.play(persist="0.1")
        self.assertTrue(self.stopped.wait(6))
        self.assertEqual(self.events[-1][1]["exit_code"], 3)

    def test_server_found_by_its_open_prefix_without_a_known_lock(self):
        # Another layout: no lock where Pythia looks, but a live wineserver holds the prefix open.
        pid = self.foreign_server(lock="0")
        self.assertEqual(wine_prefix_servers(str(self.prefix), self.env), {pid})
        with self.assertRaises(RuntimeError):
            self.play()
        self.assertFalse((self.prefix / "started").exists())

    def test_server_found_by_its_lock_alone(self):
        # A server Pythia cannot see by name (comm) is still found by the kernel's lock.
        pid = self.foreign_server(comm="0")
        self.assertEqual(wine_prefix_servers(str(self.prefix), self.env), {pid})

    def test_server_that_starts_serving_during_the_session_keeps_it_open(self):
        go = self.root / "go"
        self.play(server="0", wait_file=go)
        self.assertTrue(_wait_for(lambda: (self.prefix / "started").exists()))
        pid = self.foreign_server()
        go.touch()
        # Every process of the session ends; the outside server still serves the prefix.
        self.assertFalse(self.stopped.wait(1.0))
        self.assertTrue(self.tracker.is_running("exact"))
        os.kill(pid, signal.SIGKILL)
        self.assertTrue(self.stopped.wait(6))
        self.assertEqual(self.events[-1][1]["exit_code"], 3)

    def test_stale_server_files_are_not_a_server(self):
        # Left by a server that was killed: a pointer, its directory, a socket name and a lock file that names a
        # live process (this one). Only a lock the kernel holds counts, so the game starts.
        self.prefix.mkdir(parents=True)
        (self.prefix / "wineserver").write_text("wine-Stale1")
        identity = os.stat(self.prefix)
        stale = self.tmp / "wine-Stale1" / f"server-{identity.st_dev:x}-{identity.st_ino:x}"
        stale.mkdir(parents=True)
        (stale / "lock").write_text(str(os.getpid()))
        (stale / "socket").write_text("")
        (self.prefix / "server.pid").write_text(str(os.getpid()))
        self.assertEqual(wine_prefix_servers(str(self.prefix), self.env), set())
        self.play(persist="0.1")
        self.assertTrue(self.stopped.wait(6))
        self.assertEqual((self.prefix / "user.reg").read_text(), "final")

    def test_a_pointer_outside_wine_naming_is_ignored(self):
        self.prefix.mkdir(parents=True)
        (self.prefix / "wineserver").write_text("../../etc")
        self.assertEqual(wine_prefix_servers(str(self.prefix), self.env), set())

    def test_native_folder_game_ignores_an_inherited_wineprefix(self):
        script = self.game / "Game.sh"
        script.write_text("#!/bin/sh\nexit 4\n")
        self.foreign_server()
        with mock.patch.dict(os.environ, dict(self.env, WINEPREFIX=str(self.prefix))):
            proc = folder_launch.start(str(self.game), {"via": "native", "exe": "Game.sh"}, "exact")
        self.assertIsNone(proc.wine_prefix)
        self.tracker.track("exact", proc, "folder")
        self.assertTrue(self.stopped.wait(6))
        self.assertEqual(self.events[-1][1]["exit_code"], 4)


def _real_wine() -> tuple[str, str] | None:
    loader = os.environ.get("PYTHIA_TEST_WINE", "")
    if not loader or not os.access(loader, os.X_OK):
        return None
    folder = Path(loader).parent
    for name in ("wineserver", "wineserver64"):
        if (folder / name).is_file():
            return loader, str(folder / name)
    found = shutil.which("wineserver")
    return (loader, found) if found else None


@unittest.skipUnless(sys.platform == "linux" and _real_wine(), "PYTHIA_TEST_WINE names no Wine with its wineserver")
class RealWineSessionTest(unittest.TestCase):
    def setUp(self):
        root = tempfile.TemporaryDirectory()
        self.addCleanup(root.cleanup)
        self.root = Path(root.name)
        self.prefix = self.root / "prefix"
        self.prefix.mkdir()
        self.loader, self.server = _real_wine()
        self.env = dict(
            os.environ,
            WINEPREFIX=str(self.prefix),
            WINEDEBUG="-all",
            WINEDLLOVERRIDES="mscoree,mshtml=",
            DISPLAY="",
        )
        self.addCleanup(self._kill)

    def _kill(self):
        subprocess.run([self.server, "-k"], env=self.env, check=False, timeout=30)  # noqa: S603
        _wait_for(lambda: not wine_prefix_servers(str(self.prefix), self.env), 10)

    def test_real_server_is_found_and_refuses_the_session(self):
        subprocess.run([self.server, "-p60"], env=self.env, check=True, timeout=30)  # noqa: S603
        self.assertTrue(_wait_for(lambda: wine_prefix_servers(str(self.prefix), self.env)))
        marker = self.root / "ran"
        with self.assertRaisesRegex(RuntimeError, "still in use by another Wine program"):
            RunnerOwner(
                "exact", "folder", ["/bin/sh", "-c", f"touch {marker}"], wine_prefix=str(self.prefix), env=self.env
            )
        self.assertFalse(marker.exists())
        subprocess.run([self.server, "-k"], env=self.env, check=True, timeout=30)  # noqa: S603
        self.assertTrue(_wait_for(lambda: not wine_prefix_servers(str(self.prefix), self.env), 10))

    def test_real_session_ends_after_its_server(self):
        tracker = running.Tracker()
        stopped = threading.Event()
        seen = {}

        def record(kind, info):
            if kind == "stopped":
                seen.update(info, servers=wine_prefix_servers(str(self.prefix), self.env))
                stopped.set()

        tracker.subscribe(record)
        proc = RunnerOwner(
            "exact",
            "folder",
            [self.loader, "cmd", "/c", "exit 5"],
            wine_prefix=str(self.prefix),
            env=self.env,
            stdin=subprocess.DEVNULL,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            start_new_session=True,
        )
        tracker.track("exact", proc, "folder")
        self.assertTrue(_wait_for(lambda: wine_prefix_servers(str(self.prefix), self.env), 120))
        self.assertTrue(stopped.wait(240))
        self.assertEqual(seen["exit_code"], 5)
        self.assertEqual(seen["servers"], set())
        self.assertTrue((self.prefix / "user.reg").exists())


class HandheldRunnerPrefixTest(unittest.TestCase):
    def test_wine_runner_game_names_its_prefix_and_others_none(self):
        from pythia.droidtop import launch  # noqa: PLC0415

        with tempfile.TemporaryDirectory() as prefix:
            wine_game = mock.Mock(runner_name="wine")
            wine_game.runner.prefix_path = prefix
            self.assertEqual(launch._wine_prefix(wine_game), prefix)
            wine_game.runner.prefix_path = os.path.join(prefix, "missing")
            self.assertIsNone(launch._wine_prefix(wine_game))
        native = mock.Mock(runner_name="linux")
        self.assertIsNone(launch._wine_prefix(native))
        broken = mock.Mock(runner_name="wine")
        type(broken.runner).prefix_path = mock.PropertyMock(side_effect=KeyError("exe"))
        self.assertIsNone(launch._wine_prefix(broken))


@unittest.skipUnless(sys.platform == "linux", "Linux subreaper")
class StandaloneSupervisorTest(unittest.TestCase):
    def test_standalone_build_runs_the_supervisor_as_its_own_request(self):
        # A standalone build's program runs `--pythia-module pythia.runner_owner` (pythia.launch.main hands it to
        # selfcmd.run_requested first). This stand-in program does just that, from this checkout.
        with tempfile.TemporaryDirectory() as folder:
            program = Path(folder) / "pythia"
            checkout = Path(__file__).resolve().parents[1]
            program.write_text(
                f"#!{sys.executable}\nimport sys\nsys.path.insert(0, {str(checkout)!r})\n"
                "from pythia.util import selfcmd\nsys.exit(0 if selfcmd.run_requested(sys.argv) else 99)\n"
            )
            program.chmod(0o755)
            marker = Path(folder) / "late"
            with (
                mock.patch.object(sys, "frozen", True, create=True),
                mock.patch.object(sys, "executable", str(program)),
            ):
                proc = RunnerOwner("exact", "folder", ["/bin/sh", "-c", f"(sleep .4; touch {marker}) & exit 6"])
            self.assertEqual(proc.args[1:3], ["--pythia-module", "pythia.runner_owner"])
            self.assertTrue(_wait_for(lambda: not proc.running_or_unknown(), 10))
            self.assertTrue(marker.exists())
            self.assertEqual(proc.leader_code, 6)
