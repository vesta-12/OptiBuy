/**
 * «Повторить» (C-04, F-HIS-03, D-33): the lines of a purchase go into the ACTIVE cart of the branch at
 * CURRENT prices; old prices, confirmations and the date are not carried over. The toast says what the
 * server did: how many lines were added and which were skipped (unavailable offers, lines made before D-33).
 */
export const useRepeatPurchase = () => {
  const api = usePurchasesApi()
  const cart = useCart()
  const router = useRouter()
  const { t } = useI18n()
  const { toast } = useToast()
  const { handle } = useErrorHandling()
  const busy = ref(false)

  const repeat = async (purchaseId: string, branchId?: string | null): Promise<void> => {
    if (busy.value) {
      return
    }
    busy.value = true
    try {
      const result = await api.repeat(purchaseId, branchId)
      cart.replace(result.cart)
      const skipped = result.skipped.length
      toast({
        title: t('purchasePages.repeat.done', { count: result.added }),
        description: skipped > 0
          ? t('purchasePages.repeat.skipped', { count: skipped, names: result.skipped.map(item => item.name).join(', ') })
          : t('purchasePages.repeat.doneHint'),
        tone: skipped > 0 ? 'warn' : 'success',
      })
      await router.push('/cart')
    }
    catch (error) {
      handle(error)
    }
    finally {
      busy.value = false
    }
  }

  return { repeat, busy }
}
