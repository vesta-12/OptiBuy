/**
 * Q-05: shared "the service is starting" state. `run` repeats a request every few seconds while the backend wakes up
 * (browser); on the server it makes one attempt and only flags the state, so SSR never hangs for minutes.
 */
import { isServiceStarting, retryWhileStarting, ServiceStartTimeout } from '~/utils/service-starting'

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

  /** Resolves with the result, or with `undefined` on the server when the service is not up yet. */
  const run = async <T>(attempt: () => Promise<T>): Promise<T | undefined> => {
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
    try {
      const result = await retryWhileStarting(attempt, { onChange: setStarting })
      // the server may have flagged "starting" in the payload even though this first attempt succeeds
      setStarting(false)
      return result
    }
    catch (error) {
      if (error instanceof ServiceStartTimeout) {
        gaveUp.value = true
        return undefined
      }
      throw error
    }
  }

  return { starting, gaveUp, startedAt, run }
}
