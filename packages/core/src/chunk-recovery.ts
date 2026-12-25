/**
 * Version-skew recovery for the site and the Mini App: an inline <head> script that reloads the
 * page once when a JS chunk of a different build fails to load or to run.
 *
 * After every release some phones still hold the previous build's HTML (Safari and Telegram's webviews cache
 * pages heuristically) and then pull chunks of the new build. Turbopack (Next 16) fails in three ways:
 *  - a chunk that cannot be fetched rejects with an Error named "ChunkLoadError" ("Failed to load chunk <url> …");
 *  - a stale page whose module factory is missing throws "Module N was instantiated …, but the module factory is
 *    not available";
 *  - a <script src="/_next/static/…"> of the HTML that 404s raises a resource `error` event with no message at all
 *    (handled via event.target).
 * A reload fetches the current HTML and everything matches. HTML cached from before the switch to Turbopack carries
 * the OLD inline script, which keeps its own (webpack) signatures: nothing of them is needed here.
 *
 * Inline and ES5 on purpose: it has to work when the app bundles themselves cannot.
 *
 * Guards:
 *  - A genuinely broken chunk must not loop: at most one reload per 30 s and two per 10 minutes per tab
 *    (sessionStorage, "time:count"). The counter is NOT cleared early: a chunk that breaks 65 s after load would
 *    otherwise loop forever; the 10-minute window lapses by itself.
 *  - The banner sits at the TOP: the Mini App has its own fixed bar at the bottom (CheckoutBottomBar).
 *  - The page never reloads itself over typed-in data: once the visitor has typed in any field, or a submit that
 *    must not be repeated is running (`holdReload()`: the order request and its idempotency key live in memory),
 *    the script shows a banner with a "Refresh" button instead.
 *  - Turbopack retries a lazy chunk itself (200–600 ms) and only then rejects with ChunkLoadError. So a failed
 *    <script> triggers recovery only when it is one of the page's own (parser-inserted, it carries "async"); for a
 *    lazy chunk the script waits for that final rejection.
 *  - tel:/mailto:/tg: links fire beforeunload but the page stays. "The page is leaving" lapses after 3 s, and
 *    pageshow (back/forward cache) clears it at once.
 *
 * A lazy chunk that failed inside a React.lazy boundary may never surface as unhandledrejection (the Error Boundary
 * catches it), so error.tsx screens call `recoverFromChunkError(error)`, which runs the same logic.
 */

/** Messages of a failed or stale chunk (RegExp source, shared by the inline script and the Error Boundary helper). */
const CHUNK_ERROR_PATTERN = "ChunkLoadError|Failed to load chunk|module factory is not available|Loading (CSS )?chunk|dynamically imported module|Importing a module script failed";

export const CHUNK_RECOVERY_SCRIPT = [
  "(function(){",
  `var W=this,K='cs-chunk-reload',RE=new RegExp(${JSON.stringify(CHUNK_ERROR_PATTERN)}),U=0,D=0,B=0;`,
  "addEventListener('pagehide',function(){U=1;});",
  "addEventListener('beforeunload',function(){U=1;setTimeout(function(){U=0;},3000);});",
  "addEventListener('pageshow',function(){U=0;});",
  "function typed(e){var t=e&&e.target,n=t&&t.tagName;if(n==='INPUT'||n==='TEXTAREA'||n==='SELECT'||(t&&t.isContentEditable))D=1;}",
  "addEventListener('input',typed,true);addEventListener('change',typed,true);",
  "function banner(){if(B)return;B=1;try{var l=String(document.documentElement.lang||'').slice(0,2),",
  "s=l==='ru'?['Страница устарела. Обновите её, чтобы продолжить.','Обновить']:l==='en'?['This page is out of date. Refresh to continue.','Refresh']:['Сторінка застаріла. Оновіть її, щоб продовжити.','Оновити'],",
  "d=document.createElement('div'),b=document.createElement('button');d.setAttribute('role','alert');",
  "d.style.cssText='position:fixed;left:12px;right:12px;top:calc(12px + var(--safe-top,env(safe-area-inset-top,0px)));z-index:2147483647;display:flex;gap:12px;align-items:center;justify-content:space-between;padding:12px 16px;border-radius:12px;background:#1A1A1A;color:#fff;font:14px/1.3 Arial,sans-serif;box-shadow:0 8px 32px rgba(0,0,0,.5)';",
  "d.appendChild(document.createTextNode(s[0]));b.textContent=s[1];",
  "b.style.cssText='flex:none;padding:8px 14px;border:0;border-radius:8px;background:#FF6600;color:#0E0E10;font:700 14px Arial,sans-serif;cursor:pointer';",
  "b.onclick=function(){location.reload();};d.appendChild(b);(document.body||document.documentElement).appendChild(d);}catch(e){}}",
  "function go(m){if(U||!m||!RE.test(String(m)))return;",
  "if(D||(W.__csHold|0)>0){banner();return;}",
  "try{var p=(sessionStorage.getItem(K)||'').split(':'),t=+p[0]||0,n=+p[1]||1,d=Date.now();",
  "if(d-t<30000||(n>=2&&d-t<600000))return;",
  "sessionStorage.setItem(K,d+':'+(d-t<600000?n+1:1));}catch(e){return;}",
  "location.reload();}",
  "W.__csRecover=go;",
  "addEventListener('error',function(e){var t=e&&e.target;if(t&&t.tagName==='SCRIPT'){if(/\\/_next\\/static\\//.test(t.src||'')&&t.hasAttribute&&t.hasAttribute('async'))go('ChunkLoadError');return;}go(e&&(e.message||(e.error&&e.error.message)));},true);",
  "addEventListener('unhandledrejection',function(e){var r=e&&e.reason;go(r&&(r.name==='ChunkLoadError'?'ChunkLoadError':(r.message||r)));});",
  "})();",
].join("");

type Recoverable = { __csRecover?: (message: string) => void; __csHold?: number };

/** Is this error a failed or stale chunk (as opposed to a bug in our code)? */
export function isChunkError(error: unknown): boolean {
  if (!error || typeof error !== "object") return false;
  const e = error as { name?: unknown; message?: unknown };
  return new RegExp(CHUNK_ERROR_PATTERN).test(`${String(e.name ?? "")} ${String(e.message ?? "")}`);
}

/** Error Boundary hook: hands a chunk error to the inline script (reload within its limits, or the banner). */
export function recoverFromChunkError(error: unknown): void {
  if (typeof window === "undefined" || !isChunkError(error)) return;
  (window as unknown as Recoverable).__csRecover?.("ChunkLoadError");
}

/**
 * Forbids the automatic reload while something that must not be interrupted runs (an order being submitted: its data
 * and idempotency key live in memory). Returns the release function; the page shows a "Refresh" banner instead.
 */
export function holdReload(): () => void {
  if (typeof window === "undefined") return () => undefined;
  const w = window as unknown as Recoverable;
  w.__csHold = (w.__csHold ?? 0) + 1;
  let released = false;
  return () => {
    if (released) return;
    released = true;
    w.__csHold = Math.max(0, (w.__csHold ?? 1) - 1);
  };
}

/**
 * What the "Retry" button of an error screen does. After a chunk failure `reset()` would re-render the same
 * rejected lazy import and fail again, so the page is reloaded instead (the visitor pressed it: no limits apply).
 */
export function retryAfterError(error: unknown, reset: () => void): () => void {
  return () => (isChunkError(error) && typeof location !== "undefined" ? location.reload() : reset());
}
