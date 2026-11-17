/**
 * Transport of the backend API: CSRF (double submit cookie), `Idempotency-Key`, `X-Request-Id`
 * and the unified `Problem` error. Framework-free so it is unit-tested without Nuxt:
 * `createApiClient` takes the low-level `fetcher`, the cookie reader and the CSRF refresher.
 */
import { isProblem, type Problem } from './problem'

export const CSRF_HEADER = 'X-XSRF-TOKEN'
export const IDEMPOTENCY_HEADER = 'Idempotency-Key'
const SAFE_METHODS = new Set(['GET', 'HEAD', 'OPTIONS'])

export type FetchOptions = {
  method?: string
  body?: unknown
  query?: Record<string, string | number | boolean | undefined>
  headers?: Record<string, string>
}

/** Shape of an `ofetch` error the client reads; anything else is a network failure. */
type RawFetchError = {
  status?: number
  statusCode?: number
  data?: unknown
  response?: { headers?: { get?: (name: string) => string | null } }
}

export type Fetcher = (url: string, options: FetchOptions) => Promise<unknown>

export class ApiError extends Error {
  readonly status: number
  readonly code: string
  readonly problem: Problem | null
  readonly requestId: string | null

  constructor(init: { status: number, code: string, message: string, problem: Problem | null, requestId: string | null }) {
    super(init.message)
    this.name = 'ApiError'
    this.status = init.status
    this.code = init.code
    this.problem = init.problem
    this.requestId = init.requestId
  }
}

export const isApiError = (value: unknown): value is ApiError => value instanceof ApiError

/** `crypto.randomUUID` with a fallback for non-secure contexts (plain http on the test stand). */
export const newIdempotencyKey = (): string => {
  const cryptoRef = globalThis.crypto
  if (cryptoRef && typeof cryptoRef.randomUUID === 'function') {
    return cryptoRef.randomUUID()
  }
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (char) => {
    const random = Math.floor(Math.random() * 16)
    return (char === 'x' ? random : (random & 0x3) | 0x8).toString(16)
  })
}

export const toApiError = (error: unknown): ApiError => {
  if (isApiError(error)) {
    return error
  }
  const raw = (error ?? {}) as RawFetchError
  const status = raw.status ?? raw.statusCode ?? 0
  const problem = isProblem(raw.data) ? raw.data : null
  const headerId = raw.response?.headers?.get?.('x-request-id') ?? null
  const requestId = problem?.requestId ?? headerId
  const code = problem?.code ?? (status === 0 ? 'NETWORK_ERROR' : status >= 500 ? 'INTERNAL_ERROR' : 'UNKNOWN')
  return new ApiError({
    status,
    code,
    message: problem?.detail ?? problem?.title ?? (error instanceof Error ? error.message : code),
    problem,
    requestId,
  })
}

export type ApiClientDeps = {
  fetcher: Fetcher
  /** Current value of the `XSRF-TOKEN` cookie (null on the server or before the first GET). */
  readCsrf: () => string | null
  /** Asks the backend for a fresh token (`GET /api/auth/csrf`) and returns it. */
  refreshCsrf: () => Promise<string | null>
}

export type RequestOptions = FetchOptions & {
  /** Sent as `Idempotency-Key`; the SAME value is reused by the automatic CSRF retry. */
  idempotencyKey?: string
}

export const createApiClient = ({ fetcher, readCsrf, refreshCsrf }: ApiClientDeps) => {
  const request = async <T>(url: string, options: RequestOptions = {}): Promise<T> => {
    const method = (options.method ?? 'GET').toUpperCase()
    const unsafe = !SAFE_METHODS.has(method)
    const send = async (token: string | null): Promise<unknown> => {
      const headers: Record<string, string> = { ...options.headers }
      if (unsafe && token) {
        headers[CSRF_HEADER] = token
      }
      if (options.idempotencyKey) {
        headers[IDEMPOTENCY_HEADER] = options.idempotencyKey
      }
      return fetcher(url, { method, body: options.body, query: options.query, headers })
    }

    try {
      const token = unsafe ? (readCsrf() ?? await refreshCsrf()) : null
      return await send(token) as T
    }
    catch (first) {
      const error = toApiError(first)
      // A stale token (session was re-issued, cookie expired): get a new one and repeat once.
      if (unsafe && error.status === 403 && error.code === 'CSRF_INVALID') {
        try {
          return await send(await refreshCsrf()) as T
        }
        catch (second) {
          throw toApiError(second)
        }
      }
      throw error
    }
  }

  return { request }
}

export type ApiClient = ReturnType<typeof createApiClient>
