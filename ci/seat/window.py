"""Reuse the package smoke, instrumenting only its native child."""
import os
import runpy
import subprocess
import sys


def trace(args, *rest, **kwargs):
    if isinstance(args, list) and args[1:] == ["--smoke"]:
        print("Native executable", args[0], flush=True)
        if os.environ["CASE"] == "stack":
            args = ["gdb", "-nx", "-batch", "-return-child-result",
                    "-x", "/seat/pointer.gdb", "--args", *args]
        else:
            kwargs["env"] = dict(kwargs["env"], WAYLAND_DEBUG="1")
    return subprocess.Popen(args, *rest, **kwargs)


class SmokeProcesses:
    Popen = staticmethod(trace)

    def __getattr__(self, name):
        return getattr(subprocess, name)


# Keep subprocess.Popen a type for imports in the frozen backend. Only
# the smoke script should see the wrapper, including during main().
smoke = runpy.run_path("/ci/package_launch.py")
smoke["window"].__globals__["subprocess"] = SmokeProcesses()
sys.exit(smoke["main"]())
