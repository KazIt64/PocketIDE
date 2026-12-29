package com.pocketcode.app.preview

/**
 * Injects the Live Preview client script tag into served HTML responses (never into user files)
 * and provides the vanilla JS payload served at `/__preview/client.js`.
 */
object ClientScriptInjector {
    const val SCRIPT_TAG = """<script src="/__preview/client.js"></script>"""
    private val openHeadRegex = Regex("<head(?:\\s[^>]*)?>", RegexOption.IGNORE_CASE)
    private val closeBodyRegex = Regex("</body\\s*>", RegexOption.IGNORE_CASE)

    /**
     * Injects [SCRIPT_TAG] right after the first `<head>` tag so console/error/fetch hooks
     * attach before any user `<script>` executes. Falls back to right before the last `</body>`
     * tag, or appends at the end for HTML fragments. Skips if already injected.
     */
    fun inject(html: String): String {
        if (html.contains("/__preview/client.js")) return html
        val headMatch = openHeadRegex.find(html)
        if (headMatch != null) {
            val insertAt = headMatch.range.last + 1
            return html.substring(0, insertAt) + SCRIPT_TAG + html.substring(insertAt)
        }
        val matches = closeBodyRegex.findAll(html).toList()
        if (matches.isNotEmpty()) {
            val last = matches.last()
            return html.substring(0, last.range.first) + SCRIPT_TAG + html.substring(last.range.first)
        }
        return "$html\n$SCRIPT_TAG"
    }

    /**
     * Vanilla JS client served at `/__preview/client.js`:
     * - Connects via WebSocket to `/__preview/ws` with exponential reconnect backoff (300ms..5s)
     * - Captures `console.*`, `window.onerror`, `unhandledrejection`, `fetch`, and `XMLHttpRequest` failures
     * - Falls back to `navigator.sendBeacon('/__preview/console')` when the socket is closed
     * - Hot-swaps matching `<link rel="stylesheet">` elements without full page reload
     * - Shows an in-page closed Shadow DOM error overlay (`#__preview_overlay`)
     * - Evaluates JS expressions from the IDE console and returns serialized results
     */
    val CLIENT_JS: String = """
(function() {
  if (window.__pocketPreviewLoaded) return;
  window.__pocketPreviewLoaded = true;

  var proto = location.protocol === 'https:' ? 'wss:' : 'ws:';
  var wsUrl = proto + '//' + location.host + '/__preview/ws';
  var ws = null;
  var backoff = 300;
  var queue = [];
  var overlayHost = null;

  function safeSerialize(val, depth, seen) {
    if (depth === undefined) depth = 0;
    if (!seen) seen = [];
    if (val === null) return 'null';
    if (val === undefined) return 'undefined';
    var t = typeof val;
    if (t === 'string') return val;
    if (t === 'number' || t === 'boolean' || t === 'bigint') return String(val);
    if (t === 'symbol') return val.toString();
    if (t === 'function') return '[Function' + (val.name ? ': ' + val.name : '') + ']';
    if (val instanceof Error) {
      return (val.name || 'Error') + ': ' + (val.message || '') + (val.stack ? '\n' + val.stack : '');
    }
    if (typeof Node !== 'undefined' && val instanceof Node) {
      var tag = val.nodeName ? val.nodeName.toLowerCase() : 'node';
      var id = val.id ? '#' + val.id : '';
      var cls = (val.className && typeof val.className === 'string') ? '.' + val.className.trim().split(/\s+/).join('.') : '';
      return '<' + tag + id + cls + '>';
    }
    if (depth >= 3) return Array.isArray(val) ? '[Array(' + val.length + ')]' : '[Object]';
    if (seen.indexOf(val) !== -1) return '[Circular]';
    seen.push(val);
    try {
      if (Array.isArray(val)) {
        var items = [];
        for (var i = 0; i < Math.min(val.length, 30); i++) {
          items.push(safeSerialize(val[i], depth + 1, seen.slice()));
        }
        if (val.length > 30) items.push('… +' + (val.length - 30) + ' more');
        return '[' + items.join(', ') + ']';
      }
      var keys = Object.keys(val);
      var pairs = [];
      for (var k = 0; k < Math.min(keys.length, 25); k++) {
        var key = keys[k];
        pairs.push(key + ': ' + safeSerialize(val[key], depth + 1, seen.slice()));
      }
      if (keys.length > 25) pairs.push('…');
      return '{' + pairs.join(', ') + '}';
    } catch (e) {
      return String(val);
    }
  }

  function send(payload) {
    var raw;
    try { raw = JSON.stringify(payload); } catch (e) { return; }
    if (ws && ws.readyState === 1) {
      try { ws.send(raw); return; } catch (e) {}
    }
    var beaconed = false;
    if (navigator.sendBeacon && payload.type && payload.type !== 'ready' && payload.type !== 'stylesheets') {
      try {
        beaconed = navigator.sendBeacon('/__preview/console', new Blob([raw], { type: 'application/json' }));
      } catch (e) {}
    }
    if (!beaconed && queue.length < 100) queue.push(raw);
  }

  function collectStylesheets() {
    var out = [];
    var links = document.querySelectorAll('link[rel="stylesheet"]');
    for (var i = 0; i < links.length; i++) {
      var href = links[i].getAttribute('href');
      if (href) {
        try {
          var u = new URL(href, location.href);
          if (u.origin === location.origin) out.push(u.pathname);
        } catch (e) {
          out.push(href);
        }
      }
    }
    return out;
  }

  function showOverlay(title, detail) {
    try {
      if (!document.body && !document.documentElement) return;
      if (!overlayHost) {
        overlayHost = document.createElement('div');
        overlayHost.id = '__preview_overlay';
        overlayHost.style.cssText = 'position:fixed;inset:0;z-index:2147483647;pointer-events:auto;';
        (document.body || document.documentElement).appendChild(overlayHost);
      }
      var shadow = overlayHost.__shadow || overlayHost.attachShadow({ mode: 'closed' });
      overlayHost.__shadow = shadow;
      var esc = function(s) {
        return String(s || '').replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;');
      };
      shadow.innerHTML =
        '<div style="position:fixed;inset:0;background:rgba(18,19,24,0.92);color:#eef0f4;font-family:monospace;padding:16px;overflow:auto;box-sizing:border-box;">' +
        '<div style="max-width:720px;margin:0 auto;background:#20222b;border:1px solid #ff5c5c;border-radius:10px;padding:16px;">' +
        '<div style="display:flex;align-items:center;justify-content:space-between;gap:12px;margin-bottom:10px;">' +
        '<strong style="color:#ff7b7b;font-size:14px;">' + esc(title) + '</strong>' +
        '<button id="dismiss" style="background:#323544;color:#fff;border:none;border-radius:6px;padding:6px 12px;cursor:pointer;font-size:12px;">Dismiss</button>' +
        '</div>' +
        '<pre style="margin:0;white-space:pre-wrap;word-break:break-word;font-size:12px;line-height:1.45;color:#e2e6ef;">' + esc(detail) + '</pre>' +
        '</div></div>';
      var btn = shadow.getElementById('dismiss');
      if (btn) btn.onclick = clearOverlay;
    } catch (e) {}
  }

  function clearOverlay() {
    if (overlayHost && overlayHost.parentNode) {
      overlayHost.parentNode.removeChild(overlayHost);
    }
    overlayHost = null;
  }

  function hotSwapCss(targetHref) {
    var links = Array.prototype.slice.call(document.querySelectorAll('link[rel="stylesheet"]'));
    var matched = false;
    var normTarget = (targetHref || '').replace(/^\/+/, '');
    for (var i = 0; i < links.length; i++) {
      var link = links[i];
      var href = link.getAttribute('href') || '';
      var pathname = '';
      try { pathname = new URL(href, location.href).pathname.replace(/^\/+/, ''); } catch (e) { pathname = href.replace(/^\/+/, ''); }
      if (pathname === normTarget || pathname.endsWith('/' + normTarget)) {
        matched = true;
        var next = link.cloneNode(true);
        var url = new URL(href, location.href);
        url.searchParams.set('__preview_ts', String(Date.now()));
        next.href = url.toString();
        (function(oldLink, newLink) {
          newLink.onload = function() { if (oldLink.parentNode) oldLink.parentNode.removeChild(oldLink); };
          newLink.onerror = function() { if (newLink.parentNode) newLink.parentNode.removeChild(newLink); location.reload(); };
          oldLink.parentNode.insertBefore(newLink, oldLink.nextSibling);
        })(link, next);
      }
    }
    if (!matched) location.reload();
  }

  function handleMessage(msg) {
    if (!msg || !msg.type) return;
    if (msg.type === 'reload') {
      clearOverlay();
      location.reload();
    } else if (msg.type === 'css') {
      hotSwapCss(msg.href || msg.path);
    } else if (msg.type === 'overlay:clear') {
      clearOverlay();
    } else if (msg.type === 'eval') {
      try {
        var result = (0, eval)(msg.code);
        send({ type: 'evalResult', id: msg.id || 0, ok: true, value: safeSerialize(result), ts: Date.now() });
      } catch (err) {
        send({ type: 'evalResult', id: msg.id || 0, ok: false, value: safeSerialize(err), ts: Date.now() });
      }
    }
  }

  function connect() {
    try {
      ws = new WebSocket(wsUrl);
    } catch (e) {
      scheduleReconnect();
      return;
    }
    ws.onopen = function() {
      backoff = 300;
      send({ type: 'ready', url: location.pathname + location.search, stylesheets: collectStylesheets(), ts: Date.now() });
      while (queue.length && ws && ws.readyState === 1) {
        ws.send(queue.shift());
      }
    };
    ws.onmessage = function(ev) {
      try { handleMessage(JSON.parse(ev.data)); } catch (e) {}
    };
    ws.onclose = function() { scheduleReconnect(); };
    ws.onerror = function() { try { ws.close(); } catch (e) {} };
  }

  function scheduleReconnect() {
    setTimeout(connect, backoff);
    backoff = Math.min(backoff * 2, 5000);
  }

  ['log', 'info', 'warn', 'error', 'debug'].forEach(function(level) {
    var orig = console[level];
    console[level] = function() {
      var args = [];
      for (var i = 0; i < arguments.length; i++) args.push(safeSerialize(arguments[i]));
      send({ type: 'console', level: level, args: args, ts: Date.now() });
      if (orig) return orig.apply(console, arguments);
    };
  });

  window.addEventListener('error', function(ev) {
    if (ev && ev.message) {
      var loc = (ev.filename || '') + (ev.lineno ? ':' + ev.lineno + (ev.colno ? ':' + ev.colno : '') : '');
      var stack = ev.error && ev.error.stack ? String(ev.error.stack) : loc;
      send({
        type: 'error',
        message: String(ev.message),
        source: ev.filename || '',
        line: ev.lineno || 0,
        col: ev.colno || 0,
        stack: stack,
        ts: Date.now()
      });
      showOverlay('Runtime Error', ev.message + (stack ? '\n\n' + stack : ''));
    }
  });

  window.addEventListener('unhandledrejection', function(ev) {
    var reason = ev ? ev.reason : 'Unhandled rejection';
    var msg = safeSerialize(reason);
    var stack = reason && reason.stack ? String(reason.stack) : '';
    send({ type: 'rejection', reason: msg, stack: stack, ts: Date.now() });
    showOverlay('Unhandled Promise Rejection', msg);
  });

  if (typeof window.fetch === 'function') {
    var origFetch = window.fetch;
    window.fetch = function(input, init) {
      var url = typeof input === 'string' ? input : (input && input.url ? input.url : '');
      var method = (init && init.method) || (input && input.method) || 'GET';
      if (url.indexOf('/__preview/') !== -1) return origFetch.apply(this, arguments);
      return origFetch.apply(this, arguments).then(function(res) {
        if (!res.ok) {
          send({ type: 'network', method: method, url: url, status: res.status, error: res.statusText || '', ts: Date.now() });
        }
        return res;
      }, function(err) {
        send({ type: 'network', method: method, url: url, status: 0, error: safeSerialize(err), ts: Date.now() });
        throw err;
      });
    };
  }

  if (typeof XMLHttpRequest !== 'undefined') {
    var origOpen = XMLHttpRequest.prototype.open;
    var origSend = XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.open = function(method, url) {
      this.__pm = method || 'GET';
      this.__pu = String(url || '');
      return origOpen.apply(this, arguments);
    };
    XMLHttpRequest.prototype.send = function() {
      var xhr = this;
      if (xhr.__pu && xhr.__pu.indexOf('/__preview/') === -1) {
        xhr.addEventListener('load', function() {
          if (xhr.status >= 400) {
            send({ type: 'network', method: xhr.__pm, url: xhr.__pu, status: xhr.status, error: xhr.statusText || '', ts: Date.now() });
          }
        });
        xhr.addEventListener('error', function() {
          send({ type: 'network', method: xhr.__pm, url: xhr.__pu, status: 0, error: 'Network error', ts: Date.now() });
        });
      }
      return origSend.apply(this, arguments);
    };
  }

  function attachHeadObserver() {
    if (typeof MutationObserver !== 'undefined' && document.head) {
      var obs = new MutationObserver(function() {
        send({ type: 'stylesheets', stylesheets: collectStylesheets(), ts: Date.now() });
      });
      obs.observe(document.head, { childList: true, subtree: true, attributes: true, attributeFilter: ['href', 'rel'] });
    }
  }
  attachHeadObserver();
  document.addEventListener('DOMContentLoaded', function() {
    send({ type: 'stylesheets', stylesheets: collectStylesheets(), ts: Date.now() });
  });

  connect();
})();
""".trimIndent()
}
