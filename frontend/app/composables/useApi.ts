/**
 * Typed client for the OptiBuy backend (the transport lives in `~/utils/api-client`).
 *
 * The browser talks to the same origin (`/api/**`), which Nitro proxies to the backend
 * (server/routes/api/[...path].ts), so session and CSRF cookies stay first-party.
 * CSRF: the backend issues the `XSRF-TOKEN` cookie; every unsafe request echoes it
 * in the `X-XSRF-TOKEN` header (cookie-based double submit). On `403 CSRF_INVALID` the client
 * fetches a fresh token and repeats the request once.
 */
import { createApiClient, toApiError, type RequestOptions } from '~/utils/api-client'

const CSRF_COOKIE = 'XSRF-TOKEN'

/** Nuxt's typed `$fetch` enumerates every route (a very deep type); the client types its own calls. */
type RawFetch = (url: string, options?: Record<string, unknown>) => Promise<unknown>
const rawFetch: unknown = $fetch

const readCookie = (name: string): string | null => {
  if (import.meta.server) {
    return null
  }
  const match = document.cookie.split('; ').find(row => row.startsWith(`${name}=`))
  return match ? decodeURIComponent(match.slice(name.length + 1)) : null
}

export const useApi = () => {
  // On the server, forward the incoming cookies and the language so SSR requests act as the same user;
  // x-optibuy-no-wait: the proxy answers at once when the backend is starting (Q-06: SSR never waits).
  const requestHeaders = import.meta.server ? { ...useRequestHeaders(['cookie']), 'x-optibuy-no-wait': '1' } : {}
  const { $i18n } = useNuxtApp()

  const refreshCsrf = async (): Promise<string | null> => {
    const body = await (rawFetch as RawFetch)('/api/auth/csrf', { credentials: 'include' }) as { token?: string } | null
    return readCookie(CSRF_COOKIE) ?? body?.token ?? null
  }

  const client = createApiClient({
    fetcher: (url, options) => (rawFetch as RawFetch)(url, {
      credentials: 'include',
      method: options.method,
      body: options.body,
      query: options.query,
      headers: { ...requestHeaders, 'Accept-Language': $i18n.locale.value, ...options.headers },
    }),
    readCsrf: () => readCookie(CSRF_COOKIE),
    refreshCsrf,
  })

  /**
   * Throws `ApiError` (with the `Problem` and `requestId`) on any failure. A failure is also counted for the product
   * analytics (D-40) as a bare status key — never a message, an id or a URL; 401 is the normal answer for a visitor.
   */
  return async <T>(url: string, options?: RequestOptions): Promise<T> => {
    try {
      return await client.request<T>(url, options)
    }
    catch (raised) {
      const error = toApiError(raised)
      if (error.status !== 401) {
        trackClientError(error.status)
      }
      throw error
    }
  }
}
