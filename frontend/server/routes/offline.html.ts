/**
 * D-41: GET /offline.html — the page the service worker shows when a navigation fails.
 * Self-contained (inline CSS/JS/logo, no requests). Tokens, texts and logo are read from their single
 * sources through Nitro server assets (see nitro.serverAssets in nuxt.config.ts).
 */
type Strings = { title: string, text: string, retry: string }

const escapeHtml = (value: string): string =>
  value.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;')

// Server assets come back as a string, a Buffer-like (non-text types such as .svg) or already-parsed JSON.
const toText = (raw: unknown): string => {
  if (typeof raw === 'string') {
    return raw
  }
  if (raw instanceof Uint8Array) {
    return new TextDecoder().decode(raw)
  }
  if (raw && typeof raw === 'object' && 'type' in raw && raw.type === 'Buffer' && 'data' in raw && Array.isArray(raw.data)) {
    return new TextDecoder().decode(Uint8Array.from(raw.data as number[]))
  }
  return JSON.stringify(raw)
}

const readStrings = async (locale: 'ru' | 'kk'): Promise<Strings> => {
  const raw = await useStorage('assets:pwa-locales').getItem(`${locale}:pwa.json`)
  const parsed = JSON.parse(toText(raw)) as { pwa: { offlinePage: Strings } }
  return parsed.pwa.offlinePage
}

const LAYOUT_CSS = `
*,*::before,*::after{box-sizing:border-box}
body{margin:0;min-height:100vh;min-height:100dvh;display:grid;place-items:center;padding:24px;background:var(--bg);color:var(--ink);font-family:Onest,system-ui,sans-serif;line-height:1.5}
main{width:100%;max-width:440px;background:var(--surface);border:1px solid var(--line);border-radius:28px 28px 28px 8px;box-shadow:var(--shadow);padding:32px 28px;display:grid;gap:16px;justify-items:start}
svg{width:56px;height:56px;border-radius:16px}
h1{margin:0;font-size:1.5rem;line-height:1.25}
p{margin:0;color:var(--muted)}
button{font:inherit;font-weight:600;cursor:pointer;border:0;border-radius:999px;padding:12px 28px;background:var(--action);color:var(--on-action)}
button:hover{background:var(--hover)}
button:focus-visible{outline:3px solid var(--focus);outline-offset:3px}
`

const CLIENT_JS = `
(function(){
  var T = __STRINGS__;
  var m = document.cookie.match(/(?:^|; )optibuy-locale=([^;]*)/);
  var lang = m && decodeURIComponent(m[1]) === 'kk' ? 'kk' : 'ru';
  var theme = null;
  try { theme = localStorage.getItem('optibuy-color-mode'); } catch (e) {}
  if (theme !== 'light' && theme !== 'dark') {
    theme = window.matchMedia && matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
  }
  var root = document.documentElement;
  root.dataset.theme = theme;
  root.lang = lang;
  var s = T[lang];
  document.title = s.title;
  document.getElementById('t').textContent = s.title;
  document.getElementById('x').textContent = s.text;
  document.getElementById('r').textContent = s.retry;
  document.getElementById('r').addEventListener('click', function(){ location.reload(); });
  window.addEventListener('online', function(){ location.reload(); });
})();
`

export default defineEventHandler(async (event) => {
  const assets = useStorage('assets:pwa-css')
  const [tokens, ru, kk, brand] = await Promise.all([
    assets.getItem('tokens.css'),
    readStrings('ru'),
    readStrings('kk'),
    useStorage('assets:pwa-brand').getItem('OptiBuy_App_Icon.svg'),
  ])
  // "<" is escaped so a text can never close the script element.
  const strings = JSON.stringify({ ru, kk }).replace(/</g, '\u003c')
  const logo = toText(brand).replace(/<\?xml[^>]*\?>/, '').replace(/ xmlns="[^"]*"/, '').replace(/<svg\b/, '<svg aria-hidden="true" focusable="false"')
  const html = `<!doctype html>
<html lang="ru" data-theme="light">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="color-scheme" content="light dark">
<meta name="robots" content="noindex">
<title>${escapeHtml(ru.title)}</title>
<style>${toText(tokens)}${LAYOUT_CSS}</style>
</head>
<body>
<main>
${logo}
<h1 id="t">${escapeHtml(ru.title)}</h1>
<p id="x">${escapeHtml(ru.text)}</p>
<button type="button" id="r">${escapeHtml(ru.retry)}</button>
</main>
<script>${CLIENT_JS.replace('__STRINGS__', () => strings)}</script>
</body>
</html>
`
  setResponseHeader(event, 'Content-Type', 'text/html; charset=utf-8')
  setResponseHeader(event, 'Cache-Control', 'no-cache')
  return html
})
