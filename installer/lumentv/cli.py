"""Lumen TV Installer from a terminal: the same steps as the window.

  lumentv --host 192.168.1.50 probe
  lumentv --host 192.168.1.50 backup
  lumentv --host 192.168.1.50 suggest                  print the proposed list (nothing changes)
  lumentv --host 192.168.1.50 clean pkg1 pkg2 …        disable these, with every safety check
  lumentv --host 192.168.1.50 install [file.apk]       latest from GitHub, or a local APK
  lumentv --host 192.168.1.50 home                     make Lumen TV Home and retire the stock launcher
  lumentv --host 192.168.1.50 dns on|off
  lumentv --host 192.168.1.50 restore
  lumentv --host 192.168.1.50 portcheck [port]
  lumentv find                                         TVs with network ADB open on this machine's networks
"""
import argparse
import sys

from . import catalog, core
from .adbconn import TV, TvError, find_tvs


def main(argv=None):
    ap = argparse.ArgumentParser(prog="lumentv", description="Lumen TV Installer (terminal)")
    ap.add_argument("--host")
    ap.add_argument("--port", type=int, default=5555)
    ap.add_argument("cmd", choices=["find", "probe", "backup", "suggest", "clean", "install", "home", "dns",
                                    "restore", "portcheck", "gui"])
    ap.add_argument("args", nargs="*")
    a = ap.parse_args(argv)
    log = print
    try:
        if a.cmd == "gui":
            from .gui import main as gui
            return gui()
        if a.cmd == "find":
            for h in find_tvs():
                print(h)
            return 0
        if not a.host:
            ap.error("--host is required")
        if a.cmd == "portcheck":
            state = core.adb_closed(a.host, int(a.args[0]) if a.args else a.port)
            print({"refused": "closed (connection refused)", "open": "OPEN", "timeout": "no answer: proves nothing"}[state])
            return 0 if state == "refused" else 1
        tv = TV(a.host, a.port).connect()
        p = core.probe(tv)
        log(core.describe(p))
        if a.cmd == "backup":
            core.backup(tv, p, log)
        elif a.cmd == "suggest":
            m = catalog.match(p)
            best = m[0][1] if m else None
            log(f"List: {best.title if best else 'built from every tested TV'}")
            for r in catalog.suggest(p["installed"] - p["disabled"], p["user_apps"], best):
                log(f"{'[x]' if r['checked'] else '[ ]'} {r['pkg']:<55} {r['why']}")
        elif a.cmd == "clean":
            done, kept = core.disable(tv, p, a.args, log)
            core.settle(tv, log)
        elif a.cmd == "install":
            apk = a.args[0] if a.args else core.download_latest(log)[0]
            core.install_lumen(tv, p, apk, log)
        elif a.cmd == "home":
            if core.make_home(tv, p, log):
                core.take_home(tv, core.probe(tv), log)
        elif a.cmd == "dns":
            core.set_dns(tv, p, (a.args or ["on"])[0] == "on", log)
        elif a.cmd == "restore":
            core.restore(tv, p, log)
        tv.close()
        return 0
    except TvError as e:
        print(f"ERROR: {e}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
