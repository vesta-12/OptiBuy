/**
 * Delivery terms of the supplier (`GET/PUT …/supplier/delivery-terms`) together with the reference
 * zones of the city, so every zone is a row of the form: a zone missing from the terms is «не обслуживается».
 */
import type { DeliveryTermsInput, SupplierDeliveryTerms } from '~/utils/api-types-supplier'

export const useDeliveryTerms = () => {
  const api = useSupplierApi()
  const organizationId = useSupplierOrganizationId()
  const zones = useDeliveryZones()
  const remote = useRemote<SupplierDeliveryTerms>(async () => {
    const [terms] = await Promise.all([api.getDeliveryTerms(), zones.load()])
    return terms
  }, [organizationId], { enabled: () => organizationId.value !== null })

  const save = async (input: DeliveryTermsInput): Promise<SupplierDeliveryTerms> => {
    const current = remote.data.value
    if (!current) {
      throw new Error('Delivery terms are not loaded')
    }
    const saved = await api.putDeliveryTerms(input, current.version)
    remote.data.value = saved
    return saved
  }

  return { ...remote, terms: remote.data, zones: zones.zones, save }
}
