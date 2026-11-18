/**
 * Q-05: shared "the service is starting" state. `run` repeats a request every few seconds while the backend wakes up
 * (browser); on the server it makes one attempt and only flags the state, so SSR never hangs for minutes.
 */
import { isServiceStarting, retryWhileStarting } from '~/utils/service-starting'

export const useServiceStarting = () => {
  const starting = useState<boolean>('optibuy:service-starting', () => false)

  const setStarting = (value: boolean): void => {
    starting.value = value
  }

  /** Resolves with the result, or with `undefined` on the server when the service is not up yet. */
  const run = async <T>(attempt: () => Promise<T>): Promise<T | undefined> => {
    if (import.meta.server) {
      try {
        return await attempt()
      }
      catch (error) {
        if (isServiceStarting(error)) {
          starting.value = true
          return undefined
        }
        throw error
      }
    }
    const result = await retryWhileStarting(attempt, { onChange: setStarting })
    // the server may have flagged "starting" in the payload even though this first attempt succeeds
    starting.value = false
    return result
  }

  return { starting, run }
}
