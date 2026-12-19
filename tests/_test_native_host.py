"""Native host activation reuses the frontend belonging to the backend."""

import socket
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
