/**
 * Operator price imports of one supplier (`/api/admin/suppliers/{supplierId}/price-imports`).
 * The API is bound to a supplier id the operator typed in; the backend answers 404 for anybody
 * who is not an operator and for a supplier it does not know.
 */
import { createAdminImportApi } from '~/utils/supplier-api'

export const useAdminPriceImports = (supplierId: () => string) => {
  const request = useApi()
  return createAdminImportApi(request, supplierId)
}
