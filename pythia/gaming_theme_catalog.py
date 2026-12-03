"""Read the desktop entries from ES-DE's community theme index."""

import json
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
