/**
 * One need (cart): get, rename, branch, constraints and items (F-PRC-01…07). Every change sends the
 * version the client saw and replaces the whole `Cart` with the answer (`createCartMutator`);
 * `409 CONCURRENT_MODIFICATION` reloads the need and tells the user.
 */
import type { Cart, CartConstraints, CartItemPatch, NewCartItem } from '~/utils/api-types-procurement'
import { isApiError } from '~/utils/api-client'
import { createCartMutator } from '~/utils/procurement-api'

export type CartLoadState = 'idle' | 'loading' | 'ready' | 'notFound' | 'error'

export const useCart = (cartId: string) => {
  const api = useProcurementApi()
  const { t } = useI18n()
  const { toast } = useToast()
  const { handle } = useErrorHandling()

  const cart = useState<Cart | null>(`optibuy:cart:${cartId}`, () => null)
  const state = ref<CartLoadState>(cart.value ? 'ready' : 'idle')
  const saving = ref(0)

  const load = async (): Promise<void> => {
    if (!cart.value) {
      state.value = 'loading'
    }
    try {
      cart.value = await api.getCart(cartId)
      state.value = 'ready'
    }
    catch (error) {
      if (isApiError(error) && error.status === 404) {
        cart.value = null
        state.value = 'notFound'
        return
      }
      state.value = cart.value ? 'ready' : 'error'
      throw error
    }
  }

  const mutator = createCartMutator({
    getCart: () => cart.value,
    setCart: (next) => {
      cart.value = next
    },
    reload: async () => {
      try {
        await load()
      }
      catch {
        // The conflict message below is still true; the page shows its own load error.
      }
    },
    onConflict: () => toast({ title: t('cart.conflict.title'), description: t('cart.conflict.text'), tone: 'warn' }),
  })

  /** Runs a change; failures become a message and resolve to `null` (the cart on the screen stays as the server has it). */
  const change = async (call: (current: Cart) => Promise<Cart>): Promise<Cart | null> => {
    saving.value += 1
    try {
      return await mutator.mutate(call)
    }
    catch (error) {
      handle(error, {
        title: t('cart.saveFailed'),
        messages: {
          ITEM_ALREADY_IN_CART: t('cart.errors.itemAlreadyInCart'),
          CART_CHECKED_OUT: t('cart.errors.checkedOut'),
          BRANCH_ARCHIVED: t('cart.errors.branchArchived'),
          VALIDATION_FAILED: t('cart.errors.validation'),
        },
      })
      if (isApiError(error) && error.code === 'CART_CHECKED_OUT') {
        await load().catch(() => undefined)
      }
      return null
    }
    finally {
      saving.value -= 1
    }
  }

  const rename = (title: string | null) => change(current => api.patchCart(cartId, { title }, current.version))
  const setBranch = (branchId: string | null) => change(current => api.patchCart(cartId, { branchId }, current.version))
  const setConstraints = (constraints: CartConstraints) => change(current => api.putConstraints(cartId, constraints, current.version))
  const addItem = (item: NewCartItem) => change(current => api.addItem(cartId, item, current.version))
  const patchItem = (itemId: string, patch: CartItemPatch) => change(current => api.patchItem(cartId, itemId, patch, current.version))
  const removeItem = (itemId: string) => change(current => api.removeItem(cartId, itemId, current.version))

  /** Waits for the queued changes; call before a calculation so it uses the final version. */
  const settle = () => mutator.settle()

  return { cart, state, saving, settle, load, rename, setBranch, setConstraints, addItem, patchItem, removeItem }
}
