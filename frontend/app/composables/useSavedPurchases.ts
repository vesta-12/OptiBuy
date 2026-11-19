/**
 * «Сохранённые» (D-33, F-HIS-05): purchases saved under a title, newest saved first, with a search by
 * the title. Rename and remove answer with the whole purchase; the list is then re-read.
 */
import type { PurchaseSummary } from '~/utils/api-types-purchases'

export const SAVED_PAGE_SIZE = 12

export const useSavedPurchases = () => {
  const api = usePurchasesApi()
  const session = useSession()
  const q = ref('')
  const page = ref(0)
  const canRead = computed(() => session.kind.value === 'CAFE' && session.can('PURCHASES_READ'))

  const query = ref('')
  let timer: ReturnType<typeof setTimeout> | null = null
  watch(q, (value) => {
    if (timer) {
      clearTimeout(timer)
    }
    timer = setTimeout(() => {
      query.value = value.trim()
      page.value = 0
    }, 300)
  })
  onScopeDispose(() => {
    if (timer) {
      clearTimeout(timer)
    }
  })

  const remote = useRemote(
    () => api.list({ saved: true, sort: 'savedAt,desc', q: query.value || undefined, page: page.value, size: SAVED_PAGE_SIZE }),
    [query, page],
    { enabled: () => canRead.value && session.activeMembership.value !== null },
  )

  const items = computed<PurchaseSummary[]>(() => remote.data.value?.items ?? [])
  const totalElements = computed(() => remote.data.value?.totalElements ?? 0)

  const rename = async (purchaseId: string, title: string): Promise<void> => {
    await api.save(purchaseId, title)
    await remote.refresh()
  }
  const unsave = async (purchaseId: string): Promise<void> => {
    await api.unsave(purchaseId)
    await remote.refresh()
  }

  return { q, page, items, totalElements, rename, unsave, ...remote }
}
