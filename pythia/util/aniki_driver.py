"""Opt-in adapter from the host's authorized job to the guarded native engine.

No generic URL admission, provider fallback, or production authority is created here.
The host must inject an authoritative resolver and qualified launcher. The CLI reports activity only.
An explicitly qualified native libaria2 worker can supply a separate bounded numeric status pipe.
"""

from collections.abc import Callable
from dataclasses import dataclass, field
from pathlib import Path

from pythia.aniki_jobs import AnikiJobRequest
from pythia.util.aniki_transfer import AnikiExecutable, AnikiTransfer, GuardedLauncher, TransferError


@dataclass(frozen=True)
class ResolvedTransfer:
    request: AnikiJobRequest
    uri: str = field(repr=False)
    staging_root: Path
    ca_bundle: Path
    package: AnikiExecutable


class GuardedAnikiDriver:
    def __init__(self, resolve: Callable[[AnikiJobRequest], ResolvedTransfer], launcher: GuardedLauncher):
        self._resolve = resolve
        self._launcher = launcher

    def _approved(self, request):
        # The opaque authority must resolve the entire exact durable request on each attempt.
        # Exceptions may contain addresses/token data, never propagate them to callers.
        try:
            resolved = self._resolve(request)
        except Exception:
            raise TransferError("The approved transfer is unavailable.") from None
        if not isinstance(resolved, ResolvedTransfer) or resolved.request != request:
            raise TransferError("The transfer authorization changed.")
        return resolved

    @staticmethod
    def _slot(resolved, job_id):
        request = resolved.request
        return AnikiTransfer(
            resolved.staging_root,
            job_id,
            resolved.uri,
            Path(request.target),
            request.sha256,
            max_bytes=request.max_bytes,
        )

    def run(self, request, job_id, attempt_id, should_stop, report_transfer):
        resolved = self._approved(request)
        with self._slot(resolved, job_id) as slot:
            return slot.run(resolved.package, resolved.ca_bundle, self._launcher, should_stop, report_transfer)

    def discard(self, request, job_id):
        resolved = self._approved(request)
        with self._slot(resolved, job_id) as slot:
            slot.discard_partial()
