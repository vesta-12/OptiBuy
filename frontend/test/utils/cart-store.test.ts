import { describe, expect, it, vi } from 'vitest'
import type { Cart, CartLine } from '../../app/utils/api-types-procurement'
import { createCartStore, serverQuantity } from '../../app/utils/cart-store'

const line = (offerId: string, quantity: string): CartLine => ({
  offerId,
  product: { id: 'p1', name: 'Молоко', brand: 'Ферма', imageUrl: null },
  supplier: { id: 's1', name: 'Поставщик', verificationStatus: 'VERIFIED', managed: true, isMySupplier: false, isPrivateRecord: false },
  saleUnit: { kind: 'PACK', label: 'Бутылка 1 л' },
  unitPrice: { amount: '450.00', currency: 'KZT' },
  quantity,
  lineTotal: null,
  availability: 'CONFIRMED',
  priceStatus: 'CONFIRMED_BY_SUPPLIER',
  problem: null,
  locked: false,
  need: { value: '1', unit: 'L' },
  addedAt: '2026-11-19T10:00:00Z',
})

const cartWith = (...lines: CartLine[]): Cart => ({
  id: 'c1',
  branch: { id: 'b1', name: 'Филиал', deliveryZoneId: null },
  lines,
  groups: [],
  totals: { goodsKnown: { amount: '0', currency: 'KZT' }, deliveryKnown: { amount: '0', currency: 'KZT' }, total: null, linesCount: lines.length, deliveriesCount: 0 },
  updatedAt: null,
})

const setup = (initial: Cart | null = cartWith()) => {
  let cart = initial
  let pending: Record<string, number> = {}
  const tasks: (() => void)[] = []
  const api = {
    getCart: vi.fn(async () => cartWith(line('o1', '1'))),
    setLine: vi.fn(async (_branch: string, offerId: string, quantity: string, locked?: boolean) => cartWith({ ...line(offerId, quantity), locked: locked ?? false })),
    removeLine: vi.fn(async () => cartWith()),
    clearCart: vi.fn(async () => cartWith()),
  }
  const onError = vi.fn()
  const store = createCartStore({
    api,
    cart: { get: () => cart, set: (value) => { cart = value } },
    pending: { get: () => pending, set: (value) => { pending = value } },
    schedule: (callback) => {
      tasks.push(callback)
      return tasks.length - 1
    },
    cancel: (handle) => {
      tasks[handle as number] = () => undefined
    },
    onError,
  })
  const runTimers = (): void => {
    const run = tasks.splice(0)
    run.forEach(task => task())
  }
  return { store, api, onError, runTimers, state: () => ({ cart, pending }) }
}

describe('cart store: optimistic quantity', () => {
  it('shows the new quantity at once and sends it after the pause', async () => {
    const { store, api, runTimers, state } = setup()
    const done = store.setQuantity('b1', 'o1', 2)
    expect(store.quantityOf('o1')).toBe(2)
    expect(api.setLine).not.toHaveBeenCalled()
    runTimers()
    await done
    expect(api.setLine).toHaveBeenCalledWith('b1', 'o1', '2')
    expect(state().pending).toEqual({})
    expect(serverQuantity(state().cart, 'o1')).toBe(2)
  })

  it('merges quick clicks into one request with the last value', async () => {
    const { store, api, runTimers } = setup()
    void store.setQuantity('b1', 'o1', 2)
    void store.setQuantity('b1', 'o1', 3)
    const last = store.setQuantity('b1', 'o1', 4)
    runTimers()
    await last
    expect(api.setLine).toHaveBeenCalledTimes(1)
    expect(api.setLine).toHaveBeenCalledWith('b1', 'o1', '4')
  })

  it('sends weight as a plain decimal string', async () => {
    const { store, api, runTimers } = setup()
    const done = store.setQuantity('b1', 'o1', 1.5)
    runTimers()
    await done
    expect(api.setLine).toHaveBeenCalledWith('b1', 'o1', '1.5')
  })

  it('rolls back to the server quantity and reports the error when the call fails', async () => {
    const { store, api, onError, runTimers, state } = setup(cartWith(line('o1', '1')))
    const failure = new Error('boom')
    api.setLine.mockRejectedValueOnce(failure)
    const done = store.setQuantity('b1', 'o1', 5)
    expect(store.quantityOf('o1')).toBe(5)
    runTimers()
    await done
    expect(store.quantityOf('o1')).toBe(1)
    expect(state().pending).toEqual({})
    expect(onError).toHaveBeenCalledWith(failure, 'o1')
  })

  it('removes a line at once and the server answer replaces the state', async () => {
    const { store, api, state } = setup(cartWith(line('o1', '2')))
    await store.remove('b1', 'o1')
    expect(api.removeLine).toHaveBeenCalledWith('b1', 'o1')
    expect(store.quantityOf('o1')).toBe(0)
    expect(state().cart?.lines).toEqual([])
  })

  it('keeps a newer typed value on screen while an older one is confirmed', async () => {
    const { store, api, runTimers, state } = setup()
    const first = store.setQuantity('b1', 'o1', 2, true)
    void store.setQuantity('b1', 'o1', 3)
    await first
    expect(api.setLine).toHaveBeenCalledWith('b1', 'o1', '2')
    expect(store.quantityOf('o1')).toBe(3)
    runTimers()
    await store.settle()
    expect(state().pending).toEqual({})
  })

  it('clears the cart and drops pending quantities', async () => {
    const { store, api, state } = setup(cartWith(line('o1', '2')))
    void store.setQuantity('b1', 'o1', 9)
    expect(await store.clear('b1')).toBe(true)
    expect(api.clearCart).toHaveBeenCalledWith('b1')
    expect(state().pending).toEqual({})
  })

  it('flushes quantities that still wait for their pause before checkout', async () => {
    const { store, api } = setup()
    void store.setQuantity('b1', 'o1', 7)
    await store.flush('b1')
    expect(api.setLine).toHaveBeenCalledWith('b1', 'o1', '7')
  })

  it('loads the cart of a branch', async () => {
    const { store, api, state } = setup(null)
    await store.load('b1')
    expect(api.getCart).toHaveBeenCalledWith('b1')
    expect(state().cart?.lines).toHaveLength(1)
  })
})

describe('cart store: «Только этот товар» (D-35)', () => {
  it('shows the flag at once and sends it with the current quantity', async () => {
    const { store, api, state } = setup(cartWith(line('o1', '3')))
    const done = store.setLocked('b1', 'o1', true)
    expect(state().cart?.lines[0]?.locked).toBe(true)
    await done
    expect(api.setLine).toHaveBeenCalledWith('b1', 'o1', '3', true)
    expect(state().cart?.lines[0]?.locked).toBe(true)
  })

  it('puts the previous value back and reports the error when the call fails', async () => {
    const { store, api, onError, state } = setup(cartWith(line('o1', '3')))
    const failure = new Error('boom')
    api.setLine.mockRejectedValueOnce(failure)
    await store.setLocked('b1', 'o1', true)
    expect(state().cart?.lines[0]?.locked).toBe(false)
    expect(onError).toHaveBeenCalledWith(failure, 'o1')
  })

  it('does nothing when the flag already has this value or the line is gone', async () => {
    const { store, api } = setup(cartWith(line('o1', '3')))
    await store.setLocked('b1', 'o1', false)
    await store.setLocked('b1', 'missing', true)
    expect(api.setLine).not.toHaveBeenCalled()
  })
})
