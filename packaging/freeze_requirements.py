"""Prints the dependencies a standalone build installs, one per line, from pyproject.toml.

The standalone builds (packaging/pyinstaller/pythia.spec) leave out optional
GTK and D-Bus bindings that require system libraries. Environment markers are passed through for pip
to evaluate on the building system.

Usage: python packaging/freeze_requirements.py > requirements.txt
"""

import sys
from pathlib import Path

import tomllib

LEFT_OUT = {"pygobject", "dbus-python"}


def main() -> int:
    data = tomllib.loads((Path(__file__).resolve().parent.parent / "pyproject.toml").read_text("utf-8"))
    project = data["project"]
    requirements = list(project["dependencies"])
    for requirement in requirements:
        name = requirement.split(";")[0].strip().split("[")[0]
        for sep in "<>=!~ ":
            name = name.split(sep)[0]
        if name.lower() not in LEFT_OUT:
            sys.stdout.write(requirement + "\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
