/**
 * Typed client for the OptiBuy backend.
 *
 * The browser talks to the same origin (`/api/**`), which Nitro proxies to the backend
 * (server/routes/api/[...path].ts), so session and CSRF cookies stay first-party.
 * CSRF: the backend issues the `XSRF-TOKEN` cookie; every unsafe request echoes it
 * in the `X-XSRF-TOKEN` header (cookie-based double submit).
 */
const CSRF_COOKIE = 'XSRF-TOKEN'
const CSRF_HEADER = 'X-XSRF-TOKEN'
const SAFE_METHODS = new Set(['GET', 'HEAD', 'OPTIONS'])

const readCookie = (name: string): string | null => {
  if (import.meta.server) {
    return null
  }
  const match = document.cookie.split('; ').find(row => row.startsWith(`${name}=`))
  return match ? decodeURIComponent(match.slice(name.length + 1)) : null
}

export const useApi = () => {
  // On the server, forward the incoming cookies so SSR requests act as the same user.
  const requestHeaders = import.meta.server ? useRequestHeaders(['cookie']) : {}

  const ensureCsrfToken = async (): Promise<string | null> => {
    const existing = readCookie(CSRF_COOKIE)
    if (existing) {
      return existing
    }
    await $fetch('/api/auth/csrf', { credentials: 'include' })
    return readCookie(CSRF_COOKIE)
  }

  return $fetch.create({
    credentials: 'include',
    headers: requestHeaders,
    async onRequest({ options }) {
      const method = (options.method ?? 'GET').toUpperCase()
      if (SAFE_METHODS.has(method)) {
        return
      }
      const token = await ensureCsrfToken()
      if (token) {
        options.headers.set(CSRF_HEADER, token)
      }
    },
  })
}
