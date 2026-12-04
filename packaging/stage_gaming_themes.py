"""Stage the pinned Gaming Mode themes and interface cues beside a packaged native frontend."""

import argparse
from pathlib import Path
from shutil import copytree


THEMES = ("decaffe-es-de", "slate-es-de")
SOURCE = (
    Path(__file__).resolve().parents[1]
    / "ui-native/vendor/mytop-ui/gaming-ui/src/main/assets"
)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("frontend_dir", type=Path, help="Directory containing the packaged native frontend")
    frontend = parser.parse_args().frontend_dir

    sources = [SOURCE / "themes" / name for name in THEMES]
    for source in sources:
        if not (source / "theme.xml").is_file():
            parser.error(f"Missing pinned theme at {source}. Initialize the mytop-ui submodule first.")

    sounds = SOURCE / "ui-sounds"
    if not sounds.is_dir() or not any(sounds.glob("*.wav")):
        parser.error(f"Missing pinned interface cues at {sounds}. Initialize the mytop-ui submodule first.")

    for source in sources:
        copytree(source, frontend / "themes" / source.name, dirs_exist_ok=True)
    copytree(sounds, frontend / "ui-sounds", dirs_exist_ok=True)


if __name__ == "__main__":
    main()
