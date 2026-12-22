// Lumen TV site: the latest release's downloads (GitHub API), the style switcher, and the active nav link.
(function () {
  "use strict";
  var REPO = "LINXKLAWYT/lumen-tv";
  var RELEASES = "https://github.com/" + REPO + "/releases/latest";

  function os() {
    var ua = (navigator.userAgent || "").toLowerCase();
    if (ua.indexOf("windows") >= 0) return "windows";
    if (ua.indexOf("mac os") >= 0 || ua.indexOf("macintosh") >= 0) return "macos";
    if (ua.indexOf("linux") >= 0 && ua.indexOf("android") < 0) return "linux";
    return "";
  }

  // Downloads: fill every [data-asset] link from the latest release; fall back to the releases page.
  function downloads() {
    var links = document.querySelectorAll("[data-asset]");
    var mine = os();
    links.forEach(function (a) {
      a.href = RELEASES;
      if (a.getAttribute("data-os") === mine) a.classList.add("mine");
    });
    var primary = document.querySelectorAll("[data-primary-download]");
    var label = { windows: "Windows", linux: "Linux" }[mine];
    fetch("https://api.github.com/repos/" + REPO + "/releases/latest", { headers: { Accept: "application/vnd.github+json" } })
      .then(function (r) { if (!r.ok) throw new Error(r.status); return r.json(); })
      .then(function (rel) {
        var byName = {};
        (rel.assets || []).forEach(function (x) { byName[x.name] = x; });
        links.forEach(function (a) {
          var x = byName[a.getAttribute("data-asset")];
          var file = a.querySelector(".file");
          if (x) {
            a.href = x.browser_download_url;
            if (file) file.textContent = x.name + " · " + (x.size / 1048576).toFixed(1) + " MB";
          } else if (file) {
            file.textContent = "Pronto disponible: ver todas las descargas";
          }
        });
        document.querySelectorAll("[data-version]").forEach(function (el) {
          el.textContent = rel.tag_name + " · " + new Date(rel.published_at).toLocaleDateString("es-ES",
            { day: "numeric", month: "long", year: "numeric" });
        });
        primary.forEach(function (btn) {
          var want = { windows: "LumenTV-Setup-Windows.exe", linux: "LumenTV-Linux.tar.gz" }[mine];
          if (want && byName[want]) {
            btn.href = byName[want].browser_download_url;
            btn.querySelector("span").textContent = "Descargar para " + label;
          }
        });
      })
      .catch(function () {
        document.querySelectorAll("[data-version]").forEach(function (el) { el.textContent = "última versión"; });
      });
    primary.forEach(function (btn) {
      btn.href = "descargar.html";
      if (label) btn.querySelector("span").textContent = "Descargar para " + label;
    });
  }

  function styles() { tabs("pantallas"); tabs("estilos"); }
  function tabs(id) {
    var root = document.getElementById(id);
    if (!root) return;
    var buttons = root.querySelectorAll(".tabs button");
    var panes = root.querySelectorAll("[data-pane]");
    function show(id) {
      buttons.forEach(function (b) { b.classList.toggle("on", b.getAttribute("data-show") === id); });
      panes.forEach(function (p) { p.hidden = p.getAttribute("data-pane") !== id; });
    }
    buttons.forEach(function (b) { b.addEventListener("click", function () { show(b.getAttribute("data-show")); }); });
    show(buttons[0].getAttribute("data-show"));
  }

  function prompt() {
    var box = document.getElementById("prompt"), copy = document.getElementById("copyprompt");
    if (!box || !copy) return;
    var texts = {}, lang = "es", labels = { es: ["Copiar el prompt", "Copiado ✓"], en: ["Copy the prompt", "Copied ✓"] };
    function show(l) {
      lang = l; box.lang = l; copy.textContent = labels[l][0];
      document.querySelectorAll("[data-lang]").forEach(function (b) {
        var on = b.getAttribute("data-lang") === l;
        b.classList.toggle("on", on); b.setAttribute("aria-pressed", String(on));
      });
      if (texts[l]) { box.textContent = texts[l]; box.scrollTop = 0; return; }
      fetch("prompts/" + l + ".txt?v=6").then(function (r) { if (!r.ok) throw new Error(r.status); return r.text(); })
        .then(function (t) { texts[l] = t.trim(); if (lang === l) { box.textContent = texts[l]; box.scrollTop = 0; } })
        .catch(function () { box.textContent = location.href.replace(/[^/]*$/, "") + "prompts/" + l + ".txt"; });
    }
    document.querySelectorAll("[data-lang]").forEach(function (b) { b.addEventListener("click", function () { show(b.getAttribute("data-lang")); }); });
    copy.addEventListener("click", function () {
      var l = lang;
      function done() { copy.textContent = labels[l][1]; setTimeout(function () { copy.textContent = labels[lang][0]; }, 2200); }
      function byHand() {      // no clipboard permission: select it, so Ctrl+C works
        var r = document.createRange(); r.selectNodeContents(box);
        var s = getSelection(); s.removeAllRanges(); s.addRange(r);
        if (document.execCommand("copy")) done();
      }
      if (navigator.clipboard) navigator.clipboard.writeText(box.textContent).then(done, byHand); else byHand();
    });
    show((navigator.language || "es").toLowerCase().indexOf("es") === 0 ? "es" : "en");
  }

  function nav() {
    var here = location.pathname.split("/").pop() || "index.html";
    document.querySelectorAll("nav.links a").forEach(function (a) {
      if (a.getAttribute("href") === here) a.classList.add("on");
    });
  }

  document.addEventListener("DOMContentLoaded", function () { downloads(); styles(); prompt(); nav(); });
})();
