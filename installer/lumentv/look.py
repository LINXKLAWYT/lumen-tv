"""The look of Lumen TV on the TV, sent from the computer: Home screen, background picture and screensaver."""
import base64
import binascii
import json
import os
import re
import tempfile

from . import core
from .adbconn import TvError

HOMES = ("esfera", "carrusel", "rail", "indice", "cortina")
SAVERS = ("reloj", "minimal", "agujas", "fotos", "mensaje")
FILES = f"/sdcard/Android/data/{core.LUMEN_PKG}/files"
WALLPAPER = f"{FILES}/wallpaper.jpg"
SAVER, SAVER_DIR, SAVER_NEW = f"{FILES}/saver.json", f"{FILES}/saver", f"{FILES}/saver-new"
MAX_PICTURE = 10 * 1024 * 1024      # what the launcher reads
MAX_PHOTOS = 30
MIN_LAUNCHER = (1, 5, 1)


def need_launcher(tv):
    v = core.installed_version(tv)
    if not v:
        raise TvError("Instala antes Lumen TV en la tele (paso Launcher).")
    if tuple(int(x) for x in re.findall(r"\d+", v)[:3]) < MIN_LAUNCHER:
        raise TvError(f"La tele tiene Lumen TV {v}. Actualízalo en el paso Launcher para usar esto.")


def kind(data):
    """The picture's real type, whatever its file is called; None for anything else."""
    if data[:3] == b"\xff\xd8\xff":
        return "jpg"
    if data[:8] == b"\x89PNG\r\n\x1a\n":
        return "png"
    if data[:6] in (b"GIF87a", b"GIF89a"):
        return "gif"
    return "webp" if data[:4] == b"RIFF" and data[8:12] == b"WEBP" else None


def picture(b64):
    try:
        data = base64.b64decode(str(b64).split(",", 1)[-1], validate=True)
    except (binascii.Error, ValueError):
        raise TvError("La imagen no llegó bien. Vuelve a elegirla.") from None
    if not kind(data):
        raise TvError("Ese archivo no es una imagen JPG, PNG, WebP o GIF.")
    if len(data) > MAX_PICTURE:
        raise TvError("La imagen pesa más de 10 MB. Elige una más pequeña.")
    return data


def _push(tv, data, remote, progress=None):
    fd, path = tempfile.mkstemp(suffix=".img")
    try:
        with os.fdopen(fd, "wb") as f:
            f.write(data)
        tv.push(path, remote, progress)
    finally:
        os.remove(path)


def _refresh(tv, extra):
    """Home applies the change by itself; the action is Lumen TV's own."""
    out = tv.sh(f"am start -n {core.LUMEN_HOME} -a io.github.linxklawyt.lumentv.action.REFRESH {extra}")
    if "Error" in out:
        raise TvError("La tele no abrió Lumen TV: " + out.strip().splitlines()[-1])


def set_home(tv, home):
    if home not in HOMES:
        raise TvError("Pantallas de inicio: " + ", ".join(HOMES))
    need_launcher(tv)
    _refresh(tv, f"--es home {home}")


def set_wallpaper(tv, b64, progress=None, dim=0):
    """b64 None goes back to the style's own background. dim only matters for a GIF: the app paints it into the rest."""
    data = picture(b64) if b64 else None
    need_launcher(tv)
    if data:
        tv.sh(f"mkdir -p {FILES}")
        _push(tv, data, WALLPAPER + ".new", progress)      # Home never reads half a picture
        dim = max(0, min(80, int(dim or 0)))
        tv.sh(f"mv -f {WALLPAPER}.new {WALLPAPER}; echo {dim} > {FILES}/wallpaper.dim")
    else:
        tv.sh(f"rm -f {WALLPAPER} {FILES}/wallpaper.dim")
    _refresh(tv, "--ez picture true")


def saver_config(cfg):
    """The settings the launcher reads (SaverConfig.java), checked."""
    template = cfg.get("template")
    if template not in SAVERS:
        raise TvError("Plantillas: " + ", ".join(SAVERS))
    color = str(cfg.get("color") or "#ff3b5c")
    out = {
        "template": template, "text": str(cfg.get("text") or "").strip()[:200],
        "clock": bool(cfg.get("clock", True)), "date": bool(cfg.get("date", True)),
        "color": color if re.fullmatch(r"#[0-9a-fA-F]{6}", color) else "#ff3b5c",
        "seconds": max(5, min(3600, int(cfg.get("seconds") or 30))), "dim": max(0, min(80, int(cfg.get("dim") or 0))),
    }
    if template == "mensaje" and not out["text"]:
        raise TvError("Escribe el mensaje que quieres ver.")
    return out


def begin_photos(tv):
    need_launcher(tv)
    tv.sh(f"rm -rf {SAVER_NEW}; mkdir -p {SAVER_NEW}")


def add_photo(tv, index, b64):
    if not 0 <= int(index) < MAX_PHOTOS:
        raise TvError(f"Como mucho {MAX_PHOTOS} fotos.")
    data = picture(b64)
    _push(tv, data, f"{SAVER_NEW}/{int(index):02d}.{kind(data)}")


def set_saver(tv, cfg, new_photos, log):
    """new_photos: the ones sent since begin_photos take the place of the old. Otherwise the TV keeps its own."""
    out = saver_config(cfg)
    need_launcher(tv)
    folder = SAVER_NEW if new_photos else SAVER_DIR
    if out["template"] == "fotos" and not _photos(tv, folder):
        raise TvError("Elige al menos una foto.")
    if new_photos:
        tv.sh(f"rm -rf {SAVER_DIR}; mv {SAVER_NEW} {SAVER_DIR}")
    b64 = base64.b64encode(json.dumps(out, ensure_ascii=False).encode("utf-8")).decode("ascii")
    tv.sh(f"mkdir -p {FILES}; printf '%s' '{b64}' | base64 -d > {SAVER}")
    log(f"Salvapantallas: {out['template']}.")
    return out


def _photos(tv, folder):
    n = tv.sh(f"ls {folder} 2>/dev/null | wc -l").strip()
    return int(n) if n.isdigit() else 0


def status(tv):
    raw = tv.sh(f"ls {WALLPAPER} 2>/dev/null; echo ===; cat {SAVER} 2>/dev/null").split("===", 1)
    try:
        saver = json.loads(raw[1]) if len(raw) > 1 and raw[1].strip() else None
    except ValueError:
        saver = None
    return {"wallpaper": bool(raw[0].strip()), "saver": saver if isinstance(saver, dict) else None,
            "photos": _photos(tv, SAVER_DIR)}
