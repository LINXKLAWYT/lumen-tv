"""Lumen TV Installer: a step-by-step window over core.py. Every long task runs in a thread and logs below."""
import queue
import threading
import time
import tkinter as tk
import webbrowser
from tkinter import filedialog, messagebox, ttk

from . import catalog, core, guide
from .adbconn import TV, TvError, find_tvs

BG = "#0b0b10"
PANEL = "#15151d"
FG = "#f2f2f7"
DIM = "#9a9aa8"
ACCENT = "#ff3b5c"
OK = "#2ecc71"


class App:
    def __init__(self, root):
        self.root = root
        self.tv = None
        self.probe = None
        self.backed_up = False
        self.rows = []
        self.best = None
        self.q = queue.Queue()
        root.title(f"{core.APP_NAME} Installer")
        root.geometry("1080x760")
        root.minsize(900, 640)
        root.configure(bg=BG)
        self._icon()
        self._style()

        head = tk.Frame(root, bg=BG)
        head.pack(fill="x", padx=18, pady=(14, 6))
        tk.Label(head, text="Lumen TV", fg=FG, bg=BG, font=("Segoe UI", 22, "bold")).pack(side="left")
        tk.Label(head, text="  limpia tu Android TV e instala un Inicio propio", fg=DIM, bg=BG,
                 font=("Segoe UI", 11)).pack(side="left", pady=(8, 0))
        self.status = tk.Label(head, text="Sin conectar", fg=DIM, bg=BG, font=("Segoe UI", 10))
        self.status.pack(side="right")

        pane = ttk.PanedWindow(root, orient="vertical")
        pane.pack(fill="both", expand=True, padx=14, pady=6)
        self.nb = ttk.Notebook(pane)
        logf = tk.Frame(pane, bg=PANEL)
        pane.add(self.nb, weight=4)
        pane.add(logf, weight=1)
        self.log_box = tk.Text(logf, height=8, bg=PANEL, fg=FG, insertbackground=FG, relief="flat",
                               font=("Consolas", 9), wrap="word")
        self.log_box.pack(fill="both", expand=True, padx=6, pady=6)

        self._tab_guide()
        self._tab_connect()
        self._tab_backup()
        self._tab_clean()
        self._tab_launcher()
        self._tab_extras()
        self._tab_restore()
        self._tab_close()
        self.nb.select(1)
        root.after(100, self._drain)

    # ------------------------------------------------------------ plumbing

    def _icon(self):
        """The Lumen TV logo on the window, the taskbar and the Dock."""
        try:
            import os
            path = os.path.join(catalog.data_dir(), "icon", "lumentv-512.png")
            self._logo = tk.PhotoImage(file=path)
            self.root.iconphoto(True, self._logo)
        except Exception:   # noqa: BLE001 — the icon is decoration; never stop the installer for it
            pass

    def _style(self):
        s = ttk.Style()
        try:
            s.theme_use("clam")
        except tk.TclError:
            pass
        s.configure(".", background=BG, foreground=FG, fieldbackground=PANEL, font=("Segoe UI", 10))
        s.configure("TNotebook", background=BG, borderwidth=0)
        s.configure("TNotebook.Tab", background=PANEL, foreground=DIM, padding=(14, 7))
        s.map("TNotebook.Tab", background=[("selected", ACCENT)], foreground=[("selected", "#ffffff")])
        s.configure("TFrame", background=BG)
        s.configure("TLabel", background=BG, foreground=FG)
        s.configure("Dim.TLabel", foreground=DIM)
        s.configure("H.TLabel", font=("Segoe UI", 15, "bold"))
        s.configure("TButton", background=PANEL, foreground=FG, padding=(12, 7), borderwidth=0)
        s.map("TButton", background=[("active", "#2a2a36")])
        s.configure("Accent.TButton", background=ACCENT, foreground="#ffffff")
        s.map("Accent.TButton", background=[("active", "#ff5c78")])
        s.configure("TCheckbutton", background=BG, foreground=FG)
        s.configure("Treeview", background=PANEL, fieldbackground=PANEL, foreground=FG, rowheight=26)
        s.configure("Treeview.Heading", background="#22222c", foreground=FG)
        s.configure("TEntry", fieldbackground=PANEL, foreground=FG)

    def log(self, text):
        self.q.put(("log", text))

    def _drain(self):
        try:
            while True:
                kind, val = self.q.get_nowait()
                if kind == "log":
                    self.log_box.insert("end", val + "\n")
                    self.log_box.see("end")
                elif kind == "call":
                    val()
        except queue.Empty:
            pass
        self.root.after(100, self._drain)

    def ui(self, fn):
        self.q.put(("call", fn))

    def run(self, title, fn, done=None):
        """Run fn in a thread; errors are shown, not raised."""
        self.log(f"— {title}")

        def work():
            try:
                res = fn()
                if done:
                    self.ui(lambda: done(res))
            except TvError as e:
                self.log(f"ERROR: {e}")
                self.ui(lambda: messagebox.showerror(core.APP_NAME, str(e)))
            except Exception as e:   # noqa: BLE001 — shown to the owner
                self.log(f"ERROR inesperado: {e!r}")
                self.ui(lambda: messagebox.showerror(core.APP_NAME, f"Error inesperado:\n{e!r}"))
        threading.Thread(target=work, daemon=True).start()

    def need_tv(self):
        if not self.tv or not self.probe:
            messagebox.showwarning(core.APP_NAME, "Primero conecta con la TV (pestaña Conectar).")
            return False
        return True

    def _page(self, title, intro):
        f = ttk.Frame(self.nb, padding=18)
        self.nb.add(f, text=title)
        ttk.Label(f, text=title.split("·")[-1].strip(), style="H.TLabel").pack(anchor="w")
        ttk.Label(f, text=intro, style="Dim.TLabel", wraplength=980, justify="left").pack(anchor="w", pady=(4, 12))
        return f

    # ------------------------------------------------------------ tabs

    def _tab_guide(self):
        f = ttk.Frame(self.nb, padding=10)
        self.nb.add(f, text="Guía")
        t = tk.Text(f, bg=PANEL, fg=FG, relief="flat", wrap="word", font=("Segoe UI", 10), padx=14, pady=10)
        t.insert("1.0", guide.TEXT)
        t.configure(state="disabled")
        t.pack(fill="both", expand=True)

    def _tab_connect(self):
        f = self._page("1 · Conectar", guide.CONNECT_SHORT)
        row = ttk.Frame(f)
        row.pack(anchor="w")
        ttk.Label(row, text="IP de la TV").pack(side="left")
        self.ip = ttk.Entry(row, width=18)
        self.ip.pack(side="left", padx=6)
        ttk.Label(row, text="Puerto").pack(side="left")
        self.port = ttk.Entry(row, width=7)
        self.port.insert(0, "5555")
        self.port.pack(side="left", padx=6)
        ttk.Button(row, text="Buscar en mi red", command=self.on_find).pack(side="left", padx=6)
        ttk.Button(row, text="Conectar", style="Accent.TButton", command=self.on_connect).pack(side="left", padx=6)
        self.found = ttk.Label(f, text="", style="Dim.TLabel")
        self.found.pack(anchor="w", pady=6)
        self.info = ttk.Label(f, text="", wraplength=980, justify="left")
        self.info.pack(anchor="w", pady=10)

    def on_find(self):
        def work():
            return find_tvs(lambda i, n: self.ui(lambda: self.found.configure(text=f"Buscando… {i}/{n}")))

        def done(hosts):
            if hosts:
                self.ip.delete(0, "end")
                self.ip.insert(0, hosts[0])
                self.found.configure(text="Responden en el puerto 5555: " + ", ".join(hosts))
            else:
                self.found.configure(text="Nada responde en el puerto 5555. Activa la depuración en la TV "
                                          "o escribe su IP (Ajustes > Red > Estado).")
        self.run("Buscando televisores con ADB abierto en tu red", work, done)

    def on_connect(self):
        host = self.ip.get().strip()
        if not host:
            messagebox.showinfo(core.APP_NAME, "Escribe la IP de la TV o pulsa Buscar en mi red.")
            return
        self.log("Si la TV muestra '¿Permitir depuración USB?', marca 'Permitir siempre' y acepta.")
        messagebox.showinfo(core.APP_NAME, "Ahora puede aparecer en la TV el aviso '¿Permitir depuración USB?'.\n"
                                           "Marca 'Permitir siempre desde este ordenador' y pulsa Aceptar.")

        def work():
            if self.tv:
                self.tv.close()
            tv = TV(host, int(self.port.get() or 5555)).connect()
            return tv, core.probe(tv)

        def done(res):
            self.tv, self.probe = res
            p = self.probe
            desc = core.describe(p)
            self.status.configure(text=desc, fg=OK)
            warn = []
            if core.NOT_ANDROID.search(desc):
                warn.append("Esta TV no es Android TV: Lumen no aplica. Ve a https://cleanyour.tv/not-android")
            if p["sdk"] < core.MIN_SDK:
                warn.append(f"Android demasiado antiguo para el launcher (SDK {p['sdk']} < {core.MIN_SDK}); "
                            "la limpieza sí funciona.")
            if p.get("ro.adb.secure") == "0":
                warn.append("Esta TV acepta ADB sin autorización (ro.adb.secure=0): cierra la depuración al terminar.")
            if p["cvte"]:
                warn.append("Placa CVTE: se mantiene su launcher de serie y no se activan ayudas del mando.")
            m = catalog.match(p)
            self.best = m[0][1] if m else None
            lst = (f"Lista probada para tu modelo: {self.best.title}" if self.best else
                   "No hay lista probada exacta: se propondrá una a partir de 549 TV probadas.")
            lv = core.installed_version(self.tv)
            self.info.configure(text="\n".join([desc, f"Inicio actual: {p['home'] or '?'}", lst,
                                                f"Lumen TV instalado: {lv or 'no'}"] + warn))
            self.log("Conectado: " + desc)
            self.refresh_clean()
            self.refresh_launcher()
        self.run(f"Conectando con {host}", work, done)

    def _tab_backup(self):
        f = self._page("2 · Copia de seguridad", guide.BACKUP_SHORT)
        ttk.Button(f, text="Hacer copia de seguridad", style="Accent.TButton", command=self.on_backup).pack(anchor="w")
        self.backup_lbl = ttk.Label(f, text="", style="Dim.TLabel", wraplength=980)
        self.backup_lbl.pack(anchor="w", pady=10)

    def on_backup(self):
        if not self.need_tv():
            return

        def done(path):
            self.backed_up = True
            self.backup_lbl.configure(text=f"Guardada en {path}")
        self.run("Copia de seguridad", lambda: core.backup(self.tv, self.probe, self.log), done)

    def _tab_clean(self):
        f = self._page("3 · Limpieza", guide.CLEAN_SHORT)
        self.list_lbl = ttk.Label(f, text="Conecta con la TV para ver la propuesta.", style="Dim.TLabel")
        self.list_lbl.pack(anchor="w")
        cols = ("accion", "paquete", "motivo")
        self.tree = ttk.Treeview(f, columns=cols, show="headings", height=14)
        for c, w, t in (("accion", 110, "Desactivar"), ("paquete", 380, "Paquete"), ("motivo", 470, "Motivo")):
            self.tree.heading(c, text=t)
            self.tree.column(c, width=w, anchor="w")
        self.tree.pack(fill="both", expand=True, pady=8)
        self.tree.bind("<Double-1>", self.on_toggle)
        self.tree.bind("<space>", self.on_toggle)
        btns = ttk.Frame(f)
        btns.pack(anchor="w")
        ttk.Button(btns, text="Marcar / desmarcar (doble clic)", command=self.on_toggle).pack(side="left")
        ttk.Button(btns, text="Desactivar los marcados", style="Accent.TButton", command=self.on_clean).pack(side="left", padx=8)
        ttk.Button(btns, text="Reiniciar y comprobar", command=self.on_reboot_check).pack(side="left")

    def refresh_clean(self):
        p = self.probe
        self.rows = catalog.suggest(p["installed"] - p["disabled"], p["user_apps"], self.best)
        self.tree.delete(*self.tree.get_children())
        for i, r in enumerate(self.rows):
            why = r["why"] + (f"  — {r['group_label']}: márcalo solo si NO lo usas" if r["group"] else "")
            self.tree.insert("", "end", iid=str(i), values=("☑ sí" if r["checked"] else "☐ no", r["pkg"], why))
        n = sum(r["checked"] for r in self.rows)
        self.list_lbl.configure(text=(f"{len(self.rows)} paquetes propuestos, {n} marcados. Las apps que instalaste tú "
                                      "nunca aparecen aquí. Revisa sobre todo las marcadas como 'márcalo solo si NO lo usas'."))

    def on_toggle(self, _e=None):
        for iid in self.tree.selection():
            r = self.rows[int(iid)]
            r["checked"] = not r["checked"]
            self.tree.set(iid, "accion", "☑ sí" if r["checked"] else "☐ no")

    def on_clean(self):
        if not self.need_tv():
            return
        if not self.backed_up:
            messagebox.showwarning(core.APP_NAME, "Haz antes la copia de seguridad (pestaña 2).")
            return
        pkgs = [r["pkg"] for r in self.rows if r["checked"]]
        if not pkgs:
            return
        if not messagebox.askyesno(core.APP_NAME, f"Se desactivarán {len(pkgs)} paquetes en lotes de {core.BATCH}, "
                                   "comprobando la TV tras cada lote. Todo se puede deshacer en Restaurar.\n\n¿Seguir?"):
            return

        def work():
            done, kept = core.disable(self.tv, self.probe, pkgs, self.log)
            core.settle(self.tv, self.log)
            self.probe = core.probe(self.tv)
            return done, kept

        def finished(res):
            done, kept = res
            self.refresh_clean()
            messagebox.showinfo(core.APP_NAME, f"Desactivados: {len(done)}. Mantenidos por seguridad: {len(kept)}.\n"
                                "Prueba Inicio, Entradas y Ajustes con el mando. Luego pulsa 'Reiniciar y comprobar'.")
        self.run("Limpieza", work, finished)

    def on_reboot_check(self):
        if not self.need_tv():
            return

        def work():
            rec = core.load_record(self.probe)
            want = set(rec.get("disabled", []))
            self.tv.sh("sync")
            self.tv.reboot()
            self.log("Reiniciando la TV…")
            if not self.tv.wait_boot(log=self.log):
                raise TvError("La TV no volvió a responder en 4 minutos. Si arrancó bien, vuelve a conectar.")
            self.probe = core.probe(self.tv)
            back = sorted(want - self.probe["disabled"])
            front = core.focused(self.tv)
            return back, front

        def done(res):
            back, front = res
            if back:
                self.log("El firmware reactivó al arrancar: " + ", ".join(back) + " (se deja así).")
            self.log("En pantalla: " + front.strip())
            messagebox.showinfo(core.APP_NAME, "La TV arrancó." + (f"\nReactivados por el firmware: {len(back)}" if back else
                                                                   "\nTodo sigue desactivado."))
        self.run("Reinicio de comprobación", work, done)

    def _tab_launcher(self):
        f = self._page("4 · Launcher Lumen TV", guide.LAUNCHER_SHORT)
        self.ver_lbl = ttk.Label(f, text="", style="Dim.TLabel")
        self.ver_lbl.pack(anchor="w")
        row = ttk.Frame(f)
        row.pack(anchor="w", pady=8)
        ttk.Button(row, text="Instalar / actualizar desde GitHub", style="Accent.TButton",
                   command=self.on_install_github).pack(side="left")
        ttk.Button(row, text="Instalar desde un archivo APK…", command=self.on_install_file).pack(side="left", padx=8)
        ttk.Button(row, text="Hacer Lumen TV la pantalla de Inicio", command=self.on_home).pack(side="left")
        ttk.Label(f, text="Dock (apps fijas abajo, en orden)", style="H.TLabel").pack(anchor="w", pady=(18, 4))
        dock = ttk.Frame(f)
        dock.pack(anchor="w")
        self.dock = []
        for i in range(7):
            cb = ttk.Combobox(dock, width=34, state="readonly")
            cb.grid(row=i // 2, column=i % 2, padx=4, pady=3, sticky="w")
            self.dock.append(cb)
        row2 = ttk.Frame(f)
        row2.pack(anchor="w", pady=8)
        ttk.Label(row2, text="Huecos del dock / columnas").pack(side="left")
        self.cols = ttk.Combobox(row2, width=4, state="readonly", values=["4", "5", "6", "7"])
        self.cols.set("4")
        self.cols.pack(side="left", padx=6)
        ttk.Button(row2, text="Enviar dock a la TV", command=self.on_dock).pack(side="left", padx=8)
        ttk.Label(f, text="El estilo (Cristal, Neón o Cine) se elige en la TV: mantén pulsado OK sobre Ajustes en "
                          "Lumen TV > Ajustes del launcher > Estilo.", style="Dim.TLabel").pack(anchor="w", pady=8)

    def refresh_launcher(self):
        apps = sorted(self.probe["user_apps"] | {x for x in self.probe["installed"]
                                                 if catalog.consent_group(x)[0] == "streaming"})
        for cb in self.dock:
            cb.configure(values=[""] + apps)
        self.ver_lbl.configure(text=f"En la TV: Lumen TV {core.installed_version(self.tv) or 'no instalado'}")

    def _install(self, get_apk):
        if not self.need_tv():
            return

        def work():
            apk, rel = get_apk()
            core.install_lumen(self.tv, self.probe, apk, self.log,
                               lambda i, n: self.ui(lambda: self.ver_lbl.configure(text=f"Enviando {i}/{n}")))
            self.probe = core.probe(self.tv)
            return rel

        def done(_):
            self.refresh_launcher()
            if messagebox.askyesno(core.APP_NAME, "Instalado. ¿Hacer ahora Lumen TV la pantalla de Inicio?"):
                self.on_home()
        self.run("Instalación de Lumen TV", work, done)

    def on_install_github(self):
        self._install(lambda: core.download_latest(self.log))

    def on_install_file(self):
        path = filedialog.askopenfilename(title="APK de Lumen TV", filetypes=[("APK", "*.apk")])
        if path:
            self._install(lambda: (path, None))

    def on_home(self):
        if not self.need_tv():
            return

        def work():
            ok = core.make_home(self.tv, self.probe, self.log)
            if not ok:
                raise TvError("No se pudo hacer Inicio a Lumen TV.")
            stock = core.stock_launchers(self.tv, self.probe)
            return stock

        def done(stock):
            if stock and messagebox.askyesno(core.APP_NAME, "Lumen TV es Inicio. ¿Desactivar el launcher de serie "
                                             f"({', '.join(stock)})?\nSi Inicio no vuelve a Lumen, se reactiva solo."):
                self.run("Retirando el launcher de serie",
                         lambda: core.take_home(self.tv, self.probe, self.log),
                         lambda d: messagebox.showinfo(core.APP_NAME, "Hecho. Pulsa Inicio, Entradas y los botones "
                                                       "de apps del mando para comprobar que funcionan."))
        self.run("Lumen TV como Inicio", work, done)

    def on_dock(self):
        if not self.need_tv():
            return
        n = int(self.cols.get())
        apps = [cb.get() for cb in self.dock[:n] if cb.get()]
        cfg = {"dock_apps": apps, "columns": n}
        self.run("Enviando dock", lambda: core.push_theme(self.tv, cfg, self.log))

    def _tab_extras(self):
        f = self._page("5 · Extras", guide.EXTRAS_SHORT)
        row = ttk.Frame(f)
        row.pack(anchor="w")
        ttk.Button(row, text="Activar DNS con bloqueo de anuncios", command=lambda: self.on_dns(True)).pack(side="left")
        ttk.Button(row, text="Quitar DNS (automático)", command=lambda: self.on_dns(False)).pack(side="left", padx=8)
        ttk.Button(row, text="Salvapantallas: reloj de Lumen TV", command=self.on_dream).pack(side="left")

    def on_dns(self, on):
        if not self.need_tv():
            return
        if on and not messagebox.askyesno(core.APP_NAME, "¿Tu router ya filtra o enruta por dominio (Pi-hole, AdGuard "
                                          "Home, VPN…)? Si es así, pulsa No: el DNS privado se saltaría esas reglas.\n\n"
                                          "¿Activar el DNS de AdGuard en la TV?"):
            return
        self.run("DNS", lambda: core.set_dns(self.tv, self.probe, on, self.log))

    def on_dream(self):
        if self.need_tv():
            self.run("Salvapantallas", lambda: core.set_screensaver(self.tv, self.probe, self.log))

    def _tab_restore(self):
        f = self._page("6 · Restaurar", guide.RESTORE_SHORT)
        ttk.Button(f, text="Restaurar todo como estaba", style="Accent.TButton", command=self.on_restore).pack(anchor="w")
        row = ttk.Frame(f)
        row.pack(anchor="w", pady=14)
        ttk.Label(row, text="Reactivar un paquete:").pack(side="left")
        self.one = ttk.Entry(row, width=44)
        self.one.pack(side="left", padx=6)
        ttk.Button(row, text="Reactivar", command=self.on_enable_one).pack(side="left")

    def on_restore(self):
        if self.need_tv() and messagebox.askyesno(core.APP_NAME, "¿Reactivar todo lo que Lumen desactivó y devolver "
                                                  "el Inicio y los ajustes de antes?"):
            self.run("Restauración", lambda: core.restore(self.tv, self.probe, self.log))

    def on_enable_one(self):
        pkg = self.one.get().strip()
        if self.need_tv() and pkg:
            self.run(f"Reactivando {pkg}", lambda: self.log(core.enable(self.tv, pkg)))

    def _tab_close(self):
        f = self._page("7 · Cerrar ADB", guide.CLOSE_SHORT)
        row = ttk.Frame(f)
        row.pack(anchor="w")
        ttk.Button(row, text="Comprobar el puerto 5555", style="Accent.TButton", command=self.on_check_port).pack(side="left")
        ttk.Label(row, text="  Otro puerto (depuración inalámbrica):").pack(side="left")
        self.wport = ttk.Entry(row, width=8)
        self.wport.pack(side="left", padx=6)
        ttk.Button(row, text="Comprobar", command=lambda: self.on_check_port(self.wport.get())).pack(side="left")
        self.port_lbl = ttk.Label(f, text="", wraplength=980)
        self.port_lbl.pack(anchor="w", pady=12)
        ttk.Button(f, text="Abrir la página del proyecto en GitHub",
                   command=lambda: webbrowser.open(f"https://github.com/{core.REPO}")).pack(anchor="w", pady=20)

    def on_check_port(self, port=None):
        host = self.ip.get().strip()
        if not host:
            return
        port = int(port or 5555)
        if self.tv:
            self.tv.close()
            self.tv = None

        def done(state):
            text = {"refused": f"CERRADO: {host}:{port} rechaza la conexión. ADB está cerrado.",
                    "open": f"ABIERTO: {host}:{port} sigue aceptando conexiones. Desactiva la depuración y reinicia la TV.",
                    "timeout": f"SIN RESPUESTA en {host}:{port}: no prueba nada (TV apagada o en reposo). Enciéndela y repite."}[state]
            self.port_lbl.configure(text=text, foreground=OK if state == "refused" else ACCENT)
        self.run(f"Comprobando {host}:{port}", lambda: core.adb_closed(host, port), done)


def main():
    try:
        # Windows groups a window by its AppUserModelID: without one, a run from Python shows Python's icon.
        import ctypes
        ctypes.windll.shell32.SetCurrentProcessExplicitAppUserModelID("LINXKLAWYT.LumenTV.Installer")
    except Exception:   # noqa: BLE001 — not Windows
        pass
    root = tk.Tk()
    App(root)
    root.mainloop()


if __name__ == "__main__":
    main()
