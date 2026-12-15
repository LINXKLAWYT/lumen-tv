"""Updates of the Lumen TV app itself, from the project's GitHub releases.

At start the app asks GitHub for the latest release. When it is newer:
  * Windows (installed with LumenTV-Setup-Windows.exe): the new setup is downloaded, its SHA-256 checked
    against the release's SHA256SUMS.txt, and run silently; it closes this app, installs over it and starts
    the new version. Nothing is installed whose checksum does not match.
  * macOS and Linux: the new package is downloaded, checked the same way, and its folder is shown, to replace
    the old app by hand (an unsigned app cannot replace itself there without the system blocking it).
"""
import hashlib
import json
import os
import re
import subprocess
import sys
import tempfile
import urllib.request

from . import __version__
from .adbconn import TvError

REPO = "LINXKLAWYT/lumen-tv"
API = f"https://api.github.com/repos/{REPO}/releases/latest"
UA = {"User-Agent": "LumenTV-App", "Accept": "application/vnd.github+json"}

ASSETS = {"win32": "LumenTV-Setup-Windows.exe", "darwin": "LumenTV-macOS.zip", "linux": "LumenTV-Linux.tar.gz"}


def _parse(v):
    m = re.match(r"^v?(\d+)\.(\d+)\.(\d+)", v or "")
    return tuple(int(x) for x in m.groups()) if m else (0, 0, 0)


def _get(url, limit):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=30) as r:
        return r.read(limit)


def _asset_name():
    return ASSETS.get("linux" if sys.platform.startswith("linux") else sys.platform)


def check():
    rel = json.loads(_get(API, 512 * 1024).decode("utf-8"))
    latest = rel.get("tag_name", "")
    names = {a["name"]: a["browser_download_url"] for a in rel.get("assets", [])}
    want = _asset_name()
    newer = _parse(latest) > _parse(__version__) and want in names and "SHA256SUMS.txt" in names
    return {
        "current": __version__,
        "latest": latest.lstrip("v"),
        "available": bool(newer),
        "notes": (rel.get("body") or "").strip()[:600],
        "auto": sys.platform == "win32" and bool(getattr(sys, "frozen", False)),
        "url": rel.get("html_url"),
    }


def install(log, progress):
    rel = json.loads(_get(API, 512 * 1024).decode("utf-8"))
    names = {a["name"]: a["browser_download_url"] for a in rel.get("assets", [])}
    want = _asset_name()
    if want not in names or "SHA256SUMS.txt" not in names:
        raise TvError("Esta versión no trae paquete para tu sistema.")
    sums = {}
    for line in _get(names["SHA256SUMS.txt"], 64 * 1024).decode("utf-8").splitlines():
        parts = line.split()
        if len(parts) == 2:
            sums[parts[1].lstrip("*")] = parts[0].lower()
    if want not in sums:
        raise TvError("La release no publica la suma SHA-256 de este paquete: no se instala.")

    folder = os.path.join(tempfile.gettempdir(), "lumentv-update") if sys.platform == "win32" else \
        os.path.join(os.path.expanduser("~"), "Downloads")
    os.makedirs(folder, exist_ok=True)
    dest = os.path.join(folder, want)
    log(f"Descargando Lumen TV {rel.get('tag_name')}…")
    req = urllib.request.Request(names[want], headers={"User-Agent": "LumenTV-App"})
    h = hashlib.sha256()
    with urllib.request.urlopen(req, timeout=60) as r, open(dest, "wb") as f:
        total = int(r.headers.get("Content-Length") or 0)
        got = 0
        while True:
            chunk = r.read(256 * 1024)
            if not chunk:
                break
            f.write(chunk)
            h.update(chunk)
            got += len(chunk)
            progress(got, total or got)
    if h.hexdigest() != sums[want]:
        os.remove(dest)
        raise TvError("La descarga no coincide con su SHA-256: no se instala.")
    log("Descarga verificada.")

    if sys.platform == "win32" and getattr(sys, "frozen", False):
        log("Instalando la nueva versión: Lumen TV se cerrará y volverá a abrirse.")
        flags = 0x00000008 | 0x00000200   # DETACHED_PROCESS | CREATE_NEW_PROCESS_GROUP
        subprocess.Popen([dest, "/SILENT", "/SUPPRESSMSGBOXES", "/NORESTART", "/CLOSEAPPLICATIONS"],
                         creationflags=flags, close_fds=True)
        return {"restarting": True, "path": dest}
    return {"restarting": False, "path": folder}
