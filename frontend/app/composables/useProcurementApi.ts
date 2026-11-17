/**
 * The procurement API of the active cafe (`~/utils/procurement-api`) bound to the current session.
 * Throws `ApiError` on any failure; the screens decide what the user sees.
 */
import { createProcurementApi } from '~/utils/procurement-api'

export const useProcurementApi = () => {
  const request = useApi()
  const session = useSession()
  const organizationId = computed(() => session.activeMembership.value?.organizationId ?? null)
  return createProcurementApi(request, () => organizationId.value ?? '')
}
