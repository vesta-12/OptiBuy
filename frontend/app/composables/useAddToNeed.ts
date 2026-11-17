/**
 * «Добавить в потребность» from the catalog (F-PRC-02): the dialog state plus the call
 * (`~/utils/add-to-need`). The toast says only what the server confirmed and links to the need.
 * `ITEM_ALREADY_IN_CART` is not an error screen: the user is offered to open the need.
 */
import type { MeasureUnit } from '~/utils/api-types-catalog'
import { addCatalogProductToNeed } from '~/utils/add-to-need'

export type NeedTarget = { id: string, name: string, baseUnit: MeasureUnit }

export const useAddToNeed = () => {
  const api = useApi()
  const scope = useCatalogScope()
  const { toast } = useToast()
  const { t } = useI18n()
  const router = useRouter()
  const { handle } = useErrorHandling()

  const target = ref<NeedTarget | null>(null)
  const saving = ref(false)

  const open = (product: NeedTarget): void => {
    target.value = product
  }
  const close = (): void => {
    target.value = null
  }

  /** Returns true when the product is now in the need (added, or it already was). */
  const add = async (quantity: number): Promise<boolean> => {
    const product = target.value
    const organizationId = scope.organizationId.value
    if (!product || !organizationId || saving.value) {
      return false
    }
    saving.value = true
    try {
      const result = await addCatalogProductToNeed(api, {
        organizationId,
        branchId: scope.branchId.value,
        productId: product.id,
        quantity,
        unit: product.baseUnit,
      })
      const action = {
        label: t('catalogPages.addToNeed.open'),
        onClick: () => {
          void router.push(`/carts/${result.cartId}`)
        },
      }
      if (result.status === 'ADDED') {
        toast({ title: t('catalogPages.addToNeed.added', { name: product.name }), description: t('catalogPages.addToNeed.addedHint'), tone: 'success', action })
      }
      else {
        toast({ title: t('catalogPages.addToNeed.already', { name: product.name }), description: t('catalogPages.addToNeed.alreadyHint'), tone: 'info', action })
      }
      close()
      return true
    }
    catch (raised) {
      handle(raised, { title: t('catalogPages.addToNeed.failed') })
      return false
    }
    finally {
      saving.value = false
    }
  }

  return { target, saving, open, close, add }
}
