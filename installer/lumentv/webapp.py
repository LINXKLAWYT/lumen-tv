"""Lumen TV app: the web interface (lumentv/webui) over core.py.

Two ways to show it, one API:
  * a native window (pywebview: WebView2 on Windows, WebKit on macOS), the default;
  * the system browser talking to a local server on 127.0.0.1 with a random token (`--browser`), used on Linux
    when no webview backend is installed, and for development.
Every API method returns {"ok": true, "data": ...} or {"ok": false, "error": "..."}; long tasks push progress
events (log lines, percentages) that the page reads as they happen.
"""
import json
import os
import queue
import re
import secrets
import socket
import sys
import threading
import time
import traceback
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from . import __version__, catalog, core, devices, look, selfupdate
from .adbconn import TV, TvError, find_tvs

HERE = os.path.dirname(os.path.abspath(__file__))


def webui_dir():
    base = getattr(sys, "_MEIPASS", None)
    return os.path.join(base, "lumentv", "webui") if base else os.path.join(HERE, "webui")


# Friendly names for the apps people put in the dock; anything else shows its package's last word.
APP_NAMES = {
    "com.google.android.youtube.tv": "YouTube", "com.google.android.youtube.tvkids": "YouTube Kids",
    "com.google.android.youtube.tvmusic": "YouTube Music", "com.netflix.ninja": "Netflix",
    "com.amazon.amazonvideo.livingroom": "Prime Video", "com.disney.disneyplus": "Disney+",
    "com.wbd.stream": "HBO Max", "com.hbo.hbonow": "HBO Max", "com.hbo_android_tv": "HBO",
    "com.crunchyroll.crunchyroid": "Crunchyroll", "tv.twitch.android.app": "Twitch", "com.dazn": "DAZN",
    "com.spotify.tv.android": "Spotify", "com.plexapp.android": "Plex", "com.apple.atve.androidtv.appletv": "Apple TV",
    "tv.wuaki.apptv": "Rakuten TV", "com.antena3.atresplayer.tv": "Atresplayer", "com.vodafone.vtv.atv.es": "Vodafone TV",
    "la.liga.sports.tv.deporte": "LALIGA+", "com.mediapro.beinsportstv": "beIN Connect", "pl.videostar": "Videostar",
    "com.android.vending": "Google Play", "com.google.android.videos": "Google TV", "com.skyshowtime.skyshowtime.google": "SkyShowtime",
    "com.movistarplus.androidtv": "Movistar Plus+", "com.rtve.androidtv": "RTVE Play", "com.filmin.filmin": "Filmin",
    "com.ionitech.airscreen": "AirScreen", "org.videolan.vlc": "VLC", "org.xbmc.kodi": "Kodi",
    "io.github.linxklawyt.lumentv.media": "Lumen Media", "com.google.android.apps.mediashell": "Chromecast", "com.sony.dtv.smartmediaapp": "Media Player",
}


def app_name(pkg):
    if pkg in APP_NAMES:
        return APP_NAMES[pkg]
    words = [w for w in pkg.split(".") if w not in ("com", "tv", "android", "app", "atv", "google", "androidtv")]
    return (words[-1] if words else pkg).replace("_", " ").capitalize()


class Api:
    """Every public method is callable from the page (window.pywebview.api.<name> or POST /api/<name>)."""

    def __init__(self, emit):
        self._emit = emit
        self._tv = None
        self._probe = None
        self._best = None
        self._backed_up = False
        self._tv_id = None
        self._lock = threading.Lock()

    # ------------------------------------------------------------ helpers

    def _log(self, text):
        self._emit({"type": "log", "text": str(text)})
        try:   # a log on disk, so what happened can be read after the app is closed
            with open(os.path.join(core.home_dir(), "lumentv.log"), "a", encoding="utf-8") as f:
                f.write(time.strftime("%Y-%m-%d %H:%M:%S ") + str(text) + "\n")
        except OSError:
            pass

    def _progress(self, task, value, total, label=""):
        self._emit({"type": "progress", "task": task, "value": value, "total": total, "label": label})

    def _need_tv(self):
        if not self._tv or not self._probe:
            raise TvError("Primero conecta con la TV.")

    def _run(self, fn, *args):
        try:
            with self._lock:
                return {"ok": True, "data": fn(*args)}
        except TvError as e:
            self._log(f"ERROR: {e}")
            return {"ok": False, "error": str(e)}
        except Exception as e:   # noqa: BLE001 — shown to the owner
            self._log("ERROR inesperado: " + "".join(traceback.format_exception_only(type(e), e)).strip())
            return {"ok": False, "error": f"Error inesperado: {e}"}

    def _summary(self):
        p = self._probe
        warnings = []
        desc = core.describe(p)
        if core.NOT_ANDROID.search(desc):
            warnings.append("Esta TV no es Android TV: Lumen no aplica. Visita cleanyour.tv/not-android.")
        if p["sdk"] < core.MIN_SDK:
            warnings.append(f"Android demasiado antiguo para el launcher (SDK {p['sdk']}); la limpieza sí funciona.")
        if p.get("ro.adb.secure") == "0":
            warnings.append("Esta TV acepta ADB sin autorización: cierra la depuración al terminar.")
        if p["cvte"]:
            warnings.append("Placa CVTE: se mantiene su launcher de serie.")
        return {
            "brand": p.get("ro.product.manufacturer") or p.get("ro.product.brand") or "",
            "model": p.get("ro.product.model") or "",
            "device": p.get("ro.product.device") or "",
            "android": p.get("ro.build.version.release") or "",
            "sdk": p["sdk"],
            "home": p["home"],
            "lumen_home": p["home"] == core.LUMEN_PKG,
            "list": self._best.title if self._best else None,
            "lumen_version": core.installed_version(self._tv),
            "launcher_ok": p["sdk"] >= core.MIN_SDK,
            "dns_ok": p["sdk"] >= 28,
            "warnings": warnings,
            "backed_up": self._backed_up,
            "host": self._tv.host,
        }

    # ------------------------------------------------------------ app

    def info(self):
        return {"ok": True, "data": {"version": __version__, "platform": sys.platform, "repo": core.REPO,
                                     "frozen": bool(getattr(sys, "frozen", False))}}

    def app_update_check(self):
        return self._run(selfupdate.check)

    def app_update_install(self):
        return self._run(lambda: selfupdate.install(self._log, lambda v, t: self._progress("app-update", v, t)))

    def open_url(self, url):
        if url.startswith("https://"):
            webbrowser.open(url)
        return {"ok": True, "data": None}

    def open_folder(self, path):
        if os.path.isdir(path):
            if sys.platform == "win32":
                os.startfile(path)   # noqa: S606 — a folder we created
            else:
                webbrowser.open("file://" + path)
        return {"ok": True, "data": None}

    # ------------------------------------------------------------ connect

    def find_tvs(self):
        return self._run(lambda: find_tvs(lambda i, n: self._progress("scan", i, n)))

    def _open(self, host, port, auth_timeout=120):
        """Connect to host:port, read the TV, remember it in Mis teles; returns the summary."""
        if self._tv:
            self._tv.close()
            self._tv = None
        tv = TV(host, int(port or 5555)).connect(auth_timeout=auth_timeout)
        self._tv = tv
        self._probe = core.probe(tv)
        m = catalog.match(self._probe)
        self._best = m[0][1] if m else None
        # A backup taken earlier from this computer still counts: the TV is not asked for one again.
        self._backed_up = devices.has_backup(self._probe)
        entry = devices.remember(tv, self._probe)
        self._tv_id = entry["id"]
        self._log("Conectado: " + core.describe(self._probe))
        out = self._summary()
        out.update({"id": entry["id"], "saved_dock": entry.get("dock"), "name": entry.get("name")})
        return out

    def connect(self, host, port=5555):
        def work():
            host_ = str(host).strip()
            if not re.match(r"^[A-Za-z0-9.:\-\[\]]+$", host_):
                raise TvError("Escribe una IP válida, por ejemplo 192.168.1.50.")
            self._log(f"Conectando con {host_}:{port}… acepta el aviso '¿Permitir depuración USB?' en la TV.")
            self._emit({"type": "prompt-on-tv"})
            return self._open(host_, port)
        return self._run(work)

    def saved_tvs(self):
        items = sorted(devices.load(), key=lambda d: -int(d.get("last_seen", 0)))
        return {"ok": True, "data": [{k: d.get(k) for k in ("id", "name", "brand", "model", "host", "port", "last_seen", "dock")}
                                     for d in items]}

    def reconnect(self, tv_id):
        def work():
            entry = devices.get(str(tv_id))
            if not entry:
                raise TvError("Esa tele ya no está en Mis teles.")
            self._log(f"Reconectando con {entry.get('name')} en {entry.get('host')}…")
            try:
                out = self._open(entry["host"], entry.get("port", 5555), auth_timeout=30)
                if out["id"] == entry["id"]:
                    return out
                self._log("En esa dirección hay otra tele; buscando la tuya en la red…")
            except TvError as e:
                self._log(f"No responde en {entry['host']} ({e}). Buscando la tele en la red, quizá cambió de IP…")
            for h in find_tvs(lambda i, n: self._progress("scan", i, n)):
                if h == entry["host"]:
                    continue
                try:
                    out = self._open(h, 5555, auth_timeout=15)
                except TvError:
                    continue
                if out["id"] == entry["id"]:
                    self._log(f"Encontrada en su nueva dirección: {h}")
                    return out
            if self._tv and self._tv_id != entry["id"]:
                self._tv.close()
                self._tv = self._probe = None
            raise TvError(f"No encuentro {entry.get('name')}. Enciéndela y comprueba que la depuración sigue activada "
                          "(algunas teles la apagan al reiniciar).")
        return self._run(work)

    def forget_tv(self, tv_id):
        devices.forget(str(tv_id))
        return {"ok": True, "data": None}

    def status(self):
        def work():
            self._need_tv()
            return self._summary()
        return self._run(work)

    def disconnect(self):
        if self._tv:
            self._tv.close()
        self._tv = self._probe = None
        return {"ok": True, "data": None}

    # ------------------------------------------------------------ backup and cleaning

    def backup(self):
        def work():
            self._need_tv()
            path = core.backup(self._tv, self._probe, self._log)
            self._backed_up = True
            if self._tv_id:
                devices.update(self._tv_id, backup=path)
            return {"path": path}
        return self._run(work)

    def suggestions(self):
        def work():
            self._need_tv()
            p = self._probe
            rows = catalog.suggest(p["installed"] - p["disabled"], p["user_apps"], self._best)
            from . import names
            done = []
            for pkg in core.load_record(p).get("disabled", []):
                if pkg in p["disabled"]:
                    n, d = names.friendly(pkg)
                    done.append({"pkg": pkg, "name": n, "desc": d or ""})
            return {"rows": rows, "done": done, "list": self._best.title if self._best else None}
        return self._run(work)

    def clean(self, pkgs):
        def work():
            self._need_tv()
            if not self._backed_up:
                raise TvError("Haz antes la copia de seguridad.")
            pkgs_ = [str(x) for x in pkgs]
            total = len(pkgs_)
            seen = {"n": 0}
            from . import names

            def after(n, part):
                seen["n"] += len(part)
                self._progress("clean", seen["n"], total, f"Lote {n}: " + ", ".join(names.friendly(x)[0] for x in part))
            self._log(f"Limpieza: {total} paquetes elegidos.")
            done, kept = core.disable(self._tv, self._probe, pkgs_, self._log, after_batch=after)
            if pkgs_ and not done:
                why = "; ".join(f"{k}: {v}" for k, v in list(kept.items())[:4])
                raise TvError("No se desactivó nada. " + (("Motivos: " + why) if why else
                              "La tele no aceptó los cambios; mira el registro (botón ☰)."))
            self._progress("clean", total, total, "Guardando…")
            core.settle(self._tv, self._log)
            self._probe = core.probe(self._tv)
            from . import names
            return {"done": done, "kept": [{"pkg": k, "name": names.friendly(k)[0], "why": v} for k, v in kept.items()]}
        return self._run(work)

    def reboot_check(self):
        def work():
            self._need_tv()
            want = set(core.load_record(self._probe).get("disabled", []))
            self._tv.sh("sync")
            self._log("Reiniciando la TV… tarda un par de minutos.")
            self._tv.reboot()
            if not self._tv.wait_boot(log=self._log):
                raise TvError("La TV no volvió a responder en 4 minutos. Si arrancó bien, vuelve a conectar.")
            self._probe = core.probe(self._tv)
            back = sorted(want - self._probe["disabled"])
            if back:
                self._log("El firmware reactivó al arrancar: " + ", ".join(back))
            return {"reenabled": back, "front": core.focused(self._tv).strip()}
        return self._run(work)

    # ------------------------------------------------------------ launcher

    def lumen_status(self):
        def work():
            self._need_tv()
            latest = None
            try:
                rel = core.fetch_release()
                latest = rel.get("versionName")
            except Exception as e:   # noqa: BLE001 — offline is fine here
                self._log(f"No se pudo consultar GitHub: {e}")
            return {"installed": core.installed_version(self._tv), "latest": latest,
                    "home": safety_home(self._tv), "launcher_ok": self._probe["sdk"] >= core.MIN_SDK}
        return self._run(work)

    def install_lumen(self, path=None):
        def work():
            self._need_tv()
            if path:
                apk = str(path)
            else:
                self._progress("install", 0, 3, "Descargando de GitHub")
                apk, _ = core.download_latest(self._log)
            self._progress("install", 1, 3, "Enviando a la TV")
            core.install_lumen(self._tv, self._probe, apk, self._log,
                               lambda i, n: self._progress("push", i, n, "Enviando a la TV"))
            self._progress("install", 3, 3, "Instalado")
            self._probe = core.probe(self._tv)
            return {"installed": core.installed_version(self._tv)}
        return self._run(work)

    def media_status(self):
        def work():
            self._need_tv()
            latest = None
            try:
                latest = core.fetch_release(core.MEDIA_UPDATE_URL).get("versionName")
            except Exception as e:   # noqa: BLE001 — offline is fine here
                self._log(f"No se pudo consultar GitHub: {e}")
            return {"installed": core.installed_version(self._tv, core.MEDIA_PKG), "latest": latest}
        return self._run(work)

    def install_media(self):
        def work():
            self._need_tv()
            apk, _ = core.download_latest(self._log, core.MEDIA_UPDATE_URL, "Lumen Media")
            core.install_media(self._tv, self._probe, apk, self._log, lambda i, n: self._progress("media", i, n))
            self._probe = core.probe(self._tv)
            return {"installed": core.installed_version(self._tv, core.MEDIA_PKG)}
        return self._run(work)

    def pick_apk(self):
        try:
            import webview
            win = webview.windows[0] if webview.windows else None
            if win:
                res = win.create_file_dialog(webview.OPEN_DIALOG, file_types=("APK (*.apk)",))
                return {"ok": True, "data": res[0] if res else None}
        except Exception:   # noqa: BLE001 — browser mode has no file dialog
            pass
        return {"ok": False, "error": "Selecciona el archivo con el botón de la ventana de Lumen TV."}

    def make_home(self):
        def work():
            self._need_tv()
            ok = core.make_home(self._tv, self._probe, self._log)
            return {"ok": ok, "stock": [] if ok else core.stock_launchers(self._tv, self._probe)}
        return self._run(work)

    def take_home(self):
        def work():
            self._need_tv()
            done = core.take_home(self._tv, self._probe, self._log)
            self._probe = core.probe(self._tv)
            return {"disabled": done}
        return self._run(work)

    def dock_candidates(self):
        def work():
            self._need_tv()
            p = self._probe
            pkgs = set(p["user_apps"]) | {x for x in p["installed"] - p["disabled"]
                                         if catalog.consent_group(x)[0] == "streaming" or x in APP_NAMES}
            pkgs.discard(core.LUMEN_PKG)
            from . import names
            from . import safety
            # Keyboards and other system pieces are not apps anyone opens from a dock.
            pkgs = {x for x in pkgs if not safety.is_needed(x) or x == "com.android.vending"}
            def label(x):
                return APP_NAMES.get(x) or (names.KNOWN[x][0] if x in names.KNOWN else app_name(x))
            apps = sorted(({"pkg": x, "name": label(x)} for x in pkgs), key=lambda a: a["name"].lower())
            return {"apps": apps}
        return self._run(work)

    def push_dock(self, apps, columns):
        def work():
            self._need_tv()
            cfg = {"dock_apps": [str(a) for a in apps], "columns": max(4, min(7, int(columns)))}
            core.push_theme(self._tv, cfg, self._log)
            if self._tv_id:
                devices.update(self._tv_id, dock={"apps": cfg["dock_apps"], "columns": cfg["columns"]})
            return None
        return self._run(work)

    # ------------------------------------------------------------ the look: Home screen, background, screensaver

    def _look(self, fn):
        def work():
            self._need_tv()
            return fn(self._tv)
        return self._run(work)

    def look_status(self):
        return self._look(look.status)

    def set_home_screen(self, home):
        return self._look(lambda tv: look.set_home(tv, str(home)))

    def set_wallpaper(self, picture, dim=0):
        return self._look(lambda tv: look.set_wallpaper(tv, picture, lambda i, n: self._progress("wallpaper", i, n), dim))

    def saver_begin(self):
        return self._look(look.begin_photos)

    def saver_photo(self, index, picture):
        return self._look(lambda tv: look.add_photo(tv, index, picture))

    def set_saver(self, cfg, new_photos=False):
        def work(tv):
            out = look.set_saver(tv, dict(cfg), bool(new_photos), self._log)
            core.set_screensaver(tv, self._probe, self._log)
            look._refresh(tv, "--ez saver true")           # shows it at once; any key closes it
            return out
        return self._look(work)

    # ------------------------------------------------------------ TV status: specs and live usage

    def system_info(self):
        def work():
            self._need_tv()
            tv = self._tv
            g = lambda k: tv.prop(k)
            raw = tv.sh("grep -c ^processor /proc/cpuinfo; echo ===; grep -m1 -i -E '^(Hardware|model name)' /proc/cpuinfo; "
                        "echo ===; head -1 /proc/meminfo; echo ===; df /data | tail -1; echo ===; wm size; echo ===; wm density; "
                        "echo ===; ip -4 addr show 2>/dev/null | grep -o 'inet [0-9.]*' | grep -v 127.0.0.1")
            parts = [x.strip() for x in raw.split("===")]
            def kb(line):
                m = re.search(r"(\d+)", line or "")
                return int(m.group(1)) if m else 0
            df = parts[3].split() if len(parts) > 3 else []
            size = re.search(r"(\d+x\d+)\s*$", parts[4].splitlines()[-1] if len(parts) > 4 and parts[4] else "")
            dens = re.search(r"(\d+)\s*$", parts[5].splitlines()[-1] if len(parts) > 5 and parts[5] else "")
            hw = parts[1].split(":", 1)[-1].strip() if len(parts) > 1 else ""
            return {
                "brand": g("ro.product.manufacturer") or g("ro.product.brand"),
                "model": g("ro.product.model"), "device": g("ro.product.device"),
                "android": g("ro.build.version.release"), "sdk": g("ro.build.version.sdk"),
                "patch": g("ro.build.version.security_patch"), "build": g("ro.build.display.id"),
                "platform": g("ro.board.platform") or g("ro.product.board"), "hardware": hw,
                "cores": kb(parts[0]) if parts else 0,
                "ram_kb": kb(parts[2]) if len(parts) > 2 else 0,
                "storage_kb": int(df[1]) if len(df) > 1 and df[1].isdigit() else 0,
                "resolution": size.group(1) if size else "", "density": dens.group(1) if dens else "",
                "ip": ", ".join(re.findall(r"inet ([0-9.]+)", parts[6] if len(parts) > 6 else "")),
                "tv_type": "Google TV" if "com.google.android.apps.tv.launcherx" in self._probe["installed"] else "Android TV",
            }
        return self._run(work)

    def system_live(self):
        """CPU, memory, storage, uptime, temperature and the apps using most memory. Skipped while a long task
        holds the connection, like the live view."""
        if not self._lock.acquire(blocking=False):
            return {"ok": False, "error": "busy"}
        try:
            if not self._tv:
                return {"ok": False, "error": "Primero conecta con la TV."}
            raw = self._tv.sh("head -1 /proc/stat; echo ===; head -3 /proc/meminfo; echo ===; df /data | tail -1; echo ===; "
                              "cat /proc/uptime; echo ===; cat /sys/class/thermal/thermal_zone*/temp 2>/dev/null; echo ===; "
                              "ps -A -o RSS,NAME 2>/dev/null; echo ===; cat /sys/devices/system/cpu/cpu*/cpufreq/scaling_cur_freq 2>/dev/null",
                              timeout=20)
            parts = [x.strip() for x in raw.split("===")]
            cpu = None
            nums = [int(x) for x in parts[0].split()[1:] if x.isdigit()]
            if len(nums) >= 4:
                idle, total = nums[3] + (nums[4] if len(nums) > 4 else 0), sum(nums)
                prev = getattr(self, "_cpu_prev", None)
                if prev and total > prev[1]:
                    cpu = round(100.0 * (1 - (idle - prev[0]) / (total - prev[1])), 1)
                self._cpu_prev = (idle, total)
            mem = {k: int(v) for k, v in re.findall(r"^(\w+):\s+(\d+)", parts[1], re.M)} if len(parts) > 1 else {}
            df = parts[2].split() if len(parts) > 2 else []
            up = float(parts[3].split()[0]) if len(parts) > 3 and parts[3] else 0.0
            temps = []
            for t in (parts[4].split() if len(parts) > 4 else []):
                if t.lstrip("-").isdigit():
                    v = int(t) / 1000.0 if abs(int(t)) > 200 else float(t)
                    if 10 < v < 130:
                        temps.append(v)
            from . import names
            procs = []
            for line in (parts[5].splitlines()[1:] if len(parts) > 5 else []):
                bits = line.split(None, 1)
                if len(bits) == 2 and bits[0].isdigit():
                    procs.append((int(bits[0]), bits[1].strip()))
            procs.sort(reverse=True)
            top = []
            for rss, name in procs[:8]:
                base = name.split(":")[0]
                daemons = {"system_server": "Sistema Android", "surfaceflinger": "Gráficos del sistema",
                           "zygote": "Sistema (Zygote)", "zygote64": "Sistema (Zygote)", "mediaserver": "Servicio multimedia",
                           "webview_zygote": "Motor web (WebView)", "audioserver": "Servicio de audio",
                           "cameraserver": "Servicio de cámara", "logd": "Registros del sistema"}
                friendly = daemons.get(base) or (names.KNOWN[base][0] if base in names.KNOWN else None) or \
                    APP_NAMES.get(base) or (names.friendly(base)[0] if "." in base else name)
                top.append({"name": friendly, "proc": name, "mb": round(rss / 1024.0, 1)})
            # In use = everything that is not available, as Lumen TV shows it on the TV: df's own "Used" leaves out
            # the blocks Android keeps in reserve, which nobody can fill.
            size = int(df[1]) if len(df) > 1 and df[1].isdigit() else 0
            used = size - int(df[3]) if len(df) > 3 and df[3].isdigit() else 0
            freqs = [int(x) for x in (parts[6].split() if len(parts) > 6 else []) if x.isdigit()]
            return {"ok": True, "data": {
                "cpu": cpu, "mhz": round(sum(freqs) / len(freqs) / 1000) if freqs else None, "mem_total": mem.get("MemTotal", 0), "mem_avail": mem.get("MemAvailable", mem.get("MemFree", 0)),
                "disk_used": used, "disk_total": size, "uptime": up, "temp": max(temps) if temps else None, "top": top}}
        except TvError as e:
            return {"ok": False, "error": str(e)}
        finally:
            self._lock.release()

    # ------------------------------------------------------------ remote control and live view

    KEYS = {
        "up": "DPAD_UP", "down": "DPAD_DOWN", "left": "DPAD_LEFT", "right": "DPAD_RIGHT", "ok": "DPAD_CENTER",
        "back": "BACK", "home": "HOME", "menu": "MENU", "volup": "VOLUME_UP", "voldown": "VOLUME_DOWN",
        "mute": "VOLUME_MUTE", "power": "POWER", "input": "TV_INPUT", "play": "MEDIA_PLAY_PAUSE",
        "settings": "SETTINGS", "del": "DEL", "enter": "ENTER", "rew": "MEDIA_REWIND", "ff": "MEDIA_FAST_FORWARD",
    }

    def screen(self):
        """The TV's screen as a PNG data URL, or null when the TV gives an empty picture (HDMI, protected video).
        Never waits behind a long task: with the connection busy it answers 'busy' and the page tries again."""
        if not self._lock.acquire(blocking=False):
            return {"ok": False, "error": "busy"}
        try:
            if not self._tv:
                return {"ok": False, "error": "Primero conecta con la TV."}
            data = self._tv.sh_bytes("screencap -p", timeout=20)
            # Some shells turn \n into \r\n in binary output; a PNG starts with \x89PNG\r\n\x1a\n.
            if data[:4] != b"\x89PNG" and b"\x89PNG" in data[:64]:
                data = data[data.index(b"\x89PNG"):]
            if data[:8] == b"\x89PNG\r\r\n" or (b"\r\n" in data[:16] and data[4:8] == b"\r\r\n\x1a"):
                data = data.replace(b"\r\n", b"\n")
            if len(data) < 1000 or data[:4] != b"\x89PNG":
                return {"ok": True, "data": None}
            import base64
            return {"ok": True, "data": "data:image/png;base64," + base64.b64encode(data).decode("ascii")}
        except TvError as e:
            return {"ok": False, "error": str(e)}
        finally:
            self._lock.release()

    def key(self, name, long=False):
        def work():
            self._need_tv()
            code = self.KEYS.get(str(name))
            if not code:
                raise TvError("Tecla desconocida.")
            self._tv.sh(f"input keyevent {'--longpress ' if long else ''}KEYCODE_{code}", timeout=15)
            return None
        return self._run(work)

    def open_on_tv(self, what):
        """Open a Lumen TV screen on the TV: its launcher settings or its TV status screen."""
        def work():
            self._need_tv()
            action = {"settings": "io.github.linxklawyt.lumentv.action.SETTINGS",
                      "look": "com.gathin.tvhome.action.LAUNCHER_SETTINGS",
                      "status": "io.github.linxklawyt.lumentv.action.STATUS"}.get(str(what))
            if not action:
                raise TvError("Pantalla desconocida.")
            if not core.installed_version(self._tv):
                raise TvError("Lumen TV no está instalado en la tele.")
            self._tv.sh(f"am start -a {action} -n {core.LUMEN_HOME}", timeout=15)
            return None
        return self._run(work)

    def text(self, value):
        def work():
            self._need_tv()
            t = str(value)[:200]
            # input text: spaces as %s; anything the shell could read as syntax is left out.
            safe = "".join(ch for ch in t if ch.isalnum() or ch in " .,-_@:/?!+=#")
            safe = safe.replace(" ", "%s")
            if not safe:
                raise TvError("Escribe letras o números.")
            self._tv.sh(f"input text '{safe}'", timeout=20)
            return None
        return self._run(work)

    # ------------------------------------------------------------ extras, restore, close

    def dns(self, on):
        def work():
            self._need_tv()
            core.set_dns(self._tv, self._probe, bool(on), self._log)
            return None
        return self._run(work)

    def screensaver(self):
        def work():
            self._need_tv()
            core.set_screensaver(self._tv, self._probe, self._log)
            return None
        return self._run(work)

    def restore(self):
        def work():
            self._need_tv()
            core.restore(self._tv, self._probe, self._log)
            self._probe = core.probe(self._tv)
            return None
        return self._run(work)

    def enable(self, pkg):
        def work():
            self._need_tv()
            out = core.enable(self._tv, str(pkg).strip(), self._probe)
            self._log(out)
            return out
        return self._run(work)

    def port_check(self, host, port=5555):
        def work():
            if self._tv:
                self._tv.close()
                self._tv = None
            return {"state": core.adb_closed(str(host).strip(), int(port or 5555))}
        return self._run(work)


def safety_home(tv):
    from . import safety
    return safety.home_owner(tv)


# ---------------------------------------------------------------- browser mode

class Events:
    def __init__(self):
        self.q = queue.Queue()

    def emit(self, ev):
        self.q.put(ev)

    def drain(self, wait=20.0):
        out = []
        try:
            out.append(self.q.get(timeout=wait))
            while True:
                out.append(self.q.get_nowait())
        except queue.Empty:
            pass
        return out


def serve(open_browser=True, port=0):
    events = Events()
    api = Api(events.emit)
    token = secrets.token_urlsafe(24)
    root = webui_dir()
    types = {".html": "text/html; charset=utf-8", ".css": "text/css", ".js": "application/javascript",
             ".png": "image/png", ".svg": "image/svg+xml", ".ttf": "font/ttf", ".ico": "image/x-icon"}

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *a):
            pass

        def _send(self, code, body, ctype="application/json"):
            data = body if isinstance(body, bytes) else json.dumps(body, ensure_ascii=False).encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", ctype)
            self.send_header("Cache-Control", "no-store")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def do_GET(self):
            path = self.path.split("?", 1)[0]
            if path == "/":
                path = "/index.html"
            full = os.path.normpath(os.path.join(root, path.lstrip("/")))
            if not full.startswith(os.path.normpath(root)) or not os.path.isfile(full):
                return self._send(404, {"error": "not found"})
            with open(full, "rb") as f:
                self._send(200, f.read(), types.get(os.path.splitext(full)[1], "application/octet-stream"))

        def do_POST(self):
            # Only this page, which got the token in its URL, may call the API: a web site the owner visits
            # cannot guess it, so it cannot drive the TV through this server.
            if self.headers.get("X-Lumen-Token") != token:
                return self._send(403, {"error": "forbidden"})
            name = self.path.split("/api/", 1)[-1].split("?", 1)[0]
            length = int(self.headers.get("Content-Length") or 0)
            args = json.loads(self.rfile.read(length) or b"[]") if length else []
            if name == "events":
                return self._send(200, events.drain())
            fn = getattr(api, name, None)
            if name.startswith("_") or not callable(fn):
                return self._send(404, {"error": "unknown"})
            self._send(200, fn(*args))

    httpd = ThreadingHTTPServer(("127.0.0.1", port), Handler)
    url = f"http://127.0.0.1:{httpd.server_address[1]}/index.html#token={token}"
    print(f"Lumen TV: {url}")
    if open_browser:
        threading.Timer(0.6, lambda: webbrowser.open(url)).start()
    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        pass


# ---------------------------------------------------------------- native window

def window():
    import webview

    holder = {}

    def emit(ev):
        win = holder.get("win")
        if win:
            try:
                win.evaluate_js("window.LT && LT.onEvent(%s)" % json.dumps(ev, ensure_ascii=False))
            except Exception:   # noqa: BLE001 — the window may be closing
                pass

    api = Api(emit)
    win = webview.create_window(
        "Lumen TV", url=os.path.join(webui_dir(), "index.html"), js_api=api,
        width=1180, height=780, min_size=(940, 640), background_color="#07070B")
    holder["win"] = win
    webview.start(debug=bool(os.environ.get("LUMEN_DEBUG")))


def main(argv=None):
    argv = list(sys.argv[1:] if argv is None else argv)
    if "--browser" in argv:
        return serve()
    try:
        return window()
    except Exception as e:   # noqa: BLE001 — no webview backend (Linux without WebKitGTK/Qt): use the browser
        print(f"Sin ventana nativa ({e}); abriendo Lumen TV en el navegador.")
        return serve()
