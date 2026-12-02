"""The interfaces a gaming front end reads and drives Pythia through (mytop-project/tracker#920, step 1: the
interface list for library, launch, input, theme storage and settings).

The shared Gaming UI is one component for Android and desktop. It reaches the library, starts and ends games, reads
the pad, stores its theme and keeps its settings through these interfaces, never through the modules behind them.
Pythia answers each one with the code it already has: ``PythiaLibrary`` is ``pythia.gaming_api``,
``PythiaLauncher`` is ``pythia.play`` and ``pythia.running``, ``pythia.pad.PadReader`` is a ``PadSource``,
``PaletteThemes`` is the stored palette of ``pythia.ui.theme`` and ``PythiaShellSettings`` is ``pythia.start_shell``. Nothing here adds a
behaviour; the Backend (``pythia.ui.backend``) calls through a ``GamingServices``, so a test, or another front end,
can answer any one of them differently.

A value Pythia does not have is absent, or an ``unavailable`` answer with its reason; nothing is made up.
"""

from collections.abc import Callable
from dataclasses import dataclass, field
from typing import Any, Protocol, runtime_checkable


@runtime_checkable
class LibraryCatalog(Protocol):
    """The library as cards for lists, a detail for a page, and art."""

    def cards(self, records: list[dict], system_uuid: str) -> list[dict]: ...

    def version(self, cards: list[dict]) -> str: ...

    def systems(self, cards: list[dict]) -> list[dict]: ...

    def detail(self, game: dict, system_uuid: str) -> dict: ...

    def art_list(self, entries: list[dict]) -> dict: ...

    def art(self, entries: list[dict], role: str) -> dict: ...

    def art_bytes(self, entries: list[dict], role: str, offset: int, length: int) -> dict: ...

    def art_path(self, entries: list[dict], role: str) -> tuple[Any, str | None]: ...

    def cover_thumbnail(self, path: Any, version: tuple[int, int, int]) -> bytes | None: ...


@runtime_checkable
class GameLauncher(Protocol):
    """Play, Install and Update for a game page, and the games that are running."""

    def state(self, game_id: str, entries: list[dict] | None) -> dict: ...

    def play(self, game_id: str, entries: list[dict] | None) -> dict: ...

    def choices(self, game_id: str) -> dict: ...

    def set_choice(self, game_id: str, exe: str, via: str) -> dict: ...

    def running(self) -> list[dict]: ...

    def is_running(self, game_id: str) -> bool: ...

    def quit(self, game_id: str) -> bool: ...

    def why_not_quit(self, game_id: str) -> str: ...

    def subscribe(self, callback: Callable[[str, dict], None]) -> None: ...


@runtime_checkable
class PadSource(Protocol):
    """Controller presses, named as the shared pad model names them (a, b, x, y, l1, r1, l2, r2, start, select,
    up, down, left, right). ``problem`` is why they are not read, or None. ``pythia.pad.PadReader`` is Pythia's."""

    problem: str | None

    def start(self) -> bool: ...

    def pads(self) -> list[dict]: ...


@runtime_checkable
class ThemeStore(Protocol):
    """The themes a front end can draw with and which one is kept. ``kind`` says what a theme is, so a front end
    that reads another kind (ES-DE themes) can tell, and a store with none returns an empty list, never a made-up
    one."""

    def themes(self) -> list[dict]: ...

    def current(self) -> str: ...

    def select(self, name: str) -> bool: ...


@runtime_checkable
class ShellSettings(Protocol):
    """Which shell the front end starts in and whether this computer is a handheld."""

    def device(self) -> dict: ...

    def start_in(self) -> str: ...

    def set_start_in(self, value: str) -> None: ...

    def remember(self, shell: str) -> None: ...

    def initial_shell(self, device: dict | None = None) -> str: ...


# ---- Pythia's answers --------------------------------------------------------------------------------------------


class PythiaLibrary:
    def cards(self, records, system_uuid):
        from pythia import gaming_api  # noqa: PLC0415

        return gaming_api.cards(records, system_uuid)

    def version(self, cards):
        from pythia import gaming_api  # noqa: PLC0415

        return gaming_api.version(cards)

    def systems(self, cards):
        from pythia import gaming_api  # noqa: PLC0415

        return gaming_api.systems(cards)

    def detail(self, game, system_uuid):
        from pythia import gaming_api  # noqa: PLC0415

        return gaming_api.detail(game, system_uuid)

    def art_list(self, entries):
        from pythia import gaming_api  # noqa: PLC0415

        return gaming_api.art_list(entries)

    def art(self, entries, role):
        from pythia import gaming_api  # noqa: PLC0415

        return gaming_api.art(entries, role)

    def art_bytes(self, entries, role, offset, length):
        from pythia import gaming_api  # noqa: PLC0415

        return gaming_api.art_bytes(entries, role, offset, length)

    def art_path(self, entries, role):
        from pythia import gaming_api  # noqa: PLC0415

        return gaming_api.art_path(entries, role)

    def cover_thumbnail(self, path, version):
        from pythia import gaming_api  # noqa: PLC0415

        return gaming_api.cover_thumbnail(path, version)


class PythiaLauncher:
    def state(self, game_id, entries):
        from pythia import play  # noqa: PLC0415

        return play.state(game_id, entries)

    def play(self, game_id, entries):
        from pythia import play  # noqa: PLC0415

        return play.play(game_id, entries)

    def choices(self, game_id):
        from pythia import play  # noqa: PLC0415

        return play.launch_choices(game_id)

    def set_choice(self, game_id, exe, via):
        from pythia import play  # noqa: PLC0415

        return play.set_launch(game_id, exe, via)

    def running(self):
        from pythia import running  # noqa: PLC0415

        return running.TRACKER.games()

    def is_running(self, game_id):
        from pythia import running  # noqa: PLC0415

        return running.TRACKER.is_running(game_id)

    def quit(self, game_id):
        from pythia import running  # noqa: PLC0415

        return running.TRACKER.quit(game_id)

    def why_not_quit(self, game_id):
        from pythia import running  # noqa: PLC0415

        return running.TRACKER.why_not(game_id)

    def subscribe(self, callback):
        from pythia import running  # noqa: PLC0415

        running.TRACKER.subscribe(callback)


class PaletteThemes:
    """Pythia's own palettes (``pythia.ui.theme``): Ink & Amber, Parchment, Slate & Cobalt. The stored choice is the
    ``ui_theme`` setting. There are no ES-DE themes in Pythia's store yet, so none are listed."""

    KIND = "palette"

    def themes(self):
        from pythia.ui import theme  # noqa: PLC0415

        return [{"name": n, "label": theme.palette_label(n), "kind": self.KIND} for n in theme.available_palettes()]

    def current(self):
        from pythia.ui import theme  # noqa: PLC0415

        return theme.get_palette_name()

    def select(self, name):
        from pythia.ui import theme  # noqa: PLC0415

        if name not in theme.available_palettes():
            return False
        theme.set_palette_name(name)
        return True


class PythiaShellSettings:
    def device(self):
        from pythia import start_shell  # noqa: PLC0415

        return start_shell.detect()

    def start_in(self):
        from pythia import start_shell  # noqa: PLC0415

        return start_shell.start_in()

    def set_start_in(self, value):
        from pythia import start_shell  # noqa: PLC0415

        start_shell.set_start_in(value)

    def remember(self, shell):
        from pythia import start_shell  # noqa: PLC0415

        start_shell.remember(shell)

    def initial_shell(self, device=None):
        from pythia import start_shell  # noqa: PLC0415

        return start_shell.initial_shell(device)


@dataclass
class GamingServices:
    """What the Backend reads and drives. Each is Pythia's own unless one is given."""

    library: LibraryCatalog = field(default_factory=PythiaLibrary)
    launcher: GameLauncher = field(default_factory=PythiaLauncher)
    themes: ThemeStore = field(default_factory=PaletteThemes)
    shell: ShellSettings = field(default_factory=PythiaShellSettings)
