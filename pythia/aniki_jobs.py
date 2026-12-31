"""Durable rows of the existing Pythia host jobs list (not a second queue).

Only an explicitly admitted Aniki driver can create these rows. The real host
owns execution, cancellation and UI publication; local.db retains identity and
attempt outcome across restarts. The rebuildable cache.db is not an authority.
"""

from __future__ import annotations

import datetime
import os
import re
import sqlite3
import uuid
from collections.abc import Callable
from contextlib import closing, contextmanager
from dataclasses import dataclass
from pathlib import Path
from typing import Protocol

from pythia import identity

try:
    import fcntl
except ImportError:
    fcntl = None

_TOKEN = re.compile(r"[A-Za-z0-9_.:-]{1,160}\Z")
_SHA = re.compile(r"[0-9a-f]{64}\Z")
_RETRY = ("ready", "failed", "stopped", "interrupted")
_FINISHED = ("done", "discarded")


class AnikiJobError(RuntimeError):
    pass


def _now() -> str:
    return datetime.datetime.now(datetime.timezone.utc).isoformat()


@dataclass(frozen=True)
class AnikiJobRequest:
    """Approved host identity, never the raw URL/token or provider headers."""

    source_id: str
    game_id: str
    target: str
    sha256: str
    max_bytes: int
    authorization_ref: str  # an opaque identifier that the host revalidates before every attempt

    def __post_init__(self):
        if (
            not all(_TOKEN.fullmatch(t) for t in (self.source_id, self.game_id, self.authorization_ref))
            or not _SHA.fullmatch(self.sha256)
            or type(self.max_bytes) is not int
            or self.max_bytes <= 0
            or self.max_bytes > 2**63 - 1
            or not Path(self.target).is_absolute()
            or os.path.normpath(self.target) != self.target
        ):
            raise AnikiJobError("Invalid approved transfer identity.")

    def fields(self) -> tuple:
        return self.source_id, self.game_id, self.target, self.sha256, self.max_bytes, self.authorization_ref


class AnikiJobDriver(Protocol):
    def run(
        self,
        request: AnikiJobRequest,
        job_id: str,
        attempt_id: str,
        should_stop: Callable[[], bool],
        report_transfer: Callable[..., None],
    ) -> bool:
        """Revalidate admission, run guarded Aniki, true only on verified publication.

        An engine GID is local to this invocation, never the durable host ID.
        False acknowledges a stopped transfer with its partial still retained.
        Report active only during the real engine invocation; bytes only from native status.
        No stock downloader fallback. No implementation is enabled by default.
        """
        ...

    def discard(self, request: AnikiJobRequest, job_id: str) -> None:
        """Explicitly remove only this job's partial; never a completed target."""
        ...


@dataclass(frozen=True)
class AnikiJobRecord:
    id: str
    request: AnikiJobRequest
    state: str
    attempt_id: str | None
    started_at: str
    ended_at: str | None

    def ui_row(self) -> dict:
        summary = {
            "ready": "Ready to try again.",
            "running": "",
            "done": "Download verified.",
            "stopped": "Stopped. Partial data kept.",
            "interrupted": "Interrupted. Partial data kept.",
            "failed": "Transfer failed. Partial data kept.",
            "discarded": "Partial data discarded.",
        }[self.state]
        return {
            "id": self.id,
            "kind": "download",
            "title": Path(self.request.target).name,
            "detail": "Aniki-DL",
            "state": "running"
            if self.state == "running"
            else "done"
            if self.state in (*_FINISHED, "stopped")
            else "failed",
            "started_at": self.started_at,
            "ended_at": self.ended_at,
            "summary": summary,
            "log": [],
            "transfer_active": False,
            "cancellable": self.state == "running",
            "cancelled": self.state in ("stopped", "discarded"),
            "pausable": False,
            "paused": False,
            "retryable": self.state in _RETRY,
            "durable_aniki": True,
            "discardable": self.state in _RETRY,
        }


class AnikiJobs:
    """One process lease for the host authority; SQL transactions are not workers."""

    def __init__(self):
        if fcntl is None:
            raise AnikiJobError("The Linux Aniki authority is unavailable on this host.")
        root = identity.app_data_dir()
        root.mkdir(parents=True, exist_ok=True)
        self.path = identity._local_db_path()
        self._lease = os.open(root / "aniki-host.lock", os.O_RDWR | os.O_CREAT | os.O_NOFOLLOW, 0o600)
        try:
            fcntl.flock(self._lease, fcntl.LOCK_EX | fcntl.LOCK_NB)
            with self._write() as conn:
                conn.execute("""CREATE TABLE IF NOT EXISTS aniki_host_jobs (
                    id TEXT PRIMARY KEY, source_id TEXT NOT NULL, game_id TEXT NOT NULL, target TEXT NOT NULL,
                    sha256 TEXT NOT NULL, max_bytes INTEGER NOT NULL, authorization_ref TEXT NOT NULL,
                    state TEXT NOT NULL CHECK(state IN
                        ('ready','running','failed','stopped','interrupted','done','discarded')),
                    attempt_id TEXT, started_at TEXT NOT NULL, ended_at TEXT)""")
                conn.execute("""CREATE UNIQUE INDEX IF NOT EXISTS aniki_active_target ON aniki_host_jobs(target)
                    WHERE state NOT IN ('done','discarded')""")
                # The process lease is exclusive. No stale attempt may finish a revived job.
                conn.execute(
                    "UPDATE aniki_host_jobs SET state='interrupted', attempt_id=NULL, ended_at=? WHERE state='running'",
                    (_now(),),
                )
        except BlockingIOError:
            self.close()
            raise AnikiJobError("Another Pythia host owns the Aniki jobs.") from None
        except BaseException:
            self.close()
            raise

    def close(self):
        if self._lease is not None:
            os.close(self._lease)
            self._lease = None

    def _connection(self):
        if self._lease is None:
            raise AnikiJobError("The host no longer owns the Aniki jobs.")
        conn = sqlite3.connect(self.path, timeout=5)
        conn.row_factory = sqlite3.Row
        return conn

    @contextmanager
    def _write(self):
        with closing(self._connection()) as conn, conn:
            conn.execute("BEGIN IMMEDIATE")
            yield conn

    @staticmethod
    def _record(row):
        if row is None:
            return None
        keys = ("source_id", "game_id", "target", "sha256", "max_bytes", "authorization_ref")
        request = AnikiJobRequest(*(row[k] for k in keys))
        return AnikiJobRecord(row["id"], request, row["state"], row["attempt_id"], row["started_at"], row["ended_at"])

    def records(self):
        with closing(self._connection()) as conn:
            return [self._record(row) for row in conn.execute("SELECT * FROM aniki_host_jobs ORDER BY started_at DESC")]

    def get(self, job_id):
        with closing(self._connection()) as conn:
            return self._record(conn.execute("SELECT * FROM aniki_host_jobs WHERE id=?", (job_id,)).fetchone())

    def admit(self, request: AnikiJobRequest) -> tuple[str, bool]:
        with self._write() as conn:
            row = conn.execute(
                "SELECT * FROM aniki_host_jobs WHERE target=? AND state NOT IN ('done','discarded')",
                (request.target,),
            ).fetchone()
            if row:
                found = self._record(row)
                if found.request != request:
                    raise AnikiJobError("Another transfer already owns this destination.")
                return found.id, False
            job_id = "download-" + uuid.uuid4().hex
            conn.execute(
                "INSERT INTO aniki_host_jobs VALUES (?,?,?,?,?,?,?,'ready',NULL,?,NULL)",
                (job_id, *request.fields(), _now()),
            )
            return job_id, True

    def begin(self, job_id: str) -> AnikiJobRecord:
        with self._write() as conn:
            attempt = uuid.uuid4().hex
            cur = conn.execute(
                "UPDATE aniki_host_jobs SET state='running', attempt_id=?, started_at=?, ended_at=NULL "
                "WHERE id=? AND state IN ('ready','failed','stopped','interrupted')",
                (attempt, _now(), job_id),
            )
            if cur.rowcount != 1:
                raise AnikiJobError("This transfer is not ready to start.")
            return self._record(conn.execute("SELECT * FROM aniki_host_jobs WHERE id=?", (job_id,)).fetchone())

    def finish(self, job_id: str, attempt_id: str, state: str) -> bool:
        if state not in ("done", "stopped", "failed"):
            raise AnikiJobError("Invalid native outcome.")
        with self._write() as conn:
            cur = conn.execute(
                "UPDATE aniki_host_jobs SET state=?, attempt_id=NULL, ended_at=? "
                "WHERE id=? AND state='running' AND attempt_id=?",
                (state, _now(), job_id, attempt_id),
            )
            return cur.rowcount == 1

    def discarded(self, job_id: str) -> bool:
        """Only after the driver's explicit staged-file discard succeeded."""
        with self._write() as conn:
            return (
                conn.execute(
                    "UPDATE aniki_host_jobs SET state='discarded', ended_at=? "
                    "WHERE id=? AND state IN ('ready','failed','stopped','interrupted')",
                    (_now(), job_id),
                ).rowcount
                == 1
            )

    def clear(self, job_id: str) -> bool:
        """Clear completed/discarded metadata only; stopped partials remain addressable."""
        with self._write() as conn:
            return (
                conn.execute(
                    "DELETE FROM aniki_host_jobs WHERE id=? AND state IN ('done','discarded')",
                    (job_id,),
                ).rowcount
                == 1
            )
