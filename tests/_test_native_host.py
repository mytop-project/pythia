"""Native host activation reuses the frontend belonging to the backend."""

import os
import socket
import subprocess
import sys
import time
from configparser import ConfigParser
from pathlib import Path
from queue import Queue
from tempfile import TemporaryDirectory
from threading import Event, Thread
from unittest import TestCase, mock, skipUnless

from pythia.ui import native_host


class NativeHostTest(TestCase):
    def test_linux_window_identity_matches_the_plasma_launcher(self):
        desktop_file = Path(__file__).resolve().parents[1] / "share/applications/net.pythia.Pythia.desktop"
        entry = ConfigParser(interpolation=None)
        self.assertEqual(entry.read(desktop_file), [str(desktop_file)])
        self.assertEqual(entry["Desktop Action GamingMode"]["Exec"], "pythia --ui native")
        desktop_id = desktop_file.stem
        self.assertEqual(entry["Desktop Entry"]["StartupWMClass"], desktop_id)

        with (
            mock.patch.object(native_host.sys, "platform", "linux"),
            mock.patch.object(native_host, "desktop_process_environment", side_effect=lambda: {"SDL_APP_ID": "parent"}),
        ):
            frontend = native_host._frontend_environment(Path("/temporary/pythia-ui"))
            picker = native_host._frontend_environment()
        self.assertEqual(frontend["SDL_APP_ID"], desktop_id)
        self.assertEqual(picker["SDL_APP_ID"], "parent")
        # The bundled window must not load the system GTK3 libdecor plugin (it crashes on Wayland), unless asked to.
        self.assertEqual(frontend["SDL_VIDEO_WAYLAND_ALLOW_LIBDECOR"], "0")
        self.assertNotIn("SDL_VIDEO_WAYLAND_ALLOW_LIBDECOR", picker)

    def test_packaged_gaming_assets_override_the_checkout(self):
        with TemporaryDirectory() as directory:
            executable = Path(directory) / "pythia-ui"
            landscape = executable.parent / "themes" / "decaffe-es-de" / "theme.xml"
            portrait = executable.parent / "themes" / "slate-es-de" / "theme.xml"
            for theme in (landscape, portrait):
                theme.parent.mkdir(parents=True)
                theme.write_text("<theme/>", encoding="utf-8")
            cue = executable.parent / "ui-sounds" / "move.wav"
            cue.parent.mkdir()
            cue.touch()
            with mock.patch.object(native_host, "desktop_process_environment", return_value={}):
                environment = native_host._frontend_environment(executable)
            self.assertEqual(environment["PYTHIA_BUNDLED_GAMING_THEME"], str(landscape.resolve()))
            self.assertEqual(environment["PYTHIA_BUNDLED_PORTRAIT_THEME"], str(portrait.resolve()))
            self.assertEqual(environment["PYTHIA_BUNDLED_UI_SOUNDS"], str(cue.parent.resolve()))

    @skipUnless(hasattr(socket, "AF_UNIX"), "the desktop sockets are Unix sockets")
    def test_a_container_finds_the_hosts_wayland_socket_and_x_authority(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            own = root / "run" / "user" / "1000"
            own.mkdir(parents=True)
            host = root / "run" / "host" / "run" / "user" / "1000"
            host.mkdir(parents=True)
            socket_path = host / "wayland-1"
            listener = socket.socket(socket.AF_UNIX)
            self.addCleanup(listener.close)
            listener.bind(str(socket_path))
            (host / "wayland-1.lock").touch()
            authority = host / "xauth_AbC123"
            authority.touch()
            environment = {"DISPLAY": ":0"}
            with mock.patch.object(native_host, "_runtime_directories", return_value=[own, host]):
                found = native_host.find_host_display(environment, uid=1000)
            self.assertEqual(environment["WAYLAND_DISPLAY"], str(socket_path))
            self.assertEqual(environment["XAUTHORITY"], str(authority))
            self.assertEqual(found, [f"WAYLAND_DISPLAY={socket_path}", f"XAUTHORITY={authority}"])

    @skipUnless(hasattr(socket, "AF_UNIX"), "the desktop sockets are Unix sockets")
    def test_a_working_display_setting_is_left_alone(self):
        with TemporaryDirectory() as directory:
            runtime = Path(directory)
            listener = socket.socket(socket.AF_UNIX)
            self.addCleanup(listener.close)
            listener.bind(str(runtime / "wayland-0"))
            authority = runtime / "mine"
            authority.touch()
            environment = {
                "XDG_RUNTIME_DIR": str(runtime),
                "WAYLAND_DISPLAY": "wayland-0",
                "DISPLAY": ":0",
                "XAUTHORITY": str(authority),
            }
            before = dict(environment)
            self.assertEqual(native_host.find_host_display(environment, uid=1000, host_root=runtime / "none"), [])
            self.assertEqual(environment, before)

    def test_no_display_is_one_plain_message_not_a_crash(self):
        self.assertIsNone(native_host.display_problem({"DISPLAY": ":0"}))
        self.assertIsNone(native_host.display_problem({"WAYLAND_DISPLAY": "wayland-0"}))
        message = native_host.display_problem({})
        self.assertIn("WAYLAND_DISPLAY", message)
        self.assertIn("DISPLAY", message)

    def test_opening_native_twice_requests_activation_without_spawning_another_frontend(self):
        directory = TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        executable = Path(directory.name) / "pythia-ui"
        executable.touch()
        different = executable.with_name("other-pythia-ui")
        different.touch()
        backend = native_host.Backend.__new__(native_host.Backend)
        activation = Event()
        backend.frontendActivationRequested.connect(activation.set)
        launched = Event()
        result = Queue()
        frontend = mock.Mock(stderr=None)
        frontend.poll.return_value = None
        server = mock.Mock()
        instance = mock.Mock()

        def spawn(*args, **kwargs):
            launched.set()
            return frontend

        with (
            mock.patch.object(native_host, "Backend", return_value=backend),
            mock.patch.object(native_host.host, "start", return_value=server),
            mock.patch.object(native_host.instance, "Instance", return_value=instance) as instance_factory,
            mock.patch.object(native_host.subprocess, "Popen", side_effect=spawn) as popen,
            # A test runner may have no desktop; this test is about activation, not the display.
            mock.patch.object(native_host, "display_problem", return_value=None),
        ):
            thread = Thread(target=lambda: result.put(native_host.run(executable)), daemon=True)
            thread.start()
            try:
                self.assertTrue(launched.wait(5))
                handlers = instance_factory.call_args.args[0]
                errors = []
                self.assertEqual(handlers["show_native"]({}, errors.append), 0)
                self.assertTrue(activation.is_set())
                self.assertEqual(errors, [])
                activation.clear()
                self.assertEqual(handlers["show_native_preview"]({"path": str(different)}, errors.append), 1)
                self.assertIn("different frontend", errors[0])
                self.assertFalse(activation.is_set())
                errors.clear()
                self.assertEqual(handlers["show_native_preview"]({"path": str(executable)}, errors.append), 0)
                self.assertTrue(activation.is_set())
                self.assertEqual(errors, [])
                popen.assert_called_once()
            finally:
                if instance_factory.call_args is not None:
                    instance_factory.call_args.args[0]["quit"]({}, lambda _: None)
                thread.join(timeout=5)
            self.assertFalse(thread.is_alive())
            self.assertEqual(result.get(timeout=1), 0)

        server.stop.assert_called_once()
        instance.stop.assert_called_once()

    @skipUnless(os.name == "posix", "the executable fixture uses a POSIX shebang")
    def test_closing_window_keeps_authenticated_backend_until_explicit_quit(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            executable = root / "pythia-ui"
            executable.write_text(
                "#!/usr/bin/env python3\n"
                "from pathlib import Path\n"
                "import time\n"
                "starts = Path(__file__).with_name('starts')\n"
                "number = len(starts.read_text().splitlines()) + 1 if starts.exists() else 1\n"
                "with starts.open('a') as stream:\n"
                "    stream.write('window\\n')\n"
                "while True:\n"
                "    if number == 1 and Path(__file__).with_name('close').exists():\n"
                "        break\n"
                "    if number == 2 and Path(__file__).with_name('fail').exists():\n"
                "        raise SystemExit(7)\n"
                "    time.sleep(0.02)\n",
                encoding="utf-8",
            )
            executable.chmod(0o700)
            backend = mock.Mock()
            server = mock.Mock()
            result = Queue()
            launched = Event()
            children = []
            real_spawn = subprocess.Popen

            def spawn(*args, **kwargs):
                child = real_spawn(*args, **kwargs)
                children.append(child)
                launched.set()
                return child

            with (
                mock.patch.object(native_host, "Backend", return_value=backend) as backend_factory,
                mock.patch.object(native_host.host, "start", return_value=server) as host_factory,
                mock.patch.object(native_host.instance, "address", return_value=str(root / "instance.sock")),
                mock.patch.object(native_host.instance, "key_path", return_value=root / "instance.key"),
                mock.patch.object(native_host.subprocess, "Popen", side_effect=spawn),
                mock.patch.object(native_host, "_frontend_environment", return_value={"PATH": os.environ["PATH"]}),
                mock.patch.object(native_host, "display_problem", return_value=None),
                mock.patch.object(native_host, "report_startup_error") as report,
            ):
                thread = Thread(target=lambda: result.put(native_host.run(executable)), daemon=True)
                thread.start()
                try:
                    self.assertTrue(launched.wait(5))
                    original_key = (root / "instance.key").read_bytes()
                    # Real sign-in check, arriving after the foreground
                    # Gaming Mode window is already open.
                    self.assertEqual(native_host.request_existing_window(native_only=True, background=True), 0)
                    (root / "close").touch()
                    self.assertEqual(children[0].wait(5), 0)
                    # The monitor polls at 0.2 seconds. A normal window exit
                    # must not finish the already authenticated backend.
                    thread.join(timeout=1)
                    self.assertTrue(thread.is_alive())
                    self.assertEqual(native_host.instance.request("check_native_frontend"), 0)
                    server.stop.assert_not_called()
                    launched.clear()
                    self.assertEqual(native_host.instance.request("show_native"), 0)
                    self.assertTrue(launched.wait(5))
                    self.assertEqual(len(children), 2)
                    self.assertNotEqual(children[0].pid, children[1].pid)
                    self.assertIsNone(children[1].poll())
                    self.assertEqual((root / "instance.key").read_bytes(), original_key)
                    backend_factory.assert_called_once()
                    host_factory.assert_called_once()
                    (root / "fail").touch()
                    self.assertEqual(children[1].wait(5), 7)
                    thread.join(timeout=1)
                    self.assertTrue(thread.is_alive())
                    report.assert_called_once()
                    self.assertIn("status 7", report.call_args.args[0])
                    server.stop.assert_not_called()
                    launched.clear()
                    self.assertEqual(native_host.instance.request("show_native"), 0)
                    self.assertTrue(launched.wait(5))
                    self.assertEqual(len(children), 3)
                    self.assertEqual((root / "instance.key").read_bytes(), original_key)
                    backend_factory.assert_called_once()
                    host_factory.assert_called_once()
                finally:
                    native_host.instance.request("quit")
                    thread.join(timeout=5)
                    for child in children:
                        if child.poll() is None:
                            child.kill()
                            child.wait(5)
                self.assertFalse(thread.is_alive())
                self.assertEqual(result.get(timeout=1), 0)
                self.assertIsNotNone(children[2].poll())
                server.stop.assert_called_once()

    @skipUnless(os.name == "posix", "the executable fixture uses a POSIX shebang")
    def test_foreground_child_failure_still_exits_with_original_error(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            executable = root / "pythia-ui"
            executable.write_text("#!/bin/sh\nexit 7\n", encoding="utf-8")
            executable.chmod(0o700)
            server = mock.Mock()
            with (
                mock.patch.object(native_host, "Backend", return_value=mock.Mock()),
                mock.patch.object(native_host.host, "start", return_value=server),
                mock.patch.object(native_host.instance, "address", return_value=str(root / "instance.sock")),
                mock.patch.object(native_host.instance, "key_path", return_value=root / "instance.key"),
                mock.patch.object(native_host, "_frontend_environment", return_value={}),
                mock.patch.object(native_host, "display_problem", return_value=None),
                mock.patch.object(native_host, "report_startup_error") as report,
            ):
                self.assertEqual(native_host.run(executable), 7)
                report.assert_called_once()
                self.assertIn("status 7", report.call_args.args[0])
                server.stop.assert_called_once()

    @skipUnless(sys.platform.startswith("linux"), "Lavender uses a Wayland session socket")
    def test_lavender_native_command_does_not_activate_another_compositor(self):
        with TemporaryDirectory() as directory:
            root = Path(directory)
            runtime = root / "runtime"
            runtime.mkdir()
            home = root / "host"
            profile = home / "DATA" / "pythia"
            source = Path(__file__).resolve().parents[1]
            executable = root / "pythia-ui"
            executable.write_text("#!/bin/sh\nexec sleep 60\n", encoding="utf-8")
            executable.chmod(0o700)
            backend, server = mock.Mock(), mock.Mock()
            result = Queue()
            with socket.socket(socket.AF_UNIX) as one, socket.socket(socket.AF_UNIX) as two:
                one.bind(str(runtime / "wayland-1"))
                one.listen(1)
                two.bind(str(runtime / "wayland-2"))
                two.listen(1)
                environment = {
                    "HOME": str(root),
                    "LAVENDER_SESSION": "1",
                    "MYTOP_LAVENDER_NESTED": "0",
                    "XDG_RUNTIME_DIR": str(runtime),
                    "WAYLAND_DISPLAY": "wayland-1",
                    "PYTHONDONTWRITEBYTECODE": "1",
                }
                for kind in ("CONFIG", "DATA", "STATE", "CACHE"):
                    environment[f"LAVENDER_RESTORE_XDG_{kind}_HOME"] = str(home / kind)
                    environment[f"XDG_{kind}_HOME"] = str(root / "lavender" / kind)

                def invoke(display, *args):
                    child_env = dict(os.environ, **environment)
                    child_env["WAYLAND_DISPLAY"] = display
                    for name in ("PYTHIA_DATA_DIR", "PYTHIA_NATIVE_UI", "PYTHIA_DATADIR_OVERRIDE", "PYTHONPATH"):
                        child_env.pop(name, None)
                    return subprocess.run(
                        [sys.executable, str(source / "bin/pythia"), "--ui", "native", *args],
                        cwd=source,
                        env=child_env,
                        capture_output=True,
                        text=True,
                        timeout=15,
                        check=False,
                    )

                with (
                    mock.patch.dict(os.environ, environment),
                    mock.patch.object(native_host, "Backend", return_value=backend) as backend_factory,
                    mock.patch.object(native_host.host, "start", return_value=server),
                    mock.patch.object(native_host.instance, "address", return_value=str(profile / "instance.sock")),
                    mock.patch.object(native_host.instance, "key_path", return_value=profile / "instance.key"),
                ):
                    thread = Thread(
                        target=lambda: result.put(native_host.run(executable, background=True)), daemon=True
                    )
                    thread.start()
                    try:
                        deadline = time.monotonic() + 5
                        while native_host.instance.request("ping") is None and time.monotonic() < deadline:
                            time.sleep(0.02)
                        self.assertEqual(native_host.instance.request("ping"), 0)
                        # Same named socket, absolute and relative spellings.
                        opened = invoke(str(runtime / "wayland-1"))
                        self.assertEqual(opened.returncode, 0, opened.stderr)
                        opened = invoke("wayland-1")
                        self.assertEqual(opened.returncode, 0, opened.stderr)
                        self.assertEqual(backend.frontendActivationRequested.emit.call_count, 1)
                        for display in ("wayland-2", "missing"):
                            for flags in ((), ("--tray",)):
                                rejected = invoke(display, *flags)
                                self.assertNotEqual(rejected.returncode, 0, rejected.stderr)
                        self.assertEqual(backend.frontendActivationRequested.emit.call_count, 1)
                        # A restarted compositor can reuse its display name,
                        # but not the identity of the old still-open socket.
                        (runtime / "wayland-1").unlink()
                        with socket.socket(socket.AF_UNIX) as replacement:
                            replacement.bind(str(runtime / "wayland-1"))
                            replacement.listen(1)
                            rejected = invoke("wayland-1")
                            self.assertNotEqual(rejected.returncode, 0, rejected.stderr)
                            picker = backend_factory.call_args.kwargs["choose_path"]
                            with mock.patch.object(native_host, "_run_picker") as run_picker:
                                with self.assertRaisesRegex(RuntimeError, "current desktop"):
                                    picker("Browse", True)
                                run_picker.assert_not_called()
                        self.assertEqual(backend.frontendActivationRequested.emit.call_count, 1)
                        self.assertFalse((root / "lavender").exists())
                        server.stop.assert_not_called()
                    finally:
                        native_host.instance.request("quit")
                        thread.join(timeout=5)
                    self.assertFalse(thread.is_alive())
                    self.assertEqual(result.get(timeout=1), 0)

    @skipUnless(sys.platform.startswith("linux"), "Lavender uses a Wayland session socket")
    def test_missing_lavender_socket_never_searches_a_second_display(self):
        with TemporaryDirectory() as directory, socket.socket(socket.AF_UNIX) as other:
            root = Path(directory)
            other.bind(str(root / "wayland-2"))
            other.listen(1)
            executable = root / "pythia-ui"
            executable.touch()
            environment = {
                "LAVENDER_SESSION": "1",
                "XDG_RUNTIME_DIR": str(root),
                "WAYLAND_DISPLAY": "missing",
                "DISPLAY": ":0",
            }
            with (
                mock.patch.dict(os.environ, environment),
                mock.patch.object(native_host, "find_host_display") as search,
                mock.patch.object(native_host, "Backend") as backend,
                mock.patch.object(native_host, "report_startup_error") as report,
            ):
                self.assertEqual(native_host.run(executable, background=True), 1)
                search.assert_not_called()
                backend.assert_not_called()
                self.assertIn("Wayland display is not available", report.call_args.args[0])

    @skipUnless(sys.platform.startswith("linux"), "Lavender uses a Wayland session socket")
    def test_lavender_picker_uses_only_the_resident_public_wayland_socket(self):
        with TemporaryDirectory() as directory, socket.socket(socket.AF_UNIX) as display:
            root = Path(directory)
            display.bind(str(root / "wayland-1"))
            display.listen(1)
            # A real disposable picker process; no UI or external program.
            picker = root / "zenity"
            picker.write_text(
                "#!/bin/sh\n"
                'if [ -n "${DISPLAY:-}${WAYLAND_SOCKET:-}" ]; then exit 7; fi\n'
                'printf "%s/%s\\n" "$XDG_RUNTIME_DIR" "$WAYLAND_DISPLAY"\n',
                encoding="utf-8",
            )
            picker.chmod(0o700)
            environment = {
                "LAVENDER_SESSION": "1",
                "XDG_RUNTIME_DIR": str(root),
                "WAYLAND_DISPLAY": "wayland-1",
                "DISPLAY": ":42",
                "WAYLAND_SOCKET": "3",
                "PATH": str(root),
            }
            identity = native_host.wayland_socket_identity(environment)
            self.assertIsNotNone(identity)
            with (
                mock.patch.object(native_host, "desktop_process_environment", return_value=dict(environment)),
                mock.patch.object(native_host, "find_host_display") as search,
            ):
                self.assertEqual(
                    native_host._choose_path("Browse", True, session_socket=identity), str(root / "wayland-1")
                )
                search.assert_not_called()
                (root / "wayland-1").unlink()
                with socket.socket(socket.AF_UNIX) as replacement:
                    replacement.bind(str(root / "wayland-1"))
                    replacement.listen(1)
                    with mock.patch.object(native_host, "_run_picker") as run:
                        with self.assertRaisesRegex(RuntimeError, "current desktop"):
                            native_host._choose_path("Browse", True, session_socket=identity)
                        run.assert_not_called()
