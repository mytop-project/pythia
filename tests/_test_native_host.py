"""Native host activation reuses the frontend belonging to the backend."""

from configparser import ConfigParser
from pathlib import Path
from queue import Queue
from tempfile import TemporaryDirectory
from threading import Event, Thread
from unittest import TestCase, mock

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
