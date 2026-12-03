"""Read the desktop entries from ES-DE's community theme index."""

import hashlib
import json
import os
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory
from urllib.parse import quote, urlsplit
from urllib.request import urlopen

from pythia.ipc.results import GamingThemeCatalogEntry

_INDEX_ROOT = "https://gitlab.com/es-de/themes/themes-list/-/raw/master/"
_MAX_INDEX_BYTES = 4 * 1024 * 1024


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


def read() -> list[GamingThemeCatalogEntry]:
    with urlopen(_INDEX_ROOT + "themes.json", timeout=15) as response:
        data = response.read(_MAX_INDEX_BYTES + 1)
    if len(data) > _MAX_INDEX_BYTES:
        raise ValueError("The community theme index is too large.")
    document = json.loads(data)
    if not isinstance(document, dict) or not isinstance(document.get("themes"), list):
        raise ValueError("The community theme index has no desktop theme list.")
    entries: dict[str, GamingThemeCatalogEntry] = {}
    for item in document["themes"]:
        if not isinstance(item, dict):
            continue
        name, key, url = (item.get(field) for field in ("name", "reponame", "url"))
        if not isinstance(name, str) or not name.strip() or not isinstance(key, str) or not key.strip():
            continue
        if not isinstance(url, str) or not _https(url):
            continue
        author = item.get("author")
        entries.setdefault(key, {
            "id": key,
            "name": name,
            "url": url,
            "author": author if isinstance(author, str) else "",
            "deprecated": item.get("deprecated") is True,
            "preview_url": _preview_url(item.get("screenshots")),
        })
    return list(entries.values())


def install(theme_id: str, destination: Path) -> Path:
    """Install a catalog entry in a private directory, publishing it only when complete."""
    entry = next((entry for entry in read() if entry["id"] == theme_id), None)
    if entry is None:
        raise ValueError("This theme is no longer in the catalog.")
    name = hashlib.sha256(theme_id.encode()).hexdigest()
    target = destination / name
    if target.exists() or target.is_symlink():
        theme = target / "theme.xml"
        if not target.is_symlink() and theme.is_file() and not theme.is_symlink():
            return theme
        raise ValueError("The theme destination already exists.")
    destination.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(prefix=".install-", dir=destination) as staging:
        checkout = Path(staging) / "theme"
        environment = dict(os.environ, GIT_TERMINAL_PROMPT="0", GIT_CONFIG_NOSYSTEM="1", GIT_CONFIG_GLOBAL=os.devnull)
        try:
            subprocess.run(
                ["git", "-c", "protocol.allow=never", "-c", "protocol.https.allow=always",
                 "-c", f"core.hooksPath={os.devnull}", "clone", "--depth=1", "--", entry["url"], str(checkout)],
                env=environment, check=True, timeout=120, stdin=subprocess.DEVNULL,
                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
            )
        except FileNotFoundError as ex:
            raise ValueError("Git is required to download community themes.") from ex
        if not (checkout / "theme.xml").is_file() or any(path.is_symlink() for path in checkout.rglob("*")):
            raise ValueError("The download does not contain a supported ES-DE theme.")
        checkout.rename(target)
    return target / "theme.xml"
