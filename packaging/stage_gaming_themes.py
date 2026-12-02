"""Stage the pinned Gaming Mode themes beside a packaged native frontend."""

import argparse
from pathlib import Path
from shutil import copytree


THEMES = ("decaffe-es-de", "slate-es-de")
SOURCE = (
    Path(__file__).resolve().parents[1]
    / "ui-native/vendor/mytop-ui/gaming-ui/src/main/assets/themes"
)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("frontend_dir", type=Path, help="Directory containing the packaged native frontend")
    destination = parser.parse_args().frontend_dir / "themes"

    sources = [SOURCE / name for name in THEMES]
    for source in sources:
        if not (source / "theme.xml").is_file():
            parser.error(f"Missing pinned theme at {source}. Initialize the mytop-ui submodule first.")

    for source in sources:
        copytree(source, destination / source.name, dirs_exist_ok=True)


if __name__ == "__main__":
    main()
