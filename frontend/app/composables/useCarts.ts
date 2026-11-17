/**
 * The needs (carts) of the active cafe: the list of open ones for the home widget and the cabinet
 * header, create and delete. The list is shared state (`useState`), so the header chip and the home
 * widget agree. Open = not checked out (draft, calculated, recalculation required).
 */
import type { Cart, CartSummary, NewCart } from '~/utils/api-types-procurement'
import { OPEN_CART_STATUSES } from '~/utils/procurement-view'

export const useCarts = () => {
  const api = useProcurementApi()
  const session = useSession()
  const open = useState<CartSummary[]>('optibuy:carts-open', () => [])
  const loadedFor = useState<string | null>('optibuy:carts-open-for', () => null)
  const loading = useState<boolean>('optibuy:carts-open-loading', () => false)
  const failed = useState<boolean>('optibuy:carts-open-failed', () => false)

  const organizationId = computed(() => session.activeMembership.value?.organizationId ?? null)
  const canRead = computed(() => session.kind.value === 'CAFE' && session.can('PURCHASES_READ'))

  /** The need the user most likely continues: the one changed last. */
  const latest = computed(() => open.value[0] ?? null)

  const load = async (force = false): Promise<void> => {
    if (!canRead.value || !organizationId.value) {
      open.value = []
      loadedFor.value = null
      return
    }
    if (!force && loadedFor.value === organizationId.value) {
      return
    }
    loading.value = true
    failed.value = false
    try {
      const page = await api.listCarts({ status: OPEN_CART_STATUSES, size: 50 })
      open.value = page.items
      loadedFor.value = organizationId.value
    }
    catch (error) {
      failed.value = true
      throw error
    }
    finally {
      loading.value = false
    }
  }

  const create = async (body: NewCart = {}): Promise<Cart> => {
    const created = await api.createCart(body)
    // The list is re-read lazily: the next `load(true)` or the home widget picks the new need up.
    loadedFor.value = null
    return created
  }

  const remove = async (cartId: string): Promise<void> => {
    await api.deleteCart(cartId)
    open.value = open.value.filter(cart => cart.id !== cartId)
  }

  const reset = (): void => {
    open.value = []
    loadedFor.value = null
  }

  return { open, latest, loading, failed, canRead, load, create, remove, reset }
}
