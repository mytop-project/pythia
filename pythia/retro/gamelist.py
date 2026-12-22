"""ES-DE's and EmulationStation's ``gamelist.xml``, and ES-DE's downloaded media, read as a scan source.

A gamelist lists a system's games by ``path`` (``./Chrono Trigger (USA).sfc``, relative to the system's ROM folder)
with what a scraper found: name, desc, image, thumbnail, marquee, video, fanart, screenshot, rating (0 to 1),
releasedate (``19950311T000000``), developer, publisher, genre, players, favorite, hidden, playcount and
lastplayed. ES-DE keeps its scraped media apart, in ``downloaded_media/<system>/<kind>/<ROM path>.<ext>``.

Gamelists are hand-edited and scraper-written, so a bad one is read as far as it goes: an unreadable file is no
games, characters XML does not allow and bare ``&`` are mended, and when it still is not XML, each ``<game>`` is
read on its own with a pattern. Reading one never fails a scan.
"""

import datetime
import html
import re
import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Any

from pythia.retro import esde
from pythia.util.log import logger

TEXT_FIELDS = ("name", "desc", "developer", "publisher", "genre", "players")
MEDIA_FIELDS = ("image", "thumbnail", "marquee", "video", "fanart", "screenshot", "titleshot", "cover", "manual")
FIELDS = ("path", *TEXT_FIELDS, *MEDIA_FIELDS, "rating", "releasedate", "favorite", "hidden", "playcount", "lastplayed")
# ES-DE's downloaded_media folders, as the art roles Pythia shows.
DOWNLOADED_MEDIA = {
    "covers": "cover",
    "marquees": "logo",
    "fanart": "background",
    "screenshots": "screenshot",
    "titlescreens": "titlescreen",
    "videos": "video",
}
MEDIA_SUFFIXES = (".png", ".jpg", ".jpeg", ".webp", ".gif", ".mp4", ".mkv", ".webm")
_BAD_CHARS = re.compile(r"[\x00-\x08\x0b\x0c\x0e-\x1f]")
_BARE_AMP = re.compile(r"&(?!(?:#\d+|#x[0-9a-fA-F]+|[A-Za-z][A-Za-z0-9]*);)")
_GAME_BLOCK = re.compile(r"<(game|folder)\b[^>]*>(.*?)</\1\s*>", re.DOTALL | re.IGNORECASE)
_FIELD = re.compile(r"<([A-Za-z]+)\b[^>]*>(.*?)</\1\s*>", re.DOTALL)


def _games_of_tree(root: ET.Element) -> list[dict[str, str]]:
    games = []
    for node in root.iter():
        if node.tag not in ("game", "folder"):
            continue
        fields = {child.tag: (child.text or "").strip() for child in node if child.tag in FIELDS}
        if fields.get("path"):
            games.append(fields)
    return games


def _games_by_pattern(text: str) -> list[dict[str, str]]:
    games = []
    for block in _GAME_BLOCK.finditer(text):
        fields = {tag: html.unescape(value).strip() for tag, value in _FIELD.findall(block.group(2)) if tag in FIELDS}
        if fields.get("path"):
            games.append(fields)
    return games


def parse_text(text: str) -> list[dict[str, str]]:
    """The games of a gamelist's text, each the fields it has (``path`` always)."""
    for attempt in (text, _BARE_AMP.sub("&amp;", _BAD_CHARS.sub("", text))):
        try:
            return _games_of_tree(ET.fromstring(attempt))  # noqa: S314 -- the person's own gamelist, no entities
        except ET.ParseError:
            continue
    return _games_by_pattern(_BAD_CHARS.sub("", text))


def parse(path: Path | str) -> list[dict[str, str]]:
    """The games of a gamelist file; an unreadable file is none."""
    try:
        data = Path(path).read_bytes()
    except OSError as ex:
        logger.warning("Could not read %s: %s", path, ex)
        return []
    text = data.decode("utf-8", errors="replace").lstrip("\ufeff")
    games = parse_text(text)
    if not games and "<game" in text:
        logger.warning("No games could be read from %s", path)
    return games


def locations(system_folder: Path | str, system_id: str) -> list[Path]:
    """Where a system's gamelist may be: in its ROM folder, then in ES-DE's (or EmulationStation's) gamelists."""
    folder = Path(system_folder)
    found = [folder / "gamelist.xml"]
    for home in esde.esde_homes():
        found += [home / "gamelists" / folder.name / "gamelist.xml", home / "gamelists" / system_id / "gamelist.xml"]
    return list(dict.fromkeys(found))


def resolve(value: str, base: Path) -> Path:
    """A gamelist path (``./x``, ``~/x``, absolute, or ES-DE's ``%ROMPATH%/system/x``) as a file path."""
    value = value.strip().replace("\\", "/")
    if value.startswith("~"):
        return Path(value).expanduser()
    if value.startswith("%ROMPATH%"):
        return (base.parent / value[len("%ROMPATH%") :].lstrip("/")).resolve()
    path = Path(value)
    return path if path.is_absolute() else (base / value).resolve()


def _year(value: str) -> int | None:
    match = re.match(r"(\d{4})", value or "")
    year = int(match.group(1)) if match else 0
    return year if 1950 <= year <= 2100 else None


def _epoch(value: str) -> int | None:
    try:
        stamp = datetime.datetime.strptime(value.strip()[:15], "%Y%m%dT%H%M%S")
    except ValueError:
        return None
    return int(stamp.replace(tzinfo=datetime.timezone.utc).timestamp())


def _number(value: str, kind: type) -> Any:
    try:
        return kind(value)
    except (TypeError, ValueError):
        return None


def metadata(fields: dict[str, str], base: Path) -> dict[str, Any]:
    """One gamelist game as Pythia keeps it: text fields as given, ``year``, ``rating`` (0 to 1), ``favorite``,
    ``hidden``, ``playcount``, ``lastplayed`` (epoch seconds) and ``media`` (role -> file that exists)."""
    found: dict[str, Any] = {name: fields[name] for name in TEXT_FIELDS if fields.get(name)}
    if fields.get("releasedate"):
        found["year"] = _year(fields["releasedate"])
    rating = _number(fields.get("rating", ""), float)
    if rating is not None and 0 <= rating <= 1:
        found["rating"] = rating
    for flag in ("favorite", "hidden"):
        found[flag] = fields.get(flag, "").strip().lower() == "true"
    playcount = _number(fields.get("playcount", ""), int)
    if playcount:
        found["playcount"] = playcount
    if fields.get("lastplayed"):
        found["lastplayed"] = _epoch(fields["lastplayed"])
    media: dict[str, str] = {}
    roles = {"image": "cover", "cover": "cover", "thumbnail": "cover", "marquee": "logo", "fanart": "background"}
    roles |= {"screenshot": "screenshot", "titleshot": "titlescreen", "video": "video", "manual": "manual"}
    for name in MEDIA_FIELDS:
        if fields.get(name) and roles[name] not in media:
            path = resolve(fields[name], base)
            if path.is_file():
                media[roles[name]] = str(path)
    if media:
        found["media"] = media
    return {k: v for k, v in found.items() if v is not None}


def read_for_system(system_folder: Path | str, system_id: str) -> dict[str, dict[str, Any]]:
    """Every gamelist game of one system, by its ROM's resolved path; the first gamelist that names a ROM wins."""
    base = Path(system_folder)
    games: dict[str, dict[str, Any]] = {}
    for location in locations(base, system_id):
        if not location.is_file():
            continue
        for fields in parse(location):
            key = str(resolve(fields["path"], base))
            if key not in games:
                games[key] = metadata(fields, base)
    return games


def downloaded_media(system_folder: Path | str, system_id: str, rom: Path) -> dict[str, str]:
    """ES-DE's downloaded media of one ROM: role -> file."""
    base = Path(system_folder)
    try:
        relative = rom.resolve().relative_to(base.resolve())
    except ValueError:
        relative = Path(rom.name)
    stem = relative.with_suffix("") if rom.suffix else relative
    media: dict[str, str] = {}
    for home in esde.esde_homes():
        for system in dict.fromkeys((base.name, system_id)):
            root = home / "downloaded_media" / system
            if not root.is_dir():
                continue
            for folder, role in DOWNLOADED_MEDIA.items():
                if role in media:
                    continue
                for suffix in MEDIA_SUFFIXES:
                    candidate = root / folder / f"{stem}{suffix}"
                    if candidate.is_file():
                        media[role] = str(candidate)
                        break
    return media
