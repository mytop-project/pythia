"""Typed status pipe bounds; no text/URL logging and no stale data after refusal."""

import os
from unittest import TestCase

from pythia.util.aniki_transfer import NativeStatus, NativeStatusPipe


class NativeStatusPipeTest(TestCase):
    def setUp(self):
        self.reader, self.writer = os.pipe()
        self.addCleanup(os.close, self.reader)
        self.addCleanup(self.close_writer)
        self.pipe = NativeStatusPipe(self.reader)

    def close_writer(self):
        if self.writer is not None:
            os.close(self.writer)
            self.writer = None

    def write(self, data):
        os.write(self.writer, data)

    def test_fragmented_numeric_frames_and_unknown_reset(self):
        self.write(b"P 2 1")
        self.assertIsNone(self.pipe.read())
        self.write(b"0 4\nP 3 10 5\n")
        self.assertEqual(self.pipe.read(), NativeStatus(3, 10, 5))
        self.write(b"P 0 0 0\n")
        self.assertIsNone(self.pipe.read())
        self.write(b"P 11 10 1\nP 1 9223372036854775808 4\n")
        self.assertIsNone(self.pipe.read())
        self.write(b"P 4 10 6\n")
        self.assertEqual(self.pipe.read(), NativeStatus(4, 10, 6))
        self.write(b"P 5 10 0\n")
        self.assertEqual(self.pipe.read().speed, 0)
        self.write(b"P 5 10 9223372036854775808\n")
        self.assertIsNone(self.pipe.read())
        self.write(b"P 6 10 9223372036854775807\n")
        self.assertEqual(self.pipe.read().speed, 2**63 - 1)
        self.close_writer()
        self.assertIsNone(self.pipe.read())

    def test_rate_expires_without_fresh_sample_but_last_measured_bytes_stay(self):
        instant = [10.0]
        pipe = NativeStatusPipe(self.reader, clock=lambda: instant[0])
        self.write(b"P 3 10 7\n")
        self.assertEqual(pipe.read(), NativeStatus(3, 10, 7))
        instant[0] += 1.0
        self.assertEqual(pipe.read(), NativeStatus(3, 10, 7))
        instant[0] += 2.0
        self.assertEqual(pipe.read(), NativeStatus(3, 10, None))
        self.write(b"P 4 10 0\n")
        self.assertEqual(pipe.read(), NativeStatus(4, 10, 0))
        self.close_writer()
        self.assertIsNone(pipe.read())

    def test_malformed_or_unbounded_frame_is_not_exposed_and_stream_is_disabled(self):
        self.write(b"P 2 10 4\n")
        self.assertEqual(self.pipe.read(), NativeStatus(2, 10, 4))
        self.write(b"https://fixture.invalid/?secret=synthetic\n")
        self.assertIsNone(self.pipe.read())
        self.write(b"P 3 10 4\n")
        self.assertIsNone(self.pipe.read())

    def test_unterminated_oversized_frame_is_bounded(self):
        self.write(b"x" * 100)
        self.assertIsNone(self.pipe.read())
        self.write(b"\nP 3 10 4\n")
        self.assertIsNone(self.pipe.read())
