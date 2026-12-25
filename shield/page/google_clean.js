// paindu: tidies Google results pages.
// Hides "Sponsored" results and AI Overview blocks, and hides (or labels) results
// from sites on the community AI-spam lists. Google changes its page often, so the
// rules look for visible labels as well as Google's own element names.
// PAINDU_SLOP (array of domains) and PAINDU_HIDE (boolean) are filled in by paindu.
(function () {
  if (window.__painduGoogle) return;
  window.__painduGoogle = true;
  if (!/^\/search/.test(location.pathname)) return;

  var SLOP = new Set(PAINDU_SLOP);
  var HIDE = PAINDU_HIDE;
  var LABELS = ["Sponsored", "Sponsored results", "Sponsored result", "Ads", "Ad", "AI Overview", "AI overview", "AI Mode"];

  function onList(host) {
    var h = String(host || "").toLowerCase().replace(/^www\./, "");
    while (h) {
      if (SLOP.has(h)) return true;
      var i = h.indexOf(".");
      if (i < 0) return false;
      h = h.slice(i + 1);
    }
    return false;
  }

  var style = document.createElement("style");
  style.textContent =
    "#tads,#tadsb,#bottomads,[data-text-ad],.uEierd,[aria-label='Ads'],[aria-label='Sponsored results']{display:none!important}" +
    ".paindu-flag{display:inline-block;margin:4px 0;padding:2px 8px;border-radius:8px;background:#F8DDD1;color:#3F1505;font:500 12px/1.4 sans-serif}" +
    ".paindu-banner{margin:8px 0 12px;padding:10px 12px;border:1px solid #D9D0BA;border-radius:12px;background:#FBF7EE;color:#2A2118;font:14px/1.4 sans-serif}" +
    ".paindu-banner button{margin-left:8px;padding:4px 10px;border:1px solid #1F5A32;border-radius:8px;background:#fff;color:#1F5A32;font:inherit}";
  (document.head || document.documentElement).appendChild(style);

  function container(el) {
    return el.closest(".MjjYud, .g, .uEierd, #tads, #bottomads, [data-hveid]") || el;
  }

  function hideLabelledBlocks() {
    var nodes = document.querySelectorAll("span, div, h1, h2, h3, h4");
    for (var i = 0; i < nodes.length; i++) {
      var n = nodes[i];
      if (n.childElementCount !== 0) continue;
      var t = (n.textContent || "").trim();
      if (LABELS.indexOf(t) < 0) continue;
      var c = n.closest(".MjjYud, .uEierd, #tads, #bottomads, [data-hveid]");
      if (c && c.id !== "rso" && c.id !== "search" && c !== document.body) c.style.setProperty("display", "none", "important");
    }
  }

  var flagged = [];
  var showing = false;
  var banner = null;

  function realUrl(a) {
    var u;
    try { u = new URL(a.href); } catch (e) { return null; }
    if (/(^|\.)google\.[a-z.]+$/.test(u.hostname)) {
      var q = u.searchParams.get("q") || u.searchParams.get("url");
      if (!q) return null;
      try { u = new URL(q); } catch (e) { return null; }
    }
    return u;
  }

  function updateBanner(root) {
    if (!HIDE || flagged.length === 0) return;
    if (!banner) {
      banner = document.createElement("div");
      banner.className = "paindu-banner";
      root.insertBefore(banner, root.firstChild);
    }
    banner.textContent = "paindu hid " + flagged.length + (flagged.length === 1 ? " result" : " results") +
      " from sites flagged as AI or spam.";
    var b = document.createElement("button");
    b.textContent = showing ? "Hide them" : "Show them";
    b.onclick = function () {
      showing = !showing;
      for (var i = 0; i < flagged.length; i++) {
        if (showing) flagged[i].style.removeProperty("display");
        else flagged[i].style.setProperty("display", "none", "important");
      }
      updateBanner(root);
    };
    banner.appendChild(b);
  }

  function scan() {
    hideLabelledBlocks();
    var root = document.getElementById("rso") || document.getElementById("search") || document.body;
    if (!root) return;
    var links = root.querySelectorAll("a[href]");
    for (var i = 0; i < links.length; i++) {
      var a = links[i];
      if (a.__painduSeen) continue;
      a.__painduSeen = true;
      var u = realUrl(a);
      if (!u || !onList(u.hostname)) continue;
      var block = container(a);
      if (block.__painduFlagged || block === root) continue;
      block.__painduFlagged = true;
      flagged.push(block);
      if (HIDE && !showing) {
        block.style.setProperty("display", "none", "important");
      } else if (!HIDE) {
        var tag = document.createElement("div");
        tag.className = "paindu-flag";
        tag.textContent = "Flagged as AI or spam";
        block.insertBefore(tag, block.firstChild);
      }
    }
    updateBanner(root);
  }

  var timer = null;
  function soon() {
    if (timer) return;
    timer = setTimeout(function () { timer = null; scan(); }, 150);
  }

  function start() {
    scan();
    new MutationObserver(soon).observe(document.documentElement, { childList: true, subtree: true });
  }
  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", start);
  else start();
})();
