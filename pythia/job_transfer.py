"""Authoritative job transfer telemetry, never a second queue or scheduler."""


def known_bytes(done, total) -> tuple[int, int] | None:
    """Booleans, missing, zero/negative totals and out-of-range counts are unknown."""
    if type(done) is int and type(total) is int and 0 < total <= 2**63 - 1 and 0 <= done <= total:
        return done, total
    return None


def set_transfer_report(job: dict, active: bool, done=None, total=None) -> bool:
    """Mutate only the presentation telemetry of an existing job record."""
    before = (job.get("transfer_active"), job.get("transfer_bytes_done"), job.get("transfer_bytes_total"))
    job["transfer_active"] = active
    measured = known_bytes(done, total) if active else None
    if measured is None:
        job.pop("transfer_bytes_done", None)
        job.pop("transfer_bytes_total", None)
    else:
        job["transfer_bytes_done"], job["transfer_bytes_total"] = measured
    return before != (job["transfer_active"], job.get("transfer_bytes_done"), job.get("transfer_bytes_total"))
