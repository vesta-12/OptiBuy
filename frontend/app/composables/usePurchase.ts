/**
 * One purchase and its supplier requests (F-HIS-02, F-REQ-03…07). The purchase is read from the server;
 * a change of one request (text, mark) answers with the whole new `SubOrder`, which replaces the old one
 * here. After a refusal (`CONCURRENT_MODIFICATION`, `INVALID_TRANSITION`) the purchase is re-read.
 * Nothing here sends anything to a supplier: a mark is the user's own note.
 */
import type { SubOrder } from '~/utils/api-types-purchases'
import { createSubOrderActions } from '~/utils/purchase-actions'
import { withSubOrder } from '~/utils/purchase-model'

export const usePurchase = (purchaseId: () => string) => {
  const api = usePurchasesApi()
  const session = useSession()
  const canRead = computed(() => session.kind.value === 'CAFE' && session.can('PURCHASES_READ'))

  const remote = useRemote(
    () => api.get(purchaseId()),
    [purchaseId],
    { enabled: () => canRead.value && session.activeMembership.value !== null },
  )

  /** Re-reads quietly (no skeleton): used after a refusal, the user keeps the page. */
  const reload = async (): Promise<void> => {
    try {
      remote.data.value = await api.get(purchaseId())
    }
    catch {
      // The next explicit refresh shows the error; a failed quiet reload keeps what the user sees.
    }
  }

  const actions = createSubOrderActions({
    api: {
      putRequestText: (...args) => api.putRequestText(...args),
      resetRequestText: (...args) => api.resetRequestText(...args),
      mark: (...args) => api.mark(...args),
    },
    purchaseId,
    reload,
  })

  const apply = (subOrder: SubOrder): void => {
    if (remote.data.value) {
      remote.data.value = withSubOrder(remote.data.value, subOrder)
    }
  }

  return { ...remote, actions, apply, reload }
}
