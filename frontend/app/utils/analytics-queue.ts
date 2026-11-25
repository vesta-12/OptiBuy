/**
 * Client queue of product analytics events (D-40, docs/api/11-analytics.md «Сбор на клиенте»). Framework-free:
 * storage, clock and the sender are injected, so the rules are unit-tested.
 *
 * - events wait in `localStorage` (not in a cookie: cookies travel with every request) — at most 1000, the oldest go first;
 * - the queue is sent in batches at 100 events, every 10 minutes and when the page is hidden (keepalive);
 * - a network error or 5xx keeps the events, `400` drops the batch, `503 ANALYTICS_UNAVAILABLE` stops sending until reload;
 * - nothing is collected when the user opted out; every storage access is guarded (private mode, blocked data).
 */
import type { AnalyticsEvent, AnalyticsRole, FunnelStep } from './api-types-analytics'

export const QUEUE_KEY = 'optibuy-analytics-queue'
export const OPTOUT_KEY = 'optibuy-analytics-optout'
export const MAX_QUEUE = 1000
export const FLUSH_THRESHOLD = 100
export const FLUSH_INTERVAL_MS = 10 * 60 * 1000
/** The server takes 1…500 events per batch. */
export const MAX_BATCH = 500
/** `fetch` with `keepalive` may carry only ~64 KB in total: a hidden-page flush sends one smaller batch. */
export const KEEPALIVE_BATCH = 200

export type KeyValueStorage = Pick<Storage, 'getItem' | 'setItem' | 'removeItem'>

export type SendResult = 'ok' | 'retry' | 'drop' | 'unavailable'
export type BatchSender = (events: AnalyticsEvent[], options: { keepalive: boolean }) => Promise<SendResult>

/** Outcome of one batch request by its HTTP answer (`status` 0 = the network failed). */
export const classifyResponse = (status: number, code?: string | null): SendResult => {
  if (status >= 200 && status < 300) {
    return 'ok'
  }
  if (status === 400) {
    return 'drop'
  }
  if (status === 503 && code === 'ANALYTICS_UNAVAILABLE') {
    return 'unavailable'
  }
  return 'retry'
}

/* ---------------------------------------------------------------- events */

const PAGE_PATTERN = /^[a-z0-9/_[\]-]{1,100}$/
const KEY_PATTERN = /^[A-Z0-9_]{1,40}$/
const MAX_DURATION_MS = 3_600_000
const MAX_VALUE = 1_000_000

const clampInt = (value: number, max: number): number => Math.min(max, Math.max(0, Math.round(Number.isFinite(value) ? value : 0)))

const kebab = (name: string): string => name.replace(/([a-z0-9])([A-Z])/g, '$1-$2').toLowerCase()

/**
 * Template of a route record (`/catalog/:productId()`) → `/catalog/[product-id]`: no real ids, no query.
 * Parameter names are written in kebab-case because the server accepts only `[a-z0-9/_\[\]-]`.
 */
export const routeTemplate = (matchedPath: string | null | undefined): string => {
  if (!matchedPath) {
    return '/other'
  }
  const template = (matchedPath.split(/[?#]/)[0] ?? '')
    .replace(/\/:([A-Za-z0-9_]+)(\([^)]*\))?[*+?]*/g, (_all, name: string) => `/[${kebab(name)}]`)
    .replace(/\/:[^/]*/g, '/[param]')
    .replace(/\/+$/, '')
  const result = template === '' ? '/' : template
  return PAGE_PATTERN.test(result) ? result : '/other'
}

/** `API_409`-style key of a failed request: the status only, never a message or an id. */
export const apiErrorKey = (status: number): string => (status > 0 ? `API_${clampInt(status, 999)}` : 'API_NETWORK')

export type EventInput = {
  name: AnalyticsEvent['name']
  page: string
  role: AnalyticsRole
  at?: Date
  step?: FunnelStep
  key?: string
  durationMs?: number
  value?: number
}

/** Builds an event the server will accept: key, duration and value are normalised, an empty field is left out. */
export const buildEvent = (input: EventInput): AnalyticsEvent => {
  const event: AnalyticsEvent = {
    name: input.name,
    at: (input.at ?? new Date()).toISOString(),
    page: PAGE_PATTERN.test(input.page) ? input.page : '/other',
    role: input.role,
  }
  if (input.step) {
    event.step = input.step
  }
  if (input.key !== undefined) {
    const key = input.key.toUpperCase().replace(/[^A-Z0-9_]/g, '_').slice(0, 40)
    event.key = KEY_PATTERN.test(key) ? key : 'UNKNOWN'
  }
  if (input.durationMs !== undefined) {
    event.durationMs = clampInt(input.durationMs, MAX_DURATION_MS)
  }
  if (input.value !== undefined) {
    event.value = clampInt(input.value, MAX_VALUE)
  }
  return event
}

/* ---------------------------------------------------------------- queue */

type QueueDeps = {
  storage: () => KeyValueStorage | null
  send: BatchSender
}

const readEvents = (storage: KeyValueStorage | null): AnalyticsEvent[] => {
  try {
    const raw = storage?.getItem(QUEUE_KEY)
    if (!raw) {
      return []
    }
    const parsed: unknown = JSON.parse(raw)
    return Array.isArray(parsed) ? parsed as AnalyticsEvent[] : []
  }
  catch {
    return []
  }
}

const writeEvents = (storage: KeyValueStorage | null, events: AnalyticsEvent[]): void => {
  try {
    if (events.length === 0) {
      storage?.removeItem(QUEUE_KEY)
    }
    else {
      storage?.setItem(QUEUE_KEY, JSON.stringify(events))
    }
  }
  catch {
    // Storage is full or blocked: analytics must never break the screen.
  }
}

export const isOptedOut = (storage: KeyValueStorage | null): boolean => {
  try {
    return storage?.getItem(OPTOUT_KEY) === '1'
  }
  catch {
    return false
  }
}

/** Stores the user's choice (account switch). Opting out also forgets the events that were waiting. */
export const setOptOut = (storage: KeyValueStorage | null, optedOut: boolean): void => {
  try {
    if (optedOut) {
      storage?.setItem(OPTOUT_KEY, '1')
    }
    else {
      storage?.removeItem(OPTOUT_KEY)
    }
  }
  catch {
    // The choice cannot be persisted; the queue is still emptied below.
  }
  if (optedOut) {
    writeEvents(storage, [])
  }
}

export const createAnalyticsQueue = ({ storage, send }: QueueDeps) => {
  let stopped = false
  let flushing: Promise<void> | null = null

  const size = (): number => readEvents(storage()).length

  /** Removes the first `count` events (the sent ones); events added meanwhile stay. */
  const removeSent = (count: number): void => {
    const store = storage()
    writeEvents(store, readEvents(store).slice(count))
  }

  const drain = async (keepalive: boolean): Promise<void> => {
    while (!stopped) {
      const events = readEvents(storage()).slice(0, keepalive ? KEEPALIVE_BATCH : MAX_BATCH)
      if (events.length === 0 || isOptedOut(storage())) {
        return
      }
      let result: SendResult
      try {
        result = await send(events, { keepalive })
      }
      catch {
        result = 'retry'
      }
      if (result === 'unavailable') {
        stopped = true
        return
      }
      if (result === 'retry') {
        return
      }
      removeSent(events.length)
      // A hidden page has time for one request only.
      if (keepalive) {
        return
      }
    }
  }

  /** Sends what is queued. Concurrent calls share one run; a failed batch stays in the queue. */
  const flush = (options: { keepalive?: boolean } = {}): Promise<void> => {
    if (flushing) {
      return flushing
    }
    flushing = drain(options.keepalive ?? false).finally(() => {
      flushing = null
    })
    return flushing
  }

  const enqueue = (event: AnalyticsEvent): void => {
    if (stopped || isOptedOut(storage())) {
      return
    }
    const store = storage()
    const events = readEvents(store)
    events.push(event)
    // The newest events are the most useful ones: the oldest are evicted first.
    writeEvents(store, events.length > MAX_QUEUE ? events.slice(events.length - MAX_QUEUE) : events)
    if (events.length >= FLUSH_THRESHOLD) {
      void flush()
    }
  }

  const clear = (): void => writeEvents(storage(), [])

  /** Sign-out: the queue is sent (while the session still lives) and emptied whatever the answer. */
  const flushAndClear = async (): Promise<void> => {
    await flush()
    clear()
  }

  /** Opting out stops collecting at once and forgets what was waiting to be sent. */
  const setOptOutFlag = (optedOut: boolean): void => setOptOut(storage(), optedOut)

  return { enqueue, flush, flushAndClear, clear, size, setOptOut: setOptOutFlag, isOptedOut: () => isOptedOut(storage()), isStopped: () => stopped }
}

export type AnalyticsQueue = ReturnType<typeof createAnalyticsQueue>
