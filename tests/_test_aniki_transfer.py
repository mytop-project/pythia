"""Pure staging/admission tests, not native engine qualification."""

import hashlib
import subprocess
import sys
import tempfile
import time
import unittest
from pathlib import Path
from unittest.mock import patch

from pythia.util.aniki_transfer import (
    ANIKI_SOURCE,
    FIBREWALL_SOURCE_MANIFEST,
    AnikiExecutable,
    AnikiTransfer,
    GuardedProcess,
    LaunchRequest,
    NativeStatusPipe,
    PackageArtifact,
    TransferError,
)

BODY = b"synthetic download content"
DIGEST = hashlib.sha256(BODY).hexdigest()
URI = "https://example.invalid/file?opaque=private"


@unittest.skipUnless(sys.platform.startswith("linux"), "Linux-only staging and flock contract")
class AnikiTransferTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name) / "staging"
        self.root.mkdir(mode=0o700)
        self.destination = Path(self.temp.name) / "game.bin"

    def transfer(self, uri=URI, digest=DIGEST, job_id="same-host-job"):
        return AnikiTransfer(self.root, job_id, uri, self.destination, digest, max_bytes=1024)

    def test_reopen_uses_same_private_partial_and_excludes_concurrent_job(self):
        with self.transfer() as slot:
            slot.payload.write_bytes(BODY[:5])
            slot.control.write_bytes(b"synthetic control placeholder")
            with self.assertRaisesRegex(TransferError, "already transferring"):
                with self.transfer():
                    pass
            old = slot.directory
        with self.transfer() as reopened:
            self.assertEqual(old, reopened.directory)
            self.assertEqual(BODY[:5], reopened.payload.read_bytes())
            self.assertTrue(reopened.control.is_file())
            self.assertNotIn(URI, reopened.marker.read_text())
        self.assertFalse(self.destination.exists())

    def test_changed_source_or_digest_cannot_claim_existing_partial(self):
        with self.transfer() as slot:
            slot.payload.write_bytes(BODY[:5])
        for changed in (self.transfer(uri="https://example.invalid/other"), self.transfer(digest="0" * 64)):
            with self.assertRaisesRegex(TransferError, "different saved transfer"):
                with changed:
                    pass
        with self.transfer() as slot:
            self.assertEqual(BODY[:5], slot.payload.read_bytes())

    def test_hash_admission_and_publication_without_python311_file_digest(self):
        # More than two chunks, including a partial last chunk, and the real
        # package/transfer integrity paths under Python 3.10's hashlib API.
        body = b"synthetic multi-chunk fixture" * 100_000
        digest = hashlib.sha256(body).hexdigest()
        artifact_path = self.root / "artifact"
        artifact_path.write_bytes(body)
        artifact = PackageArtifact("libaria2", artifact_path, digest)
        with patch.dict(hashlib.__dict__):
            hashlib.__dict__.pop("file_digest", None)
            self.assertFalse(hasattr(hashlib, "file_digest"))
            self.assertTrue(artifact.verify(executable=False))
            artifact_path.write_bytes(body[:-1] + b"!")
            self.assertFalse(artifact.verify(executable=False))
            with AnikiTransfer(self.root, "py310", URI, self.destination, digest, max_bytes=len(body)) as slot:
                slot.payload.write_bytes(body[:-1])
                with self.assertRaisesRegex(TransferError, "SHA-256"):
                    slot.publish_verified()
                slot.payload.write_bytes(body)
                slot.publish_verified()
            self.assertEqual(self.destination.read_bytes(), body)

    def test_no_publish_until_completed_and_verified(self):
        with self.transfer() as slot:
            slot.payload.write_bytes(BODY)
            slot.control.write_bytes(b"control")
            with self.assertRaisesRegex(TransferError, "not finished"):
                slot.publish_verified()
            slot.control.unlink()
            slot.payload.write_bytes(b"wrong")
            with self.assertRaisesRegex(TransferError, "SHA-256"):
                slot.publish_verified()
            slot.payload.write_bytes(BODY)
            slot.publish_verified()
            self.assertEqual(BODY, self.destination.read_bytes())
            self.assertFalse(slot.payload.exists())

    def test_never_overwrite_existing_file_and_discard_is_explicit(self):
        self.destination.write_bytes(b"existing game")
        with self.transfer() as slot:
            slot.payload.write_bytes(BODY)
            with self.assertRaisesRegex(TransferError, "without overwriting"):
                slot.publish_verified()
            self.assertTrue(slot.payload.exists())
            slot.control.write_bytes(b"control")
            slot.discard_partial()
            self.assertFalse(slot.payload.exists())
            self.assertFalse(slot.control.exists())
            self.assertEqual(b"existing game", self.destination.read_bytes())

    def test_byte_cap_is_checked_before_publication(self):
        with AnikiTransfer(self.root, "cap-test", URI, self.destination, DIGEST, max_bytes=2) as slot:
            slot.payload.write_bytes(BODY)
            with self.assertRaisesRegex(TransferError, "byte cap"):
                slot.publish_verified()
            self.assertFalse(self.destination.exists())

    def test_reject_symlink_partial(self):
        self.destination.write_bytes(b"must stay untouched")
        with self.transfer() as slot:
            slot.payload.symlink_to(self.destination)
        with self.assertRaisesRegex(TransferError, "Unsafe partial"):
            with self.transfer():
                pass
        self.assertEqual(b"must stay untouched", self.destination.read_bytes())

    def test_no_unqualified_executable_or_uri_input_in_arguments(self):
        candidate = AnikiExecutable(self.root / "absent", "0" * 64, ANIKI_SOURCE)
        with self.transfer() as slot:
            with self.assertRaisesRegex(TransferError, "qualified Aniki-DL"):
                slot.launch_request(candidate, self.root / "absent-ca")
        request = LaunchRequest(
            ("aniki", "--input-file=-"), URI, self.root, ("example.invalid", 443), self.root, 1024, candidate
        )
        self.assertNotIn(URI, repr(request))
        self.assertNotIn(URI, request.argv)
        self.assertEqual((URI + "\n  out=payload\n").encode(), request.input_bytes)

    def test_package_requires_matching_library_launcher_and_guard_helpers(self):
        # Synthetic files test hash admission only, never native execution or signatures.
        def artifact(role):
            path = self.root / role
            path.write_bytes(role.encode())
            path.chmod(0o700)
            return PackageArtifact(role, path, hashlib.sha256(role.encode()).hexdigest())

        exe = artifact("engine")
        files = tuple(artifact(role) for role in ("libaria2", "launcher", "sbx_exec", "sbx_child"))
        package = AnikiExecutable(exe.path, exe.sha256, ANIKI_SOURCE, files, FIBREWALL_SOURCE_MANIFEST)
        package.verify()
        missing = AnikiExecutable(
            exe.path,
            exe.sha256,
            ANIKI_SOURCE,
            files[:-1],
            FIBREWALL_SOURCE_MANIFEST,
        )
        with self.assertRaises(TransferError):
            missing.verify()
        with self.transfer() as slot:
            ca = self.root / "ca.pem"
            ca.write_bytes(b"synthetic CA fixture")
            request = slot.launch_request(package, ca)
            self.assertIn("--http-no-redirect=true", request.argv)
            self.assertIs(request.package, package)
        # The thin CLI itself is unchanged, but the library has been replaced.
        files[0].path.write_bytes(b"modified libaria2")
        with self.assertRaises(TransferError):
            package.verify()

    def test_refuse_non_https_embedded_credentials_and_stdin_option_injection(self):
        for uri in (
            "http://example.invalid/file",
            "https://user:secret@example.invalid/file",
            "https://@example.invalid/file",
            "https://example.invalid:0/file",
            "https://example.invalid/file\n  out=other",
        ):
            with self.assertRaises(TransferError):
                self.transfer(uri=uri)

    def test_preexisting_verified_result_reopens_without_launch(self):
        with self.transfer() as slot:
            slot.payload.write_bytes(BODY)
        with self.transfer() as slot:

            def never_launch(_request):
                self.fail("native launch must not repeat completed transfer")

            candidate = AnikiExecutable(self.root / "absent", "0" * 64, ANIKI_SOURCE)
            self.assertTrue(slot.run(candidate, self.root / "absent-ca", never_launch, lambda: False))
        self.assertEqual(BODY, self.destination.read_bytes())

    def test_real_numeric_pipe_passes_native_rate_through_slot_callback(self):
        # Test launcher produces synthetic data without a network or native engine.
        # The fixture child waits for the actual rate callback before publishing.
        def artifact(role):
            path = self.root / role
            path.write_bytes(role.encode())
            path.chmod(0o700)
            return PackageArtifact(role, path, hashlib.sha256(role.encode()).hexdigest())

        exe = artifact("engine")
        files = tuple(artifact(role) for role in ("libaria2", "launcher", "sbx_exec", "sbx_child"))
        package = AnikiExecutable(exe.path, exe.sha256, ANIKI_SOURCE, files, FIBREWALL_SOURCE_MANIFEST)
        ca = self.root / "ca.pem"
        ca.write_bytes(b"synthetic CA fixture")
        speed = 1234
        code = (
            f"import sys; from pathlib import Path; print('P 3 {len(BODY)} {speed}', flush=True); "
            "sys.stdin.read(); Path('payload').write_bytes(" + repr(BODY) + ")"
        )
        child = None
        reports = []

        def launch(request):
            nonlocal child
            child = subprocess.Popen(
                [sys.executable, "-c", code], cwd=request.staging, stdin=subprocess.PIPE, stdout=subprocess.PIPE
            )

            def clean_child():
                if child.poll() is None:
                    child.terminate()
                    child.wait(timeout=5)
                if child.stdin and not child.stdin.closed:
                    child.stdin.close()
                if child.stdout and not child.stdout.closed:
                    child.stdout.close()

            self.addCleanup(clean_child)
            return GuardedProcess(child, NativeStatusPipe(child.stdout.fileno()))

        def report(*fields):
            reports.append(fields)
            if fields == (True, 3, len(BODY), speed) and child.stdin and not child.stdin.closed:
                child.stdin.close()

        deadline = time.monotonic() + 5
        with self.transfer() as slot:
            self.assertTrue(slot.run(package, ca, launch, lambda: time.monotonic() > deadline, report))
        self.assertIn((True, 3, len(BODY), speed), reports)
        self.assertEqual(reports[-1], (False,))
        self.assertEqual(BODY, self.destination.read_bytes())

    def test_stop_before_launch_preserves_partial(self):
        with self.transfer() as slot:
            slot.payload.write_bytes(BODY[:4])
            slot.control.write_bytes(b"control")

            def never_launch(_request):
                self.fail("stopped transfer must not launch")

            candidate = AnikiExecutable(self.root / "absent", "0" * 64, ANIKI_SOURCE)
            self.assertFalse(slot.run(candidate, self.root / "absent-ca", never_launch, lambda: True))
            self.assertEqual(BODY[:4], slot.payload.read_bytes())
            self.assertTrue(slot.control.exists())
            self.assertFalse(self.destination.exists())
