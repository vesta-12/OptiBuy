/**
 * Q-05: shared "the service is starting" state. `run` repeats a request every few seconds while the backend wakes up
 * (browser); on the server it makes one attempt and only flags the state, so SSR never hangs for minutes.
 */
import { attemptThenWaitInBackground, isServiceStarting, type BackgroundOutcome } from '~/utils/service-starting'

/** Q-07: one background wait per page load, however many callers ask while the service is starting. */
let waiting = false

export const useServiceStarting = () => {
  const starting = useState<boolean>('optibuy:service-starting', () => false)

  /** Q-06: the browser stopped asking after 6 minutes; the page offers a manual retry. */
  const gaveUp = useState<boolean>('optibuy:service-gave-up', () => false)
  /** When the starting state began (ms), for the elapsed time on the page. */
  const startedAt = useState<number | null>('optibuy:service-started-at', () => null)

  const setStarting = (value: boolean): void => {
    starting.value = value
    startedAt.value = value ? (startedAt.value ?? Date.now()) : null
    if (!value) {
      gaveUp.value = false
    }
  }

  /**
   * Resolves with the result, or with `undefined` when the service is not up yet. It never waits for the service (Q-07):
   * the browser flags "starting", keeps asking in the background and calls `onSettled` when the wait ends, so app
   * initialisation (route middleware) is not blocked and the starting page can mount. The server makes one attempt.
   */
  const run = async <T>(attempt: () => Promise<T>, onSettled?: (outcome: BackgroundOutcome<T>) => void): Promise<T | undefined> => {
    if (import.meta.server) {
      try {
        return await attempt()
      }
      catch (error) {
        if (isServiceStarting(error)) {
          setStarting(true)
          return undefined
        }
        throw error
      }
    }
    if (waiting) {
      return undefined
    }
    const first = await attemptThenWaitInBackground(attempt, {
      assumeStarting: starting.value,
      onChange: (value) => {
        if (value) {
          waiting = true
        }
        setStarting(value)
      },
      onSettled: (outcome) => {
        waiting = false
        if (outcome.status === 'timeout') {
          gaveUp.value = true
        }
        onSettled?.(outcome)
      },
    })
    if (!first.ready) {
      return undefined
    }
    // the server may have flagged "starting" in the payload even though this first attempt succeeds
    setStarting(false)
    return first.value
  }

  return { starting, gaveUp, startedAt, run }
}
