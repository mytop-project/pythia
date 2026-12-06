"""Prints the dependencies a standalone build installs, one per line, from pyproject.toml.

The standalone builds (packaging/pyinstaller/pythia.spec) leave out PyGObject and dbus-python: Pythia's Qt
UI does not use them (GTK was removed on 2026-08-04 and every remaining import of them is optional), and
both need system libraries no frozen program can carry. Environment markers are passed through for pip
to evaluate on the building system.

Usage: python packaging/freeze_requirements.py > requirements.txt
"""

import os
import sys
from pathlib import Path

import tomllib

LEFT_OUT = {"pygobject", "dbus-python"}


def main() -> int:
    data = tomllib.loads((Path(__file__).resolve().parent.parent / "pyproject.toml").read_text("utf-8"))
    project = data["project"]
    requirements = list(project["dependencies"])
    default_qt_free = "0" if sys.platform == "darwin" else "1"
    qt_free = "--qt-free" in sys.argv[1:] or os.environ.get("PYTHIA_QT_FREE", default_qt_free) == "1"
    if not qt_free:
        requirements.extend(project["optional-dependencies"]["legacy-qt"])
    for requirement in requirements:
        name = requirement.split(";")[0].strip().split("[")[0]
        for sep in "<>=!~ ":
            name = name.split(sep)[0]
        if name.lower() not in LEFT_OUT:
            sys.stdout.write(requirement + "\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
