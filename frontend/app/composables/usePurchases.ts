/**
 * The history of purchases (F-HIS-01): a page of `PurchaseSummary` with the filters branch / supplier /
 * status / period. Changing a filter goes back to the first page. The list is read-only; history is
 * immutable, a purchase is never deleted.
 */
import type { PurchaseSummary, SubOrderStatus } from '~/utils/api-types-purchases'

export type PurchaseFilters = {
  branchId: string | null
  supplierId: string | null
  status: SubOrderStatus | null
  /** Days back from today; `null` = any time. */
  periodDays: number | null
}

export const PURCHASES_PAGE_SIZE = 12

const isoDaysAgo = (days: number): string => {
  const date = new Date()
  date.setDate(date.getDate() - days)
  return date.toISOString().slice(0, 10)
}

export const usePurchases = () => {
  const api = usePurchasesApi()
  const session = useSession()
  const filters = reactive<PurchaseFilters>({ branchId: null, supplierId: null, status: null, periodDays: null })
  const page = ref(0)
  const canRead = computed(() => session.kind.value === 'CAFE' && session.can('PURCHASES_READ'))

  const remote = useRemote(
    () => api.list({
      branchId: filters.branchId ?? undefined,
      supplierId: filters.supplierId ?? undefined,
      status: filters.status ? [filters.status] : undefined,
      from: filters.periodDays === null ? undefined : isoDaysAgo(filters.periodDays),
      page: page.value,
      size: PURCHASES_PAGE_SIZE,
    }),
    [() => filters.branchId, () => filters.supplierId, () => filters.status, () => filters.periodDays, page],
    { enabled: () => canRead.value && session.activeMembership.value !== null },
  )

  watch(() => [filters.branchId, filters.supplierId, filters.status, filters.periodDays], () => {
    page.value = 0
  })

  const items = computed<PurchaseSummary[]>(() => remote.data.value?.items ?? [])
  const totalPages = computed(() => remote.data.value?.totalPages ?? 0)
  const totalElements = computed(() => remote.data.value?.totalElements ?? 0)
  const hasFilters = computed(() => filters.branchId !== null || filters.supplierId !== null || filters.status !== null || filters.periodDays !== null)
  const reset = (): void => {
    filters.branchId = null
    filters.supplierId = null
    filters.status = null
    filters.periodDays = null
  }

  return { filters, page, items, totalPages, totalElements, hasFilters, reset, ...remote }
}
