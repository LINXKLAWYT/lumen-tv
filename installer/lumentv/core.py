"""Everything Lumen TV Installer does to a TV, without a user interface: the GUI and the CLI both call this.

Rules (from cleanyourtv's PROMPT.md): back up first; disable, never uninstall; one pm command per shell call;
small batches with a check after each; never leave the TV without Home; everything recorded and undoable.
"""
import datetime
import hashlib
import json
import os
import re
import time
import urllib.request

from . import safety
from .adbconn import TV, TvError, port_open

APP_NAME = "Lumen TV"
LUMEN_PKG = "io.github.linxklawyt.lumentv"
LUMEN_HOME = LUMEN_PKG + "/com.gathin.tvhome.MainActivity"
LUMEN_DREAM = LUMEN_PKG + "/com.gathin.tvhome.ClockDream"
REPO = "LINXKLAWYT/lumen-tv"
UPDATE_URL = f"https://github.com/{REPO}/releases/latest/download/update.json"
MEDIA_PKG = "io.github.linxklawyt.lumentv.media"
MEDIA_UPDATE_URL = f"https://github.com/{REPO}/releases/latest/download/media-update.json"
MIN_SDK = 26
BATCH = 5

PROPS = ["ro.product.manufacturer", "ro.product.brand", "ro.product.model", "ro.product.device",
         "ro.product.name", "ro.build.product", "ro.product.board", "ro.board.platform",
         "ro.build.version.release", "ro.build.version.sdk", "ro.build.display.id",
         "ro.build.characteristics", "ro.adb.secure", "ro.build.type"]

NOT_ANDROID = re.compile(r"tizen|webos|roku|vidaa|smartcast", re.I)


def home_dir():
    d = os.path.join(os.path.expanduser("~"), "LumenTV")
    os.makedirs(d, exist_ok=True)
    return d


def _stamp():
    return datetime.datetime.now().strftime("%Y%m%d-%H%M%S")


def _pkgs(out):
    return {l.split(":", 1)[1].strip() for l in out.splitlines() if l.startswith("package:")}


# ---------------------------------------------------------------- probe and backup

def probe(tv):
    p = {k: tv.prop(k) for k in PROPS}
    p["sdk"] = int(p.get("ro.build.version.sdk") or 0)
    p["installed"] = _pkgs(tv.sh("pm list packages"))
    p["disabled"] = _pkgs(tv.sh("pm list packages -d"))
    p["user_apps"] = _pkgs(tv.sh("pm list packages -3"))
    p["home"] = safety.home_owner(tv)
    p["is_tv"] = ("tv" in (p.get("ro.build.characteristics") or "")
                  or tv.sh("pm list features | grep -c leanback").strip() not in ("", "0"))
    p["cvte"] = any(x.startswith("com.cvte.") for x in p["installed"])
    p["google_tv"] = "com.google.android.apps.tv.launcherx" in p["installed"]
    return p


def describe(p):
    return (f"{p.get('ro.product.manufacturer', '?')} {p.get('ro.product.model', '?')} "
            f"({p.get('ro.product.device', '?')}), Android {p.get('ro.build.version.release', '?')} "
            f"(SDK {p['sdk']})")


def tv_dir(p):
    name = re.sub(r"[^A-Za-z0-9_.-]+", "_", f"{p.get('ro.product.model', 'tv')}_{p.get('ro.product.device', '')}")
    d = os.path.join(home_dir(), "tvs", name)
    os.makedirs(d, exist_ok=True)
    return d


def backup(tv, p, log):
    d = os.path.join(tv_dir(p), "backup-" + _stamp())
    os.makedirs(d)
    jobs = {
        "packages-all.txt": "pm list packages -f",
        "packages-disabled.txt": "pm list packages -d",
        "packages-system.txt": "pm list packages -s",
        "packages-3rdparty.txt": "pm list packages -3",
        "getprop.txt": "getprop",
        "settings-global.txt": "settings list global",
        "settings-secure.txt": "settings list secure",
        "settings-system.txt": "settings list system",
        "home.txt": safety.HOME_QUERY,
        "display.txt": "wm size; wm density; settings get secure display_density_forced",
        "users.txt": "pm list users",
    }
    for name, cmd in jobs.items():
        with open(os.path.join(d, name), "w", encoding="utf-8") as f:
            f.write(tv.sh(cmd))
    log(f"Copia de seguridad guardada en {d}")
    return d


# ---------------------------------------------------------------- record (what restore puts back)

def record_path(p):
    return os.path.join(tv_dir(p), "record.json")


def load_record(p):
    try:
        with open(record_path(p), encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return {"before": {}, "disabled": [], "settings": {}, "home_before": ""}


def save_record(p, rec):
    with open(record_path(p), "w", encoding="utf-8") as f:
        json.dump(rec, f, indent=2, ensure_ascii=False)


def _remember_setting(tv, rec, ns, key):
    k = f"{ns}/{key}"
    if k not in rec["settings"]:
        v = tv.sh(f"settings get {ns} {key}").strip()
        rec["settings"][k] = None if v in ("", "null") else v


# ---------------------------------------------------------------- disable / restore

def disable(tv, p, pkgs, log, batch=BATCH, after_batch=None):
    """Disable pkgs in small batches after every safety check. Returns (disabled, kept)."""
    pkgs = list(dict.fromkeys(pkgs))
    todo, kept = safety.guard(tv, pkgs, LUMEN_PKG, log)
    for pkg, why in kept.items():
        log(f"Se mantiene {pkg}: {why}.")
    if "com.google.android.backdrop" in todo:
        if LUMEN_PKG in _pkgs(tv.sh("pm list packages")):
            set_screensaver(tv, p, log)
        else:
            kept["com.google.android.backdrop"] = "el salvapantallas pasa al reloj de Lumen TV cuando esté instalado"
            todo.remove("com.google.android.backdrop")
    if not todo:
        log("Nada que desactivar.")
        return [], kept
    rec = load_record(p)
    disabled_now = _pkgs(tv.sh("pm list packages -d"))
    for pkg in todo:
        rec["before"].setdefault(pkg, "disabled" if pkg in disabled_now else "enabled")
    owner = safety.home_owner(tv)
    if not rec.get("home_before") and owner and owner != LUMEN_PKG:
        rec["home_before"] = owner
    save_record(p, rec)
    done = []
    for i in range(0, len(todo), batch):
        part = todo[i:i + batch]
        log(f"Lote {i // batch + 1}: {', '.join(part)}")
        for pkg in part:
            out = tv.sh(f"pm disable-user --user 0 {pkg}").strip()   # one per call, never chained
            log("  " + (out or pkg))
        now = _pkgs(tv.sh("pm list packages -d"))
        ok = [x for x in part if x in now]
        done += ok
        refused = [x for x in part if x not in now]
        if refused:
            log("  La TV no aceptó: " + ", ".join(refused))
        if i == 0 and not ok:
            raise TvError("La TV rechaza desactivar paquetes (pm disable-user). Este firmware no permite el "
                          "debloat: usa sus propios ajustes de privacidad y el DNS con bloqueo de anuncios.")
        rec["disabled"] = sorted(set(rec.get("disabled", [])) | set(ok))
        save_record(p, rec)
        if not safety.home_owner(tv):
            log("  Aviso: la TV no indica quién hace de Inicio tras este lote; deteniendo por seguridad.")
            break
        if after_batch:
            after_batch(i // batch + 1, part)
    return done, kept


def settle(tv, log):
    """Android writes package state ~10 s after a change: wait before any reboot."""
    log("Esperando 15 s a que Android guarde el estado…")
    tv.sh("sync")
    time.sleep(15)


def restore(tv, p, log):
    rec = load_record(p)
    # Home first, so the TV always has a launcher.
    hb = rec.get("home_before") or ""
    if hb and hb != LUMEN_PKG:
        log(tv.sh(f"pm enable {hb}").strip())
    for pkg, state in rec.get("before", {}).items():
        if state == "enabled":
            log(tv.sh(f"pm enable {pkg}").strip() or f"enable {pkg}")
    for k, v in rec.get("settings", {}).items():
        ns, key = k.split("/", 1)
        if v is None:
            tv.sh(f"settings delete {ns} {key}")
        else:
            tv.sh(f"settings put {ns} {key} '{v}'")
        log(f"Ajuste {key} restaurado.")
    if hb and hb != LUMEN_PKG:
        comp = _home_component(tv, hb)
        if comp:
            tv.sh(f"cmd package set-home-activity {comp}")
    tv.sh("input keyevent HOME")
    rec["before"] = {}
    rec["disabled"] = []
    rec["settings"] = {}
    save_record(p, rec)
    log("Restauración terminada. Los paquetes que ya estaban desactivados antes siguen igual.")


def _home_component(tv, pkg):
    for c in safety.home_claims(tv):
        if c.startswith(pkg + "/"):
            return c
    return ""


def enable(tv, pkg, p=None):
    if not re.fullmatch(r"[A-Za-z][\w.]*", pkg):
        raise TvError(f"«{pkg}» no es un nombre de paquete.")
    out = tv.sh(f"pm enable {pkg}").strip()
    if p and "new state: enabled" in out:       # so the restart check does not report it as one that came back
        rec = load_record(p)
        if pkg in rec["disabled"]:
            rec["disabled"].remove(pkg)
            rec["before"].pop(pkg, None)
            save_record(p, rec)
    return out


# ---------------------------------------------------------------- launcher

def fetch_release(url=UPDATE_URL):
    req = urllib.request.Request(url, headers={"User-Agent": "LumenTV-Installer"})
    with urllib.request.urlopen(req, timeout=20) as r:
        return json.loads(r.read(64 * 1024).decode("utf-8"))


def download_latest(log, url=UPDATE_URL, name="Lumen TV"):
    rel = fetch_release(url)
    dest = os.path.join(home_dir(), f"{name.lower().replace(' ', '-')}-{rel.get('versionName', 'latest')}.apk")
    log(f"Descargando {name} {rel.get('versionName')}…")
    req = urllib.request.Request(rel["apk"], headers={"User-Agent": "LumenTV-Installer"})
    with urllib.request.urlopen(req, timeout=60) as r, open(dest, "wb") as f:
        f.write(r.read(64 * 1024 * 1024))
    with open(dest, "rb") as f:
        got = hashlib.sha256(f.read()).hexdigest()
    if got != rel.get("sha256", "").lower():
        os.remove(dest)
        raise TvError("El APK descargado no coincide con su SHA-256: no se instala.")
    return dest, rel


def installed_version(tv, pkg=LUMEN_PKG):
    m = re.search(r"versionName=(\S+)", tv.sh(f"dumpsys package {pkg} | grep versionName"))
    return m.group(1) if m else None


def install_media(tv, p, apk, log, progress=None):
    """Lumen Media, the video, photo and music player; allowed to read the files so it opens ready to use."""
    _install_apk(tv, p, apk, log, progress)
    tv.sh(f"appops set {MEDIA_PKG} REQUEST_INSTALL_PACKAGES allow")
    for perm in (("READ_MEDIA_VIDEO", "READ_MEDIA_IMAGES", "READ_MEDIA_AUDIO") if p["sdk"] >= 33 else ("READ_EXTERNAL_STORAGE",)):
        tv.sh(f"pm grant {MEDIA_PKG} android.permission.{perm}")
    log(f"Lumen Media {installed_version(tv, MEDIA_PKG)} instalado.")


def install_lumen(tv, p, apk, log, progress=None):
    _install_apk(tv, p, apk, log, progress)
    # Lets the launcher install its own updates; shows the Wi-Fi name; faster start.
    tv.sh(f"appops set {LUMEN_PKG} REQUEST_INSTALL_PACKAGES allow")
    tv.sh(f"pm grant {LUMEN_PKG} android.permission.ACCESS_FINE_LOCATION")
    # Lumen settings on the TV: ad-blocking DNS, screensaver and animations; key sounds and the screensaver's delay.
    tv.sh(f"pm grant {LUMEN_PKG} android.permission.WRITE_SECURE_SETTINGS")
    tv.sh(f"appops set {LUMEN_PKG} WRITE_SETTINGS allow")
    tv.sh(f"cmd package compile -m speed -f {LUMEN_PKG}", timeout=300)
    log(f"Lumen TV {installed_version(tv)} instalado.")


def _install_apk(tv, p, apk, log, progress=None):
    if p["sdk"] < MIN_SDK:
        raise TvError(f"Esta TV tiene Android SDK {p['sdk']} y Lumen TV necesita Android 8.0 (SDK {MIN_SDK}) o más. "
                      "La limpieza sí funciona; el launcher no se puede instalar.")
    remote = "/data/local/tmp/lumen-tv.apk"
    log("Enviando el APK a la TV…")
    tv.push(apk, remote, progress)
    log("Instalando… (en Android 14 puede pedir confirmación en pantalla)")
    out = tv.sh(f"pm install -r {remote}", timeout=300).strip()
    tv.sh(f"rm -f {remote}")
    log(out)
    if "Success" not in out:
        if "VERIFICATION_FAILURE" in out:
            raise TvError("La TV rechaza cualquier APK instalado por ADB (INSTALL_FAILED_VERIFICATION_FAILURE). "
                          "Aquí solo es posible la limpieza.")
        if "OLDER_SDK" in out:
            raise TvError("La TV es demasiado antigua para Lumen TV (INSTALL_FAILED_OLDER_SDK).")
        if "UPDATE_INCOMPATIBLE" in out:
            raise TvError("Hay otro Lumen TV firmado con otra clave. Desinstálalo desde Ajustes > Apps y repite.")
        raise TvError(f"La instalación falló: {out}")


def focused(tv):
    out = tv.sh("dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity|mFocusedApp'")
    return out


def is_lumen_in_front(tv):
    tv.sh("input keyevent HOME")
    time.sleep(3)
    return LUMEN_PKG in focused(tv)


def make_home(tv, p, log):
    """Lumen as the preferred Home. Returns True when Home already opens it; False when a stock launcher with a
    higher priority still wins (then take_home() is the way, and the caller offers it)."""
    rec = load_record(p)
    owner = safety.home_owner(tv)
    if not rec.get("home_before") and owner and owner != LUMEN_PKG:
        rec["home_before"] = owner     # what Restore gives Home back to
        save_record(p, rec)
    tv.sh(f"cmd package set-home-activity {LUMEN_HOME}")
    owner = safety.home_owner(tv)
    ok = owner == LUMEN_PKG and is_lumen_in_front(tv)
    if ok:
        log("Lumen TV ya es la pantalla de Inicio.")
    else:
        log("El launcher de serie de esta tele tiene prioridad sobre las apps instaladas: para que Inicio abra "
            "Lumen TV hay que desactivarlo (se reactiva solo si algo falla).")
    return ok


def stock_launchers(tv, p):
    # Only apps that answer Home now: a known launcher with no HOME activity on this build is left alone.
    claims = safety.home_claims(tv)
    return sorted(x for x in safety.launchers_in(claims) if x != LUMEN_PKG)


def take_home(tv, p, log):
    """Disable the stock launcher(s) so Home opens Lumen; undo at once if Home does not come back to Lumen."""
    claims = safety.home_claims(tv)
    if not any(c.startswith(LUMEN_PKG + "/") for c in claims):
        raise TvError("Lumen TV no está instalado o no responde a Inicio: instálalo primero.")
    stock = stock_launchers(tv, p)
    if p["cvte"]:
        stock = [s for s in stock if not s.startswith("com.cvte.tv.launcher")]
    if not stock:
        log("No hay launcher de serie que desactivar.")
    done, kept = disable(tv, p, stock, log, batch=1) if stock else ([], {})
    tv.sh(f"cmd package set-home-activity {LUMEN_HOME}")
    if not is_lumen_in_front(tv):
        log("Inicio no abre Lumen TV: se reactiva el launcher de serie.")
        for s in done:
            enable(tv, s)
        tv.sh("input keyevent HOME")
        raise TvError("En esta tele otra app recupera Inicio (p. ej. el asistente de configuración de Google TV). "
                      "Se ha dejado todo como estaba. Consulta la guía, apartado 'Google TV'.")
    log("Lumen TV es la pantalla de Inicio.")
    return done


def set_screensaver(tv, p, log):
    rec = load_record(p)
    _remember_setting(tv, rec, "secure", "screensaver_components")
    _remember_setting(tv, rec, "secure", "screensaver_default_component")
    save_record(p, rec)
    tv.sh(f"settings put secure screensaver_components {LUMEN_DREAM}")
    tv.sh(f"settings put secure screensaver_default_component {LUMEN_DREAM}")
    log("Salvapantallas: reloj de Lumen TV.")


def set_dns(tv, p, on, log):
    if p["sdk"] < 28:
        raise TvError("El DNS privado necesita Android 9 o más.")
    rec = load_record(p)
    _remember_setting(tv, rec, "global", "private_dns_mode")
    _remember_setting(tv, rec, "global", "private_dns_specifier")
    save_record(p, rec)
    if on:
        tv.sh("settings put global private_dns_specifier dns.adguard-dns.com")
        tv.sh("settings put global private_dns_mode hostname")
        log("DNS privado: dns.adguard-dns.com (bloquea anuncios y rastreadores; no los de YouTube).")
    else:
        tv.sh("settings put global private_dns_mode opportunistic")
        log("DNS privado en automático.")
    ping = tv.sh("ping -c 1 -W 5 www.google.com")
    log("Internet funciona." if " 0% packet loss" in ping or "1 received" in ping else
        "Aviso: no hay respuesta de Internet; si las apps no cargan, desactiva el DNS.")


def push_theme(tv, cfg, log):
    """A config.json for Lumen TV (dock, columns, …), written where the launcher reads it."""
    data = json.dumps(cfg, ensure_ascii=False)
    d = f"/sdcard/Android/data/{LUMEN_PKG}/files"
    tv.sh(f"mkdir -p {d}")
    import base64
    b64 = base64.b64encode(data.encode("utf-8")).decode("ascii")
    tv.sh(f"printf '%s' '{b64}' | base64 -d > {d}/config.json")
    tv.sh(f"am force-stop {LUMEN_PKG}")
    tv.sh("input keyevent HOME")
    log("Configuración enviada a Lumen TV.")


def adb_closed(host, port=5555):
    """Only 'refused' proves the port is closed; a timeout can be a sleeping TV or a firewall."""
    return port_open(host, port, 3.0)
