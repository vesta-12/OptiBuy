/**
 * D-41: the one place that decides what the service worker may touch.
 * `server/routes/sw.js.ts` embeds `swStrategy.toString()` into the worker, so this function must stay
 * self-contained: no imports, no outer variables, no type syntax inside the body (signature annotations are stripped by the build).
 *
 * Privacy rule: `/api/**` and HTML pages are never cached (personal prices and terms live there).
 * - network: the worker does not intercept the request
 * - navigate: network, and the offline page when the network is down; the response is never stored
 * - cache-first: hashed immutable build files
 * - stale-while-revalidate: static assets that may change under a stable URL
 */
export type SwStrategy = 'network' | 'navigate' | 'cache-first' | 'stale-while-revalidate'

export function swStrategy(pathname: string, method: string, mode: string, sameOrigin: boolean): SwStrategy {
  if (method !== 'GET' || !sameOrigin) {
    return 'network'
  }
  if (pathname === '/api' || pathname.indexOf('/api/') === 0) {
    return 'network'
  }
  if (mode === 'navigate') {
    return 'navigate'
  }
  if (pathname.indexOf('/_nuxt/') === 0 || pathname.indexOf('/_fonts/') === 0) {
    return 'cache-first'
  }
  if (
    pathname.indexOf('/icons/') === 0
    || pathname.indexOf('/brand/') === 0
    || pathname.indexOf('/banners/') === 0
    || pathname.indexOf('/product-images/') === 0
    || pathname === '/manifest.webmanifest'
  ) {
    return 'stale-while-revalidate'
  }
  return 'network'
}
