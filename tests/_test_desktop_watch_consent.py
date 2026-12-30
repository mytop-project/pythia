"""Reviewed desktop consent uses the existing native pairing marker, not just the peer ID."""

import threading
from types import MethodType, SimpleNamespace
from unittest import TestCase, mock

from pythia.droidtop import AgentError, store
from pythia.ui.backend import Backend


class DesktopWatchConsentTest(TestCase):
    def test_native_setter_receives_reviewed_generation_for_both_actions(self):
        peer = "a" * 64
        native = mock.Mock()
        with mock.patch.object(store, "submodule", return_value=native):
            store.set_desktop_watch(peer, True, 1234567890123)
            store.set_desktop_watch(peer, False, 1234567890123)
        self.assertEqual(
            native.set_desktop_watch.call_args_list,
            [
                mock.call(peer, True, 1234567890123),
                mock.call(peer, False, 1234567890123),
            ],
        )

    def test_backend_preserves_generation_and_does_not_report_refused_consent(self):
        peer = "b" * 64
        event = mock.Mock()
        settled = threading.Event()
        results = []

        def emit(result):
            results.append(result)
            settled.set()

        backend = SimpleNamespace(
            _lock=threading.Lock(),
            _async_requests=0,
            _record=mock.Mock(),
            handheldsChanged=event,
            asyncResult=SimpleNamespace(emit=emit),
        )
        backend._answer_later = MethodType(Backend._answer_later, backend)
        with (
            mock.patch("pythia.droidtop.available", return_value=True),
            mock.patch.object(store, "set_desktop_watch") as native,
        ):
            pending = Backend.set_handheld_desktop_watch(backend, peer, True, 1234567890123)
            self.assertEqual(pending["status"], "pending")
            self.assertTrue(settled.wait(5))
            self.assertEqual(results[-1], {"status": "ok", "request": pending["request"]})
            native.assert_called_once_with(peer, True, 1234567890123)
            event.emit.assert_called_once_with()
            settled.clear()
            native.side_effect = AgentError("This pairing changed. Review its streaming access again.")
            pending = Backend.set_handheld_desktop_watch(backend, peer, False, 1234567890123)
            self.assertEqual(pending["status"], "pending")
            self.assertTrue(settled.wait(5))
            refused = results[-1]
            self.assertEqual(refused["request"], pending["request"])
            self.assertEqual(refused["status"], "error")
            self.assertIn("pairing changed", refused["message"])
            event.emit.assert_called_once_with()
