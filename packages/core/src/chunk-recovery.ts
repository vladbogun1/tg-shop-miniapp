/**
 * Version-skew recovery for the site and the Mini App: an inline <head> script that reloads the
 * page once when a JS chunk of a different build fails to load or to run.
 *
 * After every release some phones still hold the previous build's HTML / webpack runtime (Safari
 * and Telegram's webviews cache pages heuristically) and then pull chunks of the new build: the
 * runtime asks for a module id that is not there and the page dies with
 * "undefined is not an object (evaluating 'e[n].call')" (Safari) /
 * "Cannot read properties of undefined (reading 'call')" (Chrome) or a ChunkLoadError — ~300 such
 * errors a week on prod in October 2026.
 *
 * Next 16 builds with Turbopack, whose runtime fails differently: a chunk that cannot be fetched rejects with
 * an Error named "ChunkLoadError" and the message "Failed to load chunk <url> …"; a stale page whose module
 * factory is missing throws "Module N was instantiated …, but the module factory is not available"; and a
 * <script src="/_next/static/…"> that 404s raises a resource `error` event with no message at all (handled via
 * event.target). The webpack messages stay for the old HTML still cached on phones after the switch. A reload fetches the current HTML and everything matches.
 *
 * Inline and ES5 on purpose: it has to work when the app bundles themselves cannot. A genuinely broken chunk
 * must not loop: at most one reload per 30 s and two per 10 minutes per tab (sessionStorage, "time:count").
 * A chunk that hangs for longer than 30 s would otherwise reload at 0/32/64/96 s without end.
 *
 * Two pitfalls it avoids:
 *  - Turbopack retries a lazy chunk itself (200–600 ms) and only then rejects with ChunkLoadError. So a failed
 *    <script> reloads the page only when it is one of the page's own (parser-inserted, it carries "async");
 *    for a lazy chunk the script waits for that final rejection (one network blip must not wipe a checkout form).
 *  - tel:/mailto:/tg: links fire beforeunload but the page stays. "The page is leaving" therefore lapses after
 *    3 s, and pageshow (back/forward cache) clears it at once; otherwise recovery would stay off for good.
 */
export const CHUNK_RECOVERY_SCRIPT = [
  "(function(){",
  "var K='cs-chunk-reload';",
  "var RE=/ChunkLoadError|Failed to load chunk|module factory is not available|Loading (CSS )?chunk|evaluating '[\\w$]+\\[[\\w$]+\\]\\.call'|reading 'call'|dynamically imported module|Importing a module script failed/;",
  "var U=0;addEventListener('pagehide',function(){U=1;});",
  "addEventListener('beforeunload',function(){U=1;setTimeout(function(){U=0;},3000);});",
  "addEventListener('pageshow',function(){U=0;});",
  "function go(m){if(U||!m||!RE.test(String(m)))return;",
  "try{var p=(sessionStorage.getItem(K)||'').split(':'),t=+p[0]||0,n=+p[1]||1,d=Date.now();",
  "if(d-t<30000||(n>=2&&d-t<600000))return;",
  "sessionStorage.setItem(K,d+':'+(d-t<600000?n+1:1));}catch(e){return;}",
  "location.reload();}",
  "addEventListener('error',function(e){var t=e&&e.target;if(t&&t.tagName==='SCRIPT'){if(/\\/_next\\/static\\//.test(t.src||'')&&t.hasAttribute&&t.hasAttribute('async'))go('ChunkLoadError');return;}go(e&&(e.message||(e.error&&e.error.message)));},true);",
  "addEventListener('unhandledrejection',function(e){var r=e&&e.reason;go(r&&(r.name==='ChunkLoadError'?'ChunkLoadError':(r.message||r)));});",
  "})();",
].join("");
