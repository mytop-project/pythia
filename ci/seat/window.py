"""Reuse the package smoke, instrumenting only its native child."""
import os
import runpy
import subprocess

launch = subprocess.Popen


def trace(args, *rest, **kwargs):
    if isinstance(args, list) and args[1:] == ["--smoke"]:
        print("Native executable", args[0], flush=True)
        if os.environ["CASE"] == "stack":
            args = ["gdb", "-nx", "-batch", "-return-child-result",
                    "-x", "/seat/pointer.gdb", "--args", *args]
        else:
            kwargs["env"] = dict(kwargs["env"], WAYLAND_DEBUG="1")
    return launch(args, *rest, **kwargs)


subprocess.Popen = trace
runpy.run_path("/ci/package_launch.py", run_name="__main__")
