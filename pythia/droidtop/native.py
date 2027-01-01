"""Loading ``pythia._native``, Pythia's droidtop side (``native/``).

It is built with Pythia (setuptools-rust, from droidtop-agent's crates) and
holds Pythia's droidtop state in its own folder, ``DATA_DIR/droidtop``. Its
refusals raise ``pythia._native.AgentError``, which is this package's
``AgentError``. A Pythia run from a source tree that was never built has no
such module: ``submodule()`` then raises an ``AgentError`` of this package's
own saying how to build it.
"""

import os
from types import ModuleType

from pythia import settings

BUILD_HINT = "build it with `pip install -e .` (it needs a Rust toolchain, 1.91 or newer)"
# The shared libraries the module links (mytop-project/tracker#1035, #1041): the names the system's loader gives
# when one is missing, and what a person is told then.
LIBRARY_HINTS = {
    "windowcast": "Pythia needs the Onii Rainbow Windowcast library 0.41 or newer. Update Onii Rainbow libraries.",
    "sync": "Pythia needs the Onii Rainbow sync library 0.6 or newer. Update Onii Rainbow libraries.",
    "net": "Pythia needs the Onii Rainbow net library 0.2 or newer. Update Onii Rainbow libraries.",
}
LIBRARY_HINT = LIBRARY_HINTS["windowcast"]


def _why_not_loaded(ex: ImportError) -> str:
    """Why ``pythia._native`` did not load, in words a screen can show. The module links the shared libraries
    libonii-windowcast, libonii-sync and libonii-net (mytop-project/tracker#1035): the module itself says when one
    is too old, and the system's loader names the file when one is missing."""
    text = str(ex)
    if "Onii Rainbow" in text:
        return text
    for name, hint in LIBRARY_HINTS.items():
        if f"onii-{name}" in text or f"onii_{name}" in text:
            return hint
    return f"Pythia's droidtop module is not built ({ex}); {BUILD_HINT}"


FOLDER = os.path.join(settings.DATA_DIR, "droidtop")

try:  # built with Pythia; missing only in a source tree that was never built
    from pythia import _native as _module  # type: ignore[attr-defined]

    _missing: str | None = None
except ImportError as ex:  # pragma: no cover - depends on the build
    _module = None
    _missing = _why_not_loaded(ex)

if _module is not None:
    AgentError = _module.AgentError
else:

    class AgentError(Exception):  # type: ignore[no-redef]
        """A droidtop call that was refused, in words a screen can show."""


_folder_named = False


def available() -> bool:
    return _module is not None


def why_unavailable() -> str | None:
    return _missing


def submodule(name: str) -> ModuleType:
    """``pythia._native.<name>`` over Pythia's droidtop folder, or AgentError
    saying why the module is missing."""
    global _folder_named
    if _module is None:
        raise AgentError(_missing or "Pythia's droidtop module is not built")
    if not _folder_named:
        _module.use_folder(path=FOLDER)
        _folder_named = True
    return getattr(_module, name)


def plain_path(path):
    """A Windows path as people write it: without the extended-length
    prefix (``\\\\?\\G:\\games`` is ``G:\\games``; ``\\\\?\\UNC\\server\\share`` is
    ``\\\\server\\share``) that the native side's canonical paths carry
    (mytop-project/tracker#538 retest S1, S2). Anything else is returned as it is."""
    if not isinstance(path, str):
        return path
    if path.startswith("\\\\?\\UNC\\"):
        return "\\\\" + path[8:]
    if path.startswith("\\\\?\\"):
        return path[4:]
    return path
