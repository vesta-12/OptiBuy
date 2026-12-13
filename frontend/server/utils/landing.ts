import { SESSION_COOKIE, type AppMode } from './app-mode'

/**
 * D-42: the landing page is the answer of `/` for a visitor without a session (and of `/welcome` always).
 * Only in `public` mode. Pure helpers; server/middleware/landing.ts reads the file through a Nitro server asset.
 */

/** `./assets`, `./media`, `./styles.css`… → `/landing/...`, so hash links keep working without a <base>. */
export const rewriteLandingHtml = (html: string): string =>
  html
    .replace(/(["'(])\.\/(assets|media)\//g, '$1/landing/$2/')
    .replace(/(["'(])\.\/(styles\.css|apply\.css|script\.js|apply\.js)/g, '$1/landing/$2')

export const hasSessionCookie = (cookieHeader: string | undefined): boolean =>
  (cookieHeader ?? '').split(';').some(part => part.trim().startsWith(`${SESSION_COOKIE}=`))

export type LandingRequest = { method: string, path: string, cookie: string | undefined, mode: AppMode }

/** What to do with a request: serve the landing, send to the sign-in page (admin `/welcome`), or let it pass. */
export const landingDecision = (request: LandingRequest): 'landing' | 'to-login' | 'pass' => {
  const path = request.path.split(/[?#]/)[0]!
  const method = request.method.toUpperCase()
  if (path === '/welcome' || path === '/welcome/') {
    return request.mode === 'admin' ? 'to-login' : method === 'GET' || method === 'HEAD' ? 'landing' : 'pass'
  }
  // `all` (local stand, tests) keeps the old behaviour: a guest at / goes to the sign-in page; /welcome still shows the landing.
  if (request.mode !== 'public' || (method !== 'GET' && method !== 'HEAD')) return 'pass'
  return path === '/' && !hasSessionCookie(request.cookie) ? 'landing' : 'pass'
}
