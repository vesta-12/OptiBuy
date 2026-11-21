/**
 * Q-05: the demo backend sleeps on a free plan and takes up to ~2.5 minutes to wake up. While it does, the API answers
 * 503 SERVICE_STARTING (the proxy's own problem) or the connection fails; the app shows a calm waiting page and asks again.
 */
import { isApiError } from './api-client'

export const SERVICE_STARTING_CODE = 'SERVICE_STARTING'
export const SERVICE_RETRY_MS = 5000
/** Q-06: how long the browser keeps asking before it shows "could not start" with a manual retry. */
export const SERVICE_GIVE_UP_MS = 6 * 60 * 1000
/** Q-06: how often the browser pings the backend's public URL to wake it while the starting page is shown. */
export const WAKE_INTERVAL_MS = 20_000

/** Thrown by `retryWhileStarting` when the service did not come up within `giveUpAfterMs`. */
export class ServiceStartTimeout extends Error {
  constructor() {
    super('The service did not start in time')
    this.name = 'ServiceStartTimeout'
  }
}

/** m:ss, e.g. 80 s gives "1:20". */
export const formatElapsed = (ms: number): string => {
  const total = Math.max(0, Math.floor(ms / 1000))
  return `${Math.floor(total / 60)}:${String(total % 60).padStart(2, '0')}`
}

export type Waker = { start: () => void, stop: () => void }

/**
 * Q-06: wakes a sleeping backend from the browser (the proxy's requests do not wake it on Render): one opaque
 * no-cors request at once and then every `intervalMs` until stopped. Results and errors are ignored. Off without a URL.
 */
export const createWaker = (
  url: string,
  options: { intervalMs?: number, fetcher?: typeof fetch, setTimer?: typeof setInterval, clearTimer?: typeof clearInterval } = {},
): Waker => {
  const { intervalMs = WAKE_INTERVAL_MS } = options
  const fetcher = options.fetcher ?? ((...args: Parameters<typeof fetch>) => fetch(...args))
  const setTimer = options.setTimer ?? setInterval
  const clearTimer = options.clearTimer ?? clearInterval
  let timer: ReturnType<typeof setInterval> | null = null
  const ping = (): void => {
    Promise.resolve(fetcher(url, { mode: 'no-cors', cache: 'no-store', credentials: 'omit' })).catch(() => undefined)
  }
  return {
    start: () => {
      if (!url || timer !== null) {
        return
      }
      ping()
      timer = setTimer(ping, intervalMs)
    },
    stop: () => {
      if (timer !== null) {
        clearTimer(timer)
        timer = null
      }
    },
  }
}

/** SERVICE_STARTING, a network failure, or a bare gateway answer (502/503/504 without a Problem): the backend is not up yet. */
export const isServiceStarting = (error: unknown): boolean => {
  if (!isApiError(error)) {
    return false
  }
  if (error.code === SERVICE_STARTING_CODE || error.code === 'NETWORK_ERROR') {
    return true
  }
  // a bare 429 is Render's edge; the backend's own 429 (login/register limits) carries a Problem
  return error.problem === null && [429, 502, 503, 504].includes(error.status)
}

export type RetryOptions = {
  intervalMs?: number
  /** After this long without success `ServiceStartTimeout` is thrown. */
  giveUpAfterMs?: number
  now?: () => number
  sleep?: (ms: number) => Promise<void>
  /** Called with true when the first attempt finds the service starting, and with false once an attempt succeeds. */
  onChange?: (starting: boolean) => void
}

/**
 * Runs `attempt` until it stops failing with a "service is starting" error, pausing between tries.
 * Any other error is thrown at once. Attempts are repeated every `intervalMs` until `giveUpAfterMs` (6 minutes) have passed, then `ServiceStartTimeout` is thrown.
 */
export const retryWhileStarting = async <T>(attempt: () => Promise<T>, options: RetryOptions = {}): Promise<T> => {
  const { intervalMs = SERVICE_RETRY_MS, giveUpAfterMs = SERVICE_GIVE_UP_MS, onChange } = options
  const now = options.now ?? Date.now
  const began = now()
  const sleep = options.sleep ?? (ms => new Promise<void>(resolve => setTimeout(resolve, ms)))
  let starting = false
  for (;;) {
    try {
      const result = await attempt()
      if (starting) {
        onChange?.(false)
      }
      return result
    }
    catch (error) {
      if (!isServiceStarting(error)) {
        if (starting) {
          onChange?.(false)
        }
        throw error
      }
      if (!starting) {
        starting = true
        onChange?.(true)
      }
      if (now() - began >= giveUpAfterMs) {
        throw new ServiceStartTimeout()
      }
      await sleep(intervalMs)
    }
  }
}

export type BackgroundOutcome<T>
  = | { status: 'done', value: T }
    | { status: 'timeout' }
    | { status: 'failed', error: unknown }

export type StartingAwareOptions<T> = RetryOptions & {
  /** Called with true when the first attempt finds the service starting, and with false when the background wait ends. */
  onChange: (starting: boolean) => void
  /** Called once when the background wait ends, however it ends. */
  onSettled: (outcome: BackgroundOutcome<T>) => void
  /**
   * The server render already found the service starting: skip the first try here (through the proxy it can take ~20 s,
   * and hydration would wait for it) and go straight to the background loop.
   */
  assumeStarting?: boolean
}

/**
 * Q-07: one attempt that NEVER waits for the service to come up. Resolves with the result when the first attempt works
 * (`{ ready: true }`), throws any error that is not "starting", and when the service is starting resolves at once with
 * `{ ready: false }` after flagging `onChange(true)` and continuing the retries in the background; `onSettled` reports the end.
 * Callers that run during app initialisation (plugins, route middleware) must use this, or hydration waits for minutes.
 */
export const attemptThenWaitInBackground = async <T>(
  attempt: () => Promise<T>,
  options: StartingAwareOptions<T>,
): Promise<{ ready: true, value: T } | { ready: false }> => {
  if (!options.assumeStarting) {
    try {
      return { ready: true, value: await attempt() }
    }
    catch (error) {
      if (!isServiceStarting(error)) {
        throw error
      }
    }
  }
  const { onChange, onSettled, assumeStarting: _assumed, ...retry } = options
  onChange(true)
  void retryWhileStarting(attempt, retry).then(
    (value) => {
      onChange(false)
      onSettled({ status: 'done', value })
    },
    (error: unknown) => {
      if (error instanceof ServiceStartTimeout) {
        onSettled({ status: 'timeout' })
        return
      }
      onChange(false)
      onSettled({ status: 'failed', error })
    },
  )
  return { ready: false }
}
