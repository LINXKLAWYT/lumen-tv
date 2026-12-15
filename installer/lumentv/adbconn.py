"""ADB over the network to an Android TV, with no adb binary: the adb_shell package.

The key that the TV is asked to trust lives in ~/.lumentv/adbkey (0600). Anyone who can read it gets a
shell on every TV that accepted it, so it never leaves this machine.
"""
import base64
import hashlib
import ipaddress
import os
import re
import socket
import stat
import time
from concurrent.futures import ThreadPoolExecutor

from adb_shell.adb_device import AdbDeviceTcp
from adb_shell.auth.keygen import keygen
from adb_shell.auth.sign_pythonrsa import PythonRSASigner

KEYDIR = os.path.join(os.path.expanduser("~"), ".lumentv")
KEY = os.path.join(KEYDIR, "adbkey")
STOCK_KEY = os.path.join(os.path.expanduser("~"), ".android", "adbkey")


class TvError(Exception):
    """Something the TV refused or could not do, in words for the owner."""


def _restrict(path, mode):
    try:
        os.chmod(path, mode)
    except OSError:
        pass


def _signers():
    os.makedirs(KEYDIR, mode=0o700, exist_ok=True)
    _restrict(KEYDIR, 0o700)
    if not os.path.exists(KEY):
        old = os.umask(0o077) if hasattr(os, "umask") else None
        try:
            keygen(KEY)
        finally:
            if old is not None:
                os.umask(old)
    for p in (KEY, KEY + ".pub"):
        _restrict(p, stat.S_IRUSR | stat.S_IWUSR)
    with open(KEY) as f:
        priv = f.read()
    with open(KEY + ".pub") as f:
        pub = f.read()
    keys = [PythonRSASigner(pub, priv)]
    # The stock adb key as well, so a TV that already trusts it needs no new prompt.
    try:
        with open(STOCK_KEY) as f:
            spriv = f.read()
        with open(STOCK_KEY + ".pub") as f:
            spub = f.read()
        keys.append(PythonRSASigner(spub, spriv))
    except Exception:
        pass
    return keys


def port_open(host, port=5555, timeout=1.5):
    """'open', 'refused' or 'timeout' (filtered, asleep or not there)."""
    s = socket.socket(socket.AF_INET6 if ":" in host else socket.AF_INET)
    s.settimeout(timeout)
    try:
        s.connect((host, port))
        return "open"
    except ConnectionRefusedError:
        return "refused"
    except (socket.timeout, OSError):
        return "timeout"
    finally:
        s.close()


def local_networks():
    """The /24 networks of this machine's own private IPv4 addresses."""
    nets = set()
    addrs = set()
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            addrs.add(info[4][0])
    except OSError:
        pass
    # The address the default route would use.
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("192.0.2.1", 9))
        addrs.add(s.getsockname()[0])
        s.close()
    except OSError:
        pass
    for a in addrs:
        ip = ipaddress.ip_address(a)
        if ip.is_private and not ip.is_loopback and not ip.is_link_local:
            nets.add(ipaddress.ip_network(f"{a}/24", strict=False))
    return sorted(nets, key=str)


def arp_neighbours():
    """Addresses this machine has talked to recently (its ARP table): the TV is usually among them."""
    import subprocess
    try:
        out = subprocess.run(["arp", "-a"], capture_output=True, text=True, timeout=10,
                             creationflags=0x08000000 if os.name == "nt" else 0).stdout
    except Exception:   # noqa: BLE001 — no arp command: the sweep alone
        return []
    found = []
    for ip in re.findall(r"\b(\d{1,3}(?:\.\d{1,3}){3})\b", out):
        try:
            a = ipaddress.ip_address(ip)
        except ValueError:
            continue
        if a.is_private and not a.is_loopback and not a.is_link_local and not ip.endswith(".255") and ip not in found:
            found.append(ip)
    return found


def find_tvs(progress=None):
    """Addresses on this machine's own /24 networks that answer on 5555, the network ADB port.

    A TV whose Wi-Fi is saving power can take a second or more to answer the first packet, so the sweep is
    followed by a slower second look at the devices this machine already knows (its ARP table)."""
    nets = local_networks()
    hosts = [str(h) for net in nets for h in net.hosts()]
    found = []
    with ThreadPoolExecutor(max_workers=48) as pool:
        for i, (h, state) in enumerate(zip(hosts, pool.map(lambda h: port_open(h, 5555, 1.2), hosts))):
            if state == "open":
                found.append(h)
            if progress and i % 16 == 0:
                progress(i, len(hosts) + 1)
    again = [h for h in arp_neighbours() if h not in found and any(ipaddress.ip_address(h) in n for n in nets)]
    with ThreadPoolExecutor(max_workers=16) as pool:
        for h, state in zip(again, pool.map(lambda h: port_open(h, 5555, 3.0), again)):
            if state == "open":
                found.append(h)
    if progress:
        progress(1, 1)
    return found


class TV:
    def __init__(self, host, port=5555):
        self.host = host
        self.port = int(port)
        self.dev = None

    def connect(self, auth_timeout=120):
        state = port_open(self.host, self.port)
        if state != "open":
            raise TvError(
                f"{self.host}:{self.port} no responde ({state}). Comprueba que la TV está encendida, en la misma red, "
                "y que la Depuración USB / ADB por red está activada en Opciones de desarrollador.")
        dev = AdbDeviceTcp(self.host, self.port, default_transport_timeout_s=30.0)
        try:
            dev.connect(rsa_keys=_signers(), transport_timeout_s=30.0, auth_timeout_s=float(auth_timeout))
        except Exception as e:
            text = str(e)
            if "STLS" in text:
                raise TvError("Ese es el puerto de Depuración inalámbrica (pide TLS). Usa el puerto 5555: "
                              "consulta la guía, apartado 'Google TV con Depuración inalámbrica'.")
            raise TvError(f"No se pudo conectar ni autorizar ({text or type(e).__name__}). "
                          "Acepta el aviso '¿Permitir depuración USB?' en la TV e inténtalo otra vez.")
        self.dev = dev
        return self

    def close(self):
        try:
            if self.dev:
                self.dev.close()
        finally:
            self.dev = None

    def sh(self, cmd, timeout=120):
        """One shell command. Never chain pm commands: some firmware stops after the first."""
        if not self.dev:
            raise TvError("No hay conexión con la TV.")
        try:
            out = self.dev.shell(cmd, read_timeout_s=float(timeout))
        except Exception as e:
            raise TvError(f"La TV dejó de responder a: {cmd} ({e})")
        if isinstance(out, bytes):
            out = out.decode("utf-8", "replace")
        return (out or "").replace("\r", "")

    def sh_bytes(self, cmd, timeout=30):
        """One shell command whose output is binary (a screenshot)."""
        if not self.dev:
            raise TvError("No hay conexión con la TV.")
        try:
            return self.dev.shell(cmd, read_timeout_s=float(timeout), decode=False) or b""
        except Exception as e:
            raise TvError(f"La TV dejó de responder ({e})")

    def prop(self, name):
        return self.sh(f"getprop {name}").strip()

    def push(self, local, remote, progress=None):
        """Base64 chunks through the shell (the adb_shell file push can hang on large files), md5-checked."""
        with open(local, "rb") as f:
            data = f.read()
        want = hashlib.md5(data).hexdigest()
        tmp = remote + ".b64"
        self.sh(f"rm -f '{tmp}' '{remote}'")
        chunk = 36 * 1024
        parts = [data[i:i + chunk] for i in range(0, len(data), chunk)] or [b""]
        for i, part in enumerate(parts):
            b64 = base64.b64encode(part).decode("ascii")
            self.sh(f"printf '%s' '{b64}' >> '{tmp}'")
            if progress:
                progress(i + 1, len(parts))
        self.sh(f"base64 -d '{tmp}' > '{remote}'; rm -f '{tmp}'")
        got = self.sh(f"md5sum '{remote}'").split()
        if not got or got[0] != want:
            self.sh(f"rm -f '{remote}'")
            raise TvError("El archivo llegó dañado a la TV (md5 distinto). Vuelve a intentarlo.")

    def reboot(self):
        try:
            self.dev.reboot(fastboot=False) if hasattr(self.dev, "reboot") else self.sh("reboot", timeout=5)
        except Exception:
            pass
        self.close()

    def wait_boot(self, timeout=240, log=None):
        """Reconnect after a reboot and wait for sys.boot_completed."""
        end = time.time() + timeout
        time.sleep(30)
        while time.time() < end:
            try:
                self.connect(auth_timeout=20)
                if self.prop("sys.boot_completed") == "1":
                    time.sleep(10)
                    return True
                self.close()
            except Exception:
                pass
            if log:
                log("Esperando a que la TV termine de arrancar…")
            time.sleep(10)
        return False
