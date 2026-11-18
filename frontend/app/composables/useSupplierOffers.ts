/**
 * Offers of the supplier: a server-filtered page (`GET …/supplier/offers`) and the actions on it.
 * Filters are the caller's: pass a getter, the list reloads when it changes.
 */
import type { ConfirmActuality, OfferInput, OfferListQuery, Page, SupplierOffer } from '~/utils/api-types-supplier'

export const useSupplierOffers = (query: () => OfferListQuery) => {
  const api = useSupplierApi()
  const organizationId = useSupplierOrganizationId()
  const remote = useRemote<Page<SupplierOffer>>(
    () => api.listOffers(query()),
    [organizationId, () => JSON.stringify(query())],
    { enabled: () => organizationId.value !== null },
  )

  const create = async (input: OfferInput) => {
    const offer = await api.createOffer(input)
    await remote.refresh()
    return offer
  }
  const update = async (offer: SupplierOffer, input: OfferInput) => {
    const saved = await api.patchOffer(offer.id, input, offer.version)
    await remote.refresh()
    return saved
  }
  const publish = async (ids: string[]) => {
    const result = await api.publishOffers(ids)
    await remote.refresh()
    return result
  }
  const archive = async (ids: string[]) => {
    const result = await api.archiveOffers(ids)
    await remote.refresh()
    return result
  }
  const confirm = async (ids: string[], confirmation: ConfirmActuality) => {
    const result = await api.confirmActuality(ids, confirmation)
    await remote.refresh()
    return result
  }

  return { ...remote, page: remote.data, create, update, publish, archive, confirm }
}
