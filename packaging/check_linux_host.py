"""Assert the installed Linux native extension advertises its real host capability.

This uses a new disposable identity/state folder, no real account, no network
service, and no display capture. Pairing and desktop consent remain unchanged.
"""

import os
import sys
import tempfile
from pathlib import Path

if sys.platform != "linux":
    raise RuntimeError("Linux host qualification requires Linux")

with tempfile.TemporaryDirectory(prefix="pythia-linux-host-") as root:
    # The native module's own configured agent uses the supplied local path.
    # Neither the user's state nor the separate droidtop-agent is opened.
    fixture = Path(root)
    os.environ["DROIDTOP_AGENT_HOME"] = str(fixture / "computer")
    import pythia._native as native

    native.use_folder(fixture / "pythia")
    expected = os.environ.get("PYTHIA_LINUX_HOST") == "1"
    assert native.agent.supports_remote_play() == expected, (
        "Linux package has incorrect Windowcast game host capability"
    )
    assert native.agent.supports_desktop_watch() == expected, (
        "Linux package has incorrect Windowcast desktop host capability"
    )
    print(f"Linux native extension remote play and desktop watch: {expected}; no stream started.")
