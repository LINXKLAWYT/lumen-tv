"""What Lumen TV never disables, and the checks run before every batch.

Ported from cleanyourtv's tools/disable.sh (MIT, (c) 2026 Gathin), whose rules come from TVs that stopped
booting or lost their inputs: #884, #1578, #321, #741, #795, #1573. Keep CORE_RE identical to theirs.
"""
import re

PKG_RE = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$")

# Core Android and TV middleware: without one of these Android itself may not boot again.
CORE_RE = re.compile(
    r"^(android|android\.ext\.(services|shared)|com\.(google\.)?android\.sdksandbox|com\.android\.location\.fused|"
    r"com\.android\.systemui|com\.android\.shell|com\.android\.phone|com\.android\.settings|com\.android\.tv\.settings|"
    r"com\.(google\.)?android\.(permissioncontroller|packageinstaller|ext\.services|ext\.shared|modulemetadata)|"
    r"com\.google\.android\.overlay\.modules.*|com\.android\.providers\..*|com\.cltv\.mal|"
    r"com\.mediatek\.(tis|tv\.service|tv\.agent))$")
CORE_OK = re.compile(r"^com\.android\.providers\.(calendar|contacts|userdictionary|blockednumber)$")

# Factory and test menus: never disabled and never started, not even to look (CVTE boards flip a
# factory-mode flag the shell cannot undo).
FACTORY_RE = re.compile(r"(factory|factorytest|factorymode|\.fac\.|hkcfac|fac\.menu|\.at\.factory|"
                        r"factorymenu|\.aging|burnin)", re.I)

# What the TV needs to work: Play Store and Services, keyboards, remote and Bluetooth pairing, inputs.
NEEDED_RE = re.compile(
    r"^(com\.android\.vending|com\.google\.android\.gms|com\.google\.android\.gsf|com\.android\.bluetooth|"
    r"com\.google\.android\.tvkeyboard|com\.google\.android\.inputmethod\..*|com\.google\.android\.leanbackime|"
    r"com\.android\.inputmethod\..*|.*\.ime(\..*)?|.*inputmethod.*|.*keyboard.*|"
    r"com\.google\.android\.tv\.remote\.service|.*remotepairing.*|.*\.remotecontrol.*|.*bluetooth.*|"
    r"com\.android\.tv|com\.google\.android\.tv|com\.android\.providers\.tv|.*tvinput.*|.*\.tvx|"
    r"com\.google\.android\.webview|com\.android\.webview|com\.google\.android\.tungsten\.setupwraith|"
    r"com\.android\.provision|com\.google\.android\.tv\.frameworkpackagestubs|com\.google\.android\.packageinstaller|"
    r"com\.android\.certinstaller|com\.android\.keychain|com\.android\.se|com\.android\.externalstorage|"
    r"com\.android\.inputdevices|com\.android\.wallpaperbackup|com\.android\.defcontainer|"
    r"com\.android\.captiveportallogin|com\.android\.networkstack.*|com\.android\.wifi.*|"
    r"com\.android\.tethering.*|com\.android\.cellbroadcast.*|com\.android\.dynsystem|com\.android\.mtp)$")

# The stock launchers Lumen can take Home from.
KNOWN_LAUNCHERS = ["com.google.android.tvlauncher", "com.google.android.apps.tv.launcherx",
                   "com.google.android.leanbacklauncher", "com.mitv.tvhome", "com.droidlogic.mboxlauncher",
                   "com.amazon.tv.launcher"]
SETUP = "com.google.android.tungsten.setupwraith"

HOME_QUERY = "cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME"
CLAIM_QUERY = "cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME"


def is_core(pkg):
    return bool(CORE_RE.match(pkg)) and not CORE_OK.match(pkg)


def is_factory(pkg):
    return bool(FACTORY_RE.search(pkg))


def is_needed(pkg):
    return bool(NEEDED_RE.match(pkg))


def never(pkg):
    """A reason this package is never disabled, or None."""
    if not PKG_RE.match(pkg):
        return "no es un nombre de paquete"
    if is_core(pkg):
        return "núcleo de Android o del sistema de la TV: sin él la TV puede no arrancar"
    if is_factory(pkg):
        return "menú de fábrica o de pruebas: no se toca ni se abre"
    if is_needed(pkg):
        return "la TV lo necesita (Play, teclado, mando, Bluetooth, entradas o red)"
    return None


def home_claims(tv):
    out = tv.sh(CLAIM_QUERY)
    claims = set()
    for line in out.splitlines():
        m = re.match(r"^\s*([A-Za-z0-9_.]+)/([A-Za-z0-9_.$]+)\s*$", line)
        if m:
            claims.add(m.group(1) + "/" + m.group(2))
    return claims


def launchers_in(claims):
    out = set()
    for c in claims:
        pkg, act = c.split("/", 1)
        if act.endswith("FallbackHome") or is_factory(pkg):
            continue
        if pkg in (SETUP, "com.android.tv.settings", "com.android.settings", "com.android.provision"):
            continue
        out.add(pkg)
    return out


def home_owner(tv):
    """The package that answers Home now, or '' if the TV cannot say (or Home is the chooser)."""
    last = [l.strip() for l in tv.sh(HOME_QUERY).splitlines() if l.strip()]
    pkg = last[-1].split("/")[0] if last else ""
    if PKG_RE.match(pkg) and pkg != "android":
        return pkg
    m = re.search(r"mHomeProcess:.*[: ]([A-Za-z0-9_.]+)/[A-Za-z0-9_.]+", tv.sh("dumpsys activity | grep mHomeProcess"))
    return m.group(1) if m and PKG_RE.match(m.group(1)) else ""


def setupwraith_owns_wifi(tv):
    """True when a saved Wi-Fi network belongs to setupwraith: disabling it would take the TV off Wi-Fi."""
    out = tv.sh("dumpsys wifi | grep -o 'cname=[^ ]*'")
    return "setupwraith" in out


def input_drivers(tv, pkgs):
    """Packages that ask for TV_INPUT_HARDWARE (the layer under HDMI/AV/tuner), plus any whose dump cannot be read."""
    sdk = int(tv.prop("ro.build.version.sdk") or 0)
    keep = {}
    for p in pkgs:
        d = tv.sh(f"dumpsys package {p}", timeout=60)
        if "hung system process" in d:
            keep[p] = "dumpsys está desactivado (reinicia la TV y vuelve a intentarlo)"
        elif "requested permissions:" in d:
            block = d.split("requested permissions:", 1)[1]
            block = re.split(r"(install|runtime) permissions:|User \d+:", block)[0]
            if "TV_INPUT_HARDWARE" in block:
                keep[p] = "controla las entradas HDMI/AV/sintonizador"
        elif "Unable to find" in d:
            pass
        elif f"Package [{p}]" in d and sdk >= 23:
            pass
        else:
            keep[p] = "no se pudo comprobar si controla las entradas"
    return keep


def handlers(tv):
    """Packages that open the TV's inputs/channels and its Settings."""
    q = "cmd package query-activities --brief"
    names = set()
    for cmd in (f"{q} -a android.intent.action.VIEW -t vnd.android.cursor.item/channel",
                f"{q} -a android.settings.SETTINGS"):
        for line in tv.sh(cmd).splitlines():
            m = re.match(r"^\s*([A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+)/", line)
            if m:
                names.add(m.group(1))
    return names


def guard(tv, pkgs, lumen_pkg, log):
    """Drop every package the checks keep. Returns (to_disable, {pkg: reason kept})."""
    kept = {}
    todo = []
    for p in pkgs:
        r = never(p)
        if r:
            kept[p] = r
        else:
            todo.append(p)
    if not todo:
        return todo, kept
    installed = {l.split(":", 1)[1].strip() for l in tv.sh("pm list packages").splitlines() if ":" in l}
    for p in list(todo):
        if p not in installed:
            todo.remove(p)
    # Handlers of inputs and Settings.
    try:
        for p in handlers(tv) & set(todo):
            kept[p] = "abre las entradas o los Ajustes de la TV"
            todo.remove(p)
    except Exception as e:
        log(f"Aviso: no se pudo comprobar qué abre las entradas y Ajustes ({e}).")
    # Input drivers.
    for p, why in input_drivers(tv, todo).items():
        kept[p] = why
        todo.remove(p)
    # setupwraith and the Wi-Fi network it may own.
    if SETUP in todo and setupwraith_owns_wifi(tv):
        kept[SETUP] = ("la red Wi-Fi se guardó durante la configuración inicial: desactivarlo borraría la red. "
                       "Olvida la red y vuelve a unirte en Ajustes, y repite")
        todo.remove(SETUP)
    # Home: never leave the TV without a launcher.
    owner = home_owner(tv)
    claims = home_claims(tv)
    launchers = launchers_in(claims)
    # Lumen installed, enabled and answering HOME: the TV keeps a Home if the stock launcher goes. On TVs whose
    # stock launcher has a higher priority (Sony: 2 against 0) Lumen can only become Home this way.
    lumen_answers = any(c.startswith(lumen_pkg + "/") for c in claims) and lumen_pkg not in todo
    for p in list(todo):
        if p not in launchers and p not in KNOWN_LAUNCHERS:
            continue
        if p != lumen_pkg and ((owner and owner == lumen_pkg) or lumen_answers):
            # Lumen is the preferred Home already, so a stock launcher may go; the caller checks
            # mFocusedApp after the next Home press (setupwraith's RecoveryActivity can still win, #1573).
            continue
        kept[p] = "es el launcher que hace de Inicio: primero instala Lumen TV como Inicio"
        todo.remove(p)
    # launcherx with a second user and smartdevice: crash loop on the app buttons.
    if "com.google.android.apps.tv.launcherx" in todo:
        users = tv.sh("pm list users").count("UserInfo{")
        smart = "package:" in tv.sh("pm path com.smartdevice.global.service")
        if smart and users > 1:
            kept["com.google.android.apps.tv.launcherx"] = ("con com.smartdevice.global.service y más de un usuario "
                                                            "falla con los botones del mando")
            todo.remove("com.google.android.apps.tv.launcherx")
    # CVTE boards keep their stock launcher.
    for p in list(todo):
        if p.startswith("com.cvte.tv.launcher"):
            kept[p] = "en placas CVTE el launcher de serie se deja activado"
            todo.remove(p)
    return todo, kept
