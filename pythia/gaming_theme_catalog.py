"""Read the desktop entries from ES-DE's community theme index."""

import hashlib
import json
import os
import subprocess
from pathlib import Path
from tempfile import NamedTemporaryFile, TemporaryDirectory
from time import time
from urllib.parse import quote, urlsplit
from urllib.request import urlopen
from xml.etree import ElementTree

from pythia.ipc.results import GamingThemeCatalogEntry
from pythia.util.desktop_open import desktop_process_environment

_INDEX_ROOT = "https://gitlab.com/es-de/themes/themes-list/-/raw/master/"
_MAX_INDEX_BYTES = 4 * 1024 * 1024
_MAX_PREVIEW_BYTES = 4 * 1024 * 1024
_MAX_THEME_XML_BYTES = 4 * 1024 * 1024
_INDEX_MAX_AGE = 7 * 24 * 60 * 60


def _https(value: str) -> bool:
    try:
        parsed = urlsplit(value)
        return parsed.scheme == "https" and bool(parsed.hostname) and parsed.username is None
    except ValueError:
        return False


def _preview_url(screenshots: object) -> str:
    if not isinstance(screenshots, list):
        return ""
    for screenshot in screenshots:
        image = screenshot.get("image") if isinstance(screenshot, dict) else None
        if not isinstance(image, str) or not image:
            continue
        if _https(image):
            return image
        parts = image.split("/")
        if all(part and part not in (".", "..") for part in parts) and ":" not in image:
            return _INDEX_ROOT + "/".join(quote(part, safe="") for part in parts)
    return ""


def _theme_file(destination: Path, theme_id: str) -> Path:
    return destination / hashlib.sha256(theme_id.encode()).hexdigest() / "theme.xml"


def _installed(theme: Path) -> bool:
    return not theme.parent.is_symlink() and theme.is_file() and not theme.is_symlink()


def _desktop_entries(data: bytes) -> list:
    if len(data) > _MAX_INDEX_BYTES:
        raise ValueError("The community theme index is too large.")
    document = json.loads(data)
    if not isinstance(document, dict) or not isinstance(document.get("themes"), list):
        raise ValueError("The community theme index has no desktop theme list.")
    return document["themes"]


def _save_cache_file(cache: Path, data: bytes) -> None:
    cache.parent.mkdir(parents=True, exist_ok=True)
    with NamedTemporaryFile(dir=cache.parent, delete=False) as output:
        pending = Path(output.name)
        try:
            output.write(data)
            output.close()
            pending.replace(cache)
        finally:
            pending.unlink(missing_ok=True)


def _read_index(cache: Path | None) -> list:
    cached = None
    if cache is not None:
        try:
            with cache.open("rb") as handle:
                cached = _desktop_entries(handle.read(_MAX_INDEX_BYTES + 1))
            if time() - cache.stat().st_mtime < _INDEX_MAX_AGE:
                return cached
        except (OSError, ValueError):
            pass
    try:
        with urlopen(_INDEX_ROOT + "themes.json", timeout=15) as response:
            data = response.read(_MAX_INDEX_BYTES + 1)
        entries = _desktop_entries(data)
    except (OSError, ValueError):
        if cached is not None:
            return cached
        raise
    if cache is not None:
        try:
            _save_cache_file(cache, data)
        except OSError:
            pass  # A read-only cache should not hide the fetched catalog.
    return entries


def read(destination: Path | None = None, cache: Path | None = None) -> list[GamingThemeCatalogEntry]:
    entries: dict[str, GamingThemeCatalogEntry] = {}
    for item in _read_index(cache):
        if not isinstance(item, dict):
            continue
        name, key, url = (item.get(field) for field in ("name", "reponame", "url"))
        if not isinstance(name, str) or not name.strip() or not isinstance(key, str) or not key.strip():
            continue
        if not isinstance(url, str) or not _https(url):
            continue
        author = item.get("author")
        theme = _theme_file(destination, key) if destination is not None else None
        entries.setdefault(
            key,
            {
                "id": key,
                "name": name,
                "url": url,
                "author": author if isinstance(author, str) else "",
                "deprecated": item.get("deprecated") is True,
                "preview_url": _preview_url(item.get("screenshots")),
                "installed_path": str(theme) if theme is not None and _installed(theme) else None,
            },
        )
    return list(entries.values())


def preview(theme_id: str, cache: Path) -> Path | None:
    """Cache a catalog screenshot locally and return its path for the native image loader."""
    entry = next((entry for entry in read(cache=cache) if entry["id"] == theme_id), None)
    if entry is None or not entry["preview_url"]:
        return None
    url = entry["preview_url"]
    key = hashlib.sha256(url.encode()).hexdigest()
    directory = cache.parent / "gaming-theme-previews"
    for extension in ("png", "jpg", "webp"):
        cached = directory / f"{key}.{extension}"
        if cached.is_file():
            return cached
    with urlopen(url, timeout=15) as response:
        data = response.read(_MAX_PREVIEW_BYTES + 1)
    if len(data) > _MAX_PREVIEW_BYTES:
        return None
    if data.startswith(b"\x89PNG\r\n\x1a\n"):
        extension = "png"
    elif data.startswith(b"\xff\xd8\xff"):
        extension = "jpg"
    elif data.startswith(b"RIFF") and data[8:12] == b"WEBP":
        extension = "webp"
    else:
        return None
    path = directory / f"{key}.{extension}"
    _save_cache_file(path, data)
    return path


class _ThemeXml(ElementTree.TreeBuilder):
    def doctype(self, name: str, pubid: str | None, system: str | None) -> None:
        raise ValueError("ES-DE theme files must not declare a document type.")


def _validate_theme(checkout: Path) -> None:
    theme = checkout / "theme.xml"
    if not theme.is_file() or any(path.is_symlink() for path in checkout.rglob("*")):
        raise ValueError("The download does not contain a supported ES-DE theme.")
    with theme.open("rb") as handle:
        data = handle.read(_MAX_THEME_XML_BYTES + 1)
    if len(data) > _MAX_THEME_XML_BYTES:
        raise ValueError("The downloaded theme file is too large.")
    try:
        root = ElementTree.fromstring(data, parser=ElementTree.XMLParser(target=_ThemeXml()))
    except ElementTree.ParseError as ex:
        raise ValueError("The downloaded theme file is not valid XML.") from ex
    if root.tag != "theme":
        raise ValueError("The download does not contain a supported ES-DE theme.")


def install(theme_id: str, destination: Path, cache: Path | None = None) -> Path:
    """Install a catalog entry in a private directory, publishing it only when complete."""
    theme = _theme_file(destination, theme_id)
    if _installed(theme):
        return theme
    target = theme.parent
    if target.exists() or target.is_symlink():
        raise ValueError("The theme destination already exists.")
    entry = next((entry for entry in read(cache=cache) if entry["id"] == theme_id), None)
    if entry is None:
        raise ValueError("This theme is no longer in the catalog.")
    destination.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(prefix=".install-", dir=destination) as staging:
        checkout = Path(staging) / "theme"
        environment = dict(
            desktop_process_environment(),
            GIT_TERMINAL_PROMPT="0",
            GIT_CONFIG_NOSYSTEM="1",
            GIT_CONFIG_GLOBAL=os.devnull,
        )
        try:
            subprocess.run(
                [
                    "git",
                    "-c",
                    "protocol.allow=never",
                    "-c",
                    "protocol.https.allow=always",
                    "-c",
                    f"core.hooksPath={os.devnull}",
                    "clone",
                    "--depth=1",
                    "--",
                    entry["url"],
                    str(checkout),
                ],
                env=environment,
                check=True,
                timeout=120,
                stdin=subprocess.DEVNULL,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
        except FileNotFoundError as ex:
            raise ValueError("Git is required to download community themes.") from ex
        _validate_theme(checkout)
        try:
            checkout.rename(target)
        except OSError:
            if not _installed(theme):
                raise
            # Another request finished this theme while the download was in progress.
    return theme
