/**
 * Small client-side loader for read-only screens: `pending` / `error` / `data`, a reload when its
 * sources change, and protection against a slow old response overwriting a newer one.
 * D-41: when the browser comes back online, a load that failed only because of the network
 * (`error.status === 0`) runs again by itself; other errors are left for the user to retry.
 * Runs in the browser only (the session cookie is the user's); on the server the screen renders its
 * loading state, so server and client markup agree.
 */
import type { Ref, WatchSource } from 'vue'
import { toApiError, type ApiError } from '~/utils/api-client'

export type RemoteOptions = {
  /** Loading starts when this is true (e.g. the active branch is known). Default: always. */
  enabled?: () => boolean
}

export const useRemote = <T>(
  load: () => Promise<T>,
  sources: WatchSource[],
  options: RemoteOptions = {},
) => {
  const data = shallowRef<T | null>(null) as Ref<T | null>
  const error = shallowRef<ApiError | null>(null)
  const pending = ref(true)
  let ticket = 0

  const run = async (): Promise<void> => {
    if (import.meta.server || (options.enabled && !options.enabled())) {
      return
    }
    ticket += 1
    const mine = ticket
    pending.value = true
    error.value = null
    try {
      const result = await load()
      if (mine === ticket) {
        data.value = result
      }
    }
    catch (raised) {
      if (mine === ticket) {
        error.value = toApiError(raised)
        data.value = null
      }
    }
    finally {
      if (mine === ticket) {
        pending.value = false
      }
    }
  }

  const stop = watch(
    [...sources, () => (options.enabled ? options.enabled() : true)],
    () => { void run() },
    { immediate: !import.meta.server },
  )
  onScopeDispose(stop)

  if (import.meta.client) {
    useEventListener(window, 'online', () => {
      if (error.value?.status === 0) {
        void run()
      }
    })
  }

  return { data, error, pending, refresh: run }
}
