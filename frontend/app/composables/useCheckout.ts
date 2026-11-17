/**
 * Checkout (F-REQ-01): fixes the chosen variant and prepares one request text per supplier; nothing is
 * sent to a supplier. One `Idempotency-Key` per attempt: a repeated click after a network failure
 * re-sends the same key and body and gets the stored answer, never a second purchase.
 * The errors (`RECALCULATION_REQUIRED`, `OFFERS_CHANGED`, `CART_CHECKED_OUT`) reach the caller as `ApiError`.
 */
import type { CheckoutRequest, PurchaseRef } from '~/utils/api-types-procurement'
import { createCheckoutAttempt } from '~/utils/procurement-api'

export const useCheckout = () => {
  const api = useProcurementApi()
  const attempt = createCheckoutAttempt()
  const submitting = ref(false)

  const submit = async (cartId: string, body: CheckoutRequest): Promise<PurchaseRef> => {
    submitting.value = true
    try {
      return await attempt.submit(api, cartId, body)
    }
    finally {
      submitting.value = false
    }
  }

  return { submit, submitting }
}
