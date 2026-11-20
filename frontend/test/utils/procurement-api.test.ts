import { describe, expect, it, vi } from 'vitest'
import { ApiError } from '../../app/utils/api-client'
import type { CheckoutRequest } from '../../app/utils/api-types-procurement'
import { createCheckoutAttempt, createProcurementApi } from '../../app/utils/procurement-api'

const ORG = 'org-1'
const OPTIONS = { allowAlternatives: true, allowOverbuy: false, desiredDeliveryDate: '2026-11-21' }
const BODY: CheckoutRequest = { plan: 'AS_IS', options: OPTIONS, fingerprint: 'fp-1', desiredDeliveryDate: '2026-11-21' }

type Call = [string, { method?: string, query?: unknown, body?: unknown, idempotencyKey?: string }?]

describe('procurement api: the branch cart (D-33)', () => {
  const setup = () => {
    const request = vi.fn(async () => ({}))
    return { request, api: createProcurementApi(request as never, () => ORG) }
  }

  it('reads the cart of a branch', async () => {
    const { request, api } = setup()
    await api.getCart('b1')
    expect(request).toHaveBeenCalledWith(`/api/organizations/${ORG}/cart`, { query: { branchId: 'b1' } })
  })

  it('puts a quantity as a decimal string, removes a line and clears the cart', async () => {
    const { request, api } = setup()
    await api.setLine('b1', 'o1', '2.5')
    await api.removeLine('b1', 'o1')
    await api.clearCart('b1')
    const calls = request.mock.calls as unknown as Call[]
    expect(calls[0]).toEqual([`/api/organizations/${ORG}/cart/lines/o1`, { method: 'PUT', query: { branchId: 'b1' }, body: { quantity: '2.5' } }])
    expect(calls[1]).toEqual([`/api/organizations/${ORG}/cart/lines/o1`, { method: 'DELETE', query: { branchId: 'b1' } }])
    expect(calls[2]).toEqual([`/api/organizations/${ORG}/cart`, { method: 'DELETE', query: { branchId: 'b1' } }])
  })

  it('sends the lock flag with the quantity only when it is given (D-35)', async () => {
    const { request, api } = setup()
    await api.setLine('b1', 'o1', '2')
    await api.setLine('b1', 'o1', '2', true)
    await api.setLine('b1', 'o1', '2', false)
    const bodies = (request.mock.calls as unknown as Call[]).map(call => call[1]?.body)
    expect(bodies).toEqual([{ quantity: '2' }, { quantity: '2', locked: true }, { quantity: '2', locked: false }])
  })

  it('builds the preview with the conditions (none = no body) and checks out with an Idempotency-Key', async () => {
    const { request, api } = setup()
    await api.checkoutPreview('b1')
    await api.checkoutPreview('b1', OPTIONS)
    await api.checkout('b1', BODY, 'key-1')
    const calls = request.mock.calls as unknown as Call[]
    expect(calls[0]).toEqual([`/api/organizations/${ORG}/cart/checkout-preview`, { method: 'POST', query: { branchId: 'b1' } }])
    expect(calls[1]).toEqual([`/api/organizations/${ORG}/cart/checkout-preview`, { method: 'POST', query: { branchId: 'b1' }, body: OPTIONS }])
    expect(calls[2]).toEqual([`/api/organizations/${ORG}/cart/checkout`, { method: 'POST', query: { branchId: 'b1' }, body: BODY, idempotencyKey: 'key-1' }])
  })
})

describe('checkout attempt: one Idempotency-Key per attempt', () => {
  const error = (status: number, code = 'X') => new ApiError({ status, code, message: code, problem: null, requestId: null })
  const keys = () => {
    let n = 0
    return () => `key-${++n}`
  }

  it('reuses the key for the same request after a network failure or a 5xx', async () => {
    const checkout = vi.fn()
      .mockRejectedValueOnce(error(0, 'NETWORK_ERROR'))
      .mockRejectedValueOnce(error(503))
      .mockResolvedValueOnce({ id: 'p1' })
    const attempt = createCheckoutAttempt(keys())
    await expect(attempt.submit({ checkout }, 'b1', BODY)).rejects.toBeInstanceOf(ApiError)
    await expect(attempt.submit({ checkout }, 'b1', BODY)).rejects.toBeInstanceOf(ApiError)
    await expect(attempt.submit({ checkout }, 'b1', BODY)).resolves.toEqual({ id: 'p1' })
    expect(checkout.mock.calls.map(call => call[2])).toEqual(['key-1', 'key-1', 'key-1'])
  })

  it('starts a new attempt after a definite refusal (OFFERS_CHANGED) and after a success', async () => {
    const checkout = vi.fn()
      .mockRejectedValueOnce(error(409, 'OFFERS_CHANGED'))
      .mockResolvedValueOnce({ id: 'p1' })
      .mockResolvedValueOnce({ id: 'p2' })
    const attempt = createCheckoutAttempt(keys())
    await expect(attempt.submit({ checkout }, 'b1', BODY)).rejects.toBeInstanceOf(ApiError)
    await attempt.submit({ checkout }, 'b1', { ...BODY, fingerprint: 'fp-2' })
    await attempt.submit({ checkout }, 'b1', { ...BODY, fingerprint: 'fp-2' })
    expect(checkout.mock.calls.map(call => call[2])).toEqual(['key-1', 'key-2', 'key-3'])
  })

  it('does not reuse a key for a different plan or date', async () => {
    const checkout = vi.fn().mockRejectedValue(error(0, 'NETWORK_ERROR'))
    const attempt = createCheckoutAttempt(keys())
    await attempt.submit({ checkout }, 'b1', BODY).catch(() => undefined)
    await attempt.submit({ checkout }, 'b1', { ...BODY, plan: 'CHEAPEST' }).catch(() => undefined)
    expect(checkout.mock.calls.map(call => call[2])).toEqual(['key-1', 'key-2'])
  })
})
