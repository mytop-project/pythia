"""Select the existing Rust host feature only for explicitly requested Linux builds."""

import os
import sys

from setuptools import setup
from setuptools_rust import Binding, RustExtension

linux_host = os.environ.get("PYTHIA_LINUX_HOST") == "1"
if linux_host and sys.platform != "linux":
    raise RuntimeError("PYTHIA_LINUX_HOST is supported only for Linux builds")

setup(
    rust_extensions=[
        RustExtension(
            target="pythia._native",
            path="native/Cargo.toml",
            binding=Binding.PyO3,
            py_limited_api="cp310",
            features=["linux-host"] if linux_host else [],
            args=["--locked"] if linux_host else [],
        )
    ],
)
