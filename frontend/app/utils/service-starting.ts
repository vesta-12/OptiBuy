/**
 * Q-05: the demo backend sleeps on a free plan and takes up to ~2.5 minutes to wake up. While it does, the API answers
 * 503 SERVICE_STARTING (the proxy's own problem) or the connection fails; the app shows a calm waiting page and asks again.
 */
import { isApiError } from './api-client'

export const SERVICE_STARTING_CODE = 'SERVICE_STARTING'
export const SERVICE_RETRY_MS = 5000

/** SERVICE_STARTING, a network failure, or a bare gateway answer (502/503/504 without a Problem): the backend is not up yet. */
export const isServiceStarting = (error: unknown): boolean => {
  if (!isApiError(error)) {
    return false
  }
  if (error.code === SERVICE_STARTING_CODE || error.code === 'NETWORK_ERROR') {
    return true
  }
  return error.problem === null && [502, 503, 504].includes(error.status)
}

export type RetryOptions = {
  intervalMs?: number
  sleep?: (ms: number) => Promise<void>
  /** Called with true when the first attempt finds the service starting, and with false once an attempt succeeds. */
  onChange?: (starting: boolean) => void
}

/**
 * Runs `attempt` until it stops failing with a "service is starting" error, pausing between tries.
 * Any other error is thrown at once. Attempts are repeated without limit: the page stays until the service is up.
 */
export const retryWhileStarting = async <T>(attempt: () => Promise<T>, options: RetryOptions = {}): Promise<T> => {
  const { intervalMs = SERVICE_RETRY_MS, onChange } = options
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
      await sleep(intervalMs)
    }
  }
}
