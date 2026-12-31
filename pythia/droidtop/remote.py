"""What other devices offer this computer (``pythia._native.remote``;
droidtop-agent docs/DESIGN.md section 20): browse a paired device's offered
games, copy one here, or ask that device to play one. The device decides
what it answers. Each call reaches the device over the network, so never
call one from the UI thread. Refusals raise AgentError."""

from pathlib import Path

from pythia.droidtop.native import AgentError, plain_path, submodule


def offered(device_id: str) -> dict:
    """What the paired device offers this computer: ``name``, ``offered``
    (``library``, ``saves``, ``launch``) and ``games`` (``key``, ``title``,
    ``platform``, ``version``, ``size``, ``marks``, ``accepted``)."""
    return submodule("remote").offered(device_id)


class CopyReceiptError(ValueError):
    """Native copy returned, but it cannot safely be added to the library."""


def _game_destination() -> tuple[Path, Path, int, int]:
    """The exact first local game folder and its current filesystem identity.

    Existing configured aliases are allowed, but must resolve to the same
    existing directory before and after the transfer. No fallback drive.
    """
    from pythia.droidtop import store

    folders = store.library_folders().get("games") or []
    if not folders:
        raise AgentError("Add a game folder under Library folders before copying a shared game.")
    selected = Path(plain_path(folders[0]))
    try:
        root = selected.resolve(strict=True)
        info = root.stat()
        if not selected.is_absolute() or not root.is_dir():
            raise ValueError("Not an absolute directory")
    except (OSError, RuntimeError, ValueError) as exc:
        raise AgentError("The selected game folder is unavailable. Reconnect its drive.") from exc
    return selected, root, info.st_dev, info.st_ino


def accept(device_id: str, key: str, title: str, progress: Path | None = None) -> dict:
    """Copies an offered game through the authenticated native agent.

    Validate the PC receipt before offering it to the local importer. ROM
    imports have their own console/file contract in rom_copy. The native
    agent remains responsible for authenticating and verifying bytes.
    """
    if key.startswith("rom:"):
        return submodule("remote").accept(device_id, key, title, progress=str(progress) if progress else None)

    from pythia.droidtop import store

    if not any(d.get("id") == device_id and d.get("trusted") for d in store.devices()):
        raise AgentError("Choose a trusted paired device.")
    destination = _game_destination()
    receipt = submodule("remote").accept(device_id, key, title, progress=str(progress) if progress else None)
    if not isinstance(receipt, dict) or receipt.get("from") != device_id or receipt.get("key") != key:
        raise CopyReceiptError("The copy receipt does not match the selected device and game.")
    try:
        current_destination = _game_destination()
    except AgentError as exc:
        raise CopyReceiptError(str(exc)) from exc
    if current_destination != destination:
        raise CopyReceiptError(
            "The selected game folder changed during copying. Review the copied files before importing."
        )
    folder = receipt.get("folder")
    if not isinstance(folder, str) or not folder:
        raise CopyReceiptError("The copy did not report a game folder.")
    path = Path(plain_path(folder))
    try:
        root = destination[1]
        if (
            not path.is_absolute()
            or not path.is_dir()
            or path.is_symlink()
            or path.parent.resolve(strict=True) != root
            or path.resolve(strict=True) != root / path.name
        ):
            raise ValueError("Not a direct child of the selected game folder")
    except (OSError, RuntimeError, ValueError) as exc:
        raise CopyReceiptError(
            "The copied game is not in the selected library folder. Review the copied files."
        ) from exc
    return receipt


def play_on(device_id: str, key: str, title: str) -> dict:
    """Asks the device to start the game there and stream it: ``result``
    (``started``, with ``stream``; ``not_allowed``, ``unknown_game``,
    ``steam_not_running``, ``failed`` with ``message``)."""
    return submodule("remote").play_on(device_id, key, title)


def accepted() -> list[dict]:
    """The games this computer accepted from other devices, newest first."""
    return submodule("remote").accepted()


# What play_on's answers mean, in the page's words.
PLAY_SAID = {
    "started": "Started there.",
    "not_allowed": "That device does not let this computer start games there. It can allow it on its own Devices page.",
    "unknown_game": "That device does not have that game installed.",
    "steam_not_running": "Steam is not running on that device.",
}


def play_said(outcome: dict) -> tuple[bool, str]:
    """Whether the game started, and what to say."""
    result = outcome.get("result") or ""
    if result == "started":
        stream = outcome.get("stream")
        return True, f"Started there; it streams through {stream}." if stream else "Started there."
    if result == "failed":
        return False, f"It could not start there: {outcome.get('message') or 'no reason given'}."
    return False, PLAY_SAID.get(result, f"That device answered {result}.")
