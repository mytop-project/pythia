"""Native host activation reuses the frontend belonging to the backend."""

from pathlib import Path
from queue import Queue
from threading import Event, Thread
from unittest import TestCase, mock

from pythia.ui import native_host


class NativeHostTest(TestCase):
    def test_opening_native_twice_requests_activation_without_spawning_another_frontend(self):
        executable = Path("/temporary/pythia-ui")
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
                popen.assert_called_once()
            finally:
                if instance_factory.call_args is not None:
                    instance_factory.call_args.args[0]["quit"]({}, lambda _: None)
                thread.join(timeout=5)
            self.assertFalse(thread.is_alive())
            self.assertEqual(result.get(timeout=1), 0)

        server.stop.assert_called_once()
        instance.stop.assert_called_once()
