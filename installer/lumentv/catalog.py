"""Debloat lists tested on real TVs (data/lists, from cleanyourtv's examples/, MIT) and how to pick one.

For a TV with a tested list, its active lines are the suggestion. For any other TV the suggestion is built
from every list: a package installed on this TV that several tested lists disable, or whose name says
telemetry or ads. Either way the owner sees every package with a checkbox before anything happens.
"""
import json
import os
import re
import sys

from . import names, safety

HERE = os.path.dirname(os.path.abspath(__file__))


def data_dir():
    base = getattr(sys, "_MEIPASS", None)   # PyInstaller
    if base:
        return os.path.join(base, "lumentv", "data")
    return os.path.join(HERE, "data")


# Packages the owner must tick to keep; nothing here is disabled without asking (PROMPT.md's checklist).
CONSENT = [
    ("streaming", "Apps de vídeo y música", re.compile(
        r"netflix|amazonvideo|primevideo|youtube|disney|hbo|wbd\.stream|hulu|spotify|dazn|plex|twitch|"
        r"crunchyroll|wuaki|rakuten|appletv|apple\.atve|paramount|peacock|tubi|pluto|deezer|"
        r"com\.google\.android\.videos|com\.google\.android\.music|tvmusic|atresplayer|movistar|vodafone|"
        r"orange|skyshowtime|filmin|mubi|max\.|viaplay|canalplus|zattoo|iptv", re.I)),
    ("assistant", "Asistente de voz", re.compile(
        r"katniss|googlequicksearchbox|alexa|\.vui|voiceassist|assistant|speech\.pumpkin|voice", re.I)),
    ("cast", "Chromecast / enviar desde el móvil", re.compile(r"mediashell|\.cast|dialservice|\.dial\b", re.I)),
    ("mirroring", "Duplicar pantalla (Miracast / AirPlay)", re.compile(
        r"mirror|miracast|wifidisplay|screencast|\.wfd|airplay|airscreen|wifidirect|dlna", re.I)),
    ("updates", "Actualizaciones del sistema", re.compile(r"systemupdate|\.ota\b|ota\.|fota|update", re.I)),
    ("games", "Juegos y tiendas extra", re.compile(r"play\.games|gamecenter|gamehub", re.I)),
]

# Words that mark telemetry, tracking and ads on any brand.
TRACKING_RE = re.compile(
    r"samba|\.acr|acrservice|alphonso|telemetr|analytic|tracking|tracker|statistic|\.stats|feedback|bugreport|"
    r"logcollect|logupload|crashreport|dataservice|datacollect|privacy\.?agent|\.da\.service|qterics|"
    r"\.ads\b|adservice|advert|promo|recommend|sponsor|demomode|demo\b|retaildemo|storedemo", re.I)


class TvList:
    def __init__(self, name, text, meta):
        self.name = name
        self.text = text
        self.meta = meta
        self.active = {}      # pkg -> comment
        self.optional = {}    # commented-out pkg -> comment
        for line in text.splitlines():
            s = line.strip()
            m = re.match(r"^([A-Za-z_][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+)\s*(?:#\s*(.*))?$", s)
            if m:
                self.active[m.group(1)] = (m.group(2) or "").strip()
                continue
            m = re.match(r"^#\s*([A-Za-z_][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+)\s*(?:#\s*(.*))?$", s)
            if m:
                self.optional[m.group(1)] = (m.group(2) or "").strip()

    @property
    def title(self):
        return self.meta.get("tv") or self.name

    def header(self):
        return "\n".join(l for l in self.text.splitlines() if l.startswith("#"))


_lists = None


def lists():
    global _lists
    if _lists is None:
        _lists = []
        root = os.path.join(data_dir(), "lists")
        for name in sorted(os.listdir(root)) if os.path.isdir(root) else []:
            path = os.path.join(root, name, "debloat.txt")
            if not os.path.isfile(path):
                continue
            with open(path, encoding="utf-8", errors="replace") as f:
                text = f.read()
            meta = {}
            mp = os.path.join(root, name, "tv.json")
            if os.path.isfile(mp):
                try:
                    with open(mp, encoding="utf-8") as f:
                        meta = json.load(f)
                except Exception:
                    meta = {}
            _lists.append(TvList(name, text, meta))
    return _lists


WEIGHTS = {"ro.product.device": 5, "ro.product.name": 5, "ro.build.product": 4, "ro.product.model": 3,
           "ro.product.board": 1, "ro.board.platform": 1}


def _has(token, hay):
    return re.search(r"(?<![a-z0-9])" + re.escape(token) + r"(?![a-z0-9])", hay) is not None


def match(probe):
    """[(score, TvList)] best first. The list's own title (tv.json) naming this device counts most, then the
    device names and the exact build ID in its header; the SoC alone is a weak hint shared by many brands."""
    build = (probe.get("ro.build.display.id") or "").lower()
    build_ids = set(re.findall(r"[a-z0-9]{2,}(?:\.[a-z0-9]+){2,}", build))
    brand = (probe.get("ro.product.manufacturer") or probe.get("ro.product.brand") or "").lower()
    out = []
    for tl in lists():
        hay = (tl.header() + " " + json.dumps(tl.meta)).lower()
        title = (tl.title + " " + tl.name).lower()
        score = 0
        for key, w in WEIGHTS.items():
            v = (probe.get(key) or "").strip().lower()
            if len(v) < 3:
                continue
            if _has(v, title):
                score += w + 4
            elif _has(v, hay):
                score += w
        for part in build_ids:
            if part in hay:
                score += 8      # the same firmware build: the strongest sign the list fits as tested
        if brand and brand in (tl.meta.get("brand", "").lower() + " " + tl.name):
            score += 1
        if score >= 8:
            out.append((score, tl))
    out.sort(key=lambda x: -x[0])
    return out


def consent_group(pkg):
    for key, label, rx in CONSENT:
        if rx.search(pkg):
            return key, label
    return None, None


def suggest(installed, user_apps, best=None):
    """Rows for the checklist: dict(pkg, why, checked, group). Only system packages installed on this TV."""
    counts = {}
    notes = {}
    for tl in lists():
        for p, c in tl.active.items():
            counts[p] = counts.get(p, 0) + 1
            if c and p not in notes:
                notes[p] = c
    rows = []
    for p in sorted(installed):
        if p in user_apps or safety.never(p):
            continue
        group, label = consent_group(p)
        why = None        # the tested list's own note (usually English)
        reason = None     # why it is proposed, in Spanish
        if best is not None and p in best.active:
            why, reason = best.active[p], "En la lista probada de tu modelo"
        elif best is not None and p in best.optional:
            why, reason = best.optional[p], "Opcional en la lista de tu modelo"
        elif counts.get(p, 0) >= 2:
            why, reason = notes.get(p), f"Desactivado en {counts[p]} teles probadas"
        elif TRACKING_RE.search(p):
            reason = "Su nombre indica rastreo, estadísticas o publicidad"
        elif group:
            reason = label
        if not reason:
            continue
        # Ticked only when this model's tested list disables it, or the name says tracking/ads, or
        # (with no tested list) nearly every tested TV disables it. Everything else is the owner's call.
        checked = group is None and ((best is not None and p in best.active) or bool(TRACKING_RE.search(p))
                                     or (best is None and counts.get(p, 0) >= 8))
        name, desc = names.friendly(p)
        rows.append({"pkg": p, "name": name, "desc": desc, "why": why or "", "reason": reason,
                     "checked": bool(checked), "group": group, "group_label": label})
    return rows
