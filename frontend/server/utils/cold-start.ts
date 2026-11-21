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
/** 502/503/504 are Render's gateway while the instance wakes up; 429 is its edge (Cloudflare) answering before the instance is up. */
const STARTING_STATUSES = new Set([429, 502, 503, 504])
/** A Retry-After from such an answer is honoured when longer than the next backoff step, but never beyond this. */
const RETRY_AFTER_CAP_MS = 10_000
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
 * Render's own 429/502/503/504 while the instance wakes up: a gateway/edge page, not the backend's answer. The backend's
 * own errors (including its 429 rate limits on login/register) are application/problem+json and are passed through.
 * Only for requests that are safe to repeat.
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

/** Retry-After of a starting answer: seconds or an HTTP date; null when absent or unreadable. */
export function retryAfterMs(response: Response, nowMs: number = Date.now()): number | null {
  const value = response.headers.get('retry-after')?.trim()
  if (!value) return null
  if (/^\d+$/.test(value)) return Number(value) * 1000
  const date = Date.parse(value)
  return Number.isNaN(date) ? null : Math.max(0, date - nowMs)
}

/** The pause before the next attempt: the backoff step, or a longer Retry-After capped at 10 s. */
const nextPause = (attempt: number, retryAfter: number | null): number => {
  const step = BACKOFF_MS[Math.min(attempt, BACKOFF_MS.length - 1)]!
  return retryAfter === null ? step : Math.max(step, Math.min(retryAfter, RETRY_AFTER_CAP_MS))
}

/**
 * Single-flight gate (Q-05): while a backend is starting, ONE probe per backend origin polls it with backoff; every other
 * request that finds it starting awaits that probe instead of retrying on its own. Module-level in production
 * (`sharedWake`), injectable for tests.
 */
export type WakeGate = { probes: Map<string, Promise<boolean>> }
export const createWakeGate = (): WakeGate => ({ probes: new Map() })
export const sharedWake: WakeGate = createWakeGate()
/** Test helper: forgets any running probe of the shared gate. */
export const resetSharedWake = (): void => sharedWake.probes.clear()

/** Where the probe goes: a cheap, unauthenticated GET of the same backend. */
const PROBE_PATH = '/api/auth/csrf'

const urlOf = (input: Parameters<typeof fetch>[0]): URL =>
  new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url)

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
  /** Defaults to the module-level `sharedWake`. */
  gate?: WakeGate
}

type Attempt = { response: Response } | { starting: true, retryAfter: number | null }

/**
 * Wraps `fetch` so that a backend that is still starting is waited for instead of answered with 502/429.
 * Only requests that cannot do harm twice are repeated: GET/HEAD/OPTIONS, and any request that never reached
 * the backend (connection refused). A POST that got any answer, or may have been processed, is never re-sent.
 *
 * Gate design: the first request that finds the backend starting starts a probe (a promise in `gate`, keyed by the
 * backend origin) that GETs `/api/auth/csrf` on the backoff schedule (1, 2, 3, 5 s; a longer Retry-After is honoured,
 * cap 10 s) and resolves true once the answer is not a "starting" one (any real answer, even 401/404, means up), or
 * false when its own wait ran out. Every request, the first one included, then awaits that same promise and makes
 * exactly one real attempt when it reports up. So the backend sees one probe per backoff step, not one request per
 * waiter. A waiter whose own deadline has passed gives up with `onGiveUp`. With `noWait` (SSR) a running probe or a
 * starting answer gives up at once, never waiting.
 */
export function coldStartFetch(base: typeof fetch, options: ColdStartOptions): typeof fetch {
  const { method, waitMs, onGiveUp } = options
  const sleep = options.sleep ?? (ms => new Promise<void>(resolve => setTimeout(resolve, ms)))
  const now = options.now ?? Date.now
  const gate = options.gate ?? sharedWake

  const attemptOnce = async (input: Parameters<typeof fetch>[0], init: Parameters<typeof fetch>[1]): Promise<Attempt> => {
    try {
      const response = await base(input, init)
      if (!isStartingResponse(method, response)) return { response }
      const retryAfter = retryAfterMs(response)
      await response.body?.cancel().catch(() => undefined)
      return { starting: true, retryAfter }
    }
    catch (error) {
      if (!isRetryableError(method, error)) throw error
      return { starting: true, retryAfter: null }
    }
  }

  const runProbe = async (url: string, budgetMs: number, firstRetryAfter: number | null): Promise<boolean> => {
    const began = now()
    let retryAfter = firstRetryAfter
    for (let attempt = 0; ; attempt++) {
      // the caller's own attempt has just failed: pause first, then ask
      const remaining = budgetMs - (now() - began)
      if (remaining <= 0) return false
      await sleep(Math.min(nextPause(attempt, retryAfter), remaining))
      retryAfter = null
      try {
        const response = await base(url, { method: 'GET', cache: 'no-store', credentials: 'omit' })
        const starting = isStartingResponse('GET', response)
        const next = starting ? retryAfterMs(response) : null
        await response.body?.cancel().catch(() => undefined)
        if (!starting) return true
        retryAfter = next
      }
      catch (error) {
        // not a "starting" failure: the real attempt will meet and report it
        if (!isRetryableError('GET', error)) return true
      }
    }
  }

  return async (input, init) => {
    const origin = urlOf(input).origin
    if (options.noWait) {
      if (gate.probes.has(origin)) return onGiveUp()
      const attempt = await attemptOnce(input, init)
      return 'response' in attempt ? attempt.response : onGiveUp()
    }
    if (!(waitMs > 0)) return base(input, init)
    const started = now()
    for (;;) {
      const running = gate.probes.get(origin)
      if (running && !(await running) && waitMs - (now() - started) <= 0) return onGiveUp()
      const attempt = await attemptOnce(input, init)
      if ('response' in attempt) return attempt.response
      const remaining = waitMs - (now() - started)
      if (remaining <= 0) return onGiveUp()
      if (!gate.probes.has(origin)) {
        const probe: Promise<boolean> = runProbe(new URL(PROBE_PATH, origin).toString(), remaining, attempt.retryAfter)
          .finally(() => {
            if (gate.probes.get(origin) === probe) gate.probes.delete(origin)
          })
        gate.probes.set(origin, probe)
      }
    }
  }
}
