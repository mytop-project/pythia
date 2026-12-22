"""Hosted Linux smoke. Use Pythia's real IPC and native menu, with agent operations isolated."""
import csv
import io
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import time
from types import SimpleNamespace


def smoke(binary):
    from pythia import settings
    from pythia.database.schema import syncdb
    from pythia.droidtop import pair, store
    from pythia.ipc import host
    from pythia.ui.backend import Backend

    syncdb()
    settings.write_setting("pairing_network_explained", False)
    trace = []
    pocket = dict(id="a" * 64, name="Pocket", kind="handheld", fingerprint="AA11", trusted=True)
    desk = dict(id="b" * 64, name="Studio", kind="computer", fingerprint="BB22", trusted=True)
    pins = [pocket]
    remote = dict(id=desk["id"], name="Studio", address="127.0.0.1:47612", program="pythia")

    def offer():
        assert settings.read_bool_setting("pairing_network_explained", False)
        trace.append("offer")
        return dict(port=47612, name="Local")

    def pick(peer):
        assert peer == remote
        trace.append("pick")
        return SimpleNamespace(finish=lambda: dict(code="123456", name="Studio"))

    def confirm(code):
        assert code == "123456"

        def finish(same):
            trace.append("accept" if same else "reject")
            if same:
                pins.append(desk)
            return "Studio"

        return SimpleNamespace(finish=finish, cancel=lambda: None)

    def forget(peer):
        trace.append("forget")
        assert peer == desk["id"]
        pins.remove(desk)

    store.devices = lambda: pins.copy()
    store.unpair = forget
    pair.offer = offer
    pair.find = lambda: [remote]
    pair.stop = lambda: trace.append("stop")
    pair.compare_status = lambda: dict(state="offering")
    pair.prepare_pick = pick
    pair.prepare_confirm = confirm
    backend = Backend()
    server = host.start(backend)
    assert server
    window = subprocess.Popen([binary])
    try:
        def see(word, click=False):
            deadline = time.monotonic() + 45
            while time.monotonic() < deadline:
                assert window.poll() is None, "native client exited"
                time.sleep(0.6)
                subprocess.run(["import", "-window", "root", "devices.png"], check=True)
                data = subprocess.check_output(
                    ["tesseract", "devices.png", "stdout", "--psm", "11", "tsv"], text=True
                )
                rows = csv.DictReader(io.StringIO(data), delimiter="\t", quoting=csv.QUOTE_NONE)
                for row in sorted(rows, key=lambda r: int(r["top"]), reverse=word == "Forget"):
                    token = (row["text"] or "").strip(".,?!:").replace(chr(39), "’")
                    # The explanation also contains lowercase "codes match".
                    if word == "Codes" and token != word:
                        continue
                    if token.casefold() == word.casefold():
                        if click:
                            x, y = (int(row[k]) for k in ("left", "top"))
                            subprocess.run(["xdotool", "mousemove", str(x + 4), str(y + 5), "click", "1"], check=True)
                        return
            raise AssertionError((word, trace))

        see("Menu", True)
        see("Devices", True)
        see("Pocket")
        see("Pair", True)
        see("understand")
        assert not trace
        see("understand", True)
        see("Studio", True)
        see("123456")
        see("Codes", True)
        see("Pocket")
        assert "accept" in trace and trace[-1] == "stop"
        see("Studio", True)
        see("fingerprint")
        see("Forget", True)
        see("Windowcast")
        assert "forget" not in trace
        # The first occurrence of Forget is in the warning. Click the last one.
        see("Forget", True)
        see("Pocket")
        assert pins == [pocket] and trace.count("forget") == 1
        see("Pair", True)
        see("Studio")
        see("Cancel", True)
        see("Retry")
        see("Retry", True)
        see("Studio", True)
        see("123456")
        see("don’t", True)
        see("Rejected")
        assert "reject" in trace and pins == [pocket]
        print("Devices window smoke", trace)
    finally:
        window.terminate()
        window.wait(timeout=10)
        server.stop()


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as root:
        os.environ.update(PYTHIA_DATA_DIR=root, PYTHIA_DATADIR_OVERRIDE=str(Path(root) / "datadir"),
                          XDG_CONFIG_HOME=root + "/config", XDG_DATA_HOME=root + "/data",
                          XDG_CACHE_HOME=root + "/cache", XDG_STATE_HOME=root + "/state")
        smoke(sys.argv[1])
