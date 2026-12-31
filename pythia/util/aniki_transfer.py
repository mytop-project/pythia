"""Host-owned Aniki-DL transfer seam; no scheduler or stock aria2 fallback.

A packaged, confined launcher is required before this can be wired to a job.
The pinned engine still follows redirects, so an unconfined subprocess is
not a guarded launcher. Jobs retain their host identity; this module only
owns that job's private partial file, lock and final integrity check.
"""

from __future__ import annotations

import hashlib
import hmac
import json
import os
import re
import signal
import stat
import subprocess
import time
from collections.abc import Callable
from dataclasses import dataclass, field
from pathlib import Path
from typing import Protocol
from urllib.parse import urlsplit

try:
    import fcntl
except ImportError:  # This seam is Linux-only; other hosts keep their existing transport.
    fcntl = None

ANIKI_SOURCE = "98a6f99d86a29b7365631e5473bb7c2834316b4f"
FIBREWALL_SOURCE_MANIFEST = "5a993517223c8c0112eaa43d09f5cbfc16ec5a4ed8573a5cdbc6e7b3ee5d5491"
_REQUIRED_ARTIFACTS = {"libaria2", "launcher", "sbx_exec", "sbx_child"}
_SHA256 = re.compile(r"[0-9a-f]{64}\Z")


class TransferError(RuntimeError):
    """A safe-to-display transfer error (never includes the source URI)."""


def _sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        # hashlib.file_digest was only added in Python 3.11. Keep the
        # declared Python 3.10 baseline and bound memory for large games.
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def _regular(path: Path) -> bool:
    try:
        return stat.S_ISREG(path.lstat().st_mode)
    except FileNotFoundError:
        return False


def _private_directory(path: Path) -> None:
    st = path.lstat()
    if not stat.S_ISDIR(st.st_mode) or st.st_uid != os.getuid() or st.st_mode & 0o077:
        raise TransferError("Aniki staging must be a private, host-owned directory.")


@dataclass(frozen=True)
class PackageArtifact:
    role: str
    path: Path
    sha256: str

    def verify(self, *, executable: bool) -> bool:
        return (
            _SHA256.fullmatch(self.sha256) is not None
            and self.path.is_absolute()
            and _regular(self.path)
            and self.path.resolve() == self.path
            and (not executable or os.access(self.path, os.X_OK))
            and hmac.compare_digest(_sha256(self.path), self.sha256)
        )


@dataclass(frozen=True)
class AnikiExecutable:
    """Identities from a trusted package manifest, not a signed-release verifier.

    The inspected CLI is a thin executable: a different libaria2 can have the
    same executable hash. All runtime guard components must be checked too.
    The eventual package loader must provide immutable paths and trusted hashes.
    """

    path: Path
    sha256: str
    source_commit: str
    artifacts: tuple[PackageArtifact, ...] = ()
    fibrewall_source_manifest: str = ""

    def verify(self) -> None:
        roles = {artifact.role for artifact in self.artifacts}
        valid = (
            self.source_commit == ANIKI_SOURCE
            and self.fibrewall_source_manifest == FIBREWALL_SOURCE_MANIFEST
            and roles == _REQUIRED_ARTIFACTS
            and len(self.artifacts) == len(roles)
            and PackageArtifact("engine", self.path, self.sha256).verify(executable=True)
            and all(
                artifact.verify(executable=artifact.role in {"launcher", "sbx_exec"}) for artifact in self.artifacts
            )
        )
        if not valid:
            raise TransferError("The qualified Aniki-DL package is missing or does not match its manifest.")


@dataclass(frozen=True)
class LaunchRequest:
    """Only the guard receives the sensitive URI; never place it in argv/logs."""

    argv: tuple[str, ...]
    uri: str = field(repr=False)
    staging: Path
    origin: tuple[str, int]
    ca_bundle: Path
    max_bytes: int
    package: AnikiExecutable

    @property
    def input_bytes(self) -> bytes:
        return (self.uri + "\n  out=payload\n").encode("utf-8")


@dataclass(frozen=True)
class NativeStatus:
    completed: int
    total: int
    speed: int | None


class NativeStatusPipe:
    """Bounded nonblocking numeric-only status from a qualified libaria2 worker.

    No URLs, engine console output, or stderr are emitted. A malformed stream
    or EOF invalidates measured status instead of preserving stale progress.
    """

    # The qualified status worker emits at ~150ms. Bytes are the last known
    # progress; a rate is time-sensitive and must not remain indefinitely.
    _MAX_RATE_AGE_SECONDS = 2.0

    def __init__(self, fd: int, *, clock=time.monotonic):
        self._fd = fd
        self._pending = b""
        self._last = None
        self._rate_at = None
        self._clock = clock
        self._closed = False
        os.set_blocking(fd, False)

    def _current(self) -> NativeStatus | None:
        if self._last is not None and self._rate_at is not None:
            if self._clock() - self._rate_at > self._MAX_RATE_AGE_SECONDS:
                return NativeStatus(self._last.completed, self._last.total, None)
        return self._last

    def read(self) -> NativeStatus | None:
        if self._closed:
            return None
        try:
            data = os.read(self._fd, 4096)
        except BlockingIOError:
            return self._current()
        except OSError:
            data = b""
        if not data:
            self._closed = True
            return None
        records = (self._pending + data).split(b"\n")
        self._pending = records.pop()
        if len(self._pending) > 85:
            self._closed = True
            return None
        for record in records:
            match = re.fullmatch(rb"P ([0-9]{1,19}) ([0-9]{1,19}) ([0-9]{1,19})", record)
            if not match:
                self._closed = True
                return None
            done, total, speed = map(int, match.groups())
            if not 0 <= done <= total <= 2**63 - 1 or not 0 <= speed <= 2**63 - 1 or total == 0:
                self._last = None
                self._rate_at = None
            else:
                self._last = NativeStatus(done, total, speed)
                self._rate_at = self._clock()
        return self._current()


@dataclass(frozen=True)
class GuardedProcess:
    process: subprocess.Popen[bytes]
    status: NativeStatusPipe


class GuardedLauncher(Protocol):
    def __call__(self, request: LaunchRequest) -> subprocess.Popen[bytes] | GuardedProcess:
        """Start the verified executable, with URI from stdin, no shell.

        Enforce this exact HTTPS origin (including redirect/DNS policy), the
        approved CA bundle and a hard max_bytes staging limit; write access
        only to staging. Clear inherited netrc/proxy/config credentials. A preflight HEAD
        or `subprocess.Popen` alone is not sufficient: the native engine may
        follow another redirect later. No raw URLs or engine logs reach UI.
        """
        ...


class AnikiTransfer:
    """A single explicit host job, never a second job database or queue.

    The host supplies a stable opaque ID and retries with the same ID, URL,
    destination and expected digest. A changed request needs a different host
    job; the old partial can be explicitly discarded. Partial and .aria2 control
    data remain private until the digest is checked and published atomically.
    """

    def __init__(self, root: Path, job_id: str, uri: str, destination: Path, sha256: str, *, max_bytes: int):
        if fcntl is None:
            raise TransferError("This Aniki staging seam requires Linux file locking.")
        if not job_id or not _SHA256.fullmatch(sha256) or type(max_bytes) is not int or max_bytes <= 0:
            raise TransferError("A stable job ID, SHA-256 and positive byte cap are required.")
        if not uri or any(c.isspace() or ord(c) < 32 or ord(c) == 127 for c in uri):
            raise TransferError("Invalid HTTPS transfer address.")
        try:
            parsed = urlsplit(uri)
            port = parsed.port if parsed.port is not None else 443
            if (
                parsed.scheme != "https"
                or not parsed.hostname
                or parsed.username is not None
                or parsed.password is not None
                or parsed.fragment
                or not port
            ):
                raise ValueError()
        except ValueError:
            raise TransferError("Aniki requires a plain HTTPS address without embedded credentials.") from None
        if not root.is_absolute() or not destination.is_absolute() or root != root.resolve():
            raise TransferError("Use absolute, canonical host transfer paths.")
        _private_directory(root)
        if (
            not destination.parent.is_dir()
            or destination.parent != destination.parent.resolve()
            or destination.is_relative_to(root)
        ):
            raise TransferError("The approved destination directory is unavailable or is a symlink.")
        self.root = root
        self.destination = destination
        self.sha256 = sha256
        self.max_bytes = max_bytes
        self.uri = uri
        self.origin = (parsed.hostname, port)
        self.directory = root / hashlib.sha256(job_id.encode()).hexdigest()
        self.payload = self.directory / "payload"
        self.control = self.directory / "payload.aria2"
        self.marker = self.directory / "request.json"
        self.identity = {
            "url_sha256": hashlib.sha256(uri.encode()).hexdigest(),
            "destination": str(destination),
            "sha256": sha256,
            "max_bytes": max_bytes,
        }
        self._lock = None

    def __enter__(self) -> AnikiTransfer:
        self.directory.mkdir(mode=0o700, exist_ok=True)
        _private_directory(self.directory)
        fd = os.open(self.directory / "lock", os.O_RDWR | os.O_CREAT | os.O_NOFOLLOW, 0o600)
        try:
            if not stat.S_ISREG(os.fstat(fd).st_mode):
                raise TransferError("Unsafe host transfer lock.")
            try:
                fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
            except BlockingIOError:
                raise TransferError("This host job is already transferring.") from None
            self._lock = fd
            if self.marker.exists() or self.marker.is_symlink():
                try:
                    same = _regular(self.marker) and json.loads(self.marker.read_text()) == self.identity
                except (OSError, ValueError, UnicodeError):
                    same = False
                if not same:
                    raise TransferError("This job has a different saved transfer; do not overwrite it.")
            else:
                if any(path.exists() or path.is_symlink() for path in (self.payload, self.control)):
                    raise TransferError("Unidentified partial transfer; do not resume it.")
                with self.marker.open("x", encoding="utf-8") as marker:
                    json.dump(self.identity, marker)
                    marker.flush()
                    os.fsync(marker.fileno())
            for path in (self.payload, self.control):
                if (path.exists() or path.is_symlink()) and not _regular(path):
                    raise TransferError("Unsafe partial transfer path.")
            return self
        except BaseException:
            self._lock = None
            os.close(fd)
            raise

    def __exit__(self, *_args) -> None:
        if self._lock is not None:
            os.close(self._lock)
            self._lock = None

    def _held(self) -> None:
        if self._lock is None:
            raise TransferError("The host job does not hold its transfer lock.")

    def launch_request(self, executable: AnikiExecutable, ca_bundle: Path) -> LaunchRequest:
        self._held()
        executable.verify()
        if not ca_bundle.is_absolute() or not _regular(ca_bundle):
            raise TransferError("A trusted CA bundle is required.")
        # Nothing user/plugin-supplied is parsed as an option. A URI on stdin
        # avoids leaking signed query strings in the process command line.
        argv = (
            str(executable.path),
            "--no-conf=true",
            "--no-netrc=true",
            "--http-no-redirect=true",
            "--input-file=-",
            f"--dir={self.directory}",
            "--continue=true",
            "--auto-save-interval=1",
            "--file-allocation=none",
            "--auto-file-renaming=false",
            "--allow-overwrite=false",
            "--split=1",
            "--max-connection-per-server=1",
            "--max-concurrent-downloads=1",
            "--max-tries=3",
            "--retry-wait=2",
            "--enable-rpc=false",
            "--enable-dht=false",
            "--enable-dht6=false",
            "--enable-peer-exchange=false",
            "--bt-enable-lpd=false",
            "--follow-torrent=false",
            "--follow-metalink=false",
            "--check-certificate=true",
            f"--ca-certificate={ca_bundle}",
            "--check-integrity=true",
            f"--checksum=sha-256={self.sha256}",
        )
        return LaunchRequest(argv, self.uri, self.directory, self.origin, ca_bundle, self.max_bytes, executable)

    def run(
        self,
        executable: AnikiExecutable,
        ca_bundle: Path,
        launch: GuardedLauncher,
        should_stop: Callable[[], bool],
        report_transfer: Callable[..., None] = lambda *_report: None,
    ) -> bool:
        """True only for verified publication; False for a graceful stop.

        The caller owns the job lifecycle and pauses/retries with the same ID.
        No alternate network transfer is attempted after an engine failure.
        """
        self._held()
        if self.destination.exists() or self.destination.is_symlink():
            if self._verified(self.destination):
                self.discard_partial()
                return True
            raise TransferError("The destination already contains another file.")
        if should_stop():
            return False
        if self._verified(self.payload) and not self.control.exists():
            self.publish_verified()
            return True
        request = self.launch_request(executable, ca_bundle)
        try:
            launched = launch(request)
            status = launched.status if isinstance(launched, GuardedProcess) else None
            process = launched.process if isinstance(launched, GuardedProcess) else launched
        except Exception:
            raise TransferError("The guarded Aniki launch failed; partial data was retained.") from None
        try:
            if process.poll() is None:
                report_transfer(True)
            while process.poll() is None:
                if should_stop():
                    process.send_signal(signal.SIGINT)
                    try:
                        process.wait(timeout=20)
                    except subprocess.TimeoutExpired:
                        process.kill()
                        process.wait()
                        raise TransferError("Aniki did not stop cleanly; partial data was retained.") from None
                    return False
                if status is not None:
                    measured = status.read()
                    if measured is not None:
                        report_transfer(True, measured.completed, measured.total, measured.speed)
                    else:
                        report_transfer(True)
                time.sleep(0.1)
            if process.returncode != 0:
                raise TransferError("Aniki transfer failed; partial data was retained.")
            if should_stop():
                return False
            self.publish_verified()
            return True
        finally:
            if process.poll() is None:
                process.send_signal(signal.SIGINT)
                try:
                    process.wait(timeout=20)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait()
            if status is not None and process.stdout is not None:
                process.stdout.close()
            report_transfer(False)

    def _verified(self, path: Path) -> bool:
        return (
            _regular(path) and path.stat().st_size <= self.max_bytes and hmac.compare_digest(_sha256(path), self.sha256)
        )

    def publish_verified(self) -> None:
        self._held()
        if not _regular(self.payload) or self.control.exists() or self.control.is_symlink():
            raise TransferError("Aniki has not finished the transfer.")
        if self.payload.stat().st_size > self.max_bytes:
            raise TransferError("Download exceeds the approved byte cap; nothing was installed.")
        if not self._verified(self.payload):
            raise TransferError("Download SHA-256 does not match; nothing was installed.")
        # A completed file is never substituted for a different existing game.
        # Hard-link publication is atomic, without overwrite; both paths must
        # be on the same filesystem. No unsafe copy fallback on EXDEV.
        try:
            with self.payload.open("rb") as stream:
                os.fsync(stream.fileno())
            os.link(self.payload, self.destination, follow_symlinks=False)
            parent_fd = os.open(self.destination.parent, os.O_RDONLY | os.O_DIRECTORY)
            try:
                os.fsync(parent_fd)
            finally:
                os.close(parent_fd)
        except OSError:
            raise TransferError("Could not publish without overwriting; verify the destination filesystem.") from None
        self.payload.unlink()

    def discard_partial(self) -> None:
        """Explicitly discard only this job's staged bytes, never the destination."""
        self._held()
        paths = [path for path in (self.payload, self.control) if path.exists() or path.is_symlink()]
        if any(not _regular(path) for path in paths):
            raise TransferError("Unsafe partial transfer path.")
        for path in paths:
            path.unlink()
