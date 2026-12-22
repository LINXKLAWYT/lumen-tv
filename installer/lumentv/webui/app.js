/* Lumen TV app — the page. Talks to Python through pywebview (native window) or the local server (browser). */
(function () {
  "use strict";
  var $ = function (s, r) { return (r || document).querySelector(s); };
  var $$ = function (s, r) { return Array.prototype.slice.call((r || document).querySelectorAll(s)); };
  var esc = function (s) { return String(s == null ? "" : s).replace(/[&<>"']/g, function (c) {
    return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]; }); };

  var state = { tv: null, backup: false, rows: [], done: [], filter: "all", cols: 4, slots: [], apps: [], page: "welcome",
                loaded: {}, handlers: {} };

  /* ------------------------------------------------------------ transport */
  var token = (location.hash.match(/token=([^&]+)/) || [])[1];
  var ready = new Promise(function (resolve) {
    if (window.pywebview && window.pywebview.api) return resolve("webview");
    if (token) return resolve("http");
    window.addEventListener("pywebviewready", function () { resolve("webview"); });
  });

  function api(name) {
    var args = Array.prototype.slice.call(arguments, 1);
    return ready.then(function (mode) {
      if (mode === "webview") return window.pywebview.api[name].apply(null, args);
      return fetch("/api/" + name, { method: "POST", headers: { "X-Lumen-Token": token, "Content-Type": "application/json" },
        body: JSON.stringify(args) }).then(function (r) { return r.json(); });
    }).then(function (res) {
      if (!res || !res.ok) throw new Error((res && res.error) || "Sin respuesta");
      return res.data;
    });
  }

  function pollEvents() {
    fetch("/api/events", { method: "POST", headers: { "X-Lumen-Token": token } })
      .then(function (r) { return r.json(); })
      .then(function (evs) { (evs || []).forEach(onEvent); pollEvents(); })
      .catch(function () { setTimeout(pollEvents, 1500); });
  }

  function onEvent(ev) {
    if (ev.type === "log") return log(ev.text);
    if (ev.type === "progress") { var h = state.handlers[ev.task]; if (h) h(ev); return; }
    if (ev.type === "prompt-on-tv") return;
  }
  window.LT = { onEvent: onEvent };

  /* ------------------------------------------------------------ ui helpers */
  function log(t) {
    var pre = $("#logtext");
    pre.textContent += t + "\n";
    pre.scrollTop = pre.scrollHeight;
  }

  function toast(text, kind) {
    var el = document.createElement("div");
    el.className = "toast " + (kind || "");
    el.innerHTML = "<span>" + ({ ok: "✅", err: "⚠️" }[kind] || "ℹ️") + "</span><span>" + esc(text) + "</span>";
    $("#toasts").appendChild(el);
    setTimeout(function () { el.classList.add("out"); setTimeout(function () { el.remove(); }, 400); }, kind === "err" ? 7000 : 4200);
  }

  var modalResolve = null;
  function modal(html, opts) {
    opts = opts || {};
    $("#modal").innerHTML = html;
    $("#veil").classList.add("on");
    return new Promise(function (resolve) {
      modalResolve = resolve;
      $$("#modal [data-r]").forEach(function (b) {
        b.addEventListener("click", function () { closeModal(b.getAttribute("data-r") === "1"); });
      });
      var ok = $("#modal [data-r='1']"); if (ok) ok.focus();
    });
  }
  function closeModal(v) {
    $("#veil").classList.remove("on");
    if (modalResolve) { var r = modalResolve; modalResolve = null; r(v); }
  }
  function confirmBox(title, text, ok, danger) {
    return modal("<h3>" + esc(title) + "</h3><p>" + esc(text) + "</p><div class='row'>" +
      "<button class='btn ghost' data-r='0'>Cancelar</button><button class='btn " + (danger ? "danger" : "primary") +
      "' data-r='1'>" + esc(ok || "Continuar") + "</button></div>");
  }
  document.addEventListener("keydown", function (e) { if (e.key === "Escape" && modalResolve && !$("#modal .waittv")) closeModal(false); });

  function busy(btn, label, fn) {
    if (btn.disabled) return Promise.resolve();
    var old = btn.innerHTML;
    btn.disabled = true;
    btn.innerHTML = "<span class='spin'></span>" + esc(label || "Un momento…");
    return Promise.resolve().then(fn).catch(function (e) { toast(e.message, "err"); throw e; })
      .finally(function () { btn.disabled = false; btn.innerHTML = old; });
  }
  var quiet = function () {};

  /* ------------------------------------------------------------ navigation */
  var titles = {};
  $$(".page").forEach(function (p) { titles[p.id.slice(2)] = p.getAttribute("data-title"); });

  function go(id) {
    var btn = $("#nav [data-go='" + id + "']");
    if (btn && btn.disabled) return;
    if (id === state.page) return;
    var from = $("#p-" + state.page), to = $("#p-" + id);
    from.classList.add("leave"); from.classList.remove("on");
    setTimeout(function () { from.classList.remove("leave"); }, 450);
    to.scrollTop = 0;
    to.classList.add("on");
    state.page = id;
    $("#title").textContent = titles[id];
    $$("#nav button").forEach(function (b) { b.classList.toggle("on", b.getAttribute("data-go") === id); });
    $("#cleandock").classList.toggle("on", id === "clean" && state.rows.length > 0);
    enter(id);
  }

  function refreshNav() {
    $$("#nav button").forEach(function (b) {
      var need = b.getAttribute("data-need");
      b.disabled = (need === "tv" && !state.tv) || (need === "backup" && !(state.tv && state.backup));
    });
    $("#nav [data-go='connect']").classList.toggle("done", !!state.tv);
    $("#nav [data-go='backup']").classList.toggle("done", state.backup);
  }

  function enter(id) {
    if (id === "clean" && state.tv && !state.loaded.clean) loadClean();
    if (id === "launcher" && state.tv) loadLauncher();
    if (id === "look" && state.tv) loadLook();
    if (id === "close" && state.tv) $("#chkhost").value = $("#chkhost").value || state.tv.host;
    if (id === "status") { loadSpecs(); statsLoop(); }
    if (id === "remote") { screenMsg("<span class='spin big'></span><span>Conectando con la pantalla…</span>"); liveLoop(); }
  }

  document.addEventListener("click", function (e) {
    var g = e.target.closest("[data-go]");
    if (g) { e.preventDefault(); go(g.getAttribute("data-go")); return; }
    var u = e.target.closest("[data-url]");
    if (u) { e.preventDefault(); api("open_url", u.getAttribute("data-url")).catch(quiet); }
  });

  /* ------------------------------------------------------------ welcome */
  (function rotate() {
    var imgs = $$("#shots img"), dots = $$("#shotdots i"), i = 0;
    setInterval(function () {
      imgs[i].classList.remove("on"); dots[i].classList.remove("on");
      i = (i + 1) % imgs.length;
      imgs[i].classList.add("on"); dots[i].classList.add("on");
    }, 4200);
  })();

  function checkAppUpdate() {
    api("app_update_check").then(function (u) {
      if (!u.available) return;
      var b = $("#updbanner");
      b.innerHTML = "<div class='banner'><span style='font-size:22px'>✨</span><div><b>Lumen TV " + esc(u.latest) +
        " ya está disponible</b><div class='faint'>Tienes la " + esc(u.current) + "</div></div><div class='sp'></div>" +
        "<button class='btn primary' id='updbtn'>" + (u.auto ? "Actualizar ahora" : "Descargar") + "</button></div>";
      $("#updbtn").addEventListener("click", function () {
        var btn = this;
        state.handlers["app-update"] = function (ev) { if (ev.total) btn.innerHTML = "<span class='spin'></span>" + Math.round(ev.value * 100 / ev.total) + " %"; };
        busy(btn, "Descargando…", function () {
          return api("app_update_install").then(function (r) {
            if (r.restarting) toast("Instalando la nueva versión: Lumen TV se cerrará y volverá a abrirse.", "ok");
            else { toast("Descargada y verificada en tu carpeta Descargas. Sustituye la app antigua por la nueva.", "ok"); api("open_folder", r.path).catch(quiet); }
          });
        }).catch(quiet);
      });
    }).catch(quiet);
  }

  /* ------------------------------------------------------------ connect */
  $("#findbtn").addEventListener("click", function () {
    var btn = this, bar = $("#scanbar");
    $("#radar").classList.add("on"); bar.style.display = "block"; $("i", bar).style.width = "0";
    state.handlers.scan = function (ev) { $("i", bar).style.width = Math.round(ev.value * 100 / Math.max(1, ev.total)) + "%"; };
    busy(btn, "Buscando…", function () {
      return api("find_tvs").then(function (hosts) {
        $("i", bar).style.width = "100%";
        var list = $("#tvlist");
        list.innerHTML = "";
        if (!hosts.length) {
          list.innerHTML = "<div class='faint' style='text-align:center'>Nada responde en el puerto 5555. ¿Está la depuración activada y la tele encendida? También puedes escribir su IP.</div>";
          return;
        }
        hosts.forEach(function (h, i) {
          var it = document.createElement("div");
          it.className = "tvitem"; it.style.animationDelay = (i * 0.07) + "s";
          it.innerHTML = "<div class='tvicon' style='width:42px;height:28px;border-width:1.5px'></div><div style='flex:1'><b>" + esc(h) +
            "</b><div class='faint'>ADB abierto en el puerto 5555</div></div><span class='muted'>Conectar →</span>";
          it.addEventListener("click", function () { $("#ip").value = h; connect(); });
          list.appendChild(it);
        });
        if (hosts.length === 1) $("#ip").value = hosts[0];
      });
    }).catch(quiet).finally(function () { $("#radar").classList.remove("on"); setTimeout(function () { bar.style.display = "none"; }, 800); });
  });
  $("#connectbtn").addEventListener("click", connect);
  $("#ip").addEventListener("keydown", function (e) { if (e.key === "Enter") connect(); });

  function connect() {
    var host = $("#ip").value.trim();
    if (!host) { toast("Escribe la IP de la tele o pulsa Buscar en mi red.", "err"); return; }
    modal("<div class='waittv'><div class='tvicon'></div><h3>Mira la tele</h3><p>Si aparece <b>“¿Permitir depuración USB?”</b>,\nmarca <i>Permitir siempre desde este ordenador</i> y pulsa <i>Aceptar</i>.</p><div class='bar'><i style='width:100%;animation:none;opacity:.5'></i></div></div>");
    api("connect", host, parseInt($("#port").value, 10) || 5555).then(function (tv) {
      closeModal(true);
      setTv(tv);
      toast("Conectado con " + tv.brand + " " + tv.model, "ok");
    }).catch(function (e) { closeModal(false); toast(e.message, "err"); });
  }

  function setTv(tv) {
    state.tv = tv; state.loaded = {}; state.backup = !!tv.backed_up;
    if (tv.saved_dock && tv.saved_dock.apps) { state.slots = tv.saved_dock.apps.slice(); state.cols = tv.saved_dock.columns || 4; }
    setTimeout(renderMyTvs, 50);
    $("#tvchip").classList.add("live");
    $("#tvchiptext").textContent = (tv.brand + " " + tv.model).trim();
    var tags = "<span class='tag'>Android " + esc(tv.android) + "</span>" +
      (tv.list ? "<span class='tag ok'>Lista probada para tu modelo</span>" : "<span class='tag'>Sin lista exacta: propuesta general</span>") +
      (tv.lumen_version ? "<span class='tag ok'>Lumen TV " + esc(tv.lumen_version) + "</span>" : "") +
      (tv.launcher_ok ? "" : "<span class='tag warn'>Launcher no compatible</span>");
    var warn = tv.warnings.length ? "<div class='warnbox'>" + tv.warnings.map(esc).join("<br>") + "</div>" : "";
    $("#tvinfo").innerHTML = "<div class='card'><div class='tvcard'><div class='tvicon'></div><div><h3 style='margin:0'>" +
      esc(tv.brand + " " + tv.model) + "</h3><div class='faint'>" + esc(tv.device) + " · " + esc(tv.host) + "</div><div class='tags'>" + tags +
      "</div></div><button class='btn primary' data-go='backup'>Siguiente: copia →</button></div>" + warn + "</div>";
    refreshNav();
  }

  /* ------------------------------------------------------------ Mis teles */
  function ago(ts) {
    var m = Math.round((Date.now() / 1000 - ts) / 60);
    if (m < 1) return "ahora mismo"; if (m < 60) return "hace " + m + " min";
    var h = Math.round(m / 60); if (h < 24) return "hace " + h + " h";
    return "hace " + Math.round(h / 24) + " días";
  }
  function renderMyTvs() {
    api("saved_tvs").then(function (list) {
      var html = list.length ? "<h4>Mis teles</h4><div class='list'>" + list.map(function (t, i) {
        var dock = t.dock && t.dock.apps ? " · dock de " + t.dock.apps.length + " apps" : "";
        var live = state.tv && state.tv.id === t.id;
        return "<div class='mytv' style='animation-delay:" + (i * 0.06) + "s'><div class='tvicon'></div><div><b>" + esc(t.name || "Tele") +
          "</b><div class='faint'>" + esc(t.host) + " · " + (live ? "conectada" : ago(t.last_seen)) + esc(dock) + "</div></div><div class='acts'>" +
          (live ? "<span class='tag ok'>Conectada</span>" : "<button class='btn primary' style='padding:9px 14px' data-reconnect='" + esc(t.id) + "'>Reconectar</button>") +
          "<button class='x' title='Olvidar esta tele' data-forget='" + esc(t.id) + "'>✕</button></div></div>";
      }).join("") + "</div>" : "";
      $("#mytvs-w").innerHTML = html; $("#mytvs-c").innerHTML = html;
    }).catch(quiet);
  }
  document.addEventListener("click", function (e) {
    var r = e.target.closest("[data-reconnect]");
    if (r) {
      e.stopPropagation();
      modal("<div class='waittv'><div class='tvicon'></div><h3>Reconectando…</h3><p>Si la tele cambió de dirección la busco en la red.\nSi aparece “¿Permitir depuración USB?”, acéptalo.</p></div>");
      api("reconnect", r.getAttribute("data-reconnect")).then(function (tv) {
        closeModal(true); setTv(tv); toast("Conectado con " + (tv.name || tv.model), "ok");
        if (state.page === "welcome" || state.page === "connect") go("connect");
      }).catch(function (err) { closeModal(false); toast(err.message, "err"); });
      return;
    }
    var f = e.target.closest("[data-forget]");
    if (f) {
      e.stopPropagation();
      confirmBox("¿Olvidar esta tele?", "Se borra de Mis teles en este ordenador. Las copias de seguridad se conservan.", "Olvidar").then(function (y) {
        if (y) api("forget_tv", f.getAttribute("data-forget")).then(renderMyTvs).catch(quiet);
      });
    }
  }, true);

  /* ------------------------------------------------------------ backup */
  $("#backupbtn").addEventListener("click", function () {
    busy(this, "Guardando…", function () {
      return api("backup").then(function (r) {
        state.backup = true; refreshNav();
        $("#backupres").innerHTML = "<div class='result ok'><span class='big'>✅</span><div style='flex:1'><b>Copia guardada</b><div class='faint mono'>" +
          esc(r.path) + "</div></div><button class='btn ghost' id='openbk'>Abrir carpeta</button><button class='btn primary' data-go='clean'>Siguiente →</button></div>";
        $("#openbk").addEventListener("click", function () { api("open_folder", r.path).catch(quiet); });
      });
    }).catch(quiet);
  });

  /* ------------------------------------------------------------ clean */
  function loadClean() {
    state.loaded.clean = true;
    $("#groups").innerHTML = "<div class='faint'>Leyendo los paquetes de la tele…</div>";
    api("suggestions").then(function (s) {
      state.rows = s.rows;
      state.done = s.done || [];
      state.rows.forEach(function (r) { r.checked0 = r.checked; });
      $("#cleanlead").innerHTML = "<b>Marca lo que quieres quitar de la tele.</b> " + (s.list ? "Basado en la lista probada para <b>" + esc(s.list) + "</b>." :
        "No hay lista exacta para tu modelo: solo vienen marcados el rastreo y la publicidad claros.") +
        " Las apps que instalaste tú no aparecen. Lo que la familia usa viene <b>sin marcar</b>.";
      renderRows();
      $("#cleandock").classList.toggle("on", state.page === "clean" && state.rows.length > 0);
    }).catch(function (e) { state.loaded.clean = false; $("#groups").innerHTML = ""; toast(e.message, "err"); });
  }

  function rowHtml(r, i, g) {
    var what = r.desc || r.why || "";
    return "<div class='pkg" + (r.checked ? " sel" : "") + "' data-i='" + i + "' data-g='" + g + "'><div>" +
      "<div class='nm'>" + esc(r.name) + "</div>" +
      (what ? "<div class='why'>" + esc(what) + "</div>" : "") +
      "<div class='meta'>" + (r.group ? "<span class='fam'>" + esc(r.group_label) + "</span> · " : "") + esc(r.reason) +
      " · <span class='mono'>" + esc(r.pkg) + "</span></div></div>" +
      "<button class='pick'>" + (r.checked ? "✕ Se quitará" : "Se queda") + "</button></div>";
  }
  function renderRows() {
    var groups = [
      { k: "rec", t: "Recomendado quitar: rastreo, publicidad y sobrantes", f: function (r) { return !r.group && r.checked0; } },
      { k: "fam", t: "Apps y funciones de la familia: quítalas solo si NO las usáis", f: function (r) { return !!r.group; } },
      { k: "opt", t: "Opcional", f: function (r) { return !r.group && !r.checked0; } }
    ];
    var html = "";
    if (state.done.length) {
      html += "<div class='group' data-g='done'><h4>Ya desactivado en la tele <span class='tag ok'>" + state.done.length + "</span></h4><div class='card' style='padding:6px'>";
      state.done.forEach(function (d) {
        html += "<div class='pkg donerow'><div><div class='nm'>" + esc(d.name) + "</div>" + (d.desc ? "<div class='why'>" + esc(d.desc) + "</div>" : "") +
          "<div class='meta'><span class='mono'>" + esc(d.pkg) + "</span></div></div><div class='row' style='gap:8px'><span class='tag ok'>Desactivado ✓</span>" +
          "<button class='btn ghost' style='padding:7px 12px' data-reenable='" + esc(d.pkg) + "'>Reactivar</button></div></div>";
      });
      html += "</div></div>";
    }
    groups.forEach(function (g) {
      var rows = state.rows.filter(g.f);
      if (!rows.length) return;
      html += "<div class='group' data-g='" + g.k + "'><h4>" + esc(g.t) + " <span class='tag'>" + rows.length + "</span></h4><div class='card' style='padding:6px'>";
      rows.forEach(function (r) { html += rowHtml(r, state.rows.indexOf(r), g.k); });
      html += "</div></div>";
    });
    $("#groups").innerHTML = html || "<div class='card'><h3>Nada que proponer</h3><p>Esta tele ya está limpia o no tiene paquetes conocidos que sobren.</p></div>";
    applyFilter();
  }

  $("#groups").addEventListener("click", function (e) {
    var re = e.target.closest("[data-reenable]");
    if (re) {
      busy(re, "…", function () {
        return api("enable", re.getAttribute("data-reenable")).then(function () { toast("Reactivado.", "ok"); state.loaded.clean = false; loadClean(); });
      }).catch(quiet);
      return;
    }
    var row = e.target.closest(".pkg[data-i]"); if (!row) return;
    var r = state.rows[+row.getAttribute("data-i")];
    r.checked = !r.checked;
    row.classList.toggle("sel", r.checked);
    $(".pick", row).textContent = r.checked ? "✕ Se quitará" : "Se queda";
    countChecked();
  });
  $("#search").addEventListener("input", applyFilter);
  $$("#filter button").forEach(function (b) {
    b.addEventListener("click", function () {
      $$("#filter button").forEach(function (x) { x.classList.toggle("on", x === b); });
      state.filter = b.getAttribute("data-f"); applyFilter();
    });
  });
  function applyFilter() {
    var q = $("#search").value.trim().toLowerCase();
    $$(".pkg[data-i]").forEach(function (el) {
      var r = state.rows[+el.getAttribute("data-i")], g = el.getAttribute("data-g");
      var ok = (!q || (r.name + " " + r.pkg + " " + (r.desc || "") + " " + r.why).toLowerCase().indexOf(q) >= 0) &&
        (state.filter === "all" || (state.filter === "rec" && g === "rec") || (state.filter === "fam" && g === "fam") || (state.filter === "on" && r.checked));
      el.classList.toggle("hide", !ok);
    });
    $$(".group").forEach(function (g) { g.style.display = (g.getAttribute("data-g") === "done" ? (state.filter === "all" && !q) : $$(".pkg:not(.hide)", g).length) ? "" : "none"; });
    countChecked();
  }
  function countChecked() { $("#ncheck").textContent = state.rows.filter(function (r) { return r.checked; }).length; }

  $("#cleanbtn").addEventListener("click", function () {
    var pkgs = state.rows.filter(function (r) { return r.checked; }).map(function (r) { return r.pkg; });
    if (!pkgs.length) return toast("No hay nada marcado.", "err");
    var fam = state.rows.filter(function (r) { return r.checked && r.group; }).map(function (r) { return r.group_label; });
    var text = "Se desactivarán " + pkgs.length + " paquetes, en lotes de 5 y comprobando la tele tras cada lote. Todo se puede deshacer en Restaurar." +
      (fam.length ? "\n\nIncluye cosas que la familia podría usar: " + fam.filter(function (v, i, a) { return a.indexOf(v) === i; }).join(", ") + "." : "");
    confirmBox("¿Desactivar " + pkgs.length + " paquetes?", text, "Desactivar").then(function (yes) {
      if (!yes) return;
      modal("<div style='text-align:center'><div class='ring' id='ring' style='margin:4px auto 18px'><span id='ringtxt'>0 %</span></div><h3>Limpiando la tele</h3><p id='ringlbl'>Comprobando qué es seguro desactivar…</p></div>");
      state.handlers.clean = function (ev) {
        var p = Math.round(ev.value * 100 / Math.max(1, ev.total));
        var ring = $("#ring"); if (ring) { ring.style.setProperty("--p", p); $("#ringtxt").textContent = p + " %"; $("#ringlbl").textContent = ev.label || ""; }
      };
      api("clean", pkgs).then(function (r) {
        closeModal(true);
        state.loaded.clean = false; loadClean();
        var kept = r.kept.length ? "<details class='mt'><summary class='muted' style='cursor:pointer'>" + r.kept.length + " mantenidos por seguridad</summary><div class='mt'>" +
          r.kept.map(function (k) { return "<div class='faint'><b>" + esc(k.name || k.pkg) + "</b> — " + esc(k.why) + "</div>"; }).join("") + "</div></details>" : "";
        $("#cleanres").innerHTML = "<div class='result ok mt'><span class='big'>✨</span><div style='flex:1'><b>" + r.done.length +
          " paquetes desactivados</b><div class='faint'>Prueba Inicio, Entradas y Ajustes con el mando. Luego reinicia para comprobar que todo sigue igual.</div>" + kept +
          "</div><button class='btn' id='rebootbtn'>Reiniciar y comprobar</button><button class='btn primary' data-go='launcher'>Siguiente →</button></div>";
        $("#rebootbtn").addEventListener("click", function () {
          busy(this, "Reiniciando…", function () {
            return api("reboot_check").then(function (rr) {
              toast(rr.reenabled.length ? "El firmware reactivó " + rr.reenabled.length + " al arrancar (se deja así)." : "La tele arrancó y todo sigue desactivado.", "ok");
            });
          }).catch(quiet);
        });
        toast(r.done.length + " paquetes desactivados.", "ok");
      }).catch(function (e) { closeModal(false); toast(e.message, "err"); });
    });
  });

  /* ------------------------------------------------------------ launcher */
  function loadLauncher() {
    api("lumen_status").then(function (s) {
      $("#lv-tv").textContent = s.installed || "No instalado";
      $("#lv-gh").textContent = s.latest || "—";
      $("#installbtn").textContent = s.installed ? (s.latest && s.latest !== s.installed ? "Actualizar a " + s.latest : "Reinstalar") : "Instalar desde GitHub";
      $("#installbtn").disabled = !s.launcher_ok;
      var isHome = s.home && s.home.indexOf("lumentv") >= 0;
      $("#homestate").innerHTML = isHome ? "<span class='tag ok'>Lumen TV ya es la pantalla de Inicio</span>" :
        "<span class='tag'>Inicio actual: " + esc(s.home || "?") + "</span>";
      $("#homebtn").disabled = !s.installed;
    }).catch(function (e) { toast(e.message, "err"); });
    loadMedia();
    if (!state.loaded.dock) {
      api("dock_candidates").then(function (d) { state.apps = d.apps; state.loaded.dock = true; renderDock(); }).catch(quiet);
    }
  }

  function loadMedia() {
    api("media_status").then(function (m) {
      $("#media-ver").textContent = "En la tele: " + (m.installed || "no instalado") + (m.latest ? " · Última: " + m.latest : "");
      $("#mediabtn").textContent = !m.installed ? "Instalar" : m.latest && m.latest !== m.installed ? "Actualizar a " + m.latest : "Reinstalar";
    }).catch(quiet);
  }
  $("#mediabtn").addEventListener("click", function () {
    var bar = $("#mediabar");
    bar.style.display = "block"; $("i", bar).style.width = "4%";
    state.handlers.media = function (ev) { $("i", bar).style.width = Math.round(ev.value * 95 / Math.max(1, ev.total)) + "%"; };
    busy(this, "Instalando…", function () {
      return api("install_media").then(function (r) {
        toast("Lumen Media " + r.installed + " instalado. Ya sale entre las apps de la tele.", "ok");
        state.loaded.dock = false;      // it can go in the dock now
      });
    }).catch(quiet).finally(function () { bar.style.display = "none"; loadLauncher(); });
  });

  function install(path) {
    var btn = $("#installbtn"), bar = $("#instbar");
    bar.style.display = "block"; $("i", bar).style.width = "4%";
    state.handlers.install = function (ev) { $("#instlabel").textContent = ev.label || ""; $("i", bar).style.width = Math.round(ev.value * 100 / Math.max(1, ev.total)) + "%"; };
    state.handlers.push = function (ev) { $("i", bar).style.width = Math.round(33 + ev.value * 60 / Math.max(1, ev.total)) + "%"; $("#instlabel").textContent = "Enviando a la tele · " + ev.value + "/" + ev.total; };
    busy(btn, "Instalando…", function () {
      return api("install_lumen", path || null).then(function (r) {
        $("i", bar).style.width = "100%"; $("#instlabel").textContent = "Lumen TV " + r.installed + " instalado";
        toast("Lumen TV " + r.installed + " instalado.", "ok");
        loadLauncher();
        return confirmBox("¿Hacer ahora Lumen TV la pantalla de Inicio?", "El botón Inicio del mando abrirá Lumen TV.", "Sí, hacerlo Inicio").then(function (y) { if (y) makeHome(); });
      });
    }).catch(quiet);
  }
  $("#installbtn").addEventListener("click", function () { install(null); });
  $("#apkbtn").addEventListener("click", function () {
    api("pick_apk").then(function (p) { if (p) install(p); }).catch(function (e) { toast(e.message, "err"); });
  });

  function makeHome() {
    var btn = $("#homebtn");
    busy(btn, "Configurando…", function () {
      return api("make_home").then(function (r) {
        loadLauncher();
        if (r.ok) { toast("Lumen TV es la pantalla de Inicio.", "ok"); return; }
        if (!r.stock.length) { toast("Inicio todavía abre otra app y no hay launcher de serie que retirar. Mira la guía.", "err"); return; }
        return confirmBox("Falta retirar el launcher de serie",
          "Esta tele da prioridad a su pantalla de Inicio de serie, así que para que el botón Inicio abra Lumen TV hay que desactivarla." +
          "\n\nSe desactiva, se pulsa Inicio y se comprueba que aparece Lumen TV. Si no apareciera, se reactiva al instante. Y siempre puedes volver atrás en Restaurar.",
          "Retirarlo y usar Lumen TV").then(function (y) {
          if (!y) return;
          return api("take_home").then(function () { toast("Hecho. Prueba Inicio, Entradas y los botones de apps del mando.", "ok"); loadLauncher(); });
        });
      });
    }).catch(quiet);
  }
  $("#homebtn").addEventListener("click", makeHome);

  $$("#cols button").forEach(function (b) {
    b.addEventListener("click", function () { state.cols = +b.textContent; state.slots = state.slots.slice(0, state.cols); renderDock(); });
  });
  function renderDock() {
    $$("#cols button").forEach(function (b) { b.classList.toggle("on", +b.textContent === state.cols); });
    var slots = $("#slots");
    slots.style.gridTemplateColumns = "repeat(" + state.cols + ", minmax(0,1fr))";
    var html = "";
    for (var i = 0; i < state.cols; i++) {
      var pkg = state.slots[i];
      html += pkg ? "<div class='slot full' draggable='true' data-s='" + i + "'>" + esc(name(pkg)) + "<span class='x' data-x='" + i + "'>✕</span></div>"
                  : "<div class='slot' data-s='" + i + "'>Hueco " + (i + 1) + "</div>";
    }
    slots.innerHTML = html;
    $("#apps").innerHTML = state.apps.map(function (a) {
      return "<span class='appchip" + (state.slots.indexOf(a.pkg) >= 0 ? " used" : "") + "' data-p='" + esc(a.pkg) + "' title='" + esc(a.pkg) + "'>" + esc(a.name) + "</span>";
    }).join("") || "<span class='faint'>Conecta con la tele para ver sus apps.</span>";
  }
  function name(pkg) { for (var i = 0; i < state.apps.length; i++) if (state.apps[i].pkg === pkg) return state.apps[i].name; return pkg; }
  $("#apps").addEventListener("click", function (e) {
    var c = e.target.closest(".appchip"); if (!c) return;
    var free = -1; for (var i = 0; i < state.cols; i++) if (!state.slots[i]) { free = i; break; }
    if (free < 0) return toast("El dock está lleno: quita una app o añade huecos.", "err");
    state.slots[free] = c.getAttribute("data-p"); renderDock();
  });
  var dragFrom = null;
  $("#slots").addEventListener("click", function (e) {
    var x = e.target.closest("[data-x]"); if (!x) return;
    state.slots.splice(+x.getAttribute("data-x"), 1); renderDock();
  });
  $("#slots").addEventListener("dragstart", function (e) { var s = e.target.closest(".slot.full"); if (s) { dragFrom = +s.getAttribute("data-s"); e.dataTransfer.effectAllowed = "move"; } });
  $("#slots").addEventListener("dragover", function (e) { var s = e.target.closest(".slot"); if (s && dragFrom !== null) { e.preventDefault(); $$("#slots .slot").forEach(function (x) { x.classList.toggle("over", x === s); }); } });
  $("#slots").addEventListener("drop", function (e) {
    var s = e.target.closest(".slot"); if (!s || dragFrom === null) return;
    e.preventDefault();
    var to = +s.getAttribute("data-s"), item = state.slots[dragFrom];
    state.slots.splice(dragFrom, 1); state.slots.splice(Math.min(to, state.slots.length), 0, item);
    dragFrom = null; renderDock();
  });
  $("#slots").addEventListener("dragend", function () { dragFrom = null; $$("#slots .slot").forEach(function (x) { x.classList.remove("over"); }); });
  $("#dockbtn").addEventListener("click", function () {
    var apps = state.slots.filter(Boolean);
    if (!apps.length) return toast("Añade al menos una app al dock.", "err");
    busy(this, "Enviando…", function () { return api("push_dock", apps, state.cols).then(function () { toast("Dock enviado. Mira la tele.", "ok"); }); }).catch(quiet);
  });

  /* ------------------------------------------------------------ extras */
  $("#dnson").addEventListener("click", function () {
    var btn = this;
    confirmBox("¿Activar el bloqueo de anuncios?", "¿Tu router ya filtra o enruta por dominio (Pi-hole, AdGuard Home, una VPN con listas)? Si es así, pulsa Cancelar: el DNS privado se saltaría esas reglas.", "Activar").then(function (y) {
      if (y) busy(btn, "Activando…", function () { return api("dns", true).then(function () { toast("DNS con bloqueo de anuncios activado. Comprueba que una app reproduce bien.", "ok"); }); }).catch(quiet);
    });
  });
  $("#dnsoff").addEventListener("click", function () { busy(this, "Quitando…", function () { return api("dns", false).then(function () { toast("DNS en automático.", "ok"); }); }).catch(quiet); });
  $("#dreambtn").addEventListener("click", function () { busy(this, "Aplicando…", function () { return api("screensaver").then(function () { toast("La tele usa ya el salvapantallas de Lumen TV.", "ok"); }); }).catch(quiet); });

  /* ------------------------------------------------------------ look */
  var W = 1920, H = 1080, MAXPHOTOS = 30, MAXGIF = 10 * 1024 * 1024, wpImage = null, photos = [], saver = "reloj";

  function readImage(file) {
    return new Promise(function (resolve, reject) {
      var url = URL.createObjectURL(file), img = new Image();
      img.onload = function () {
        // A canvas would keep only the first frame of a GIF, so its file goes to the TV as it is.
        if (file.type !== "image/gif") return resolve(img);
        if (file.size > MAXGIF) { URL.revokeObjectURL(url); return reject(new Error("«" + file.name + "» pesa más de 10 MB. Elige un GIF más pequeño.")); }
        var r = new FileReader();
        r.onload = function () { img.gif = r.result; resolve(img); };
        r.onerror = function () { reject(new Error("No puedo leer «" + file.name + "».")); };
        r.readAsDataURL(file);
      };
      img.onerror = function () { URL.revokeObjectURL(url); reject(new Error("No puedo abrir «" + file.name + "». Usa JPG, PNG, WebP o GIF.")); };
      img.src = url;
    });
  }
  /* Fills the TV's shape. whole: an upright photo stays entire, over a blurred copy of itself. */
  function paint(canvas, img, dim, whole) {
    var c = canvas.getContext("2d"), w = img.naturalWidth, h = img.naturalHeight;
    function put(k) { c.drawImage(img, (W - w * k) / 2, (H - h * k) / 2, w * k, h * k); }
    var cover = Math.max(W / w, H / h);
    c.fillStyle = "#000"; c.fillRect(0, 0, W, H);
    if (whole && w / h < 1.25) {
      c.filter = "blur(40px) brightness(0.55)"; put(cover * 1.1); c.filter = "none";
      put(Math.min(W / w, H / h));
    } else put(cover);
    if (dim) { c.fillStyle = "rgba(0,0,0," + dim / 100 + ")"; c.fillRect(0, 0, W, H); }
  }
  function jpeg(canvas) { return canvas.toDataURL("image/jpeg", 0.86); }

  function loadLook() {
    api("look_status").then(function (s) {
      if (!wpImage) $("#wpstate").textContent = s.wallpaper ? "La tele tiene puesto un fondo tuyo. Elige otra imagen para cambiarlo." : "Elige una imagen y mira aquí cómo queda.";
      $("#wpoff").disabled = !s.wallpaper;
      state.tvPhotos = s.photos;
      if (s.saver && !state.loaded.look) {
        $("#svtext").value = s.saver.text || ""; $("#svclock").checked = s.saver.clock !== false; $("#svdate").checked = s.saver.date !== false;
        $("#svcolor").value = s.saver.color || "#ff3b5c"; $("#svsec").value = s.saver.seconds || 30; $("#svdim").value = s.saver.dim || 0;
        saver = s.saver.template || "reloj";
      }
      state.loaded.look = true;
      showSaver();
    }).catch(quiet);
  }

  $("#homes").addEventListener("click", function (e) {
    var b = e.target.closest("[data-home]"); if (!b) return;
    api("set_home_screen", b.getAttribute("data-home")).then(function () {
      $$("#homes .pick").forEach(function (x) { x.classList.toggle("on", x === b); });
      toast("Pantalla cambiada a " + $("b", b).textContent + ". Mira la tele.", "ok");
    }).catch(function (err) { toast(err.message, "err"); });
  });

  function drawWallpaper() {
    $("#wpdimv").textContent = $("#wpdim").value + " %";
    if (!wpImage) return;
    var g = $("#wpgif"); g.hidden = !wpImage.gif;
    if (wpImage.gif) { if (g.src !== wpImage.src) g.src = wpImage.src; g.style.filter = "brightness(" + (1 - $("#wpdim").value / 100) + ")"; }
    else paint($("#wpcanvas"), wpImage, +$("#wpdim").value, false);
  }
  $("#wppick").addEventListener("click", function () { $("#wpfile").click(); });
  $("#wpfile").addEventListener("change", function () {
    var f = this.files[0]; this.value = "";
    if (f) readImage(f).then(function (img) {
      wpImage = img; drawWallpaper(); $("#wpsend").disabled = false;
      $("#wpstate").textContent = img.gif ? "Se moverá en el Inicio (en Android 9 o más nuevo). Un GIF gasta algo más que una foto." : img.naturalWidth < 1280 ? "Esta imagen es pequeña (" + img.naturalWidth + " px de ancho) y puede verse borrosa." : "Así quedará en la tele.";
    }).catch(function (e) { toast(e.message, "err"); });
  });
  $("#wpdim").addEventListener("input", drawWallpaper);
  $("#wpsend").addEventListener("click", function () {
    var bar = $("#wpbar"); bar.style.display = "block"; $("i", bar).style.width = "2%";
    state.handlers.wallpaper = function (ev) { $("i", bar).style.width = Math.round(ev.value * 100 / Math.max(1, ev.total)) + "%"; };
    busy(this, "Enviando…", function () {
      return api("set_wallpaper", wpImage.gif || jpeg($("#wpcanvas")), wpImage.gif ? +$("#wpdim").value : 0).then(function () {
        $("#wpoff").disabled = false; toast("Fondo puesto. Mira la tele.", "ok"); });
    }).catch(quiet).finally(function () { bar.style.display = "none"; });
  });
  $("#wpoff").addEventListener("click", function () {
    busy(this, "Quitando…", function () { return api("set_wallpaper", null).then(function () { toast("La tele vuelve al fondo del estilo.", "ok"); }); }).catch(quiet).finally(loadLook);
  });

  function showSaver() {
    $$("#savers .pick").forEach(function (x) { x.classList.toggle("on", x.getAttribute("data-saver") === saver); });
    $("#svphotos").hidden = saver !== "fotos";
    $("#svtextrow").hidden = saver !== "fotos" && saver !== "mensaje";
    $("#svtext").placeholder = saver === "fotos" ? "Texto sobre las fotos (opcional)" : "Bienvenidos a casa";
    $("#svopts").hidden = saver === "reloj";
    $("#svclock").parentNode.hidden = saver === "agujas";
    $("#svcolorrow").hidden = saver !== "agujas" && saver !== "mensaje";
    $("#svsecv").textContent = $("#svsec").value + " s"; $("#svdimv").textContent = $("#svdim").value + " %";
    $("#svcount").textContent = photos.length ? photos.length + (photos.length === 1 ? " foto" : " fotos") :
      state.tvPhotos ? "En la tele hay " + state.tvPhotos + ". Si no eliges otras, se quedan esas." : "Hasta " + MAXPHOTOS + " fotos.";
    $("#svthumbs").innerHTML = "";
    photos.forEach(function (p, i) {
      var b = document.createElement("button"), img = document.createElement("img");
      b.title = "Quitar esta foto"; img.src = p.src; img.alt = "Foto " + (i + 1);
      b.addEventListener("click", function () { URL.revokeObjectURL(p.src); photos.splice(i, 1); showSaver(); });
      b.appendChild(img); $("#svthumbs").appendChild(b);
    });
  }
  $("#savers").addEventListener("click", function (e) { var b = e.target.closest("[data-saver]"); if (b) { saver = b.getAttribute("data-saver"); showSaver(); } });
  ["#svsec", "#svdim"].forEach(function (s) { $(s).addEventListener("input", function () { $(s + "v").textContent = this.value + (s === "#svsec" ? " s" : " %"); }); });
  $("#svpick").addEventListener("click", function () { $("#svfile").click(); });
  $("#svfile").addEventListener("change", function () {
    var files = Array.prototype.slice.call(this.files), room = MAXPHOTOS - photos.length; this.value = "";
    if (files.length > room) toast("Caben " + MAXPHOTOS + " fotos: se añaden las primeras " + room + ".", "");
    files.slice(0, room).reduce(function (p, f) {
      return p.then(function () { return readImage(f).then(function (img) { photos.push(img); }, function (e) { toast(e.message, "err"); }); });
    }, Promise.resolve()).then(showSaver);
  });
  $("#svsend").addEventListener("click", function () {
    var cfg = { template: saver, text: saver === "fotos" || saver === "mensaje" ? $("#svtext").value : "", clock: $("#svclock").checked, date: $("#svdate").checked,
                color: $("#svcolor").value, seconds: +$("#svsec").value, dim: +$("#svdim").value };
    if (saver === "mensaje" && !cfg.text.trim()) return toast("Escribe el mensaje que quieres ver.", "err");
    if (saver === "fotos" && !photos.length && !state.tvPhotos) return toast("Elige al menos una foto.", "err");
    var send = saver === "fotos" ? photos.slice() : [], bar = $("#svbar"), canvas = document.createElement("canvas");
    canvas.width = W; canvas.height = H;
    busy(this, "Enviando…", function () {
      var p = Promise.resolve();
      if (send.length) {
        bar.style.display = "block"; $("i", bar).style.width = "2%";
        p = send.reduce(function (q, img, i) {
          return q.then(function () {
            if (img.gif) return api("saver_photo", i, img.gif);
            paint(canvas, img, 0, true); return api("saver_photo", i, jpeg(canvas)); })
            .then(function () { $("i", bar).style.width = Math.round((i + 1) * 100 / send.length) + "%"; });
        }, api("saver_begin"));
      }
      return p.then(function () { return api("set_saver", cfg, send.length > 0); }).then(function () {
        if (send.length) state.tvPhotos = send.length;
        toast("Salvapantallas puesto. Lo tienes en la tele.", "ok");
      });
    }).catch(quiet).finally(function () { bar.style.display = "none"; });
  });

  /* ------------------------------------------------------------ restore */
  $("#restorebtn").addEventListener("click", function () {
    var btn = this;
    confirmBox("¿Restaurar todo?", "Se reactiva todo lo que Lumen desactivó y vuelven el Inicio, el DNS y el salvapantallas de antes.", "Restaurar", true).then(function (y) {
      if (y) busy(btn, "Restaurando…", function () { return api("restore").then(function () { state.loaded = {}; toast("Tele restaurada.", "ok"); }); }).catch(quiet);
    });
  });
  $("#enablebtn").addEventListener("click", function () {
    var p = $("#onepkg").value.trim(); if (!p) return;
    busy(this, "Reactivando…", function () { return api("enable", p).then(function (out) { toast(out || "Hecho.", "ok"); }); }).catch(quiet);
  });

  /* ------------------------------------------------------------ close */
  $$("#closelist .check").forEach(function (c) { c.addEventListener("click", function () { c.classList.toggle("on"); }); });
  $("#portbtn").addEventListener("click", function () {
    var host = $("#chkhost").value.trim(); if (!host) return toast("Escribe la IP de la tele.", "err");
    busy(this, "Comprobando…", function () {
      return api("port_check", host, parseInt($("#chkport").value, 10) || 5555).then(function (r) {
        var map = {
          refused: ["ok", "🔒", "Cerrado", "La tele rechaza conexiones ADB: la puerta está cerrada."],
          open: ["bad", "🔓", "Sigue abierto", "Desactiva la depuración en la tele, reiníciala y vuelve a comprobar."],
          timeout: ["unk", "💤", "Sin respuesta", "No prueba nada: la tele puede estar en reposo. Enciéndela y repite."]
        }[r.state];
        $("#portres").innerHTML = "<div class='result " + map[0] + "'><span class='big'>" + map[1] + "</span><div><b>" + map[2] + "</b><div class='faint'>" + map[3] + "</div></div></div>";
        if (r.state === "refused") {
          state.tv = null; refreshNav(); $("#tvchip").classList.remove("live"); $("#tvchiptext").textContent = "Sin conectar";
        }
      });
    }).catch(quiet);
  });

  /* ------------------------------------------------------------ remote control and live view */
  var live = { on: true, busy: false, timer: null, soon: null };
  function screenMsg(html) {
    var m = $("#screenmsg");
    if (html) { m.innerHTML = html; m.classList.remove("hide"); } else m.classList.add("hide");
  }
  function capture() {
    if (live.busy || state.page !== "remote" || !state.tv) return;
    live.busy = true;
    api("screen").then(function (url) {
      var img = $("#live");
      if (url) {
        var pre = new Image();
        pre.onload = function () { img.src = url; img.classList.add("on"); screenMsg(null); };
        pre.src = url;
        $("#livestamp").textContent = "· " + new Date().toLocaleTimeString("es-ES");
      } else {
        img.classList.remove("on");
        screenMsg("<span style='font-size:34px'>🔒</span><b>La tele no deja capturar esta imagen</b><span>Pasa con las entradas HDMI, la TV en directo y algunas apps protegidas (Netflix). El mando sigue funcionando.</span>");
      }
    }).catch(function (e) {
      if (e.message !== "busy") screenMsg("<span style='font-size:30px'>⚠️</span><span>" + esc(e.message) + "</span>");
    }).finally(function () { live.busy = false; });
  }
  function liveLoop() {
    clearTimeout(live.timer);
    if (state.page !== "remote") return;
    if (live.on) capture();
    live.timer = setTimeout(liveLoop, 1800);
  }
  function captureSoon() {
    clearTimeout(live.soon);
    live.soon = setTimeout(function () { $("#screen").classList.remove("flash"); void $("#screen").offsetWidth; $("#screen").classList.add("flash"); capture(); }, 450);
  }
  function press(k, el, long) {
    if (el) { el.classList.add("hit"); setTimeout(function () { el.classList.remove("hit"); }, 160); }
    api("key", k, !!long).then(captureSoon).catch(function (e) { toast(e.message, "err"); });
  }
  $$("[data-k]").forEach(function (b) {
    var t = null, longDone = false;
    b.addEventListener("pointerdown", function () { longDone = false; t = setTimeout(function () { longDone = true; press(b.getAttribute("data-k"), b, true); }, 600); });
    b.addEventListener("pointerup", function () { clearTimeout(t); if (!longDone) press(b.getAttribute("data-k"), b, false); });
    b.addEventListener("pointerleave", function () { clearTimeout(t); });
  });
  document.addEventListener("keydown", function (e) {
    if (state.page !== "remote" || modalResolve || e.target.closest("input")) return;
    var map = { ArrowUp: "up", ArrowDown: "down", ArrowLeft: "left", ArrowRight: "right", Enter: "ok", Backspace: "back",
                Home: "home", "+": "volup", "-": "voldown", " ": "play", m: "mute" };
    var k = map[e.key]; if (!k) return;
    e.preventDefault();
    press(k, $("[data-k='" + k + "']"));
  });
  $("#livesw").addEventListener("click", function () { live.on = !live.on; this.classList.toggle("on", live.on); if (live.on) capture(); });
  $("#snapbtn").addEventListener("click", function () { capture(); });
  function sendText() {
    var v = $("#typetext").value; if (!v.trim()) return;
    api("text", v).then(function () { $("#typetext").value = ""; toast("Texto enviado a la tele.", "ok"); captureSoon(); }).catch(function (e) { toast(e.message, "err"); });
  }
  $("#typebtn").addEventListener("click", sendText);
  $$("[data-ontv]").forEach(function (b) {
    b.addEventListener("click", function () {
      api("open_on_tv", b.getAttribute("data-ontv")).then(function () { toast("Abierto en la tele.", "ok"); captureSoon(); }).catch(function (e) { toast(e.message, "err"); });
    });
  });
  $("#typetext").addEventListener("keydown", function (e) { if (e.key === "Enter") sendText(); });

  /* ------------------------------------------------------------ TV status */
  var stats = { timer: null, busy: false };
  function gb(kb) { return kb >= 1048576 ? (kb / 1048576).toFixed(1) + " GB" : Math.round(kb / 1024) + " MB"; }
  function ring(id, pct, label, warnAt, hotAt) {
    var r = $(id); if (!r) return;
    r.style.setProperty("--p", Math.max(0, Math.min(100, pct || 0)));
    r.classList.toggle("warn", pct >= warnAt && pct < hotAt); r.classList.toggle("hot", pct >= hotAt);
    $("span", r).textContent = label;
  }
  function loadSpecs() {
    api("system_info").then(function (i) {
      var rows = [["Tele", (i.brand + " " + i.model).trim()], ["Dispositivo", i.device], ["Sistema", i.tv_type + " · Android " + i.android + " (SDK " + i.sdk + ")"],
        ["Parche de seguridad", i.patch || "—"], ["Procesador", (i.hardware || i.platform || "—") + (i.cores ? " · " + i.cores + " núcleos" : "")],
        ["Memoria RAM", i.ram_kb ? gb(i.ram_kb) : "—"], ["Almacenamiento", i.storage_kb ? gb(i.storage_kb) : "—"],
        ["Resolución", (i.resolution || "—") + (i.density ? " · " + i.density + " dpi" : "")], ["IP", i.ip || "—"], ["Firmware", i.build || "—"]];
      $("#specs").innerHTML = rows.map(function (r) { return "<dt>" + esc(r[0]) + "</dt><dd>" + esc(r[1]) + "</dd>"; }).join("");
      $("#specs").outerHTML = "<dl class='specs' id='specs'>" + $("#specs").innerHTML + "</dl>";
    }).catch(function (e) { toast(e.message, "err"); });
  }
  function liveStats() {
    if (stats.busy || state.page !== "status") return;
    stats.busy = true;
    api("system_live").then(function (d) {
      if (d.cpu != null) { ring("#g-cpu", d.cpu, Math.round(d.cpu) + " %", 60, 85); $("#g-cpu-sub").textContent = "uso ahora" + (d.mhz ? " · a " + d.mhz + " MHz" : ""); }
      else $("#g-cpu-sub").textContent = "midiendo…";
      var used = d.mem_total - d.mem_avail, mp = d.mem_total ? used * 100 / d.mem_total : 0;
      ring("#g-ram", mp, Math.round(mp) + " %", 75, 90); $("#g-ram-sub").textContent = gb(used) + " de " + gb(d.mem_total);
      var dp = d.disk_total ? d.disk_used * 100 / d.disk_total : 0;
      ring("#g-disk", dp, Math.round(dp) + " %", 80, 92); $("#g-disk-sub").textContent = gb(d.disk_used) + " de " + gb(d.disk_total);
      if (d.temp != null) { $("#g-temp-card").style.display = ""; ring("#g-temp", d.temp, Math.round(d.temp) + " °C", 65, 80); $("#g-temp-sub").textContent = "la más alta"; }
      else { $("#g-temp-card").style.display = "none"; }
      var max = d.top.length ? d.top[0].mb : 1;
      $("#procs").innerHTML = d.top.map(function (p) {
        return "<div class='proc'><div><div title='" + esc(p.proc) + "'>" + esc(p.name) + "</div><div class='bar'><i style='width:" + Math.round(p.mb * 100 / max) + "%'></i></div></div><div class='mb'>" + p.mb + " MB</div></div>";
      }).join("");
      var h = Math.floor(d.uptime / 3600), m = Math.floor(d.uptime % 3600 / 60);
      $("#uptime").textContent = "Encendida desde hace " + (h ? h + " h " : "") + m + " min";
    }).catch(function (e) { if (e.message !== "busy") toast(e.message, "err"); })
      .finally(function () { stats.busy = false; });
  }
  function statsLoop() {
    clearTimeout(stats.timer);
    if (state.page !== "status") return;
    liveStats();
    stats.timer = setTimeout(statsLoop, 3000);
  }

  /* ------------------------------------------------------------ log drawer and start */
  $("#logbtn").addEventListener("click", function () { $("#log").classList.toggle("on"); this.classList.toggle("on"); });
  $("#logclose").addEventListener("click", function () { $("#log").classList.remove("on"); $("#logbtn").classList.remove("on"); });

  // An image that failed to load (a busy embedded server, an antivirus scanning local traffic) gets two retries.
  $$("img").forEach(function (img) {
    var tries = 0;
    function retry() { if (tries++ < 2) setTimeout(function () { img.src = img.getAttribute("src").split("?")[0] + "?r=" + tries; }, 300 * tries); }
    img.addEventListener("error", retry);
    if (img.complete && !img.naturalWidth) retry();
  });

  refreshNav();
  renderDock();
  ready.then(function () { renderMyTvs(); });
  ready.then(function (mode) {
    if (mode === "http") pollEvents();
    api("info").then(function (i) { $("#appver").textContent = "Versión " + i.version; }).catch(quiet);
    checkAppUpdate();
  });
})();
