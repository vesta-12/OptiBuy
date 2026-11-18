import { preferredLanguage } from './api-proxy'

/**
 * Q-05: the demo stand's backend sleeps on a free plan and needs minutes to wake up. Helpers of the /api/** proxy,
 * kept free of h3 so they can be tested alone.
 */

/** How long the proxy holds one browser request for a cold backend before it answers 503 SERVICE_STARTING (runtime config apiColdStartWaitMs). */
export const DEFAULT_API_COLD_START_WAIT_MS = 20_000

/**
 * Q-06: SSR sends this header so that its request makes one attempt and gets 503 SERVICE_STARTING at once. The proxy
 * honours it for one thing only: skipping the wait (value exactly "1"); it is not passed on to the backend.
 */
export const NO_WAIT_HEADER = 'x-optibuy-no-wait'

/** True only for the exact value "1"; anything else leaves the wait as configured. */
export const wantsNoWait = (header: string | string[] | undefined): boolean => header === '1'

/** Pauses between attempts: 1 s, 2 s, 3 s, then 5 s until the wait runs out. */
const BACKOFF_MS = [1000, 2000, 3000, 5000]

const IDEMPOTENT_METHODS = new Set(['GET', 'HEAD', 'OPTIONS'])
const STARTING_STATUSES = new Set([502, 503, 504])
/** Errors that prove the request never reached the backend: nothing was connected, so nothing was processed. */
const NEVER_CONNECTED = new Set(['ECONNREFUSED', 'ENOTFOUND', 'EAI_AGAIN', 'UND_ERR_CONNECT_TIMEOUT'])
/** Possible after the request was written, so only a request that is safe to repeat may be retried on them. */
const CONNECTION_LOST = new Set(['ECONNRESET', 'EPIPE', 'UND_ERR_SOCKET'])

function errorCodes(error: unknown): string[] {
  const codes: string[] = []
  let current: unknown = error
  for (let depth = 0; depth < 4 && current && typeof current === 'object'; depth++) {
    const code = (current as { code?: unknown }).code
    if (typeof code === 'string') codes.push(code)
    current = (current as { cause?: unknown }).cause
  }
  return codes
}

/** A failed attempt may be repeated: a safe method on any connection error, any method only if nothing was connected. */
export function isRetryableError(method: string, error: unknown): boolean {
  const codes = errorCodes(error)
  if (codes.some(code => NEVER_CONNECTED.has(code))) return true
  if (!IDEMPOTENT_METHODS.has(method.toUpperCase())) return false
  return codes.some(code => CONNECTION_LOST.has(code)) || (error instanceof TypeError && codes.length === 0)
}

/**
 * Render's own 502/503/504 while the instance wakes up: a gateway page, not the backend's answer. The backend's
 * own errors are application/problem+json and are passed through. Only for requests that are safe to repeat.
 */
export function isStartingResponse(method: string, response: Response): boolean {
  return IDEMPOTENT_METHODS.has(method.toUpperCase())
    && STARTING_STATUSES.has(response.status)
    && !(response.headers.get('content-type') ?? '').toLowerCase().startsWith('application/problem+json')
}

const STARTING_TEXT: Record<'ru' | 'kk', string> = {
  ru: 'Сервис запускается, это займёт до двух минут. Повторите попытку чуть позже',
  kk: 'Сервис іске қосылып жатыр, бұл екі минутқа дейін созылуы мүмкін. Сәл кейінірек қайталап көріңіз',
}

/** The 503 of the API contract (SERVICE_STARTING) the proxy writes itself when the backend does not wake up in time. */
export function serviceStarting(path: string, acceptLanguage: string | undefined, id: string) {
  const language = preferredLanguage(acceptLanguage)
  return {
    language,
    body: {
      type: 'about:blank',
      title: 'Service Unavailable',
      status: 503,
      detail: STARTING_TEXT[language],
      instance: path.split('?')[0],
      code: 'SERVICE_STARTING',
      requestId: id,
    },
  }
}

export type ColdStartOptions = {
  method: string
  /** Total wait; 0 turns the waiting off (the first answer is passed on as it is). */
  waitMs: number
  /** One attempt only: a backend that is starting gives `onGiveUp` at once (Q-06, SSR). Overrides `waitMs`. */
  noWait?: boolean
  /** The answer when the wait ran out. */
  onGiveUp: () => Response
  sleep?: (ms: number) => Promise<void>
  now?: () => number
}

/**
 * Wraps `fetch` so that a backend that is still starting is waited for instead of answered with 502.
 * Only requests that cannot do harm twice are repeated: GET/HEAD/OPTIONS, and any request that never reached
 * the backend (connection refused). A POST that got any answer, or may have been processed, is never re-sent.
 */
export function coldStartFetch(base: typeof fetch, options: ColdStartOptions): typeof fetch {
  const { method, waitMs, onGiveUp } = options
  const sleep = options.sleep ?? (ms => new Promise<void>(resolve => setTimeout(resolve, ms)))
  const now = options.now ?? Date.now
  return async (input, init) => {
    if (options.noWait) {
      try {
        const response = await base(input, init)
        if (!isStartingResponse(method, response)) return response
        await response.body?.cancel().catch(() => undefined)
        return onGiveUp()
      }
      catch (error) {
        if (isRetryableError(method, error)) return onGiveUp()
        throw error
      }
    }
    if (!(waitMs > 0)) return base(input, init)
    const started = now()
    for (let attempt = 0; ; attempt++) {
      try {
        const response = await base(input, init)
        if (!isStartingResponse(method, response)) return response
        await response.body?.cancel().catch(() => undefined)
      }
      catch (error) {
        if (!isRetryableError(method, error)) throw error
      }
      const remaining = waitMs - (now() - started)
      if (remaining <= 0) return onGiveUp()
      await sleep(Math.min(BACKOFF_MS[Math.min(attempt, BACKOFF_MS.length - 1)]!, remaining))
    }
  }
}
