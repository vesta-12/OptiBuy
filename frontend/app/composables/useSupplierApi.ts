/**
 * The supplier cabinet API (`~/utils/supplier-api`) bound to the active organization of the session.
 * Throws `ApiError` on any failure; the screens decide what the user sees.
 */
import { createSupplierApi } from '~/utils/supplier-api'

export const useSupplierApi = () => {
  const request = useApi()
  const session = useSession()
  const organizationId = computed(() => session.activeMembership.value?.organizationId ?? null)
  return createSupplierApi(request, () => organizationId.value ?? '')
}

/** Active supplier organization id (null for other accounts): loading starts only when it is known. */
export const useSupplierOrganizationId = () => {
  const session = useSession()
  return computed(() => {
    const active = session.activeMembership.value
    return active?.organizationType === 'SUPPLIER' ? active.organizationId : null
  })
}
