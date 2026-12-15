"""Mis teles: the TVs this computer has connected to, kept in ~/LumenTV/teles.json.

Each TV is known by a fingerprint (SHA-256 of its serial number and device name), never by the serial itself,
so it is recognised again when the router hands it a new IP address. With it are kept the last address, a
friendly name, when it was last seen, and what was set up from here (the dock), so reconnecting brings it all back.
Nothing leaves this computer.
"""
import hashlib
import json
import os
import time

from . import core


def _path():
    return os.path.join(core.home_dir(), "teles.json")


def load():
    try:
        with open(_path(), encoding="utf-8") as f:
            data = json.load(f)
        return data if isinstance(data, list) else []
    except Exception:   # noqa: BLE001 — a missing or damaged file is an empty list
        return []


def save(items):
    tmp = _path() + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(items, f, indent=2, ensure_ascii=False)
    os.replace(tmp, _path())


def fingerprint(tv):
    serial = tv.prop("ro.serialno") or tv.prop("ro.boot.serialno")
    device = tv.prop("ro.product.device")
    model = tv.prop("ro.product.model")
    return hashlib.sha256(f"{serial}|{device}|{model}".encode("utf-8")).hexdigest()[:20]


def get(tv_id):
    for d in load():
        if d.get("id") == tv_id:
            return d
    return None


def remember(tv, probe, **extra):
    """Add or update this TV; returns its entry."""
    tv_id = fingerprint(tv)
    items = load()
    entry = next((d for d in items if d.get("id") == tv_id), None)
    if entry is None:
        entry = {"id": tv_id, "added": int(time.time())}
        items.append(entry)
    brand = probe.get("ro.product.manufacturer") or probe.get("ro.product.brand") or ""
    entry.update({
        "name": entry.get("name") or f"{brand} {probe.get('ro.product.model', '')}".strip(),
        "model": probe.get("ro.product.model", ""),
        "brand": brand,
        "host": tv.host,
        "port": tv.port,
        "last_seen": int(time.time()),
        "folder": core.tv_dir(probe),
    })
    entry.update(extra)
    save(items)
    return entry


def update(tv_id, **fields):
    items = load()
    for d in items:
        if d.get("id") == tv_id:
            d.update(fields)
    save(items)


def forget(tv_id):
    save([d for d in load() if d.get("id") != tv_id])


def has_backup(probe):
    folder = core.tv_dir(probe)
    return any(n.startswith("backup-") for n in os.listdir(folder)) if os.path.isdir(folder) else False
