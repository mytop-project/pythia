"""Linux runner launch lifetime. Only the supervised tree is covered.

Run in an isolated interpreter so adopting or waiting for children cannot
interfere with other games, the UI or subprocesses in the parent.
"""

import ctypes
import os
import signal
import socket
import subprocess
import sys
from pathlib import Path

_SET_CHILD_SUBREAPER = 36
_WALL = 0x40000000  # Include clone children with nonstandard exit signals.


def _supervise(channel: socket.socket, command: list[str]) -> int:
    libc = ctypes.CDLL(None, use_errno=True)
    if libc.prctl(_SET_CHILD_SUBREAPER, 1, 0, 0, 0):
        return 125
    signal.signal(signal.SIGCHLD, signal.SIG_DFL)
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
            try:
                channel.sendall(b"D" + child.returncode.to_bytes(4, "big", signed=True))
            except OSError:
                return 125
            return 0
        if pid == child.pid and (os.WIFEXITED(status) or os.WIFSIGNALED(status)):
            child.returncode = os.waitstatus_to_exitcode(status)


class RunnerOwner(subprocess.Popen):
    """One exact local game and one private channel per launch, never a save lease."""

    def __init__(self, game_id: str, via: str, args: list[str], **kwargs):
        self.game_id = game_id
        self.via = via
        self.confirmed = False
        self.leader_code = None
        self._channel, child = socket.socketpair(socket.AF_UNIX, socket.SOCK_SEQPACKET)
        try:
            with child:
                command = [sys.executable, "-I", "-S", str(Path(__file__).resolve()), str(child.fileno()), *args]
                super().__init__(command, pass_fds=(child.fileno(),), **kwargs)
            if self._channel.recv(2) != b"S":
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


if __name__ == "__main__":
    with socket.socket(fileno=int(sys.argv[1])) as control:
        sys.exit(_supervise(control, sys.argv[2:]))
