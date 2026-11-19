/**
 * Product search / creation / photo upload of the active supplier organization (D-32).
 * Throws `ApiError` on any failure; the screens decide what the user sees.
 */
import { createSupplierProductApi } from '~/utils/product-api'

export const useSupplierProducts = () => {
  const request = useApi()
  const session = useSession()
  return createSupplierProductApi(request, () => session.activeMembership.value?.organizationId ?? '')
}
