/**
 * Café catalog reads (docs/api/03-catalog.md): products, one product with its offers, suppliers,
 * supplier profile with offers and documents. Each returns `data / pending / error / refresh`
 * (`useRemote`): the screens show loading, empty and error states from them.
 * The filters are passed as a getter so a change in the URL reloads the list.
 */
import type {
  Offer,
  Page,
  ProductDetail,
  ProductSummary,
  SupplierDocument,
  SupplierProfileView,
  CatalogSupplierSummary,
} from '~/utils/api-types-catalog'
import {
  buildQuery,
  offersQuery,
  productsQuery,
  similarQuery,
  suppliersQuery,
  type OfferFilters,
  type ProductFilters,
  type SupplierFilters,
} from '~/utils/catalog-api'

export const useCatalogProducts = (filters: () => ProductFilters) => {
  const api = useApi()
  const scope = useCatalogScope()
  return useRemote(
    () => api<Page<ProductSummary>>(`${scope.base.value}/products${productsQuery({ ...filters(), branchId: scope.branchId.value })}`),
    [() => productsQuery(filters()), scope.branchId, scope.base],
    { enabled: () => scope.ready.value && scope.base.value !== null },
  )
}

export const useCatalogProduct = (productId: () => string) => {
  const api = useApi()
  const scope = useCatalogScope()
  return useRemote(
    () => api<ProductDetail>(`${scope.base.value}/products/${productId()}${buildQuery({ branchId: scope.branchId.value })}`),
    [productId, scope.branchId, scope.base],
    { enabled: () => scope.ready.value && scope.base.value !== null },
  )
}

/** «Похожие товары» (D-35): a plain array, empty when there is nothing similar. */
export const useSimilarProducts = (productId: () => string, size = 8) => {
  const api = useApi()
  const scope = useCatalogScope()
  return useRemote(
    () => api<ProductSummary[]>(`${scope.base.value}/products/${productId()}/similar${similarQuery({ branchId: scope.branchId.value, size })}`),
    [productId, scope.branchId, scope.base],
    { enabled: () => scope.ready.value && scope.base.value !== null },
  )
}

export const useProductOffers = (productId: () => string, filters: () => OfferFilters) => {
  const api = useApi()
  const scope = useCatalogScope()
  return useRemote(
    () => api<Page<Offer>>(`${scope.base.value}/products/${productId()}/offers${offersQuery({ ...filters(), branchId: scope.branchId.value })}`),
    [productId, () => offersQuery(filters()), scope.branchId, scope.base],
    { enabled: () => scope.ready.value && scope.base.value !== null },
  )
}

export const useCatalogSuppliers = (filters: () => SupplierFilters) => {
  const api = useApi()
  const scope = useCatalogScope()
  return useRemote(
    () => api<Page<CatalogSupplierSummary>>(`${scope.base.value}/suppliers${suppliersQuery({ ...filters(), branchId: scope.branchId.value })}`),
    [() => suppliersQuery(filters()), scope.branchId, scope.base],
    { enabled: () => scope.ready.value && scope.base.value !== null },
  )
}

/** Profile, offers and documents are three requests: an empty documents list does not hide the profile. */
export const useSupplierProfile = (supplierId: () => string) => {
  const api = useApi()
  const scope = useCatalogScope()
  const enabled = { enabled: () => scope.ready.value && scope.base.value !== null }
  const query = () => buildQuery({ branchId: scope.branchId.value })
  const sources = [supplierId, scope.branchId, scope.base]

  const profile = useRemote(
    () => api<SupplierProfileView>(`${scope.base.value}/suppliers/${supplierId()}${query()}`),
    sources,
    enabled,
  )
  const offers = useRemote(
    () => api<Page<Offer>>(`${scope.base.value}/suppliers/${supplierId()}/offers${buildQuery({ branchId: scope.branchId.value, size: 50 })}`),
    sources,
    enabled,
  )
  const documents = useRemote(
    () => api<SupplierDocument[]>(`${scope.base.value}/suppliers/${supplierId()}/documents`),
    [supplierId, scope.base],
    enabled,
  )
  return { profile, offers, documents }
}
