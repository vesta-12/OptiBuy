import { describe, expect, it, vi } from 'vitest'
import { ApiError } from '../../app/utils/api-client'
import type { Calculation, Cart, CheckoutRequest, PurchaseRef } from '../../app/utils/api-types-procurement'
import { createCartMutator, createCheckoutAttempt, createProcurementApi } from '../../app/utils/procurement-api'
import cartDraft from '../../../docs/api/fixtures/procurement/cart-get-draft.json'
import cartCalculated from '../../../docs/api/fixtures/procurement/cart-get-calculated.json'
import cartsList from '../../../docs/api/fixtures/procurement/carts-list.json'
import latestCalculation from '../../../docs/api/fixtures/procurement/calculation-latest-complete.json'
import noCalculation from '../../../docs/api/fixtures/procurement/error-not-found-no-calculation.json'
import concurrent from '../../../docs/api/fixtures/procurement/error-concurrent-modification-cart.json'
import checkoutPrepared from '../../../docs/api/fixtures/procurement/checkout-prepared.json'
import offersChanged from '../../../docs/api/fixtures/procurement/error-offers-changed.json'

const problem = (fixture: { body: { status: number, code: string } }, requestId = 'req-1') =>
  new ApiError({ status: fixture.body.status, code: fixture.body.code, message: fixture.body.code, problem: null, requestId })

const ORG = 'org-1'
const CART = cartDraft.body as unknown as Cart

describe('procurement api: URLs and bodies', () => {
  const setup = () => {
    const request = vi.fn(async () => ({}))
    const api = createProcurementApi(request as never, () => ORG)
    return { request, api }
  }

  it('lists carts with a repeated status and the default sort', async () => {
    const { request, api } = setup()
    await api.listCarts({ status: ['DRAFT', 'CALCULATED'], size: 5 })
    expect(request).toHaveBeenCalledWith(`/api/organizations/${ORG}/carts?status=DRAFT&status=CALCULATED&page=0&size=5&sort=updatedAt%2Cdesc`)
  })

  it('sends the cart version in the body of every change', async () => {
    const { request, api } = setup()
    await api.patchCart('c1', { title: 'Неделя' }, 7)
    await api.putConstraints('c1', cartCalculated.body.constraints as never, 7)
    await api.addItem('c1', { kind: 'CUSTOM', name: 'Контейнер', quantity: { value: '50', unit: 'PCS' } }, 7)
    await api.patchItem('c1', 'i1', { allowOverbuy: true }, 7)
    const calls = request.mock.calls as unknown as Array<[string, { method?: string, body?: Record<string, unknown>, query?: unknown }]>
    expect(calls[0]![1]).toMatchObject({ method: 'PATCH', body: { title: 'Неделя', version: 7 } })
    expect(calls[1]![1]).toMatchObject({ method: 'PUT', body: { supplierMode: 'ANY', version: 7 } })
    expect(calls[2]![1]).toMatchObject({ method: 'POST', body: { kind: 'CUSTOM', cartVersion: 7 } })
    expect(calls[3]![1]).toMatchObject({ method: 'PATCH', body: { allowOverbuy: true, cartVersion: 7 } })
  })

  it('removes an item with cartVersion in the query', async () => {
    const { request, api } = setup()
    await api.removeItem('c1', 'i1', 4)
    expect(request).toHaveBeenCalledWith(`/api/organizations/${ORG}/carts/c1/items/i1`, { method: 'DELETE', query: { cartVersion: 4 } })
  })

  it('reads the latest calculation and maps 404 to null', async () => {
    const found = vi.fn(async () => latestCalculation.body)
    expect(await createProcurementApi(found as never, () => ORG).latestCalculation('c1')).toMatchObject({ outcome: 'COMPLETE' })

    const missing = vi.fn(async () => {
      throw new ApiError({ status: 404, code: noCalculation.body.code, message: 'x', problem: null, requestId: null })
    })
    expect(await createProcurementApi(missing as never, () => ORG).latestCalculation('c1')).toBeNull()

    const broken = vi.fn(async () => {
      throw new ApiError({ status: 500, code: 'INTERNAL_ERROR', message: 'x', problem: null, requestId: null })
    })
    await expect(createProcurementApi(broken as never, () => ORG).latestCalculation('c1')).rejects.toMatchObject({ status: 500 })
  })

  it('types the list and calculation fixtures the way the screens read them', () => {
    expect(cartsList.body.items[0]!.itemsCount).toBe(3)
    const calculation = latestCalculation.body as unknown as Calculation
    expect(calculation.variants.length).toBeGreaterThan(0)
  })
})

describe('cart mutator: versions and conflicts', () => {
  const deferred = <T>() => {
    let resolve!: (value: T) => void
    const promise = new Promise<T>((done) => {
      resolve = done
    })
    return { promise, resolve }
  }

  const setup = (initial: Cart = CART) => {
    let cart: Cart | null = initial
    const reload = vi.fn(async () => undefined)
    const onConflict = vi.fn()
    const mutator = createCartMutator({
      getCart: () => cart,
      setCart: (next) => {
        cart = next
      },
      reload,
      onConflict,
    })
    return { mutator, reload, onConflict, current: () => cart }
  }

  it('replaces the whole cart with the answer', async () => {
    const { mutator, current } = setup()
    const next = { ...CART, version: CART.version + 1, title: 'Новое' }
    const result = await mutator.mutate(async () => next)
    expect(result).toBe(next)
    expect(current()).toBe(next)
  })

  it('sends each queued change with the version left by the previous one', async () => {
    const { mutator } = setup()
    const seen: number[] = []
    const first = deferred<Cart>()
    const a = mutator.mutate(async (cart) => {
      seen.push(cart.version)
      return first.promise
    })
    const b = mutator.mutate(async (cart) => {
      seen.push(cart.version)
      return { ...cart, version: cart.version + 1 }
    })
    first.resolve({ ...CART, version: CART.version + 1 })
    await Promise.all([a, b])
    expect(seen).toEqual([CART.version, CART.version + 1])
  })

  it('on CONCURRENT_MODIFICATION reloads, tells the user and resolves to null', async () => {
    const { mutator, reload, onConflict, current } = setup()
    const result = await mutator.mutate(async () => {
      throw problem(concurrent as never)
    })
    expect(result).toBeNull()
    expect(reload).toHaveBeenCalledOnce()
    expect(onConflict).toHaveBeenCalledOnce()
    expect(current()).toBe(CART)
  })

  it('rethrows other errors and keeps the queue alive', async () => {
    const { mutator } = setup()
    await expect(mutator.mutate(async () => {
      throw new ApiError({ status: 500, code: 'INTERNAL_ERROR', message: 'x', problem: null, requestId: null })
    })).rejects.toMatchObject({ code: 'INTERNAL_ERROR' })
    const next = { ...CART, version: 99 }
    await expect(mutator.mutate(async () => next)).resolves.toBe(next)
  })

  it('does nothing without a loaded cart', async () => {
    const mutator = createCartMutator({ getCart: () => null, setCart: vi.fn(), reload: vi.fn(), onConflict: vi.fn() })
    const call = vi.fn()
    expect(await mutator.mutate(call)).toBeNull()
    expect(call).not.toHaveBeenCalled()
  })
})

describe('checkout: one Idempotency-Key per attempt', () => {
  const body: CheckoutRequest = { calculationId: 'calc-1', variantId: 'var-1', cartVersion: 5 }
  const purchase = checkoutPrepared.body as unknown as PurchaseRef

  const setup = (outcomes: Array<PurchaseRef | Error>) => {
    const keys: string[] = []
    const queue = [...outcomes]
    const api = {
      checkout: vi.fn(async (_cartId: string, _body: CheckoutRequest, key: string) => {
        keys.push(key)
        const next = queue.shift()!
        if (next instanceof Error) {
          throw next
        }
        return next
      }),
    }
    let counter = 0
    const attempt = createCheckoutAttempt(() => `key-${++counter}`)
    return { api, attempt, keys }
  }

  const network = () => new ApiError({ status: 0, code: 'NETWORK_ERROR', message: 'offline', problem: null, requestId: null })

  it('repeats the same key and body after a network failure', async () => {
    const { api, attempt, keys } = setup([network(), purchase])
    await expect(attempt.submit(api, 'c1', body)).rejects.toMatchObject({ code: 'NETWORK_ERROR' })
    await expect(attempt.submit(api, 'c1', body)).resolves.toBe(purchase)
    expect(keys).toEqual(['key-1', 'key-1'])
  })

  it('a definite refusal ends the attempt: the next click is a new one', async () => {
    const { api, attempt, keys } = setup([problem(offersChanged as never), purchase])
    await expect(attempt.submit(api, 'c1', body)).rejects.toMatchObject({ code: 'OFFERS_CHANGED' })
    await attempt.submit(api, 'c1', { ...body, cartVersion: 6 })
    expect(keys).toEqual(['key-1', 'key-2'])
  })

  it('a different request never reuses the key', async () => {
    const { api, attempt, keys } = setup([network(), purchase])
    await attempt.submit(api, 'c1', body).catch(() => undefined)
    await attempt.submit(api, 'c1', { ...body, variantId: 'var-2' })
    expect(keys).toEqual(['key-1', 'key-2'])
  })

  it('sends the body that the contract asks for', async () => {
    const { api, attempt } = setup([purchase])
    await attempt.submit(api, 'c1', body)
    expect(api.checkout).toHaveBeenCalledWith('c1', { calculationId: 'calc-1', variantId: 'var-1', cartVersion: 5 }, 'key-1')
  })
})
