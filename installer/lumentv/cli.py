"""Lumen TV from a terminal: everything the app does, for people and for AI agents.

  python -m lumentv find                               TVs with network ADB open on this network
  python -m lumentv --host 192.168.1.50 probe          connect and describe the TV
  python -m lumentv --host 192.168.1.50 backup         save its settings on this computer (needed before clean)
  python -m lumentv --host 192.168.1.50 suggest        what could be turned off, and why (changes nothing)
  python -m lumentv --host 192.168.1.50 clean PKG...   turn these packages off, with every safety check
  python -m lumentv --host 192.168.1.50 reboot-check   restart the TV and see whether they stayed off
  python -m lumentv --host 192.168.1.50 install [APK]  install or update the Lumen TV launcher
  python -m lumentv --host 192.168.1.50 home [--retire-stock]   make it Home
  python -m lumentv --host 192.168.1.50 apps           apps that can go in the dock
  python -m lumentv --host 192.168.1.50 dock PKG...    the dock, in this order (4 to 7 apps)
  python -m lumentv --host 192.168.1.50 media          install or update Lumen Media, the player
  python -m lumentv --host 192.168.1.50 dns on|off     ad-blocking DNS
  python -m lumentv --host 192.168.1.50 homescreen NAME       esfera, carrusel, rail, indice or cortina
  python -m lumentv --host 192.168.1.50 wallpaper FILE|off    your own background (JPG, PNG, WebP or GIF)
  python -m lumentv --host 192.168.1.50 saver TEMPLATE [...]  screensaver: reloj, minimal, agujas,
                                                       fotos PICTURE..., or mensaje "TEXT"
  python -m lumentv --host 192.168.1.50 screensaver    make Lumen TV's screensaver the TV's
  python -m lumentv --host 192.168.1.50 screen [FILE]  screenshot (PNG)
  python -m lumentv --host 192.168.1.50 key NAME...    press remote keys: up down left right ok back home ...
  python -m lumentv --host 192.168.1.50 text WORDS     type on the TV
  python -m lumentv --host 192.168.1.50 status         specs and live use
  python -m lumentv --host 192.168.1.50 enable PKG     turn one package back on
  python -m lumentv --host 192.168.1.50 restore        undo everything Lumen TV changed
  python -m lumentv --host 192.168.1.50 portcheck      is network ADB closed?
  python -m lumentv saved                              TVs this computer knows

--json prints one JSON object, {"ok": true, "data": ...} or {"ok": false, "error": "..."}, and sends the log to
stderr. Exit status: 0 done, 1 it failed or the TV refused, 2 wrong command line. Without --host, the only saved TV
is used.
"""
import argparse
import base64
import json
import os
import sys
import time


def _screen(api, args):
    r = api.screen()
    if not r["ok"]:
        return r
    if r["data"] is None:
        return {"ok": True, "data": {"file": None, "note": "The TV does not let this picture be captured (HDMI, live TV, protected video)."}}
    path = os.path.abspath(args[0] if args else "lumentv-screen.png")
    with open(path, "wb") as f:
        f.write(base64.b64decode(r["data"].split(",", 1)[1]))
    return {"ok": True, "data": {"file": path}}


def _keys(api, args):
    unknown = [k for k in args if k not in api.KEYS]
    if unknown or not args:
        return {"ok": False, "error": f"Unknown key: {', '.join(unknown) or '(none)'}. Keys: {' '.join(sorted(api.KEYS))}"}
    for k in args:
        r = api.key(k)
        if not r["ok"]:
            return r
        time.sleep(0.25)
    return {"ok": True, "data": {"pressed": list(args)}}


def _b64(path):
    with open(path, "rb") as f:
        return base64.b64encode(f.read()).decode("ascii")


def _wallpaper(api, args):
    if len(args) != 1:
        return {"ok": False, "error": "Name one picture, or off."}
    try:
        return api.set_wallpaper(None if args[0] == "off" else _b64(args[0]))
    except OSError as e:
        return {"ok": False, "error": f"Cannot read {args[0]}: {e.strerror}"}


def _saver(api, args):
    template, rest = (args[0], args[1:]) if args else (None, [])
    if template != "fotos":
        return api.set_saver({"template": template, "text": " ".join(rest)})
    try:
        photos = [_b64(p) for p in rest]
    except OSError as e:
        return {"ok": False, "error": f"Cannot read {e.filename}: {e.strerror}"}
    if photos:
        r = api.saver_begin()
        for i, p in enumerate(photos):
            r = api.saver_photo(i, p) if r["ok"] else r
        if not r["ok"]:
            return r
    return api.set_saver({"template": template}, bool(photos))      # none named: the ones already on the TV


def _home(api, args, retire=False):
    r = api.make_home()
    if not r["ok"] or r["data"]["ok"]:
        return r
    if retire:
        done = api.take_home()
        return {"ok": True, "data": {"ok": True, "disabled": done["data"]["disabled"]}} if done["ok"] else done
    r["data"]["next"] = ("This TV gives priority to its own Home. With the owner's agreement run: home --retire-stock "
                         "(it turns the stock Home off, checks that Lumen TV opens, and undoes it at once if not).")
    return r


def _status(api, args):
    info = api.system_info()
    if not info["ok"]:
        return info
    api.system_live()          # the processor's load needs two readings
    time.sleep(1)
    live = api.system_live()
    return {"ok": True, "data": {"specs": info["data"], "live": live.get("data")}}


COMMANDS = {
    "probe": lambda api, a: api.status(),
    "backup": lambda api, a: api.backup(),
    "suggest": lambda api, a: api.suggestions(),
    "clean": lambda api, a: api.clean(a) if a else {"ok": False, "error": "Name the packages to turn off (see suggest)."},
    "reboot-check": lambda api, a: api.reboot_check(),
    "install": lambda api, a: api.install_lumen(a[0] if a else None),
    "home": _home,
    "apps": lambda api, a: api.dock_candidates(),
    "dock": lambda api, a: api.push_dock(a, len(a)) if 4 <= len(a) <= 7 else {"ok": False, "error": "The dock takes 4 to 7 packages (see apps)."},
    "media": lambda api, a: api.install_media(),
    "dns": lambda api, a: api.dns(a[0] == "on") if a in (["on"], ["off"]) else {"ok": False, "error": "dns on, or dns off"},
    "homescreen": lambda api, a: api.set_home_screen(a[0]) if len(a) == 1 else {"ok": False, "error": "Name one Home screen."},
    "wallpaper": _wallpaper,
    "saver": _saver,
    "screensaver": lambda api, a: api.screensaver(),
    "screen": _screen,
    "key": _keys,
    "text": lambda api, a: api.text(" ".join(a)),
    "status": _status,
    "enable": lambda api, a: api.enable(a[0]) if len(a) == 1 else {"ok": False, "error": "Name one package."},
    "restore": lambda api, a: api.restore(),
}
ALONE = ("find", "saved", "portcheck", "gui")


def _show(command, data):
    """The human version of an answer."""
    if command == "suggest":
        print(f"Lista: {data['list'] or 'hecha a partir de todas las teles probadas'}")
        for r in data["rows"]:
            print(f"{'[x]' if r['checked'] else '[ ]'} {r['name']:<46} {r['pkg']}\n      {r['desc'] or r['why'] or r['reason']}")
    elif command == "apps":
        for a in data["apps"]:
            print(f"{a['name']:<28} {a['pkg']}")
    elif command == "find":
        print("\n".join(data["tvs"]) or "Ninguna tele responde en el puerto 5555.")
    elif data is not None:
        print(json.dumps(data, ensure_ascii=False, indent=2))


def main(argv=None):
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(encoding="utf-8", errors="replace")
    ap = argparse.ArgumentParser(prog="lumentv", description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--host", help="the TV's address")
    ap.add_argument("--port", type=int, default=5555)
    ap.add_argument("--json", action="store_true", help="one JSON object on stdout, the log on stderr")
    ap.add_argument("--retire-stock", action="store_true", help="with home: also turn the TV's own Home off")
    ap.add_argument("cmd", choices=[*ALONE, *COMMANDS], metavar="command")
    ap.add_argument("args", nargs="*")
    a = ap.parse_args(argv)

    if a.cmd == "gui":
        from .gui import main as gui
        return gui()

    from . import core, devices
    from .adbconn import find_tvs
    from .webapp import Api

    def emit(ev):
        if ev.get("type") == "log":
            print(ev["text"], file=sys.stderr, flush=True)

    try:
        if a.cmd == "find":
            res = {"ok": True, "data": {"tvs": find_tvs()}}
        elif a.cmd == "saved":
            res = Api(emit).saved_tvs()
        else:
            host = a.host
            if not host:
                known = devices.load()
                if len(known) != 1:
                    ap.error("--host is needed: " + ("no TV is saved yet" if not known else "more than one TV is saved"))
                host = known[0]["host"]
            if a.cmd == "portcheck":
                state = core.adb_closed(host, int(a.args[0]) if a.args else a.port)
                closed = state == "refused"
                res = {"ok": True, "data": {"closed": closed, "state": state, "note": {
                    "refused": "Closed: the TV refuses the connection.", "open": "Still open: debugging is on.",
                    "timeout": "No answer, which proves nothing: turn the TV on and check again."}[state]}}
            else:
                api = Api(emit)
                res = api.connect(host, a.port)
                if res["ok"]:
                    fn = COMMANDS[a.cmd]
                    res = fn(api, a.args, a.retire_stock) if a.cmd == "home" else fn(api, a.args)
                    api.disconnect()
    except KeyboardInterrupt:
        return 1

    if a.json:
        print(json.dumps(res, ensure_ascii=False))
    elif res["ok"]:
        _show(a.cmd, res["data"])
    elif res["error"]:
        print(f"ERROR: {res['error']}", file=sys.stderr)
    return 0 if res["ok"] else 1


if __name__ == "__main__":
    sys.exit(main())
