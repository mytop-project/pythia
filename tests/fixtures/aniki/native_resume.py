"""Disposable native loopback-only Aniki/Fibrewall qualification, no real credentials."""

import hashlib
import http.server
import os
import ssl
import subprocess
import sys
import tempfile
import threading
import time
from dataclasses import replace
from pathlib import Path

from pythia.aniki_jobs import AnikiJobRequest
from pythia.util.aniki_driver import GuardedAnikiDriver, ResolvedTransfer
from pythia.util.aniki_transfer import (
    ANIKI_SOURCE,
    FIBREWALL_SOURCE_MANIFEST,
    AnikiExecutable,
    GuardedProcess,
    NativeStatusPipe,
    PackageArtifact,
    TransferError,
)

assert set(os.listdir("/sys/class/net")) == {"lo"}
root = Path(tempfile.mkdtemp(prefix="guard-fixture-"))
stage = root / "staging"
stage.mkdir(mode=0o700)
ca = root / "ca.pem"
key = root / "leaf.key"
leaf = root / "leaf.pem"


def tls(*args):
    subprocess.run(["openssl", *args], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


tls(
    "req",
    "-x509",
    "-newkey",
    "rsa:2048",
    "-nodes",
    "-days",
    "1",
    "-subj",
    "/CN=Guard fixture CA",
    "-keyout",
    str(root / "ca.key"),
    "-out",
    str(ca),
    "-addext",
    "basicConstraints=critical,CA:TRUE",
    "-addext",
    "keyUsage=critical,keyCertSign,cRLSign",
)
tls(
    "req",
    "-newkey",
    "rsa:2048",
    "-nodes",
    "-subj",
    "/CN=127.0.0.1",
    "-keyout",
    str(key),
    "-out",
    str(root / "leaf.csr"),
)
(root / "leaf.ext").write_text(
    "subjectAltName=IP:127.0.0.1\nextendedKeyUsage=serverAuth\nkeyUsage=digitalSignature,keyEncipherment\n"
)
tls(
    "x509",
    "-req",
    "-in",
    str(root / "leaf.csr"),
    "-CA",
    str(ca),
    "-CAkey",
    str(root / "ca.key"),
    "-CAcreateserial",
    "-days",
    "1",
    "-extfile",
    str(root / "leaf.ext"),
    "-out",
    str(leaf),
)
body = bytes(range(256)) * 32768
sent = threading.Event()
ranges = []
hits = []


class Handler(http.server.BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_GET(self):
        hits.append(self.path)
        if self.path == "/redirect":
            self.send_response(302)
            self.send_header("Location", f"https://127.0.0.1:{port}/file")
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        start = 0
        end = len(body) - 1
        rang = self.headers.get("Range")
        if rang:
            a, b = rang.removeprefix("bytes=").split("-")
            start = int(a)
            end = int(b) if b else end
        ranges.append((start, end))
        self.send_response(206 if rang else 200)
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Length", str(end - start + 1))
        if rang:
            self.send_header("Content-Range", f"bytes {start}-{end}/{len(body)}")
        self.end_headers()
        try:
            for offset in range(start, end + 1, 16384):
                self.wfile.write(body[offset : min(offset + 16384, end + 1)])
                self.wfile.flush()
                if offset - start >= 1024 * 1024:
                    sent.set()
                time.sleep(0.006)
        except (BrokenPipeError, ConnectionResetError, ssl.SSLError):
            pass


server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
context.load_cert_chain(leaf, key)
server.socket = context.wrap_socket(server.socket, server_side=True)
threading.Thread(target=server.serve_forever, daemon=True).start()
port = server.server_address[1]


def digest(p):
    return hashlib.sha256(Path(p).read_bytes()).hexdigest()


def artifact(role, path):
    return PackageArtifact(role, Path(path), digest(path))


status_mode = "--native-status" in sys.argv
paths = {
    "engine": "/lab/installed/bin/aria2c",
    "libaria2": "/lab/installed/lib/libaria2.so.0.0.0",
    "launcher": "/tmp/loopback-launcher",
    "sbx_exec": "/lab/sbx-build/sbx-exec",
    "sbx_child": "/lab/sbx-build/libsbx_child.so",
}
assert digest(paths["engine"]) == "b78cf6c382b2b6dcc7aa34d9e1c1fda3173efd67d28977a1f986cc9bbc39cc34"
if status_mode:
    paths["engine"] = "/tmp/aniki-status-worker"
assert digest(paths["libaria2"]) == "bd7f0fb241e78a923bd0502f4cf2d06094351b90d85c5de58d3476b5baf421d8"
assert digest(paths["sbx_exec"]) == "c20250c9eb89093545a937a2e612e24bdfa2c6266e0ae90bd0a69bd1776d5f52"
assert digest(paths["sbx_child"]) == "2dcc1580cc3fbbba15db8a6ed61d2f4a1ce65db4bfd3610943283e2e50faaeb9"
package = AnikiExecutable(
    Path(paths["engine"]),
    digest(paths["engine"]),
    ANIKI_SOURCE,
    tuple(artifact(k, v) for k, v in paths.items() if k != "engine"),
    FIBREWALL_SOURCE_MANIFEST,
)
request = AnikiJobRequest(
    "synthetic-source",
    "synthetic-game",
    str(root / "result.bin"),
    hashlib.sha256(body).hexdigest(),
    len(body),
    "synthetic-authorization",
)
uri = f"https://127.0.0.1:{port}/file"
resolved = ResolvedTransfer(request, uri, stage, ca, package)
resolutions = []
reports = []
children = []


def resolve(r):
    resolutions.append(r)
    return resolved


def launch(r):
    assert r.origin == ("127.0.0.1", port)
    assert r.package == package
    p = subprocess.Popen(
        [
            paths["launcher"],
            str(r.staging),
            str(r.ca_bundle),
            str(port),
            str(r.max_bytes),
            "status" if status_mode else "aniki",
            *r.argv[1:],
        ],
        stdin=subprocess.PIPE,
        stdout=subprocess.PIPE if status_mode else subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    p.stdin.write(r.input_bytes)
    p.stdin.close()
    children.append(p)
    return GuardedProcess(p, NativeStatusPipe(p.stdout.fileno())) if status_mode else p


driver = GuardedAnikiDriver(resolve, launch)
assert driver.run(request, "same-job", "attempt1", sent.is_set, lambda *a: reports.append(a)) is False
slot = driver._slot(resolved, "same-job")
assert slot.control.is_file() and 0 < slot.payload.stat().st_size < len(body), (slot.payload.stat().st_size, len(body))
assert not Path(request.target).exists() and children[0].poll() is not None
partial_size = slot.payload.stat().st_size
print(
    "STOP_RETAINED",
    partial_size,
    "control",
    slot.control.stat().st_size,
    "launcher_exit",
    children[0].returncode,
    flush=True,
)
assert driver.run(request, "same-job", "attempt2", lambda: False, lambda *a: reports.append(a)) is True
assert Path(request.target).read_bytes() == body and not slot.control.exists() and not slot.payload.exists()
assert any(start > 0 for start, end in ranges[1:]), ranges
if status_mode:
    measured = [r for r in reports if len(r) == 4]
    assert not [r for r in reports if len(r) not in (1, 4)], reports
    assert len(measured) >= 2 and all(
        0 <= r[1] <= r[2] == len(body) and type(r[3]) is int and r[3] >= 0 for r in measured
    ), reports
    assert any(0 < r[1] < len(body) for r in measured), reports
    assert reports[-1] == (False,) and reports.count((False,)) == 2
    print("NATIVE_BYTE_STATUS", measured, flush=True)
else:
    assert reports == [(True,), (False,), (True,), (False,)], reports
assert resolutions == [request, request] and all(c.poll() is not None for c in children)
print(
    "RESUME_RANGE",
    ranges,
    "VERIFIED_SHA256",
    request.sha256,
    "ACTIVITY",
    reports,
    "BYTE_TELEMETRY=measured" if status_mode else "BYTE_TELEMETRY=unavailable",
    flush=True,
)
if status_mode:
    bad_request = replace(request, target=str(root / "rejected.bin"), authorization_ref="synthetic-redirect")
    bad = replace(resolved, request=bad_request, uri=f"https://127.0.0.1:{port}/redirect")
    before = len(hits)
    try:
        GuardedAnikiDriver(lambda _: bad, launch).run(
            bad_request, "redirect", "attempt", lambda: False, lambda *_: None
        )
        raise AssertionError("native strict redirect unexpectedly succeeded")
    except TransferError:
        pass
    assert hits[before:] == ["/redirect"], hits
    assert not Path(bad_request.target).exists()
    print("NATIVE_STATUS_WORKER_REDIRECT_REFUSED", hits[before:], flush=True)
server.shutdown()
server.server_close()
