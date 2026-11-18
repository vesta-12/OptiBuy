/**
 * The purchase API of the active cafe (`~/utils/purchases-api`) bound to the current session.
 * Throws `ApiError` on any failure; the screens decide what the user sees.
 */
import { createPurchasesApi } from '~/utils/purchases-api'

export const usePurchasesApi = () => {
  const request = useApi()
  const session = useSession()
  const organizationId = computed(() => session.activeMembership.value?.organizationId ?? null)
  return createPurchasesApi(request, () => organizationId.value ?? '')
}
