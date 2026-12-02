"""Steam app selection for a game represented by multiple library records."""


def normalize_appid(value: object) -> str | None:
    """Use the same positive ASCII ID for Steam URIs and observed running games."""
    text = str(value)
    if not text.isascii() or not text.isdecimal():
        return None
    return text.lstrip("0") or None


def steam_appid(entries: list[dict], own: dict | None = None) -> str | None:
    """Prefer a valid app ID from this computer's record."""
    sources = entries if own is None else [own, *entries]
    for entry in sources:
        for platform_id in entry.get("platform_ids") or []:
            if platform_id.get("platform") == "steam":
                appid = normalize_appid(platform_id.get("id"))
                if appid is not None:
                    return appid
    return None
