import { describe, expect, it, vi } from 'vitest'
import type { Cart, CartGroup } from '../../app/utils/api-types-procurement'
import { createCartStore } from '../../app/utils/cart-store'
import { deliveryView } from '../../app/utils/cart-view'
import { fulfillmentView, toDeliveryCost } from '../../app/utils/purchase-model'
import { createProcurementApi } from '../../app/utils/procurement-api'

const money = (amount: string) => ({ amount, currency: 'KZT' })
const group = (pickup: boolean): CartGroup => ({
  supplier: { id: 's1', name: 'Поставщик', verificationStatus: 'VERIFIED', managed: true, isMySupplier: false, isPrivateRecord: false },
  lines: [],
  goodsTotal: money('1000'),
  delivery: pickup ? { kind: 'PICKUP' } : { kind: 'KNOWN', cost: money('500') },
  minimumOrder: { rule: { kind: 'NONE' }, met: 'YES', shortfall: null },
  total: money('1000'),
  pickupAvailable: true,
  pickup,
})
const cartOf = (pickup: boolean): Cart => ({
  id: 'c1', branch: { id: 'b1', name: 'Ф', deliveryZoneId: null }, lines: [], groups: [group(pickup)],
  totals: { goodsKnown: money('1000'), deliveryKnown: money('0'), total: money('1000'), linesCount: 1, deliveriesCount: 1 }, updatedAt: null,
})

const setup = (setPickup: () => Promise<Cart>) => {
  let cart: Cart | null = cartOf(false)
  const seen: (CartGroup | undefined)[] = []
  const onError = vi.fn()
  const api = { getCart: vi.fn(), setLine: vi.fn(), removeLine: vi.fn(), clearCart: vi.fn(), setPickup: vi.fn(async () => {
    seen.push(cart?.groups[0])
    return setPickup()
  }) }
  const store = createCartStore({
    api, onError,
    cart: { get: () => cart, set: (value) => {
      cart = value
    } },
    pending: { get: () => ({}), set: () => undefined },
  })
  return { store, api, onError, seen, cart: () => cart }
}

describe('cart pickup switch', () => {
  it('shows pickup at once and keeps the server answer', async () => {
    const ctx = setup(async () => cartOf(true))
    await ctx.store.setPickup('b1', 's1', true)
    expect(ctx.seen[0]).toMatchObject({ pickup: true, delivery: { kind: 'PICKUP' } })
    expect(ctx.api.setPickup).toHaveBeenCalledWith('b1', 's1', true)
    expect(ctx.cart()?.groups[0]?.pickup).toBe(true)
  })

  it('rolls back and reports a refusal (PICKUP_NOT_AVAILABLE)', async () => {
    const error = Object.assign(new Error('x'), { status: 409, code: 'PICKUP_NOT_AVAILABLE' })
    const ctx = setup(() => Promise.reject(error))
    await ctx.store.setPickup('b1', 's1', true)
    expect(ctx.cart()?.groups[0]).toMatchObject({ pickup: false, delivery: { kind: 'KNOWN' } })
    expect(ctx.onError).toHaveBeenCalledWith(error, 's1')
  })

  it('does nothing when the flag is already as asked', async () => {
    const ctx = setup(async () => cartOf(false))
    await ctx.store.setPickup('b1', 's1', false)
    expect(ctx.api.setPickup).not.toHaveBeenCalled()
  })
})

describe('PICKUP is a known zero, never free or unknown', () => {
  it('delivery view and purchase cost', () => {
    expect(deliveryView({ kind: 'PICKUP' })).toEqual({ kind: 'pickup' })
    expect(toDeliveryCost({ kind: 'PICKUP' })).toEqual({ status: 'pickup' })
  })

  it('fulfillment of a sub-order, old purchases are deliveries', () => {
    expect(fulfillmentView({ fulfillment: 'PICKUP', pickupAddress: 'Алматы, Абая, 1', deliveryAddress: null, deliveryAddressChanged: false })).toEqual({ kind: 'pickup', address: 'Алматы, Абая, 1' })
    expect(fulfillmentView({})).toEqual({ kind: 'delivery', address: null, changed: false })
  })
})

describe('procurement api', () => {
  it('PUT …/cart/suppliers/{id}/pickup', async () => {
    const request = vi.fn(async () => cartOf(true))
    await createProcurementApi(request as never, () => 'org')['setPickup']('b1', 's1', true)
    expect(request).toHaveBeenCalledWith('/api/organizations/org/cart/suppliers/s1/pickup', { method: 'PUT', query: { branchId: 'b1' }, body: { pickup: true } })
  })
})
