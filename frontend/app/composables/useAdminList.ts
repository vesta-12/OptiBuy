/**
 * Paged, filtered list of an admin screen: the filters live in a reactive object, the search text is debounced,
 * any filter change goes back to the first page, a slow old answer never overwrites a newer one (`useRemote`).
 */
import { refDebounced } from '@vueuse/core'
import type { Page } from '~/utils/api-types-supplier'

export const ADMIN_PAGE_SIZE = 20

/** A string query parameter of the current route (`?status=NEW`), `undefined` when absent. */
export const routeParam = (value: unknown): string | undefined => (typeof value === 'string' && value !== '' ? value : undefined)

export const useAdminList = <F extends { q?: string }, Q extends F & { page: number, size: number }, T>(
  load: (query: Q) => Promise<Page<T>>,
  initial: F,
) => {
  const filters = reactive({ ...initial }) as F
  const page = ref(0)
  const debouncedQ = refDebounced(toRef(filters, 'q') as Ref<string | undefined>, 300)
  const query = computed(() => ({ ...filters, q: debouncedQ.value, page: page.value, size: ADMIN_PAGE_SIZE }) as Q)

  watch(() => ({ ...filters, q: debouncedQ.value }), () => {
    page.value = 0
  }, { flush: 'sync' })

  const remote = useRemote(() => load(query.value), [query])
  const items = computed(() => remote.data.value?.items ?? [])
  const total = computed(() => remote.data.value?.totalElements ?? 0)

  return { filters, page, items, total, pending: remote.pending, error: remote.error, refresh: remote.refresh, size: ADMIN_PAGE_SIZE }
}
