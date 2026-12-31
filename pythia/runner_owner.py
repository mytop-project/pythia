"""Linux runner launch lifetime. Only the supervised tree is covered.

Run in an isolated interpreter so adopting or waiting for children cannot
interfere with other games, the UI or subprocesses in the parent. Only the
standard library is used here: the supervisor runs with ``-I -S``.

A Wine session names its prefix. The wineserver that serves a prefix writes
it (the registry files, and saves some games keep there) until it exits,
seconds after the game's last process. The session must own that server:
it is started by the game's own ``wine`` and, as a descendant, is waited
for like any other. A server already serving the prefix is not the
session's, so the start is refused; one that starts serving it during the
session from outside the tree keeps the session open until it has exited.
"""

import ctypes
import os
import re
import signal
import socket
import stat
import struct
import subprocess
import sys
import time
from collections.abc import Mapping
from pathlib import Path

try:
    import fcntl
except ImportError:  # Windows: the supervisor and Wine are Linux-only, and every module that imports this one is not.
    fcntl = None  # type: ignore[assignment]

_SET_CHILD_SUBREAPER = 36
_WALL = 0x40000000  # Include clone children with nonstandard exit signals.
_FLOCK = "hhqqi4x"  # Linux struct flock on 64-bit: type, whence, start, len, pid.
_TMPDIR_SERVER = re.compile(r"wine-[A-Za-z0-9]{6}")
WINE_POLL_SECONDS = 0.2


def _lock_holder(path: Path) -> int | None:
    """The process that holds Wine's server lock (byte 0 of ``path``): its PID,
    0 when it is outside this PID namespace, None when nobody holds it. Only
    asks the kernel; a PID left in a file is never trusted."""
    if fcntl is None:
        return None
    try:
        fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK | os.O_CLOEXEC)
    except OSError:
        return None
    try:
        query = struct.pack(_FLOCK, fcntl.F_WRLCK, os.SEEK_SET, 0, 1, 0)
        kind, _, _, _, pid = struct.unpack(_FLOCK, fcntl.fcntl(fd, fcntl.F_GETLK, query))
    except OSError:
        return None
    finally:
        os.close(fd)
    return None if kind == fcntl.F_UNLCK else pid


def _lock_files(prefix: Path, identity: os.stat_result, env: Mapping[str, str]) -> list[Path]:
    """Where a wineserver for this prefix keeps its lock, in the layouts Wine
    builds use: upstream's ``/tmp/.wine-<uid>``, and Debian's and Ubuntu's
    ``$TMPDIR/wine-XXXXXX`` named by the prefix's ``wineserver`` file."""
    name = f"server-{identity.st_dev:x}-{identity.st_ino:x}"
    found = [Path(f"/tmp/.wine-{os.getuid()}") / name / "lock"]
    try:
        fd = os.open(prefix / "wineserver", os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK | os.O_CLOEXEC)
        try:
            pointer = os.read(fd, 64).decode("ascii").strip()
        finally:
            os.close(fd)
    except (OSError, UnicodeDecodeError):
        pointer = ""
    if _TMPDIR_SERVER.fullmatch(pointer):
        found.append(Path(env.get("TMPDIR") or "/tmp") / pointer / name / "lock")
    return found


def _serving_processes(identity: os.stat_result) -> set[int]:
    """The live wineserver processes visible here that hold the prefix directory open."""
    found = set()
    try:
        entries = list(os.scandir("/proc"))
    except OSError:
        return found
    for entry in entries:
        if not entry.name.isdigit():
            continue
        try:
            if not Path(entry.path, "comm").read_text().startswith("wineserver"):
                continue
            descriptors = list(os.scandir(Path(entry.path, "fd")))
        except OSError:
            continue  # Gone, or not ours to read.
        for descriptor in descriptors:
            try:
                target = os.stat(descriptor.path)
            except OSError:
                continue
            if stat.S_ISDIR(target.st_mode) and (target.st_dev, target.st_ino) == (identity.st_dev, identity.st_ino):
                found.add(int(entry.name))
                break
    return found


def wine_prefix_servers(prefix: str, env: Mapping[str, str] | None = None) -> set[int]:
    """The wineservers serving ``prefix`` now: their PIDs, with 0 for one that
    holds the prefix's lock from outside this PID namespace. Empty when none."""
    path = Path(prefix)
    try:
        identity = os.stat(path)
    except OSError:
        return set()
    found = _serving_processes(identity)
    for lock in _lock_files(path, identity, os.environ if env is None else env):
        holder = _lock_holder(lock)
        if holder is not None:
            found.add(holder)
    return found


def _supervise(channel: socket.socket, command: list[str], wine_prefix: str = "") -> int:
    libc = ctypes.CDLL(None, use_errno=True)
    if libc.prctl(_SET_CHILD_SUBREAPER, 1, 0, 0, 0):
        return 125
    signal.signal(signal.SIGCHLD, signal.SIG_DFL)
    if wine_prefix:
        serving = wine_prefix_servers(wine_prefix)
        if serving:
            # Not this session's server: nothing starts, so it cannot be mistaken for the game's.
            channel.sendall(b"W" + min(serving).to_bytes(4, "big", signed=True))
            return 124
    # Quit signals the whole group. A caught disposition resets on exec,
    # so only the supervisor stays to collect the actual termination.
    signal.signal(signal.SIGTERM, lambda *_: None)
    child = subprocess.Popen(command)  # noqa: S603
    try:
        channel.sendall(b"S")
    except OSError:
        pass  # Games may outlive the UI. Keep reaping even without a listener.
    while True:
        try:
            pid, status = os.waitpid(-1, _WALL)
        except ChildProcessError:
            if child.returncode is None:
                return 125
            # Every process of the session has ended. A server that began serving the prefix from outside it
            # is still writing there, so the session is not over until it has exited too.
            while wine_prefix and wine_prefix_servers(wine_prefix):
                time.sleep(WINE_POLL_SECONDS)
            try:
                channel.sendall(b"D" + child.returncode.to_bytes(4, "big", signed=True))
            except OSError:
                return 125
            return 0
        if pid == child.pid and (os.WIFEXITED(status) or os.WIFSIGNALED(status)):
            child.returncode = os.waitstatus_to_exitcode(status)


class RunnerOwner(subprocess.Popen):
    """One exact local game and one private channel per launch, never a save lease."""

    def __init__(self, game_id: str, via: str, args: list[str], wine_prefix: str | None = None, **kwargs):
        self.game_id = game_id
        self.via = via
        self.wine_prefix = wine_prefix
        self.confirmed = False
        self.leader_code = None
        self._channel, child = socket.socketpair(socket.AF_UNIX, socket.SOCK_SEQPACKET)
        try:
            with child:
                supervisor = [str(child.fileno()), wine_prefix or "", *args]
                if getattr(sys, "frozen", False):
                    # A standalone build has no interpreter, only Pythia's program, which runs this module as
                    # its first request (pythia.util.selfcmd), before anything of the window starts.
                    from pythia.util import selfcmd  # noqa: PLC0415

                    command = selfcmd.module_command("pythia.runner_owner", *supervisor)
                else:
                    command = [sys.executable, "-I", "-S", str(Path(__file__).resolve()), *supervisor]
                super().__init__(command, pass_fds=(child.fileno(),), **kwargs)
            reply = self._channel.recv(5)
            if reply[:1] == b"W" and len(reply) == 5:
                self.wait()
                raise RuntimeError(wine_prefix_busy(int.from_bytes(reply[1:], "big", signed=True)))
            if reply != b"S":
                self.wait()
                raise RuntimeError("The game could not start under process supervision.")
        except BaseException:
            self._channel.close()
            raise

    def running_or_unknown(self) -> bool:
        # Called under the tracker's lock. Never infer completion from
        # supervisor death or a successful signal submission.
        status = self.poll()
        if status is None:
            return True
        if self._channel.fileno() >= 0:
            with self._channel:
                try:
                    packet = self._channel.recv(6, socket.MSG_DONTWAIT)
                except OSError:
                    return True
                if status == 0 and len(packet) == 5 and packet[:1] == b"D":
                    self.leader_code = int.from_bytes(packet[1:], "big", signed=True)
                    self.confirmed = True
        return not self.confirmed


def wine_prefix_busy(pid: int) -> str:
    """Why a Wine session was not started, in the person's words."""
    who = f"process {pid}" if pid > 0 else "a program Pythia cannot see"
    return (
        f"This game's Wine prefix is still in use by another Wine program ({who}). "
        "Close it, or wait for it to finish, then start the game again."
    )


if __name__ == "__main__":
    with socket.socket(fileno=int(sys.argv[1])) as control:
        sys.exit(_supervise(control, sys.argv[3:], sys.argv[2]))
