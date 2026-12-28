#!/usr/bin/env python3
"""Builds pythia._native (native/) with cargo for meson, and puts the module
where meson installs it from.

usage: build_native.py SOURCE_ROOT OUTPUT [--linux-host]

OUTPUT is the module's file (_native.abi3.so; _native.pyd on Windows). Cargo's
own output goes beside it, under native-target/. Cargo runs in native/, so a
source package with the crates vendored there (native/.cargo/config.toml, as
the PPA build makes it) builds without a network.
"""

import argparse
import os
import shutil
import subprocess
import sys


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source_root")
    parser.add_argument("output")
    parser.add_argument("--linux-host", action="store_true", help="opt in to the native Linux Windowcast host")
    options = parser.parse_args()
    if options.linux_host and sys.platform != "linux":
        parser.error("the Linux Windowcast host profile is only available on Linux")
    source_root, output = options.source_root, options.output
    target_dir = os.path.abspath(os.path.join(os.path.dirname(output), "native-target"))
    native = os.path.join(source_root, "native")
    command = ["cargo", "build", "--release", "--locked", "--target-dir", target_dir]
    if options.linux_host:
        command.extend(["--features", "linux-host"])
    subprocess.run(command, cwd=native, check=True)
    built = {"win32": "_native.dll", "darwin": "lib_native.dylib"}.get(sys.platform, "lib_native.so")
    shutil.copyfile(os.path.join(target_dir, "release", built), output)
    return 0


if __name__ == "__main__":
    sys.exit(main())
