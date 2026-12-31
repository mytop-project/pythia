"""Require evidence for each control on the same bound seat."""

import re
import sys
from pathlib import Path

mode, path = sys.argv[1:]
initial = set()
appeared = set()
requested = set()
for line in Path(path).read_text().splitlines():
    event = re.search(r"wl_seat[@#](\d+)\.(capabilities|get_pointer)\((\d*)", line)
    if not event:
        continue
    seat, action, bits = event.groups()
    if action == "get_pointer":
        if seat not in appeared:
            sys.exit(f"seat {seat} requested a pointer before advertising one")
        requested.add(seat)
    elif int(bits) & 1:
        if mode != "late" or seat not in initial:
            sys.exit(f"unexpected pointer on seat {seat}")
        appeared.add(seat)
    else:
        initial.add(seat)

if not initial:
    sys.exit("missing initial pointer-free seat")
if mode == "late" and not requested:
    sys.exit("missing same-seat pointer acquisition after capability change")
