/**
 * Checkout (F-CRT-04, F-REQ-01, D-33): the preview of the plans and the checkout itself. Nothing is sent
 * to a supplier. One `Idempotency-Key` per attempt: a repeated click after a network failure re-sends the
 * same key and body and gets the stored answer, never a second purchase.
 */
import type { CheckoutOptions, CheckoutPreview, CheckoutRequest, PurchaseRef } from '~/utils/api-types-procurement'
import { createCheckoutAttempt } from '~/utils/procurement-api'

export const useCheckoutFlow = () => {
  const api = useProcurementApi()
  const attempt = createCheckoutAttempt()
  const submitting = ref(false)

  const preview = (branchId: string, options?: CheckoutOptions): Promise<CheckoutPreview> => api.checkoutPreview(branchId, options)

  const submit = async (branchId: string, body: CheckoutRequest): Promise<PurchaseRef> => {
    submitting.value = true
    try {
      return await attempt.submit(api, branchId, body)
    }
    finally {
      submitting.value = false
    }
  }

  return { preview, submit, submitting }
}
