"""Generate the nonpublishing native host package profile from the normal package.

The modern stock PipeWire client requires a different tested build baseline.
Do not silently raise the requirements of the ordinary lightweight package.
"""

from pathlib import Path

import yaml


def host_config(base: dict) -> dict:
    """Amend only the runtime dependency lists for the qualified host profile."""
    config = dict(base)
    overrides = dict(base["overrides"])
    config["overrides"] = overrides
    for packager, old, new, deps in (
        (
            "deb",
            "libc6 (>= 2.35)",
            "libc6 (>= 2.39)",
            [
                "libpulse0",
                "libpipewire-0.3-0t64 (>= 1.0.5) | libpipewire-0.3-0 (>= 1.0.5)",
                "libpam0g",
                "libgssapi-krb5-2",
            ],
        ),
        ("rpm", "glibc >= 2.35", "glibc >= 2.39", ["pulseaudio-libs", "pipewire-libs >= 1.0.5", "pam", "krb5-libs"]),
    ):
        override = dict(overrides[packager])
        previous = override["depends"]
        if previous.count(old) != 1:
            raise ValueError(f"The normal {packager} libc requirement changed; qualify the host baseline again.")
        override["depends"] = [new if item == old else item for item in previous] + deps
        overrides[packager] = override
    return config


if __name__ == "__main__":
    base = yaml.safe_load(Path(__file__).with_name("nfpm.yaml").read_text(encoding="utf-8"))
    print(yaml.safe_dump(host_config(base), sort_keys=False), end="")
