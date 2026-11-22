/**
 * The cart of the branch the user works with (D-33): one shared state for the nav badge, the product
 * page and the cart page, keyed by the branch of `useCatalogScope`/the switcher. Quantity changes are
 * optimistic with a debounce and roll back with a toast on error (`~/utils/cart-store`).
 */
import type { Cart } from '~/utils/api-types-procurement'
import { isApiError } from '~/utils/api-client'
import { createCartStore, type Cell } from '~/utils/cart-store'

const cell = <T>(source: Ref<T>): Cell<T> => ({
  get: () => source.value,
  set: (value) => {
    source.value = value
  },
})

export const useCart = () => {
  const api = useProcurementApi()
  const session = useSession()
  const branches = useBranches()
  const { t } = useI18n()
  const { handle } = useErrorHandling()

  const cart = useState<Cart | null>('optibuy:cart', () => null)
  const pending = useState<Record<string, number>>('optibuy:cart-pending', () => ({}))
  const loadedFor = useState<string | null>('optibuy:cart-for', () => null)
  const loading = useState<boolean>('optibuy:cart-loading', () => false)
  const failed = useState<boolean>('optibuy:cart-failed', () => false)

  const canRead = computed(() => session.kind.value === 'CAFE' && session.can('PURCHASES_READ'))
  const canEdit = computed(() => session.kind.value === 'CAFE' && session.can('PURCHASES_EDIT'))
  const branchId = computed(() => branches.current.value?.id ?? null)

  const store = createCartStore({
    api,
    cart: cell(cart),
    pending: cell(pending),
    onError: (error, offerId) => {
      if (offerId === null) {
        failed.value = true
      }
      handle(error, {
        title: t('cart.saveFailed'),
        messages: {
          OFFER_UNAVAILABLE: t('cart.errors.offerUnavailable'),
          BRANCH_ARCHIVED: t('cart.errors.branchArchived'),
          VALIDATION_FAILED: t('cart.errors.validation'),
          PICKUP_NOT_AVAILABLE: t('cart.errors.pickupNotAvailable'),
        },
      })
      if (offerId !== null && isApiError(error) && (error.status === 404 || error.code === 'OFFER_UNAVAILABLE' || error.code === 'PICKUP_NOT_AVAILABLE') && branchId.value) {
        void store.load(branchId.value)
      }
    },
  })

  /** Loads the cart of the current branch once; `force` re-reads it. */
  const load = async (force = false): Promise<void> => {
    if (!canRead.value) {
      cart.value = null
      loadedFor.value = null
      return
    }
    if (!branchId.value) {
      try {
        await branches.load()
      }
      catch {
        return
      }
    }
    const id = branchId.value
    if (!id || (!force && loadedFor.value === id)) {
      return
    }
    loading.value = true
    failed.value = false
    try {
      await store.load(id)
      loadedFor.value = id
    }
    finally {
      loading.value = false
    }
  }

  // Another branch → another cart (the switcher changes `branches.current`).
  watch(branchId, (id, before) => {
    if (id && before && id !== before && canRead.value) {
      pending.value = {}
      void load(true)
    }
  })

  const linesCount = computed(() => cart.value?.totals.linesCount ?? cart.value?.lines.length ?? 0)
  const quantityOf = (offerId: string): number => store.quantityOf(offerId)
  const setQuantity = (offerId: string, quantity: number): Promise<void> =>
    branchId.value ? store.setQuantity(branchId.value, offerId, quantity) : Promise.resolve()
  const setLocked = (offerId: string, locked: boolean): Promise<void> =>
    branchId.value ? store.setLocked(branchId.value, offerId, locked) : Promise.resolve()
  const setPickup = (supplierId: string, pickup: boolean): Promise<void> =>
    branchId.value ? store.setPickup(branchId.value, supplierId, pickup) : Promise.resolve()
  const remove = (offerId: string): Promise<void> => (branchId.value ? store.remove(branchId.value, offerId) : Promise.resolve())
  const clear = (): Promise<boolean> => (branchId.value ? store.clear(branchId.value) : Promise.resolve(false))
  const flush = (): Promise<void> => (branchId.value ? store.flush(branchId.value) : Promise.resolve())
  const reset = (): void => {
    cart.value = null
    pending.value = {}
    loadedFor.value = null
  }
  /** After checkout or repeat the server answered with the new cart. */
  const replace = (next: Cart): void => {
    cart.value = next
    pending.value = {}
    loadedFor.value = next.branch.id
  }

  return { cart, pending, loading, failed, canRead, canEdit, branchId, linesCount, load, quantityOf, setQuantity, setLocked, setPickup, remove, clear, flush, reset, replace, settle: store.settle }
}
