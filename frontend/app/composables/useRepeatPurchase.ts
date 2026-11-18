/**
 * «Повторить закупку» (C-04, F-HIS-03) and «Пересчитать с новыми условиями» (F-REQ-06): both create a NEW
 * draft of the need on the server. Old prices, availability, confirmations and the delivery date are not
 * carried over; the user lands on the new draft.
 */
export const useRepeatPurchase = () => {
  const api = usePurchasesApi()
  const carts = useCarts()
  const router = useRouter()
  const { t } = useI18n()
  const { toast } = useToast()
  const { handle } = useErrorHandling()
  const busy = ref(false)

  const run = async (call: () => ReturnType<typeof api.repeat>, done: string, doneHint: string): Promise<void> => {
    if (busy.value) {
      return
    }
    busy.value = true
    try {
      const cart = await call()
      carts.reset()
      toast({ title: t(done), description: t(doneHint), tone: 'success' })
      await router.push(`/carts/${cart.id}`)
    }
    catch (error) {
      handle(error)
    }
    finally {
      busy.value = false
    }
  }

  const repeat = (purchaseId: string, branchId?: string | null): Promise<void> =>
    run(() => api.repeat(purchaseId, branchId), 'purchasePages.repeat.done', 'purchasePages.repeat.doneHint')

  const revise = (purchaseId: string): Promise<void> =>
    run(() => api.revise(purchaseId), 'purchasePages.revise.done', 'purchasePages.revise.doneHint')

  return { repeat, revise, busy }
}
