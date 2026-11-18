import { describe, expect, it } from 'vitest'
import { ApiError } from '../../app/utils/api-client'
import { addCatalogProductToNeed, type ApiCall } from '../../app/utils/add-to-need'

type Call = { url: string, method: string, body: unknown }

const problem = (status: number, code: string, extra: Record<string, unknown> = {}): ApiError =>
  new ApiError({ status, code, message: code, problem: { status, code, ...extra } as never, requestId: null })

const input = { organizationId: 'org', branchId: 'br', productId: 'p1', quantity: 20, unit: 'L' as const }

const fakeApi = (routes: (call: Call) => unknown): { api: ApiCall, calls: Call[] } => {
  const calls: Call[] = []
  const api: ApiCall = async <T>(url: string, options?: { method?: string, body?: unknown }) => {
    const call = { url, method: options?.method ?? 'GET', body: options?.body }
    calls.push(call)
    const result = routes(call)
    if (result instanceof Error) {
      throw result
    }
    return result as T
  }
  return { api, calls }
}

describe('addCatalogProductToNeed', () => {
  it('adds to the newest DRAFT of the branch with its version', async () => {
    const { api, calls } = fakeApi((call) => {
      if (call.method === 'GET' && call.url.includes('/carts?')) {
        return { items: [{ id: 'cart1' }] }
      }
      if (call.method === 'GET') {
        return { id: 'cart1', version: 7 }
      }
      return { id: 'cart1', version: 8 }
    })
    const result = await addCatalogProductToNeed(api, input)
    expect(result).toEqual({ status: 'ADDED', cartId: 'cart1' })
    expect(calls[0]!.url).toContain('status=DRAFT')
    expect(calls[0]!.url).toContain('branchId=br')
    expect(calls[0]!.url).toContain('sort=updatedAt%2Cdesc')
    const post = calls.at(-1)!
    expect(post.url).toBe('/api/organizations/org/carts/cart1/items')
    expect(post.body).toEqual({
      kind: 'CATALOG',
      productId: 'p1',
      quantity: { value: '20', unit: 'L' },
      cartVersion: 7,
    })
  })

  it('creates a need for the branch when there is no draft', async () => {
    const { api, calls } = fakeApi((call) => {
      if (call.method === 'GET') {
        return { items: [] }
      }
      if (call.url.endsWith('/carts')) {
        return { id: 'new', version: 1 }
      }
      return { id: 'new', version: 2 }
    })
    const result = await addCatalogProductToNeed(api, input)
    expect(result).toEqual({ status: 'ADDED', cartId: 'new' })
    const create = calls.find(call => call.method === 'POST' && call.url.endsWith('/carts'))
    expect(create?.body).toEqual({ branchId: 'br' })
  })

  it('reports ITEM_ALREADY_IN_CART with the existing item instead of failing', async () => {
    const { api } = fakeApi((call) => {
      if (call.method === 'GET' && call.url.includes('/carts?')) {
        return { items: [{ id: 'cart1' }] }
      }
      if (call.method === 'GET') {
        return { id: 'cart1', version: 3 }
      }
      return problem(409, 'ITEM_ALREADY_IN_CART', { itemId: 'item9' })
    })
    await expect(addCatalogProductToNeed(api, input)).resolves.toEqual({
      status: 'ALREADY_IN_CART',
      cartId: 'cart1',
      itemId: 'item9',
    })
  })

  it('retries once with a fresh version on CONCURRENT_MODIFICATION', async () => {
    let attempts = 0
    const { api, calls } = fakeApi((call) => {
      if (call.method === 'GET' && call.url.includes('/carts?')) {
        return { items: [{ id: 'cart1' }] }
      }
      if (call.method === 'GET') {
        return { id: 'cart1', version: attempts === 0 ? 1 : 2 }
      }
      attempts += 1
      return attempts === 1 ? problem(409, 'CONCURRENT_MODIFICATION') : { id: 'cart1', version: 3 }
    })
    await expect(addCatalogProductToNeed(api, input)).resolves.toEqual({ status: 'ADDED', cartId: 'cart1' })
    const versions = calls.filter(call => call.method === 'POST').map(call => (call.body as { cartVersion: number }).cartVersion)
    expect(versions).toEqual([1, 2])
  })

  it('rethrows other errors', async () => {
    const { api } = fakeApi((call) => {
      if (call.method === 'GET' && call.url.includes('/carts?')) {
        return { items: [{ id: 'cart1' }] }
      }
      if (call.method === 'GET') {
        return { id: 'cart1', version: 1 }
      }
      return problem(404, 'NOT_FOUND')
    })
    await expect(addCatalogProductToNeed(api, input)).rejects.toMatchObject({ code: 'NOT_FOUND' })
  })
})
